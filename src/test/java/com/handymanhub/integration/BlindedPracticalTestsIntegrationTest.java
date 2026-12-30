package com.handymanhub.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.identity.User;
import com.handymanhub.identity.repository.UserRepository;
import com.handymanhub.pilot.dto.PracticalTestListRequestDto;
import com.handymanhub.pilot.service.PracticalTestListService;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.evidence.media.MediaStore;
import com.handymanhub.pilot.PracticalTestResult;
import com.handymanhub.pilot.PracticalTests;
import com.handymanhub.support.ControllableSampler;
import com.handymanhub.support.EvidenceFlows;
import com.handymanhub.support.MutableClock;
import com.handymanhub.support.PilotFixtures;
import com.handymanhub.support.PilotFixtures.TaskRef;
import com.handymanhub.support.PilotFixtures.TestStaff;
import com.handymanhub.support.PilotFixtures.TestWorker;
import com.handymanhub.support.PilotFixtures.TradeRef;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class BlindedPracticalTestsIntegrationTest extends AbstractIntegrationTest {

    private static final String URL = "/api/v1/pilot/practical-tests";

    @Autowired PilotFixtures fixtures;
    @Autowired MediaStore store;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired TestRestTemplate http;
    @Autowired ObjectMapper json;
    @Autowired MutableClock clock;
    @Autowired ControllableSampler sampler;
    @Autowired PracticalTests practicalTests;
    @Autowired PracticalTestListService lists;
    @Autowired UserRepository users;

    private Instant now;
    private TradeRef trade;
    private TaskRef task;
    private TestStaff assessor;
    private TestWorker worker;
    // The trade's current list, with task on it.
    private Long listId;

    @BeforeEach
    void setUp() {
        now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        clock.set(now);
        sampler.set(false);
        trade = fixtures.trade();
        task = fixtures.task(trade.tradeId(), 3, false);
        assessor = fixtures.assessor();
        worker = fixtures.worker(null);
        listId = fixtures.frozenList(trade.tradeId(), task.taskId());
    }

    @Test
    void assessorRecordsAResult() throws Exception {
        Instant conductedAt = now.minusSeconds(3600);
        Map<String, Object> body = body(worker, task, 73, conductedAt);
        body.put("notes", "held the tester correctly");

        JsonNode created = json.readTree(record(assessor.token(), body)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));

        long id = created.get("id").asLong();
        assertEquals(worker.workerProfileId(), created.get("workerProfileId").asLong());
        assertEquals(task.taskId(), created.get("taskId").asLong());
        assertEquals(listId, created.get("listId").asLong());
        assertEquals(73, created.get("score").asInt());
        assertEquals(conductedAt, Instant.parse(created.get("conductedAt").asText()));
        assertEquals("held the tester correctly", created.get("notes").asText());
        assertEquals(assessor.userId(), created.get("assessorUserId").asLong());
        assertEquals(now, Instant.parse(created.get("createdAt").asText()));

        for (String token : List.of(assessor.token(), fixtures.admin().token())) {
            JsonNode list = list(token, worker.workerProfileId());
            assertEquals(1, list.size());
            assertEquals(created, list.get(0));
        }

        List<Map<String, Object>> audit = jdbc.queryForList(
                "SELECT actor_user_id, actor_role, details_json FROM audit_events "
                        + "WHERE action = 'PRACTICAL_TEST_RECORDED' AND entity_type = 'practical_test' AND entity_id = ?",
                String.valueOf(id));
        assertEquals(1, audit.size());
        assertEquals(assessor.userId(), ((Number) audit.get(0).get("actor_user_id")).longValue());
        assertEquals("ASSESSOR", audit.get(0).get("actor_role"));
        assertEquals(json.readTree(json.writeValueAsString(
                        Map.of("workerProfileId", worker.workerProfileId(), "taskId", task.taskId()))),
                json.readTree((String) audit.get(0).get("details_json")));
    }

    @Test
    void assessorRecordsAndReadsOverRealHttp() {
        ResponseEntity<JsonNode> created = http.exchange(URL, HttpMethod.POST,
                entity(assessor.token(), body(worker, task, 0, now)), JsonNode.class);
        assertEquals(HttpStatus.CREATED, created.getStatusCode());

        ResponseEntity<JsonNode> listed = http.exchange(URL + "?workerProfileId=" + worker.workerProfileId(),
                HttpMethod.GET, entity(assessor.token(), null), JsonNode.class);
        assertEquals(HttpStatus.OK, listed.getStatusCode());
        assertEquals(created.getBody().get("id"), listed.getBody().get(0).get("id"));
    }

    // A second assessor must not be anchored by the first's marks; the coordinator sees them all.
    @Test
    void eachAssessorSeesOnlyTheirOwnTestsOverRealHttp() {
        TestStaff other = fixtures.assessor();
        ResponseEntity<JsonNode> mine = http.exchange(URL, HttpMethod.POST,
                entity(assessor.token(), body(worker, task, 64, now.minusSeconds(60))), JsonNode.class);
        ResponseEntity<JsonNode> theirs = http.exchange(URL, HttpMethod.POST,
                entity(other.token(), body(worker, task, 81, now)), JsonNode.class);
        assertEquals(HttpStatus.CREATED, mine.getStatusCode());
        assertEquals(HttpStatus.CREATED, theirs.getStatusCode());
        String url = URL + "?workerProfileId=" + worker.workerProfileId();

        for (var expected : List.of(Map.entry(assessor, mine), Map.entry(other, theirs))) {
            ResponseEntity<JsonNode> listed = http.exchange(url, HttpMethod.GET,
                    entity(expected.getKey().token(), null), JsonNode.class);
            assertEquals(HttpStatus.OK, listed.getStatusCode());
            assertEquals(1, listed.getBody().size());
            assertEquals(expected.getValue().getBody(), listed.getBody().get(0));
        }

        ResponseEntity<JsonNode> all = http.exchange(url, HttpMethod.GET,
                entity(fixtures.admin().token(), null), JsonNode.class);
        assertEquals(HttpStatus.OK, all.getStatusCode());
        assertEquals(2, all.getBody().size());
        assertEquals(mine.getBody(), all.getBody().get(0));
        assertEquals(theirs.getBody(), all.getBody().get(1));
    }

    @Test
    void mentorsWorkersAndCustomersCannotRead() throws Exception {
        record(assessor.token(), body(worker, task, 73, now)).andExpect(status().isCreated());
        TestStaff mentor = fixtures.mentor(trade.tradeId());
        String url = URL + "?workerProfileId=" + worker.workerProfileId();

        for (String token : List.of(mentor.token(), worker.token(), fixtures.customer().token())) {
            mvc.perform(get(url).header("Authorization", "Bearer " + token)).andExpect(status().isForbidden());
            mvc.perform(head(url).header("Authorization", "Bearer " + token)).andExpect(status().isForbidden());
        }
        mvc.perform(get(url)).andExpect(status().isUnauthorized());

        ResponseEntity<String> real = http.exchange(url, HttpMethod.GET, entity(mentor.token(), null), String.class);
        assertEquals(HttpStatus.FORBIDDEN, real.getStatusCode());
        assertFalse(real.getBody().contains("score"));
    }

    @Test
    void mentorCannotRecord() throws Exception {
        Map<String, Object> body = body(worker, task, 73, now);
        for (String token : List.of(fixtures.mentor(trade.tradeId()).token(), worker.token(),
                fixtures.customer().token(), fixtures.admin().token())) {
            record(token, body).andExpect(status().isForbidden());
        }
        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)))
                .andExpect(status().isUnauthorized());
        assertEquals(0, rows(worker));
    }

    @Test
    void scoreOutsideZeroToHundredIs400() throws Exception {
        for (int score : new int[] {-1, 101}) {
            record(assessor.token(), body(worker, task, score, now)).andExpect(status().isBadRequest());
        }
        assertEquals(0, rows(worker));
        for (int score : new int[] {0, 100}) {
            record(assessor.token(), body(worker, task, score, now)).andExpect(status().isCreated());
        }
    }

    // Jackson used to truncate 73.9 to 73, and -0.5 and 100.9 into range.
    @Test
    void fractionalScoreIs400() throws Exception {
        for (double score : new double[] {73.9, -0.5, 100.9}) {
            Map<String, Object> body = body(worker, task, 73, now);
            body.put("score", score);
            record(assessor.token(), body).andExpect(status().isBadRequest());
        }
        assertEquals(0, rows(worker));
    }

    @Test
    void missingFieldsAndLongNotesAre400() throws Exception {
        for (String field : List.of("workerProfileId", "taskId", "listId", "score", "conductedAt")) {
            Map<String, Object> body = body(worker, task, 73, now);
            body.remove(field);
            record(assessor.token(), body).andExpect(status().isBadRequest());
        }
        Map<String, Object> body = body(worker, task, 73, now);
        body.put("notes", "n".repeat(1001));
        record(assessor.token(), body).andExpect(status().isBadRequest());
        assertEquals(0, rows(worker));
    }

    @Test
    void futureTestDateIs400() throws Exception {
        record(assessor.token(), body(worker, task, 73, now.plus(1, ChronoUnit.MICROS)))
                .andExpect(status().isBadRequest());
        assertEquals(0, rows(worker));

        // Truncated to microseconds before the comparison, so this is "now".
        record(assessor.token(), body(worker, task, 73, now.plusNanos(999)))
                .andExpect(status().isCreated());
        assertEquals(now, latest(worker, task).conductedAt());
    }

    @Test
    void unknownWorkerTaskOrListIs400() throws Exception {
        Map<String, Object> noWorker = body(worker, task, 73, now);
        noWorker.put("workerProfileId", Long.MAX_VALUE);
        Map<String, Object> noTask = body(worker, task, 73, now);
        noTask.put("taskId", Long.MAX_VALUE);
        Map<String, Object> noList = body(worker, task, 73, now);
        noList.put("listId", Long.MAX_VALUE);

        record(assessor.token(), noWorker).andExpect(status().isBadRequest());
        record(assessor.token(), noTask).andExpect(status().isBadRequest());
        record(assessor.token(), noList).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Unknown practical test list"));
        assertEquals(0, rows(worker));
    }

    // ---- the practical-test list (analysis/README.md, amendment 19) ----

    @Test
    void aTaskOffTheListIs409() throws Exception {
        TaskRef off = fixtures.task(trade.tradeId(), 2, false);
        record(assessor.token(), body(worker, off, 73, now)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Task is not on the practical test list: reload"));
        assertEquals(0, rows(worker));
    }

    @Test
    void aStaleListIs409() throws Exception {
        Long v1 = listId;
        Long v2 = fixtures.frozenList(trade.tradeId(), task.taskId());
        Map<String, Object> stale = body(worker, task, 73, now);
        stale.put("listId", v1);

        record(assessor.token(), stale).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Practical test list changed (version 2 is current): reload"));
        assertEquals(0, rows(worker));

        Map<String, Object> current = body(worker, task, 73, now);
        current.put("listId", v2);
        record(assessor.token(), current).andExpect(status().isCreated());
    }

    @Test
    void aTradeWithNoFrozenListCannotBeTested() throws Exception {
        TradeRef untested = fixtures.trade();
        TaskRef onDraft = fixtures.task(untested.tradeId(), 2, false);
        Long draft = json.readTree(mvc.perform(post("/api/v1/admin/practical-test-lists")
                        .header("Authorization", "Bearer " + fixtures.admin().token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("tradeId", untested.tradeId(),
                                "taskIds", List.of(onDraft.taskId())))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).get("id").asLong();
        Map<String, Object> body = body(worker, onDraft, 73, now);
        body.put("listId", draft);

        record(assessor.token(), body).andExpect(status().isConflict()).andExpect(jsonPath("$.message")
                .value("Practical test list is not frozen: a trade is tested only on a frozen list"));
        assertEquals(0, rows(worker));
    }

    @Test
    void anotherTradesListIs409() throws Exception {
        TradeRef other = fixtures.trade();
        TaskRef theirs = fixtures.task(other.tradeId(), 2, false);
        fixtures.frozenList(other.tradeId(), theirs.taskId());
        // This trade's list, for the other trade's task.
        record(assessor.token(), body(worker, theirs, 73, now)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Practical test list is for another trade: reload"));
        assertEquals(0, rows(worker));
    }

    // The assessor's form records minutes, so a test in the minute of the freeze is allowed.
    @Test
    void aTestDatedBeforeTheMinuteTheListWasFrozenIs409() throws Exception {
        TradeRef other = fixtures.trade();
        task = fixtures.task(other.tradeId(), 3, false);
        User admin = users.findById(fixtures.admin().userId()).orElseThrow();
        clock.set(Instant.parse("2000-01-01T12:00:30Z"));
        listId = lists.create(admin, new PracticalTestListRequestDto(other.tradeId(), List.of(task.taskId()))).id();
        lists.freeze(admin, listId, null);
        clock.set(now);

        record(assessor.token(), body(worker, task, 73, Instant.parse("2000-01-01T11:59:59Z")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("conductedAt is before the practical test list was frozen"));
        assertEquals(0, rows(worker));
        record(assessor.token(), body(worker, task, 73, Instant.parse("2000-01-01T12:00:00Z")))
                .andExpect(status().isCreated());
    }

    @Test
    void listingNeedsAWorkerProfileId() throws Exception {
        mvc.perform(get(URL).header("Authorization", "Bearer " + assessor.token()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void latestForPicksTheLatestConductedResultPerWorkerAndTask() throws Exception {
        TaskRef other = fixtures.task(trade.tradeId(), 1, false);
        listId = fixtures.frozenList(trade.tradeId(), task.taskId(), other.taskId());
        TestWorker second = fixtures.worker(null);
        TestWorker untested = fixtures.worker(null);
        Instant early = now.minusSeconds(7200);
        Instant late = now.minusSeconds(3600);
        // The later test is recorded first: conductedAt decides, not recording order.
        for (Map<String, Object> body : List.of(
                body(worker, task, 80, late),
                body(worker, task, 40, early),
                body(worker, other, 55, early),
                // Same instant: the later row wins.
                body(second, task, 60, late),
                body(second, task, 65, late))) {
            record(assessor.token(), body).andExpect(status().isCreated());
        }

        Map<Long, Map<Long, PracticalTestResult>> latest = practicalTests.latestFor(
                List.of(worker.workerProfileId(), second.workerProfileId(), untested.workerProfileId()));

        // setUp froze version 1; this test's list is version 2.
        assertEquals(Map.of(
                worker.workerProfileId(), Map.of(
                        task.taskId(), new PracticalTestResult(80, late, 2),
                        other.taskId(), new PracticalTestResult(55, early, 2)),
                second.workerProfileId(), Map.of(
                        task.taskId(), new PracticalTestResult(65, late, 2))), latest);
        assertEquals(Map.of(), practicalTests.latestFor(List.of()));
    }

    @Test
    void practicalTestsNeverAppearInSkillCardOrCompetency() throws Exception {
        TestStaff mentor = fixtures.mentor(trade.tradeId());
        EvidenceFlows flows = new EvidenceFlows(mvc, json, store);
        UUID evidence = flows.submit(worker.token(), null, task.taskId(), now.toString());
        flows.assess(mentor.token(), evidence, Map.of("decision", "APPROVED", "rating", 5, "confidence", 5))
                .andExpect(status().isCreated());
        String adminToken = fixtures.admin().token();
        String competencyUrl = "/api/v1/workers/" + worker.workerListingId() + "/competency";
        String cardBefore = body(worker.token(), "/api/v1/me/skill-card");
        String competencyBefore = body(adminToken, competencyUrl);
        // Scored, so there is something a practical result could have leaked into.
        assertEquals(1, json.readTree(cardBefore).get("trades").size());

        record(assessor.token(), body(worker, task, 97, now)).andExpect(status().isCreated());

        String card = body(worker.token(), "/api/v1/me/skill-card");
        String competency = body(adminToken, competencyUrl);
        assertEquals(cardBefore, card);
        assertEquals(competencyBefore, competency);
        assertNoTrace(json.readTree(card), "", 97);
        assertNoTrace(json.readTree(competency), "", 97);
        // And the assessor cannot see the scores they are validating.
        mvc.perform(get(competencyUrl).header("Authorization", "Bearer " + assessor.token()))
                .andExpect(status().isForbidden());
    }

    // No key mentioning "practical", and the recorded score in no value (ids aside).
    private static void assertNoTrace(JsonNode node, String key, int score) {
        assertFalse(key.toLowerCase().contains("practical"), key);
        if (node.isObject()) {
            node.fields().forEachRemaining(f -> assertNoTrace(f.getValue(), f.getKey(), score));
        } else if (node.isArray()) {
            node.forEach(child -> assertNoTrace(child, key, score));
        } else if (!key.equals("taskId")) {
            assertFalse(node.isNumber() && node.asDouble() == score, key);
            assertNotEquals(String.valueOf(score), node.asText(), key);
        }
    }

    private Map<String, Object> body(TestWorker of, TaskRef on, int score, Instant conductedAt) {
        Map<String, Object> body = new HashMap<>();
        body.put("workerProfileId", of.workerProfileId());
        body.put("taskId", on.taskId());
        body.put("listId", listId);
        body.put("score", score);
        body.put("conductedAt", conductedAt.toString());
        return body;
    }

    private ResultActions record(String token, Map<String, Object> body) throws Exception {
        return mvc.perform(post(URL)
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body)));
    }

    private String body(String token, String url) throws Exception {
        return mvc.perform(get(url).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private JsonNode list(String token, Long workerProfileId) throws Exception {
        return json.readTree(body(token, URL + "?workerProfileId=" + workerProfileId));
    }

    private PracticalTestResult latest(TestWorker of, TaskRef on) {
        return practicalTests.latestFor(List.of(of.workerProfileId())).get(of.workerProfileId()).get(on.taskId());
    }

    private int rows(TestWorker of) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM practical_tests WHERE worker_profile_id = ?",
                Integer.class, of.workerProfileId());
    }

    private static <T> HttpEntity<T> entity(String token, T body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return new HttpEntity<>(body, headers);
    }
}
