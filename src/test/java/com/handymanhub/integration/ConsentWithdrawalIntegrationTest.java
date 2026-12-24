package com.handymanhub.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.audit.AuditService;
import com.handymanhub.identity.ConsentRegistry;
import com.handymanhub.pilot.service.Pseudonymiser;
import com.handymanhub.shared.ResourceNotFoundException;
import com.handymanhub.support.ControllableSampler;
import com.handymanhub.support.EvidenceFlows;
import com.handymanhub.support.FailableMediaStore;
import com.handymanhub.support.MutableClock;
import com.handymanhub.support.PilotFixtures;
import com.handymanhub.support.PilotFixtures.TaskRef;
import com.handymanhub.support.PilotFixtures.TestStaff;
import com.handymanhub.support.PilotFixtures.TestWorker;
import com.handymanhub.support.PilotFixtures.TradeRef;
import com.handymanhub.support.TestPhotos;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@AutoConfigureMockMvc
class ConsentWithdrawalIntegrationTest extends AbstractIntegrationTest {

    @Autowired PilotFixtures fixtures;
    @Autowired FailableMediaStore store;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired TestRestTemplate http;
    @Autowired ObjectMapper json;
    @Autowired MutableClock clock;
    @Autowired ControllableSampler sampler;
    @Autowired ConsentRegistry consents;
    @Autowired AuditService auditService;
    @Autowired Pseudonymiser pseudonymiser;
    @Autowired PlatformTransactionManager transactionManager;

    /** A supervised worker (so two raters) in a trade of its own. */
    private record Scenario(TradeRef trade, TaskRef task, TestStaff mentor, TestStaff second,
                            TestWorker worker, TestStaff admin) {}

    private Scenario scenario() {
        clock.set(Instant.now().truncatedTo(ChronoUnit.MICROS));
        sampler.set(false);
        TradeRef trade = fixtures.trade();
        TaskRef task = fixtures.task(trade.tradeId(), 3, true);
        TestStaff mentor = fixtures.mentor(trade.tradeId());
        TestStaff second = fixtures.mentor(trade.tradeId());
        TestWorker worker = fixtures.worker(mentor.mentorProfileId());
        return new Scenario(trade, task, mentor, second, worker, fixtures.admin());
    }

    // ── photos and evidence ──────────────────────────────────────

    @Test
    void withdrawalDeletesTheWorkersPhotos() throws Exception {
        Scenario s = scenario();
        UUID submitted = submit(s);
        UUID draft = draft(s);
        UUID pending = upload(s, draft);
        UUID submittedPhoto = mediaOf(submitted).get(0);
        List<String> keys = List.of(
                "evidence/" + submitted + "/" + submittedPhoto + "/verified",
                "evidence/" + draft + "/" + pending);
        keys.forEach(key -> assertNotNull(store.fetch(key)));
        // An upload URL used a second time, after the submit had tidied up.
        String late = "evidence/" + submitted + "/" + submittedPhoto;
        store.put(late, TestPhotos.jpeg(8, 8), "image/jpeg");

        withdraw(s).andExpect(status().isNoContent());

        for (String key : List.of(keys.get(0), keys.get(1), late)) {
            assertThrows(ResourceNotFoundException.class, () -> store.fetch(key), key);
        }
        for (UUID mediaId : List.of(submittedPhoto, pending)) {
            assertEquals("deleted:" + mediaId, jdbc.queryForObject(
                    "SELECT object_key FROM evidence_media WHERE id = ?", String.class, mediaId.toString()));
        }
        // The hash stays, for the recycled-photo check.
        assertNotNull(jdbc.queryForObject("SELECT sha256 FROM evidence_media WHERE id = ?", String.class,
                submittedPhoto.toString()));
    }

    @Test
    void evidenceIsPseudonymised() throws Exception {
        Scenario s = scenario();
        UUID submitted = submit(s);
        UUID draft = draft(s);

        withdraw(s).andExpect(status().isNoContent());

        for (UUID id : List.of(submitted, draft)) {
            Map<String, Object> row = jdbc.queryForMap(
                    "SELECT status, note, device_captured_at FROM evidence WHERE id = ?", id.toString());
            assertEquals("WITHDRAWN", row.get("status"));
            assertNull(row.get("note"));
            assertNull(row.get("device_captured_at"));
        }
    }

