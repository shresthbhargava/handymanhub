package com.handymanhub.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.assessment.AssessmentQueries;
import com.handymanhub.assessment.AssessmentRecorded;
import com.handymanhub.assessment.Decision;
import com.handymanhub.assessment.EvidenceRatings;
import com.handymanhub.assessment.RaterAssessment;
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
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.sql.Timestamp;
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

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
@RecordApplicationEvents
class AssessmentIntegrationTest extends AbstractIntegrationTest {

    private static final String QUEUE = "/api/v1/assessments/queue";
    private static final String MINE = "/api/v1/me/evidence";

    @Autowired PilotFixtures fixtures;
    @Autowired MediaStore store;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired TestRestTemplate http;
    @Autowired ObjectMapper json;
    @Autowired MutableClock clock;
    @Autowired ControllableSampler sampler;
    @Autowired AssessmentQueries queries;
    @Autowired ApplicationEvents events;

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
    void queueShowsOnlyOwnOpenAssignmentsByDueDate() throws Exception {
        TestStaff mentor = mentor();
        TestWorker worker = fixtures.worker(null);
        UUID later = submit(worker);
        clock.set(now.minus(Duration.ofHours(1)));
        UUID sooner = submit(worker);
        UUID done = submit(worker);
        TaskRef otherTask = task;
        trade = fixtures.trade();
        task = fixtures.task(trade.tradeId(), 3, false);
        TestStaff stranger = mentor();
        UUID notMine = submit(fixtures.worker(null));
        clock.set(now);
        approve(mentor, done);

        JsonNode queue = queue(mentor);

        assertEquals(List.of(sooner, later), evidenceIds(queue));
        assertEquals(List.of(notMine), evidenceIds(queue(stranger)));
        JsonNode item = queue.get(0);
        assertEquals(jdbc.queryForObject(
                "SELECT id FROM assessment_assignments WHERE evidence_id = ?", Long.class, sooner.toString()),
                item.get("assignmentId").asLong());
        assertEquals(otherTask.code(), item.get("task").get("code").asText());
        assertEquals("Test task", item.get("task").get("nameEn").asText());
        assertEquals("परीक्षण कार्य", item.get("task").get("nameHi").asText());
        assertTrue(item.get("task").has("rubricJson"));
        assertEquals("SELF", item.get("captureMode").asText());
        assertEquals("a note", item.get("note").asText());
        assertEquals("2001-02-03T04:05:06Z", item.get("deviceCapturedAt").asText());
        assertEquals(now.minus(Duration.ofHours(1)), Instant.parse(item.get("serverReceivedAt").asText()));
        assertEquals(now.plus(Duration.ofHours(71)), Instant.parse(item.get("dueAt").asText()));
        assertFalse(item.get("overdue").asBoolean());
        assertEquals(1, item.get("photoUrls").size());
        String url = item.get("photoUrls").get(0).asText();
        assertTrue(url.contains("evidence/" + sooner + "/") && url.contains("/verified"), url);

        clock.set(now.plus(Duration.ofHours(71)).plusSeconds(1));
        assertTrue(queue(mentor).get(0).get("overdue").asBoolean());
        assertFalse(queue(mentor).get(1).get("overdue").asBoolean());

        ResponseEntity<JsonNode> real = exchange(mentor.token(), QUEUE, HttpMethod.GET, null);
        assertEquals(HttpStatus.OK, real.getStatusCode());
        assertEquals(sooner.toString(), real.getBody().get(0).get("evidenceId").asText());
    }

    @Test
    void queueIsForMentorsOnly() throws Exception {
        for (String token : List.of(fixtures.worker(null).token(), fixtures.customer().token(),
                fixtures.assessor().token(), fixtures.admin().token())) {
            mvc.perform(get(QUEUE).header("Authorization", "Bearer " + token)).andExpect(status().isForbidden());
            assertEquals(HttpStatus.FORBIDDEN, exchange(token, QUEUE, HttpMethod.GET, null).getStatusCode());
        }
        mvc.perform(get(QUEUE)).andExpect(status().isUnauthorized());
    }

