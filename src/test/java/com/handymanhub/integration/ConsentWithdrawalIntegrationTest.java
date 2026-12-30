package com.handymanhub.integration;

import java.util.LinkedHashMap;
import com.handymanhub.pilot.service.ConsentWithdrawalService;
import com.handymanhub.identity.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.audit.AuditService;
import com.handymanhub.identity.ConsentRegistry;
import com.handymanhub.pilot.service.Pseudonymiser;
import com.handymanhub.identity.AccountErasure;
import com.handymanhub.marketplace.model.Booking;
import com.handymanhub.marketplace.model.Contractor;
import com.handymanhub.marketplace.model.Customer;
import com.handymanhub.marketplace.model.Review;
import com.handymanhub.marketplace.model.Skill;
import com.handymanhub.marketplace.model.Worker;
import com.handymanhub.marketplace.repository.BookingRepository;
import com.handymanhub.marketplace.repository.ContractorRepository;
import com.handymanhub.marketplace.repository.CustomerRepository;
import com.handymanhub.marketplace.repository.ReviewRepository;
import com.handymanhub.marketplace.repository.SkillRepository;
import com.handymanhub.marketplace.repository.WorkerRepository;
import com.handymanhub.marketplace.service.WorkerSkillService;
import org.springframework.transaction.TransactionDefinition;
import java.time.LocalDate;
import java.util.function.Supplier;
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
    @Autowired AccountErasure accounts;
    @Autowired ContractorRepository contractors;
    @Autowired SkillRepository skills;
    @Autowired CustomerRepository customers;
    @Autowired WorkerRepository workers;
    @Autowired BookingRepository bookings;
    @Autowired ReviewRepository reviews;
    @Autowired WorkerSkillService workerSkills;
    @Autowired ConsentWithdrawalService withdrawals;
    @Autowired UserRepository users;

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

        // The token the worker already holds is refused at once; a mentor's still
        // works, but not for this worker.
        put(s.worker().token(), null, s.task().taskId(), UUID.randomUUID())
                .andExpect(status().isUnauthorized());
        put(s.mentor().token(), s.worker().workerProfileId(), s.task().taskId(), UUID.randomUUID())
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Worker has no active consent"));
        mvc.perform(post("/api/v1/evidence/" + draft + "/submit")
                        .header("Authorization", "Bearer " + s.worker().token()))
                .andExpect(status().isUnauthorized());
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
        practicalTest(assessor, s).andExpect(status().isCreated());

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
        Long listingId = s.worker().workerListingId();
        Listed listed = listWithContractorSkillAndReview(s);
        List<String> byId = List.of("/api/v1/workers/" + listingId, "/api/v1/workers/" + listingId + "/skills",
                "/api/v1/workers/" + listingId + "/rating", "/api/v1/reviews/worker/" + listingId);
        List<String> lists = List.of("/api/v1/workers?size=2000",
                "/api/v1/workers/available?pincode=110001&size=2000",
                "/api/v1/workers/contractor/" + listed.contractorId(),
                "/api/v1/workers/search?pincode=110001&skillId=" + listed.skillId());
        // A pilot participant's listing is shown to admins only (WorkerListingPrivacyIntegrationTest),
        // and after a withdrawal not even to them.
        String admin = s.admin().token();
        for (String url : byId) {
            assertEquals(HttpStatus.OK, read(url, admin).getStatusCode(), url);
        }
        for (String url : lists) {
            assertTrue(listingsAt(url, admin).contains(listingId), url);
        }

        withdraw(s).andExpect(status().isNoContent());

        for (String url : byId) {
            assertEquals(HttpStatus.NOT_FOUND, read(url, admin).getStatusCode(), url);
            assertEquals(HttpStatus.NOT_FOUND, read(url, null).getStatusCode(), url);
        }
        for (String url : lists) {
            assertFalse(listingsAt(url, admin).contains(listingId), url);
            assertFalse(listingsAt(url, null).contains(listingId), url);
        }
        assertNull(jdbc.queryForObject("SELECT comment FROM reviews WHERE worker_id = ?", String.class, listingId));
        assertEquals(4, jdbc.queryForObject("SELECT rating FROM reviews WHERE worker_id = ?",
                Integer.class, listingId));
    }

    // ── sessions and data that overlap a withdrawal ──────────────

    @Test
    void aRefreshMadeDuringAWithdrawalGetsNoToken() throws Exception {
        Scenario s = scenario();
        String refreshToken = pinLogin(s.worker()).getBody().get("refreshToken").asText();

        int status = duringAWithdrawal(s, () -> http.postForEntity("/api/v1/auth/refresh",
                Map.of("refreshToken", refreshToken), String.class).getStatusCode().value());

        assertEquals(401, status);
        assertEquals(0, liveSessions(s));
    }

    @Test
    void aPinLoginMadeDuringAWithdrawalGetsNoToken() throws Exception {
        Scenario s = scenario();

        int status = duringAWithdrawal(s, () -> pinLogin(s.worker()).getStatusCode().value());

        assertEquals(401, status);
        assertEquals(0, liveSessions(s));
    }

    // A refresh locks the user before the token, as a PIN reset and a withdrawal do.
    @Test
    void aRefreshRacingAPinResetNeitherDeadlocksNorOutlivesIt() throws Exception {
        Scenario s = scenario();
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(s.admin().token());
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 10; round++) {
                String token = pinLogin(s.worker()).getBody().get("refreshToken").asText();
                CyclicBarrier together = new CyclicBarrier(2);
                var refresh = pool.submit(() -> {
                    together.await();
                    return http.postForEntity("/api/v1/auth/refresh", Map.of("refreshToken", token), String.class)
                            .getStatusCode().value();
                });
                var reset = pool.submit(() -> {
                    together.await();
                    return http.postForEntity("/api/v1/admin/users/" + s.worker().userId() + "/pin",
                            new HttpEntity<>(Map.of("pin", s.worker().pin()), headers), String.class)
                            .getStatusCode().value();
                });

                assertEquals(204, reset.get(30, TimeUnit.SECONDS), "round " + round);
                int refreshed = refresh.get(30, TimeUnit.SECONDS);
                assertTrue(refreshed == 200 || refreshed == 401, "round " + round + ": " + refreshed);
                assertEquals(0, liveSessions(s), "round " + round);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void withdrawalCancelsTheWorkersOpenBookingsOnly() throws Exception {
        Scenario s = scenario();
        TestWorker other = fixtures.worker(null);
        Map<String, Long> mine = new LinkedHashMap<>();
        for (String status : List.of("PENDING", "CONFIRMED", "IN_PROGRESS", "COMPLETED", "CANCELLED")) {
            mine.put(status, booking(s.worker().workerListingId(), status));
        }
        long theirs = booking(other.workerListingId(), "CONFIRMED");

        withdraw(s).andExpect(status().isNoContent());

        for (String open : List.of("PENDING", "CONFIRMED", "IN_PROGRESS")) {
            assertEquals("CANCELLED", bookingStatus(mine.get(open)), open);
            assertEquals(clock.instant(), cancelledAt(mine.get(open)), open);
        }
        assertEquals("COMPLETED", bookingStatus(mine.get("COMPLETED")));
        assertNull(cancelledAt(mine.get("COMPLETED")));
        // Already cancelled: its own end time is left as it was.
        assertNull(cancelledAt(mine.get("CANCELLED")));
        assertEquals("CONFIRMED", bookingStatus(theirs));
    }

    // A booking made while the withdrawal is under way waits for it, then finds
    // the listing unavailable: none is left open behind it.
    @Test
    void aBookingMadeDuringAWithdrawalWaitsAndIsRefused() throws Exception {
        Scenario s = scenario();
        Long listing = s.worker().workerListingId();
        Long customerId = fixtures.customer().customerId();
        Long skillId = skill();
        var admin = users.findById(s.admin().userId()).orElseThrow();
        TransactionTemplate held = new TransactionTemplate(transactionManager);
        held.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(s.admin().token());
        Map<String, Object> body = Map.of("customerId", customerId, "workerId", listing, "skillId", skillId,
                "scheduledDate", LocalDate.now().plusDays(3).toString());
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            CompletableFuture<Integer> create = held.execute(tx -> {
                withdrawals.withdraw(admin, s.worker().workerProfileId());
                CompletableFuture<Integer> started = CompletableFuture.supplyAsync(
                        () -> http.postForEntity("/api/v1/bookings", new HttpEntity<>(body, headers), String.class)
                                .getStatusCode().value(), pool);
                assertThrows(TimeoutException.class, () -> started.get(500, TimeUnit.MILLISECONDS),
                        "the booking did not wait for the listing's row");
                return started;
            });
            assertEquals(400, create.get(20, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM bookings WHERE worker_id = ?",
                Integer.class, listing));
    }

    // The other way round: whoever holds the listing is mid-booking. The
    // withdrawal waits for the listing's row, then cancels what that booked.
    @Test
    void aWithdrawalWaitsForABookingBeingMadeAndThenCancelsIt() throws Exception {
        Scenario s = scenario();
        Long listing = s.worker().workerListingId();
        Long customerId = fixtures.customer().customerId();
        Long skillId = skill();
        var admin = users.findById(s.admin().userId()).orElseThrow();
        TransactionTemplate held = new TransactionTemplate(transactionManager);
        held.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            CompletableFuture<Void> withdrawal = held.execute(tx -> {
                workers.findByIdForUpdate(listing).orElseThrow();
                CompletableFuture<Void> started = CompletableFuture.runAsync(
                        () -> withdrawals.withdraw(admin, s.worker().workerProfileId()), pool);
                assertThrows(TimeoutException.class, () -> started.get(500, TimeUnit.MILLISECONDS),
                        "the withdrawal did not wait for the listing's row");
                jdbc.update("INSERT INTO bookings (customer_id, worker_id, skill_id, scheduled_date, "
                        + "duration_days, status) VALUES (?, ?, ?, ?, 1, 'PENDING')",
                        customerId, listing, skillId, LocalDate.now().plusDays(3));
                return started;
            });
            withdrawal.get(20, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
        assertEquals(List.of("CANCELLED"),
                jdbc.queryForList("SELECT status FROM bookings WHERE worker_id = ?", String.class, listing));
    }

    private Long skill() {
        Skill skill = new Skill();
        skill.setName("Withdrawal skill " + UUID.randomUUID());
        skill.setCategory("Test");
        return skills.save(skill).getId();
    }

    private long booking(Long listingId, String status) {
        jdbc.update("INSERT INTO bookings (customer_id, worker_id, skill_id, scheduled_date, duration_days, status) "
                        + "VALUES (?, ?, ?, ?, 1, ?)",
                fixtures.customer().customerId(), listingId, skill(), LocalDate.now().plusDays(3), status);
        return jdbc.queryForObject("SELECT MAX(id) FROM bookings WHERE worker_id = ?", Long.class, listingId);
    }

    private String bookingStatus(long id) {
        return jdbc.queryForObject("SELECT status FROM bookings WHERE id = ?", String.class, id);
    }

    private Instant cancelledAt(long id) {
        return jdbc.queryForObject("SELECT cancelled_at FROM bookings WHERE id = ?",
                (row, n) -> row.getTimestamp(1) == null ? null : row.getTimestamp(1).toInstant(), id);
    }

    @Test
    void aPracticalTestForAWithdrawnWorkerIsRefused() throws Exception {
        Scenario s = scenario();
        TestStaff assessor = fixtures.assessor();
        withdraw(s).andExpect(status().isNoContent());

        practicalTest(assessor, s)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Worker has no active consent"));

        assertEquals(0, practicalTestRows(s));
    }

    @Test
    void aPracticalTestRecordedDuringAWithdrawalIsRefused() throws Exception {
        Scenario s = scenario();
        TestStaff assessor = fixtures.assessor();
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(assessor.token());
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<Map<String, Object>> request = new HttpEntity<>(practicalTestBody(s), headers);

        int status = duringAWithdrawal(s, () -> http.postForEntity(
                "/api/v1/pilot/practical-tests", request, String.class).getStatusCode().value());

        assertEquals(409, status);
        assertEquals(0, practicalTestRows(s));
    }

    @Test
    void mentorsFreeTextIsErasedButVerdictsKept() throws Exception {
        Scenario s = scenario();
        UUID evidence = submit(s);
        flows().assess(s.mentor().token(), evidence, Map.of("decision", "APPROVED", "rating", 4,
                        "confidence", 5, "comment", "Ramesh did well",
                        "rubricScores", Map.of("remark", "Ramesh's own tools")))
                .andExpect(status().isCreated());

        withdraw(s).andExpect(status().isNoContent());

        Map<String, Object> row = jdbc.queryForMap("SELECT decision, rating, confidence, comment, "
                + "rubric_scores_json FROM assessments WHERE evidence_id = ?", evidence.toString());
        assertNull(row.get("comment"));
        assertNull(row.get("rubric_scores_json"));
        assertEquals("APPROVED", row.get("decision"));
        assertEquals(4, ((Number) row.get("rating")).intValue());
        assertEquals(5, ((Number) row.get("confidence")).intValue());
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
        // As the admin: no one else is shown a listing's phone.
        assertTrue(mvc.perform(get("/api/v1/workers/" + s.worker().workerListingId())
                        .header("Authorization", "Bearer " + s.admin().token()))
                .andReturn().getResponse().getContentAsString()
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

    private record Listed(Long contractorId, Long skillId) {}

    /** Gives the worker's listing a contractor, a skill and a customer's review. */
    private Listed listWithContractorSkillAndReview(Scenario s) {
        String unique = UUID.randomUUID().toString();
        Long listingId = s.worker().workerListingId();
        Contractor contractor = contractors.save(Contractor.builder()
                .name("Test Contractor").phone(unique.substring(0, 13)).build());
        jdbc.update("UPDATE workers SET contractor_id = ? WHERE id = ?", contractor.getId(), listingId);
        Skill skill = skills.save(Skill.builder().name("skill-" + unique).build());
        workerSkills.assign(listingId, skill.getId(), 2);
        Customer customer = customers.save(Customer.builder()
                .name("Test Customer").email(unique + "@test.invalid").build());
        Worker listing = workers.findById(listingId).orElseThrow();
        Booking booking = bookings.save(Booking.builder().customer(customer).worker(listing).skill(skill)
                .scheduledDate(LocalDate.now()).status(Booking.Status.COMPLETED).build());
        Review review = Review.builder().booking(booking).customer(customer).worker(listing)
                .rating(4).comment("Test Worker fixed my fan").build();
        reviews.save(review);
        return new Listed(contractor.getId(), skill.getId());
    }

    /** The listing ids a public list returns, whichever its shape. */
    private ResponseEntity<String> read(String url, String token) {
        HttpHeaders headers = new HttpHeaders();
        if (token != null) {
            headers.setBearerAuth(token);
        }
        return http.exchange(url, HttpMethod.GET, new HttpEntity<>(headers), String.class);
    }

    private List<Long> listingsAt(String url, String token) throws Exception {
        ResponseEntity<String> response = read(url, token);
        assertEquals(HttpStatus.OK, response.getStatusCode(), url);
        JsonNode body = json.readTree(response.getBody());
        String field = body.isArray() ? "workerId" : "id";
        List<Long> ids = new ArrayList<>();
        (body.isArray() ? body : body.get("content")).forEach(row -> ids.add(row.get(field).asLong()));
        return ids;
    }

    // Stands in for a withdrawal in progress: takes the worker's users row as a
    // withdrawal does, then, with the request waiting, does what one does.
    private int duringAWithdrawal(Scenario s, Supplier<Integer> request) throws Exception {
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            TransactionTemplate withdrawal = new TransactionTemplate(transactionManager);
            withdrawal.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
            CompletableFuture<Integer> waiting = withdrawal.execute(tx -> {
                consents.lockWorker(s.worker().userId());
                CompletableFuture<Integer> started = CompletableFuture.supplyAsync(request, pool);
                assertThrows(TimeoutException.class, () -> started.get(500, TimeUnit.MILLISECONDS),
                        "the request did not wait for the worker's row");
                consents.withdraw(s.worker().userId());
                accounts.erase(s.worker().userId());
                return started;
            });
            return waiting.get(20, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
    }

    private int liveSessions(Scenario s) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM refresh_tokens WHERE user_id = ? AND revoked = FALSE",
                Integer.class, s.worker().userId());
    }

    private Map<String, Object> practicalTestBody(Scenario s) {
        return Map.of("workerProfileId", s.worker().workerProfileId(), "taskId", s.task().taskId(),
                "listId", fixtures.listFor(s.task().taskId()), "score", 72, "conductedAt", clock.instant().toString(), "notes", "lives next to the temple");
    }

    private ResultActions practicalTest(TestStaff assessor, Scenario s) throws Exception {
        return mvc.perform(post("/api/v1/pilot/practical-tests")
                .header("Authorization", "Bearer " + assessor.token())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(practicalTestBody(s))));
    }

    private int practicalTestRows(Scenario s) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM practical_tests WHERE worker_profile_id = ?",
                Integer.class, s.worker().workerProfileId());
    }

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