    @Test
    void openAssignmentsLeaveTheMentorQueue() throws Exception {
        Scenario s = scenario();
        UUID evidence = submit(s);
        assess(s.mentor(), evidence).andExpect(status().isCreated());
        assertEquals(1, queueSize(s.second()));

        withdraw(s).andExpect(status().isNoContent());

        assertEquals(0, queueSize(s.mentor()));
        assertEquals(0, queueSize(s.second()));
        // What was assessed stays assessed; only the open request is called off.
        assertEquals(List.of("CANCELLED", "DONE"), jdbc.queryForList(
                "SELECT status FROM assessment_assignments WHERE evidence_id = ? ORDER BY status",
                String.class, evidence.toString()));
        for (TestStaff rater : List.of(s.mentor(), s.second())) {
            assess(rater, evidence)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.message").value("Evidence was withdrawn"));
        }
        // Someone who was never asked learns nothing about the item.
        assess(fixtures.mentor(s.trade().tradeId()), evidence).andExpect(status().isForbidden());
    }

    @Test
    void newEvidenceIsRefused() throws Exception {
        Scenario s = scenario();
        UUID draft = draft(s);
        withdraw(s).andExpect(status().isNoContent());

        // The worker's access token is still alive until it expires.
        put(s.worker().token(), null, s.task().taskId(), UUID.randomUUID())
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Worker has no active consent"));
        put(s.mentor().token(), s.worker().workerProfileId(), s.task().taskId(), UUID.randomUUID())
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Worker has no active consent"));
        mvc.perform(post("/api/v1/evidence/" + draft + "/submit")
                        .header("Authorization", "Bearer " + s.worker().token()))
                .andExpect(status().isConflict());
    }

    @Test
    void theWorkerLeavesBothExports() throws Exception {
        Scenario s = scenario();
        UUID evidence = submit(s);
        assess(s.mentor(), evidence).andExpect(status().isCreated());
        String pid = pseudonymiser.of("worker", s.worker().workerProfileId());
        for (String file : List.of("competency.csv", "ratings.csv")) {
            assertTrue(export(s.admin(), file).contains(pid), file);
        }

        withdraw(s).andExpect(status().isNoContent());

        for (String file : List.of("competency.csv", "ratings.csv")) {
            assertFalse(export(s.admin(), file).contains(pid), file);
        }
    }