    @Test
    void queueNeverShowsOtherRatersAssessments() throws Exception {
        TestStaff a = mentor();
        TestStaff b = mentor();
        sampler.set(true);
        UUID id = submit(fixtures.worker(null));
        create(a, id, body("APPROVED", 4, "secret comment of the first rater"));

        JsonNode queue = queue(b);

        assertEquals(List.of(id), evidenceIds(queue));
        assertEquals(List.of("assignmentId", "evidenceId", "task", "captureMode", "deviceCapturedAt",
                "serverReceivedAt", "note", "dueAt", "overdue", "photoUrls"), fieldNames(queue.get(0)));
        assertFalse(queue.toString().contains("secret comment"));
    }

    @Test
    void assignedMentorApproves() throws Exception {
        TestStaff mentor = mentor();
        UUID id = submit(fixtures.worker(null));
        clock.advance(Duration.ofHours(2));
        Map<String, Object> body = body("APPROVED", 4, "neat work");
        body.put("rubricScores", Map.of("wiring", 3));

        JsonNode created = create(mentor, id, body);

        long assessmentId = created.get("id").asLong();
        assertEquals("APPROVED", created.get("decision").asText());
        assertEquals("DONE", assignmentStatus(id, mentor));
        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM assessments WHERE id = ?", assessmentId);
        assertEquals(4, ((Number) row.get("rating")).intValue());
        assertEquals(3, ((Number) row.get("confidence")).intValue());
        assertEquals("{\"wiring\":3}", row.get("rubric_scores_json"));
        assertEquals("neat work", row.get("comment"));
        assertNull(row.get("supersedes_id"));
        assertEquals(clock.instant(), Instant.parse(created.get("createdAt").asText()));

        Map<String, Object> audit = jdbc.queryForMap(
                "SELECT actor_user_id, actor_role, details_json FROM audit_events "
                        + "WHERE action = 'ASSESSMENT_RECORDED' AND entity_type = 'assessment' AND entity_id = ?",
                String.valueOf(assessmentId));
        assertEquals(mentor.userId(), ((Number) audit.get("actor_user_id")).longValue());
        assertEquals("MENTOR", audit.get("actor_role"));
        assertEquals(json.valueToTree(Map.of("evidenceId", id.toString(), "decision", "APPROVED")),
                json.readTree((String) audit.get("details_json")));
        assertEquals(List.of(new AssessmentRecorded(assessmentId, id, mentor.mentorProfileId(), Decision.APPROVED)),
                events.stream(AssessmentRecorded.class).toList());

        UUID second = submit(fixtures.worker(null));
        ResponseEntity<JsonNode> real = exchange(mentor.token(), url(second), HttpMethod.POST,
                body("REJECTED", null, "loose joint"));
        assertEquals(HttpStatus.CREATED, real.getStatusCode());
        assertEquals("REJECTED", real.getBody().get("decision").asText());
    }

    @Test
    void unassignedMentorIs403() throws Exception {
        TestStaff assigned = mentor();
        TestStaff other = mentor();
        UUID id = submit(fixtures.worker(null));

        assess(other, id, body("APPROVED", 4, null)).andExpect(status().isForbidden());
        assess(assigned, UUID.randomUUID(), body("APPROVED", 4, null)).andExpect(status().isForbidden());
        jdbc.update("UPDATE assessment_assignments SET status = 'CANCELLED' WHERE evidence_id = ?", id.toString());
        assess(assigned, id, body("APPROVED", 4, null)).andExpect(status().isForbidden());
        assertEquals(0, assessmentRows(id));
    }

