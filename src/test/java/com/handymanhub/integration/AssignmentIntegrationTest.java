package com.handymanhub.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.evidence.EvidenceSubmitted;
import com.handymanhub.evidence.media.MediaStore;
import com.handymanhub.support.ControllableSampler;
import com.handymanhub.support.MutableClock;
import com.handymanhub.support.PilotFixtures;
import com.handymanhub.support.PilotFixtures.TaskRef;
import com.handymanhub.support.PilotFixtures.TestStaff;
import com.handymanhub.support.PilotFixtures.TestWorker;
import com.handymanhub.support.PilotFixtures.TradeRef;
import com.handymanhub.support.TestPhotos;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.ApplicationListener;
import org.springframework.context.PayloadApplicationEvent;
import org.springframework.context.event.ApplicationEventMulticaster;
import org.springframework.context.support.AbstractApplicationContext;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class AssignmentIntegrationTest extends AbstractIntegrationTest {

    private static final String BACKLOG = "/api/v1/admin/assessment-backlog";

    @Autowired PilotFixtures fixtures;
    @Autowired MediaStore store;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired TestRestTemplate http;
    @Autowired ObjectMapper json;
    @Autowired MutableClock clock;
    @Autowired ControllableSampler sampler;
    @Autowired AbstractApplicationContext context;

    private Instant now;
    private TradeRef trade;
    private TaskRef task;

    @BeforeEach
    void setUp() {
        now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        clock.set(now);
        sampler.set(false);
        trade = fixtures.trade();
        task = fixtures.task(trade.tradeId(), 3, false);
    }

    @Test
    void supervisorIsPrimaryAndASecondRaterIsAlwaysAdded() throws Exception {
        TestStaff first = mentor();
        TestStaff supervisor = mentor();
        TestStaff third = mentor();
        sampler.set(true); // a supervised item gets no audit rater on top of the second one

        UUID id = submitByWorker(supervisor.mentorProfileId());

        assertEquals(Map.of(supervisor.mentorProfileId(), "PRIMARY", first.mentorProfileId(), "SECOND_RATER"),
                assigned(id));
        assertEquals(List.of("OPEN", "OPEN"), jdbc.queryForList(
                "SELECT status FROM assessment_assignments WHERE evidence_id = ?", String.class, id.toString()));
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT actor_user_id, actor_role, entity_type, details_json FROM audit_events "
                        + "WHERE action = 'ASSIGNED' AND entity_id = ?", id.toString());
        assertEquals(2, rows.size());
        Map<Long, String> reasons = new HashMap<>();
        for (Map<String, Object> row : rows) {
            assertNull(row.get("actor_user_id"));
            assertEquals("SYSTEM", row.get("actor_role"));
            assertEquals("evidence", row.get("entity_type"));
            JsonNode details = json.readTree((String) row.get("details_json"));
            assertEquals(3, details.size());
            assertEquals(now.plus(Duration.ofHours(72)).toString(), details.get("dueAt").asText());
            reasons.put(details.get("mentorProfileId").asLong(), details.get("reason").asText());
        }
        assertEquals(assigned(id), reasons);
    }

    @Test
    void capturerIsNeverAssignedEvenAsSupervisor() throws Exception {
        TestStaff supervisor = mentor();
        TestStaff other = mentor();
        TestWorker worker = fixtures.worker(supervisor.mentorProfileId());

        UUID id = submit(supervisor.token(), worker.workerProfileId());

        assertEquals(Map.of(other.mentorProfileId(), "PRIMARY"), assigned(id));
    }

    @Test
    void leastLoadedMentorIsChosenAndTiesGoToLowestId() throws Exception {
        TestStaff a = mentor();
        TestStaff b = mentor();
        TestStaff c = mentor();

        UUID first = submitByWorker(null);
        assertEquals(Map.of(a.mentorProfileId(), "PRIMARY"), assigned(first));
        assertEquals(Map.of(b.mentorProfileId(), "PRIMARY"), assigned(submitByWorker(null)));
        assertEquals(Map.of(c.mentorProfileId(), "PRIMARY"), assigned(submitByWorker(null)));

        // Only OPEN assignments are load.
        jdbc.update("UPDATE assessment_assignments SET status = 'DONE' WHERE mentor_profile_id = ?",
                b.mentorProfileId());
        assertEquals(Map.of(b.mentorProfileId(), "PRIMARY"), assigned(submitByWorker(null)));
    }

    @Test
    void sampledEvidenceGetsAnAuditSecondRater() throws Exception {
        TestStaff a = mentor();
        TestStaff b = mentor();
        mentor();
        sampler.set(true);

        UUID id = submitByWorker(null);

        assertEquals(Map.of(a.mentorProfileId(), "PRIMARY", b.mentorProfileId(), "AUDIT"), assigned(id));
    }

    @Test
    void unsampledUnsupervisedEvidenceGetsOneRater() throws Exception {
        TestStaff a = mentor();
        mentor();

        UUID id = submitByWorker(null);

        assertEquals(Map.of(a.mentorProfileId(), "PRIMARY"), assigned(id));
        assertTrue(uuids(backlog().get("singleRater")).contains(id));
    }

    @Test
    void singleEligibleMentorIsReportedAsSingleRater() throws Exception {
        TestStaff only = mentor();
        sampler.set(true);

        UUID supervised = submitByWorker(only.mentorProfileId());
        UUID unsupervised = submitByWorker(null);

        assertEquals(Map.of(only.mentorProfileId(), "PRIMARY"), assigned(supervised));
        assertEquals(Map.of(only.mentorProfileId(), "PRIMARY"), assigned(unsupervised));
        JsonNode backlog = backlog();
        assertTrue(uuids(backlog.get("singleRater")).containsAll(List.of(supervised, unsupervised)));
        assertFalse(uuids(backlog.get("unassigned")).contains(supervised));
    }

    @Test
    void noEligibleMentorIsReportedUnassignedAndSubmitStillSucceeds() throws Exception {
        UUID nobody = submitByWorker(null);
        TestStaff capturer = mentor();
        UUID onlyTheCapturer = submit(capturer.token(), fixtures.worker(null).workerProfileId());
        UUID draft = draft(fixtures.worker(null).token(), null);

        JsonNode backlog = backlog();
        for (UUID id : List.of(nobody, onlyTheCapturer)) {
            assertEquals(Map.of(), assigned(id));
            assertEquals(List.of("{}"), jdbc.queryForList(
                    "SELECT details_json FROM audit_events WHERE action = 'EVIDENCE_UNASSIGNED' "
                            + "AND actor_role = 'SYSTEM' AND entity_type = 'evidence' AND entity_id = ?",
                    String.class, id.toString()));
            assertTrue(uuids(backlog.get("unassigned")).contains(id));
            assertFalse(uuids(backlog.get("singleRater")).contains(id));
        }
        assertFalse(uuids(backlog.get("unassigned")).contains(draft));
    }

    @Test
    void mentorsOfOtherTradesAreNeverEligible() throws Exception {
        TestStaff otherTrade = fixtures.mentor(fixtures.trade().tradeId());
        TestStaff own = mentor();
        sampler.set(true);

        UUID id = submitByWorker(otherTrade.mentorProfileId());

        assertEquals(Map.of(own.mentorProfileId(), "PRIMARY"), assigned(id));
    }

    @Test
    void dueDateIs72HoursAfterSubmission() throws Exception {
        TestStaff mentor = mentor();
        TestWorker worker = fixtures.worker(null);
        UUID id = draft(worker.token(), null);
        photo(worker.token(), id);
        clock.advance(Duration.ofHours(5));
        Instant submitted = clock.instant();
        submitDraft(worker.token(), id);
        Instant due = submitted.plus(Duration.ofHours(72));

        JsonNode open = openRow(backlog(), id);
        assertEquals(mentor.mentorProfileId(), open.get("mentorProfileId").asLong());
        assertEquals("PRIMARY", open.get("reason").asText());
        assertEquals(due, Instant.parse(open.get("dueAt").asText()));
        assertFalse(open.get("overdue").asBoolean());

        clock.set(due);
        assertFalse(openRow(backlog(), id).get("overdue").asBoolean());
        clock.set(due.plusSeconds(1));
        assertTrue(openRow(backlog(), id).get("overdue").asBoolean());

        jdbc.update("UPDATE assessment_assignments SET status = 'DONE' WHERE evidence_id = ?", id.toString());
        assertNull(openRow(backlog(), id));
    }

    // The assignment listener runs inside the submit transaction.
    @Test
    void assignmentRollsBackWithTheSubmit() throws Exception {
        mentor();
        TestWorker worker = fixtures.worker(null);
        UUID id = draft(worker.token(), null);
        photo(worker.token(), id);
        AtomicInteger seen = new AtomicInteger();
        ApplicationEventMulticaster multicaster =
                context.getBean("applicationEventMulticaster", ApplicationEventMulticaster.class);
        // Added now, so it runs after the assignment listener.
        ApplicationListener<PayloadApplicationEvent<?>> failing = event -> {
            if (event.getPayload() instanceof EvidenceSubmitted) {
                seen.set(assigned(id).size());
                throw new IllegalArgumentException("later listener failed");
            }
        };
        multicaster.addApplicationListener(failing);
        try {
            mvc.perform(post("/api/v1/evidence/" + id + "/submit")
                            .header("Authorization", "Bearer " + worker.token()))
                    .andExpect(status().isBadRequest());
        } finally {
            multicaster.removeApplicationListener(failing);
        }

        assertEquals(1, seen.get());
        assertEquals(Map.of(), assigned(id));
    }

    // Without the lock on the trade's mentors, both see equal loads and pick the same one.
    @Test
    void concurrentSubmissionsSpreadTheLoad() throws Exception {
        for (int round = 0; round < 5; round++) {
            trade = fixtures.trade();
            task = fixtures.task(trade.tradeId(), 3, false);
            TestStaff a = mentor();
            TestStaff b = mentor();
            List<TestWorker> workers = List.of(fixtures.worker(null), fixtures.worker(null));
            List<UUID> ids = new ArrayList<>();
            for (TestWorker worker : workers) {
                UUID id = draft(worker.token(), null);
                photo(worker.token(), id);
                ids.add(id);
            }

            ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                CountDownLatch go = new CountDownLatch(1);
                List<Future<Integer>> results = new ArrayList<>();
                for (int i = 0; i < 2; i++) {
                    String token = workers.get(i).token();
                    UUID id = ids.get(i);
                    results.add(pool.submit(() -> {
                        go.await();
                        return exchange(token, "/api/v1/evidence/" + id + "/submit", HttpMethod.POST)
                                .getStatusCode().value();
                    }));
                }
                go.countDown();
                for (Future<Integer> result : results) {
                    assertEquals(200, result.get(30, TimeUnit.SECONDS), "round " + round);
                }
            } finally {
                pool.shutdown();
            }

            Map<Long, String> chosen = new HashMap<>();
            ids.forEach(id -> chosen.putAll(assigned(id)));
            assertEquals(Map.of(a.mentorProfileId(), "PRIMARY", b.mentorProfileId(), "PRIMARY"), chosen,
                    "round " + round);
        }
    }

    @Test
    void backlogIsAdminOnly() throws Exception {
        TestStaff mentor = mentor();
        for (String token : List.of(mentor.token(), fixtures.worker(null).token(),
                fixtures.assessor().token(), fixtures.customer().token())) {
            mvc.perform(get(BACKLOG).header("Authorization", "Bearer " + token))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(get(BACKLOG)).andExpect(status().isUnauthorized());
        assertEquals(HttpStatus.FORBIDDEN, exchange(mentor.token(), BACKLOG, HttpMethod.GET).getStatusCode());

        UUID id = submitByWorker(null);
        ResponseEntity<JsonNode> response = exchange(fixtures.admin().token(), BACKLOG, HttpMethod.GET);
        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(mentor.mentorProfileId(), openRow(response.getBody(), id).get("mentorProfileId").asLong());
    }

    private TestStaff mentor() {
        return fixtures.mentor(trade.tradeId());
    }

    private Map<Long, String> assigned(UUID evidenceId) {
        Map<Long, String> rows = new HashMap<>();
        jdbc.query("SELECT mentor_profile_id, reason FROM assessment_assignments WHERE evidence_id = ?",
                row -> {
                    rows.put(row.getLong(1), row.getString(2));
                }, evidenceId.toString());
        return rows;
    }

    private JsonNode backlog() throws Exception {
        return json.readTree(mvc.perform(get(BACKLOG).header("Authorization", "Bearer " + fixtures.admin().token()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    private static JsonNode openRow(JsonNode backlog, UUID evidenceId) {
        for (JsonNode row : backlog.get("open")) {
            if (row.get("evidenceId").asText().equals(evidenceId.toString())) {
                return row;
            }
        }
        return null;
    }

    private static List<UUID> uuids(JsonNode array) {
        List<UUID> ids = new ArrayList<>();
        array.forEach(node -> ids.add(UUID.fromString(node.asText())));
        return ids;
    }

    /** A new worker's own submitted evidence. */
    private UUID submitByWorker(Long supervisingMentorProfileId) throws Exception {
        return submit(fixtures.worker(supervisingMentorProfileId).token(), null);
    }

    /** Draft, photo and submit; workerProfileId is for a mentor's assisted capture. */
    private UUID submit(String token, Long workerProfileId) throws Exception {
        UUID id = draft(token, workerProfileId);
        photo(token, id);
        submitDraft(token, id);
        return id;
    }

    private UUID draft(String token, Long workerProfileId) throws Exception {
        UUID id = UUID.randomUUID();
        Map<String, Object> body = new HashMap<>();
        body.put("workerProfileId", workerProfileId);
        body.put("taskId", task.taskId());
        mvc.perform(put("/api/v1/evidence/" + id)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(body)))
                .andExpect(status().isCreated());
        return id;
    }

    private void photo(String token, UUID evidenceId) throws Exception {
        UUID mediaId = UUID.randomUUID();
        byte[] bytes = TestPhotos.jpeg(8, 8);
        mvc.perform(post("/api/v1/evidence/" + evidenceId + "/media-uploads")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(
                                Map.of("mediaId", mediaId, "contentType", "image/jpeg", "bytes", bytes.length))))
                .andExpect(status().isCreated());
        store.put("evidence/" + evidenceId + "/" + mediaId, bytes, "image/jpeg");
    }

    private void submitDraft(String token, UUID evidenceId) throws Exception {
        mvc.perform(post("/api/v1/evidence/" + evidenceId + "/submit").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    private ResponseEntity<JsonNode> exchange(String token, String url, HttpMethod method) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return http.exchange(url, method, new HttpEntity<>(headers), JsonNode.class);
    }
}