    @Test
    void practicalTestNotesAreErasedButScoresKept() throws Exception {
        Scenario s = scenario();
        TestStaff assessor = fixtures.assessor();
        mvc.perform(post("/api/v1/pilot/practical-tests")
                        .header("Authorization", "Bearer " + assessor.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "workerProfileId", s.worker().workerProfileId(), "taskId", s.task().taskId(),
                                "score", 72, "conductedAt", clock.instant().toString(),
                                "notes", "lives next to the temple"))))
                .andExpect(status().isCreated());

        withdraw(s).andExpect(status().isNoContent());

        Map<String, Object> row = jdbc.queryForMap(
                "SELECT score, notes FROM practical_tests WHERE worker_profile_id = ?",
                s.worker().workerProfileId());
        assertEquals(72, ((Number) row.get("score")).intValue());
        assertNull(row.get("notes"));
    }

    // ── contact details ──────────────────────────────────────────

    @Test
    void contactDetailsAreErased() throws Exception {
        Scenario s = scenario();
        String refreshToken = pinLogin(s.worker()).getBody().get("refreshToken").asText();
        String oldPassword = userRow(s).get("password").toString();

        withdraw(s).andExpect(status().isNoContent());

        Map<String, Object> user = userRow(s);
        assertEquals("Withdrawn participant", user.get("name"));
        assertNull(user.get("phone"));
        assertNull(user.get("email"));
        assertNull(user.get("pin_hash"));
        assertNotEquals(oldPassword, user.get("password"));
        assertNotNull(user.get("withdrawn_at"));
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM refresh_tokens WHERE user_id = ? AND revoked = FALSE",
                Integer.class, s.worker().userId()));

        Map<String, Object> listing = jdbc.queryForMap(
                "SELECT name, phone, pincode, available FROM workers WHERE id = ?", s.worker().workerListingId());
        assertEquals("Withdrawn participant", listing.get("name"));
        assertEquals("wd-" + s.worker().workerListingId(), listing.get("phone"));
        assertNull(listing.get("pincode"));
        assertTrue(listing.get("available").toString().matches("false|0"), listing.get("available").toString());

        assertEquals(HttpStatus.UNAUTHORIZED, pinLogin(s.worker()).getStatusCode());
        assertEquals(HttpStatus.UNAUTHORIZED, http.postForEntity("/api/v1/auth/refresh",
                Map.of("refreshToken", refreshToken), String.class).getStatusCode());
    }

    @Test
    void publicListingNoLongerShowsTheWorker() throws Exception {
        Scenario s = scenario();
        String url = "/api/v1/workers/" + s.worker().workerListingId();
        assertTrue(http.getForObject(url, String.class).contains(s.worker().phone()));

        withdraw(s).andExpect(status().isNoContent());

        ResponseEntity<String> listing = http.getForEntity(url, String.class);
        assertEquals(HttpStatus.OK, listing.getStatusCode());
        assertFalse(listing.getBody().contains(s.worker().phone()));
        assertFalse(listing.getBody().contains("Test Worker"));
        assertFalse(json.readTree(listing.getBody()).get("available").asBoolean());
        JsonNode available = json.readTree(http.getForObject(
                "/api/v1/workers/available?pincode=110001&size=2000", String.class));
        for (JsonNode found : available.get("content")) {
            assertNotEquals(s.worker().workerListingId().longValue(), found.get("id").asLong());
        }
    }

    // ── the request itself ───────────────────────────────────────

    @Test
    void repeatWithdrawalIsANoOp() throws Exception {
        Scenario s = scenario();
        UUID submitted = submit(s);
        draft(s);
        withdraw(s).andExpect(status().isNoContent());
        Object withdrawnAt = userRow(s).get("withdrawn_at");
        // A presigned URL from before the withdrawal can still be used until it expires.
        String late = "evidence/" + submitted + "/" + mediaOf(submitted).get(0);
        store.put(late, TestPhotos.jpeg(8, 8), "image/jpeg");
        clock.advance(java.time.Duration.ofMinutes(1));

        assertEquals(HttpStatus.NO_CONTENT, withdrawOverHttp(s.admin(), s).getStatusCode());

        assertEquals(withdrawnAt, userRow(s).get("withdrawn_at"));
        assertThrows(ResourceNotFoundException.class, () -> store.fetch(late));
        List<Map<String, Object>> audits = withdrawalAudits(s);
        assertEquals(1, audits.size());
        Map<String, Object> audit = audits.get(0);
        assertEquals(s.admin().userId().longValue(), ((Number) audit.get("actor_user_id")).longValue());
        assertEquals("user", audit.get("entity_type"));
        JsonNode details = json.readTree((String) audit.get("details_json"));
        assertEquals(json.readTree("{\"evidenceWithdrawn\":2,\"assignmentsCancelled\":2}"), details);
    }

    @Test
    void storeFailureRollsBackEverything() throws Exception {
        Scenario s = scenario();
        UUID evidence = submit(s);
        String key = "evidence/" + evidence + "/" + mediaOf(evidence).get(0) + "/verified";

        store.failDeletes(true);
        try {
            withdraw(s)
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.message").value("Could not delete media; retry the withdrawal"));
            assertEquals(HttpStatus.SERVICE_UNAVAILABLE, withdrawOverHttp(s.admin(), s).getStatusCode());
        } finally {
            store.failDeletes(false);
        }

        assertTrue(consents.hasActiveConsent(s.worker().userId()));
        assertEquals("SUBMITTED", jdbc.queryForObject("SELECT status FROM evidence WHERE id = ?",
                String.class, evidence.toString()));
        assertEquals("a note", jdbc.queryForObject("SELECT note FROM evidence WHERE id = ?",
                String.class, evidence.toString()));
        assertEquals(s.worker().phone(), userRow(s).get("phone"));
        assertNull(userRow(s).get("withdrawn_at"));
        assertTrue(http.getForObject("/api/v1/workers/" + s.worker().workerListingId(), String.class)
                .contains(s.worker().phone()));
        assertEquals(1, queueSize(s.second()));
        assertNotNull(store.fetch(key));
        assertTrue(withdrawalAudits(s).isEmpty());

        withdraw(s).andExpect(status().isNoContent());
        assertThrows(ResourceNotFoundException.class, () -> store.fetch(key));
    }

    @Test
    void nonAdminsGet403() throws Exception {
        Scenario s = scenario();
        List<String> refused = List.of(s.worker().token(), s.mentor().token(),
                fixtures.assessor().token(), fixtures.customer().token());

        for (String token : refused) {
            mvc.perform(post(url(s.worker().workerProfileId())).header("Authorization", "Bearer " + token))
                    .andExpect(status().isForbidden());
        }
        assertEquals(HttpStatus.FORBIDDEN, withdrawOverHttp(s.mentor(), s).getStatusCode());
        mvc.perform(post(url(s.worker().workerProfileId()))).andExpect(status().isUnauthorized());
        assertTrue(consents.hasActiveConsent(s.worker().userId()));
    }

    @Test
    void unknownWorkerIs404() throws Exception {
        TestStaff admin = fixtures.admin();
        mvc.perform(post(url(Long.MAX_VALUE)).header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isNotFound());
    }

    // ── concurrency ──────────────────────────────────────────────

    // Stands in for a withdrawal in progress: holds the worker's users row and
    // ends the consent while the create waits.
    @Test
    void createWaitsForAWithdrawalAndThenRefuses() throws Exception {
        Scenario s = scenario();
        UUID id = UUID.randomUUID();
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            CompletableFuture<Integer> create = new TransactionTemplate(transactionManager).execute(tx -> {
                jdbc.queryForList("SELECT id FROM users WHERE id = ? FOR UPDATE", s.worker().userId());
                CompletableFuture<Integer> started = CompletableFuture.supplyAsync(
                        () -> putStatus(s, id), pool);
                assertThrows(TimeoutException.class, () -> started.get(500, TimeUnit.MILLISECONDS),
                        "create did not wait for the worker's row");
                consents.withdraw(s.worker().userId());
                return started;
            });
            assertEquals(403, create.get(20, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM evidence WHERE id = ?",
                Integer.class, id.toString()));
    }

    @Test
    void aCreateRacingAWithdrawalNeverLeavesALiveDraft() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 10; round++) {
                Scenario s = scenario();
                UUID id = UUID.randomUUID();
                CyclicBarrier together = new CyclicBarrier(2);
                var create = pool.submit(() -> {
                    together.await();
                    return putStatus(s, id);
                });
                var withdrawal = pool.submit(() -> {
                    together.await();
                    return withdrawOverHttp(s.admin(), s).getStatusCode().value();
                });

                assertEquals(204, withdrawal.get(30, TimeUnit.SECONDS), "round " + round);
                int created = create.get(30, TimeUnit.SECONDS);
                assertTrue(created == 201 || created == 403, "round " + round + ": " + created);
                assertEquals(0, jdbc.queryForObject(
                        "SELECT COUNT(*) FROM evidence WHERE worker_profile_id = ? AND status <> 'WITHDRAWN'",
                        Integer.class, s.worker().workerProfileId()), "round " + round);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    // An assessment holds its assignment and then, by the foreign key from
    // assessments, needs the evidence row; a withdrawal goes the other way
    // unless the assessment takes the evidence row first. Holding the assignment
    // from outside lines the two up every time.
    @Test
    void anAssessmentRacingAWithdrawalDoesNotDeadlock() throws Exception {
        Scenario s = scenario();
        UUID evidence = submit(s);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<CompletableFuture<Integer>> requests = new ArrayList<>();
            new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
                jdbc.queryForList("SELECT id FROM assessment_assignments WHERE evidence_id = ? "
                        + "AND mentor_profile_id = ? FOR UPDATE", evidence.toString(), s.mentor().mentorProfileId());
                requests.add(CompletableFuture.supplyAsync(() -> assessStatus(s.mentor(), evidence), pool));
                pause(400);
                requests.add(CompletableFuture.supplyAsync(
                        () -> withdrawOverHttp(s.admin(), s).getStatusCode().value(), pool));
                pause(400);
            });

            assertEquals(201, requests.get(0).get(30, TimeUnit.SECONDS));
            assertEquals(204, requests.get(1).get(30, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
    }

    // ── helpers ──────────────────────────────────────────────────

    private static void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String url(Long workerProfileId) {
        return "/api/v1/admin/workers/" + workerProfileId + "/consent-withdrawal";
    }

    private ResultActions withdraw(Scenario s) throws Exception {
        return mvc.perform(post(url(s.worker().workerProfileId()))
                .header("Authorization", "Bearer " + s.admin().token()));
    }

    private ResponseEntity<String> withdrawOverHttp(TestStaff caller, Scenario s) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(caller.token());
        return http.exchange(url(s.worker().workerProfileId()), HttpMethod.POST,
                new HttpEntity<>(headers), String.class);
    }

    private EvidenceFlows flows() {
        return new EvidenceFlows(mvc, json, store);
    }

    private UUID submit(Scenario s) throws Exception {
        return flows().submit(s.worker().token(), null, s.task().taskId(), "2025-01-01T10:00:00Z");
    }

    private UUID draft(Scenario s) throws Exception {
        return flows().draft(s.worker().token(), null, s.task().taskId(), "2025-01-01T10:00:00Z");
    }

    private UUID upload(Scenario s, UUID evidenceId) throws Exception {
        UUID mediaId = UUID.randomUUID();
        byte[] bytes = TestPhotos.jpeg(8, 8);
        mvc.perform(post("/api/v1/evidence/" + evidenceId + "/media-uploads")
                        .header("Authorization", "Bearer " + s.worker().token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(
                                Map.of("mediaId", mediaId, "contentType", "image/jpeg", "bytes", bytes.length))))
                .andExpect(status().isCreated());
        store.put("evidence/" + evidenceId + "/" + mediaId, bytes, "image/jpeg");
        return mediaId;
    }

    private List<UUID> mediaOf(UUID evidenceId) {
        return jdbc.queryForList("SELECT id FROM evidence_media WHERE evidence_id = ?",
                        String.class, evidenceId.toString()).stream()
                .map(UUID::fromString)
                .toList();
    }

    private ResultActions put(String token, Long workerProfileId, Long taskId, UUID id) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("workerProfileId", workerProfileId);
        body.put("taskId", taskId);
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .put("/api/v1/evidence/" + id)
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body)));
    }

    private int putStatus(Scenario s, UUID id) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(s.worker().token());
        headers.setContentType(MediaType.APPLICATION_JSON);
        return http.exchange("/api/v1/evidence/" + id, HttpMethod.PUT,
                        new HttpEntity<>(Map.of("taskId", s.task().taskId()), headers), String.class)
                .getStatusCode().value();
    }

    private static Map<String, Object> approval() {
        return Map.of("decision", "APPROVED", "rating", 4, "confidence", 5);
    }

    private ResultActions assess(TestStaff rater, UUID evidenceId) throws Exception {
        return flows().assess(rater.token(), evidenceId, approval());
    }

    private int assessStatus(TestStaff rater, UUID evidenceId) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(rater.token());
        headers.setContentType(MediaType.APPLICATION_JSON);
        return http.exchange("/api/v1/evidence/" + evidenceId + "/assessments", HttpMethod.POST,
                        new HttpEntity<>(approval(), headers), String.class)
                .getStatusCode().value();
    }

    private int queueSize(TestStaff mentor) throws Exception {
        return json.readTree(mvc.perform(get("/api/v1/assessments/queue")
                        .header("Authorization", "Bearer " + mentor.token()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).size();
    }

    private String export(TestStaff admin, String file) throws Exception {
        return mvc.perform(get("/api/v1/pilot/export/" + file)
                        .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private ResponseEntity<JsonNode> pinLogin(TestWorker worker) {
        return http.postForEntity("/api/v1/auth/pin-login",
                Map.of("phone", worker.phone(), "pin", worker.pin()), JsonNode.class);
    }

    private Map<String, Object> userRow(Scenario s) {
        return jdbc.queryForMap("SELECT * FROM users WHERE id = ?", s.worker().userId());
    }

    private List<Map<String, Object>> withdrawalAudits(Scenario s) {
        return jdbc.queryForList("SELECT actor_user_id, entity_type, details_json FROM audit_events "
                        + "WHERE action = 'CONSENT_WITHDRAWN' AND entity_id = ?",
                auditService.workerPseudonym(s.worker().userId()));
    }
}