    @Test
    void capturerIs403EvenIfAssigned() throws Exception {
        TestStaff capturer = mentor();
        TestWorker worker = fixtures.worker(null);
        UUID id = submit(capturer.token(), worker.workerProfileId());
        jdbc.update("INSERT INTO assessment_assignments "
                        + "(evidence_id, mentor_profile_id, assigned_at, due_at, reason, status) "
                        + "VALUES (?, ?, ?, ?, 'PRIMARY', 'OPEN')",
                id.toString(), capturer.mentorProfileId(), Timestamp.from(now), Timestamp.from(now));

        assess(capturer, id, body("APPROVED", 5, null)).andExpect(status().isForbidden());
        assertEquals(0, assessmentRows(id));
    }

    @Test
    void secondAssessmentWithoutSupersedeIs409() throws Exception {
        TestStaff mentor = mentor();
        UUID id = submit(fixtures.worker(null));
        approve(mentor, id);

        ResponseEntity<JsonNode> response = exchange(mentor.token(), url(id), HttpMethod.POST,
                body("APPROVED", 5, null));

        assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
        assertEquals("Already assessed; send supersedesId to revise", response.getBody().get("message").asText());
        assertEquals(1, assessmentRows(id));
    }

    @Test
    void supersedingOwnLiveAssessmentWorks() throws Exception {
        TestStaff mentor = mentor();
        UUID id = submit(fixtures.worker(null));
        long first = create(mentor, id, body("APPROVED", 2, "first view")).get("id").asLong();
        Map<String, Object> before = jdbc.queryForMap("SELECT * FROM assessments WHERE id = ?", first);
        clock.advance(Duration.ofHours(1));

        Map<String, Object> revision = body("NEEDS_MORE", null, "show the earthing");
        revision.put("supersedesId", first);
        long second = create(mentor, id, revision).get("id").asLong();

        assertEquals(before, jdbc.queryForMap("SELECT * FROM assessments WHERE id = ?", first));
        EvidenceRatings ratings = queries.ratingsFor(List.of(id)).get(id);
        assertEquals(1, ratings.assignedRaters());
        assertEquals(List.of(new RaterAssessment(mentor.mentorProfileId(), Decision.NEEDS_MORE, null, 3,
                clock.instant())), ratings.latestPerRater());
        assertEquals("DONE", assignmentStatus(id, mentor));

        // The first is no longer live, so it cannot be superseded again.
        assess(mentor, id, revision).andExpect(status().isConflict());
        revision.put("supersedesId", second);
        create(mentor, id, revision);
        assertEquals(3, assessmentRows(id));
    }

    @Test
    void supersedingAnotherMentorsAssessmentIs409() throws Exception {
        TestStaff a = mentor();
        TestStaff b = mentor();
        sampler.set(true);
        UUID id = submit(fixtures.worker(null));
        long ofA = create(a, id, body("APPROVED", 4, null)).get("id").asLong();

        Map<String, Object> body = body("APPROVED", 1, null);
        body.put("supersedesId", ofA);
        assess(b, id, body).andExpect(status().isConflict());

        // Nor one that b has, but of other evidence.
        sampler.set(false); // one rater (a, the less loaded), handed to b below
        UUID other = submit(fixtures.worker(null));
        jdbc.update("UPDATE assessment_assignments SET mentor_profile_id = ? WHERE evidence_id = ? "
                + "AND mentor_profile_id = ?", b.mentorProfileId(), other.toString(), a.mentorProfileId());
        body.put("supersedesId", create(b, id, body("APPROVED", 3, null)).get("id").asLong());
        assess(b, other, body).andExpect(status().isConflict());
        assertEquals(2, assessmentRows(id));
    }

    @Test
    void approvedNeedsARatingAndRejectedNeedsAComment() throws Exception {
        TestStaff mentor = mentor();
        UUID id = submit(fixtures.worker(null));

        for (Map<String, Object> body : List.of(
                body("APPROVED", null, "fine"),
                body("REJECTED", null, null),
                body("REJECTED", null, "   "),
                body("NEEDS_MORE", null, null),
                body("REJECTED", 2, "bad"),
                body("NEEDS_MORE", 2, "more"),
                body("REJECTED", null, "x".repeat(1001)),
                body("MAYBE", null, "x"),
                body(null, 3, "x"))) {
            assess(mentor, id, body).andExpect(status().isBadRequest());
        }
        assertEquals(HttpStatus.BAD_REQUEST, exchange(mentor.token(), url(id), HttpMethod.POST,
                body("APPROVED", null, null)).getStatusCode());
        assertEquals(0, assessmentRows(id));
        assertEquals("OPEN", assignmentStatus(id, mentor));

        create(mentor, id, body("REJECTED", null, "x".repeat(1000)));
    }

    @Test
    void ratingAndConfidenceOutsideOneToFiveAre400() throws Exception {
        TestStaff mentor = mentor();
        UUID id = submit(fixtures.worker(null));

        for (int rating : new int[]{0, 6}) {
            assess(mentor, id, body("APPROVED", rating, null)).andExpect(status().isBadRequest());
        }
        for (Integer confidence : new Integer[]{0, 6, null}) {
            Map<String, Object> body = body("APPROVED", 3, null);
            body.put("confidence", confidence);
            assess(mentor, id, body).andExpect(status().isBadRequest());
        }
        Map<String, Object> huge = body("APPROVED", 3, null);
        huge.put("rubricScores", Map.of("k", "x".repeat(20_000)));
        assess(mentor, id, huge).andExpect(status().isBadRequest());
        assertEquals(0, assessmentRows(id));
    }

    @Test
    void workerSeesTheOutcomeOnlyWhenAllRatersAreDone() throws Exception {
        TestStaff a = mentor();
        TestStaff b = mentor();
        sampler.set(true);
        TestWorker worker = fixtures.worker(null);
        UUID id = submit(worker);

        JsonNode item = mine(worker).get(0);
        assertEquals("SUBMITTED", item.get("status").asText());
        assertTrue(item.get("outcome").isNull());

        create(a, id, body("APPROVED", 4, "good joints"));
        assertTrue(mine(worker).get(0).get("outcome").isNull());

        create(b, id, body("APPROVED", 3, null));
        item = mine(worker).get(0);
        assertEquals(json.valueToTree(Map.of(
                "decisions", List.of("APPROVED", "APPROVED"),
                "meanRating", 3.5,
                "comments", List.of("good joints"))), item.get("outcome"));
        // Nothing that says who assessed or captured.
        assertEquals(List.of("id", "taskId", "captureMode", "status", "deviceCapturedAt", "serverReceivedAt",
                "submittedAt", "note", "outcome"), fieldNames(item));

        ResponseEntity<JsonNode> real = exchange(worker.token(), MINE, HttpMethod.GET, null);
        assertEquals(HttpStatus.OK, real.getStatusCode());
        assertEquals(3.5, real.getBody().get(0).get("outcome").get("meanRating").asDouble());
    }

    @Test
    void workerSeesTheOutcomeSevenDaysAfterSubmission() throws Exception {
        TestStaff a = mentor();
        mentor();
        sampler.set(true);
        TestWorker worker = fixtures.worker(null);
        UUID id = submit(worker);
        create(a, id, body("REJECTED", null, "exposed wire"));

        clock.set(now.plus(Duration.ofDays(7)).minusSeconds(1));
        assertTrue(mine(worker).get(0).get("outcome").isNull());
        clock.set(now.plus(Duration.ofDays(7)));
        JsonNode outcome = mine(worker).get(0).get("outcome");
        assertEquals("REJECTED", outcome.get("decisions").get(0).asText());
        assertTrue(outcome.get("meanRating").isNull());
        assertEquals("exposed wire", outcome.get("comments").get(0).asText());
    }

    @Test
    void workerSeesOnlyOwnItemsIncludingDrafts() throws Exception {
        TestWorker worker = fixtures.worker(null);
        UUID draft = draft(worker.token(), null);
        submit(fixtures.worker(null));

        JsonNode items = mine(worker);

        assertEquals(1, items.size());
        assertEquals(draft.toString(), items.get(0).get("id").asText());
        assertEquals("DRAFT", items.get(0).get("status").asText());
        // A draft has no submission time, so it never settles.
        clock.advance(Duration.ofDays(30));
        assertTrue(mine(worker).get(0).get("outcome").isNull());

        for (String token : List.of(mentor().token(), fixtures.customer().token(), fixtures.admin().token())) {
            mvc.perform(get(MINE).header("Authorization", "Bearer " + token)).andExpect(status().isForbidden());
            assertEquals(HttpStatus.FORBIDDEN, exchange(token, MINE, HttpMethod.GET, null).getStatusCode());
        }
        mvc.perform(get(MINE)).andExpect(status().isUnauthorized());
    }

    @Test
    void ratingsCoverEveryRequestedItemAndSettleByRatersOrTime() throws Exception {
        TestStaff a = mentor();
        TestStaff b = mentor();
        sampler.set(true);
        UUID id = submit(fixtures.worker(null));
        UUID unknown = UUID.randomUUID();
        approve(a, id);

        Map<UUID, EvidenceRatings> ratings = queries.ratingsFor(List.of(id, unknown));

        assertEquals(new EvidenceRatings(0, List.of()), ratings.get(unknown));
        assertEquals(2, ratings.get(id).assignedRaters());
        assertEquals(1, ratings.get(id).latestPerRater().size());
        Instant week = now.plus(Duration.ofDays(7));
        assertFalse(ratings.get(id).isSettled(now, week.minusNanos(1000)));
        assertTrue(ratings.get(id).isSettled(now, week));
        // No raters yet is not "everyone has assessed".
        assertFalse(ratings.get(unknown).isSettled(now, now));
        approve(b, id);
        assertTrue(queries.ratingsFor(List.of(id)).get(id).isSettled(now, now));
        assertEquals(Map.of(), queries.ratingsFor(List.of()));
    }

    @Test
    void workersAndCustomersCannotAssess() throws Exception {
        mentor();
        TestWorker worker = fixtures.worker(null);
        UUID id = submit(worker);

        for (String token : List.of(worker.token(), fixtures.customer().token(),
                fixtures.assessor().token(), fixtures.admin().token())) {
            mvc.perform(post(url(id)).header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json.writeValueAsString(body("APPROVED", 5, null))))
                    .andExpect(status().isForbidden());
            assertEquals(HttpStatus.FORBIDDEN,
                    exchange(token, url(id), HttpMethod.POST, body("APPROVED", 5, null)).getStatusCode());
        }
        mvc.perform(post(url(id)).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        assertEquals(0, assessmentRows(id));
    }

    // Without the lock on the assignment row, both pass the "no live assessment" check.
    @Test
    void concurrentAssessmentsByOneMentorRecordOnlyOne() throws Exception {
        TestStaff mentor = mentor();
        for (int round = 0; round < 5; round++) {
            UUID id = submit(fixtures.worker(null));
            ExecutorService pool = Executors.newFixedThreadPool(2);
            List<Integer> statuses = new ArrayList<>();
            try {
                CountDownLatch go = new CountDownLatch(1);
                List<Future<Integer>> results = new ArrayList<>();
                for (int i = 0; i < 2; i++) {
                    results.add(pool.submit(() -> {
                        go.await();
                        return exchange(mentor.token(), url(id), HttpMethod.POST, body("APPROVED", 4, null))
                                .getStatusCode().value();
                    }));
                }
                go.countDown();
                for (Future<Integer> result : results) {
                    statuses.add(result.get(30, TimeUnit.SECONDS));
                }
            } finally {
                pool.shutdown();
            }
            statuses.sort(null);
            assertEquals(List.of(201, 409), statuses, "round " + round);
            assertEquals(1, assessmentRows(id), "round " + round);
        }
    }

    private TestStaff mentor() {
        return fixtures.mentor(trade.tradeId());
    }

    private static String url(UUID evidenceId) {
        return "/api/v1/evidence/" + evidenceId + "/assessments";
    }

    private static Map<String, Object> body(String decision, Integer rating, String comment) {
        Map<String, Object> body = new HashMap<>();
        body.put("decision", decision);
        body.put("rating", rating);
        body.put("confidence", 3);
        body.put("comment", comment);
        return body;
    }

    private ResultActions assess(TestStaff mentor, UUID evidenceId, Map<String, Object> body) throws Exception {
        return mvc.perform(post(url(evidenceId))
                .header("Authorization", "Bearer " + mentor.token())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body)));
    }

    private JsonNode create(TestStaff mentor, UUID evidenceId, Map<String, Object> body) throws Exception {
        return read(assess(mentor, evidenceId, body).andExpect(status().isCreated()));
    }

    private void approve(TestStaff mentor, UUID evidenceId) throws Exception {
        create(mentor, evidenceId, body("APPROVED", 4, null));
    }

    private JsonNode queue(TestStaff mentor) throws Exception {
        return read(mvc.perform(get(QUEUE).header("Authorization", "Bearer " + mentor.token()))
                .andExpect(status().isOk()));
    }

    private JsonNode mine(TestWorker worker) throws Exception {
        return read(mvc.perform(get(MINE).header("Authorization", "Bearer " + worker.token()))
                .andExpect(status().isOk()));
    }

    private JsonNode read(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsByteArray());
    }

    private static List<UUID> evidenceIds(JsonNode queue) {
        List<UUID> ids = new ArrayList<>();
        queue.forEach(item -> ids.add(UUID.fromString(item.get("evidenceId").asText())));
        return ids;
    }

    private static List<String> fieldNames(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

    private String assignmentStatus(UUID evidenceId, TestStaff mentor) {
        return jdbc.queryForObject(
                "SELECT status FROM assessment_assignments WHERE evidence_id = ? AND mentor_profile_id = ?",
                String.class, evidenceId.toString(), mentor.mentorProfileId());
    }

    private int assessmentRows(UUID evidenceId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM assessments WHERE evidence_id = ?",
                Integer.class, evidenceId.toString());
    }

    /** A worker's own submitted evidence. */
    private UUID submit(TestWorker worker) throws Exception {
        return submit(worker.token(), null);
    }

    private UUID submit(String token, Long workerProfileId) throws Exception {
        UUID id = draft(token, workerProfileId);
        UUID mediaId = UUID.randomUUID();
        byte[] bytes = TestPhotos.jpeg(8, 8);
        mvc.perform(post("/api/v1/evidence/" + id + "/media-uploads")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(
                                Map.of("mediaId", mediaId, "contentType", "image/jpeg", "bytes", bytes.length))))
                .andExpect(status().isCreated());
        store.put("evidence/" + id + "/" + mediaId, bytes, "image/jpeg");
        mvc.perform(post("/api/v1/evidence/" + id + "/submit").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
        return id;
    }

    private UUID draft(String token, Long workerProfileId) throws Exception {
        UUID id = UUID.randomUUID();
        Map<String, Object> body = new HashMap<>();
        body.put("workerProfileId", workerProfileId);
        body.put("taskId", task.taskId());
        body.put("note", "a note");
        body.put("deviceCapturedAt", "2001-02-03T04:05:06Z");
        mvc.perform(put("/api/v1/evidence/" + id)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(body)))
                .andExpect(status().isCreated());
        return id;
    }

    private ResponseEntity<JsonNode> exchange(String token, String url, HttpMethod method, Object body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return http.exchange(url, method, new HttpEntity<>(body, headers), JsonNode.class);
    }
}
