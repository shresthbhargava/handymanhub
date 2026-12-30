package com.handymanhub.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.identity.repository.UserRepository;
import com.handymanhub.pilot.model.PracticalTestList;
import com.handymanhub.pilot.repository.PracticalTestListRepository;
import com.handymanhub.pilot.service.PracticalTestListService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.TransactionDefinition;
import com.handymanhub.support.ControllableSampler;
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
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.NoOpResponseErrorHandler;
import org.springframework.web.client.RestTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Versioned practical-test lists: drafts, freezing, which list is current, and who may see them. */
@AutoConfigureMockMvc
class PracticalTestListsIntegrationTest extends AbstractIntegrationTest {

    private static final String ADMIN_LISTS = "/api/v1/admin/practical-test-lists";
    private static final String LISTS = "/api/v1/pilot/practical-test-lists";

    @Autowired PilotFixtures fixtures;
    @Autowired MockMvc mvc;
    @Autowired TestRestTemplate http;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired MutableClock clock;
    @Autowired ControllableSampler sampler;
    @Autowired TransactionTemplate transactions;
    @Autowired PracticalTestListService listService;
    @Autowired UserRepository users;
    @Autowired PracticalTestListRepository listRepository;

    private Instant now;
    private TestStaff admin;
    private TradeRef trade;
    private TaskRef easy;
    private TaskRef hard;

    @BeforeEach
    void setUp() {
        now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        clock.set(now);
        sampler.set(false);
        admin = fixtures.admin();
        trade = fixtures.trade();
        easy = fixtures.task(trade.tradeId(), 1, false);
        hard = fixtures.task(trade.tradeId(), 4, false);
    }

    @Test
    void adminCreatesEditsAndFreezesAList() throws Exception {
        JsonNode draft = created(trade, List.of(easy.taskId()));
        assertEquals(1, draft.get("version").asInt());
        assertEquals(trade.tradeId(), draft.get("tradeId").asLong());
        assertEquals(trade.code(), draft.get("tradeCode").asText());
        assertEquals(admin.userId(), draft.get("createdBy").asLong());
        assertEquals(now, Instant.parse(draft.get("createdAt").asText()));
        assertTrue(draft.get("frozenAt").isNull());
        assertTrue(draft.get("frozenBy").isNull());
        assertFalse(draft.get("current").asBoolean());
        assertEquals(List.of(easy.code()), codes(draft));
        long id = draft.get("id").asLong();

        JsonNode edited = content(call(put(ADMIN_LISTS + "/" + id + "/tasks"), admin.token(),
                Map.of("taskIds", List.of(hard.taskId(), easy.taskId(), easy.taskId())))
                .andExpect(status().isOk()));
        // Easiest first, then by code; a task named twice is on the list once.
        assertEquals(List.of(easy.code(), hard.code()), codes(edited));

        clock.advance(Duration.ofMinutes(5));
        JsonNode frozen = content(freeze(id, null).andExpect(status().isOk()));
        assertEquals(now.plus(Duration.ofMinutes(5)), Instant.parse(frozen.get("frozenAt").asText()));
        assertEquals(admin.userId(), frozen.get("frozenBy").asLong());
        assertTrue(frozen.get("current").asBoolean());
        assertEquals(sha256(easy.code(), hard.code()), frozen.get("taskCodesSha256").asText());
        assertEquals(0, frozen.get("missingSafetyCritical").size());

        List<Map<String, Object>> audit = jdbc.queryForList(
                "SELECT actor_user_id, actor_role, details_json FROM audit_events "
                        + "WHERE action = 'PRACTICAL_TEST_LIST_FROZEN' AND entity_type = 'practical_test_list' "
                        + "AND entity_id = ?", String.valueOf(id));
        assertEquals(1, audit.size());
        assertEquals(admin.userId(), ((Number) audit.get(0).get("actor_user_id")).longValue());
        assertEquals("ADMIN", audit.get(0).get("actor_role"));
        JsonNode details = tree((String) audit.get(0).get("details_json"));
        assertEquals(trade.code(), details.get("tradeCode").asText());
        assertEquals(1, details.get("version").asInt());
        // Sorted by code, unlike the response's tasks.
        assertEquals(java.util.stream.Stream.of(easy.code(), hard.code()).sorted().toList(),
                texts(details.get("taskCodes")));
        assertEquals(sha256(easy.code(), hard.code()), details.get("taskCodesSha256").asText());
        assertEquals(0, details.get("missingSafetyCritical").size());

        for (String token : List.of(admin.token(), fixtures.assessor().token())) {
            JsonNode listed = tree(ok(get(LISTS + "?tradeId=" + trade.tradeId()), token));
            assertEquals(1, listed.size());
            assertEquals(frozen, listed.get(0));
        }
    }

    @Test
    void aNewDraftTakesTheNextVersionAndTheCurrentListIsTheHighestFrozen() throws Exception {
        long v1 = frozenList(trade, easy);
        JsonNode v2 = created(trade, List.of(hard.taskId()));
        assertEquals(2, v2.get("version").asInt());

        // A draft is never current.
        assertEquals(List.of(v1), currentIdsOf(trade));
        freeze(v2.get("id").asLong(), null).andExpect(status().isOk());
        assertEquals(List.of(v2.get("id").asLong()), currentIdsOf(trade));

        JsonNode all = tree(ok(get(LISTS + "?tradeId=" + trade.tradeId()), admin.token()));
        assertEquals(List.of(2, 1), List.of(all.get(0).get("version").asInt(), all.get(1).get("version").asInt()));
        assertTrue(all.get(0).get("current").asBoolean());
        assertFalse(all.get(1).get("current").asBoolean());
    }

    @Test
    void aSecondDraftIs409() throws Exception {
        created(trade, List.of());
        create(trade, List.of()).andExpect(status().isConflict());
        assertEquals(1, lists(trade));
    }

    @Test
    void concurrentDraftsLeaveOneAndTheRestAre409() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            for (int round = 0; round < 5; round++) {
                TradeRef fresh = fixtures.trade();
                CountDownLatch start = new CountDownLatch(1);
                List<Future<Integer>> results = new ArrayList<>();
                for (int i = 0; i < 4; i++) {
                    results.add(pool.submit(() -> {
                        start.await();
                        return http(HttpMethod.POST, ADMIN_LISTS, admin.token(),
                                Map.of("tradeId", fresh.tradeId())).getStatusCode().value();
                    }));
                }
                start.countDown();
                List<Integer> statuses = new ArrayList<>();
                for (Future<Integer> result : results) statuses.add(result.get());
                assertEquals(List.of(201, 409, 409, 409), statuses.stream().sorted().toList());
                assertEquals(1, lists(fresh));
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void freezingTwiceOrEditingAfterFreezingIs409() throws Exception {
        long id = frozenList(trade, easy);
        freeze(id, null).andExpect(status().isConflict());
        call(put(ADMIN_LISTS + "/" + id + "/tasks"), admin.token(), Map.of("taskIds", List.of(hard.taskId())))
                .andExpect(status().isConflict());
        assertEquals(List.of(easy.taskId()), taskIdsOf(id));
    }

    @Test
    void anEmptyListCannotBeFrozen() throws Exception {
        long id = created(trade, List.of()).get("id").asLong();
        freeze(id, null).andExpect(status().isConflict());
        assertTrue(frozenAt(id) == null);
    }

    @Test
    void aTaskOfAnotherTradeIsRefused() throws Exception {
        TradeRef other = fixtures.trade();
        TaskRef elsewhere = fixtures.task(other.tradeId(), 2, false);
        create(trade, List.of(easy.taskId(), elsewhere.taskId())).andExpect(status().isBadRequest());
        assertEquals(0, lists(trade));

        long id = created(trade, List.of(easy.taskId())).get("id").asLong();
        call(put(ADMIN_LISTS + "/" + id + "/tasks"), admin.token(),
                Map.of("taskIds", List.of(elsewhere.taskId()))).andExpect(status().isBadRequest());
        call(put(ADMIN_LISTS + "/" + id + "/tasks"), admin.token(),
                Map.of("taskIds", List.of(Long.MAX_VALUE))).andExpect(status().isBadRequest());
        assertEquals(List.of(easy.taskId()), taskIdsOf(id));

        // Freezing checks again: a row the edit check never saw is refused too.
        jdbc.update("INSERT INTO practical_test_list_tasks (list_id, task_id) VALUES (?, ?)", id, elsewhere.taskId());
        freeze(id, null).andExpect(status().isConflict());
        assertTrue(frozenAt(id) == null);
    }

    @Test
    void freezingWithoutASafetyCriticalTaskWarns() throws Exception {
        TaskRef critical = fixtures.task(trade.tradeId(), 3, true);
        TaskRef alsoCritical = fixtures.task(trade.tradeId(), 5, true);
        long id = created(trade, List.of(easy.taskId(), alsoCritical.taskId())).get("id").asLong();

        JsonNode frozen = tree(freeze(id, null).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertEquals(List.of(critical.code()), texts(frozen.get("missingSafetyCritical")));
        JsonNode details = tree(jdbc.queryForObject("SELECT details_json FROM audit_events "
                + "WHERE action = 'PRACTICAL_TEST_LIST_FROZEN' AND entity_id = ?", String.class, String.valueOf(id)));
        assertEquals(List.of(critical.code()), texts(details.get("missingSafetyCritical")));
    }

    @Test
    void freezingTheNextVersionOverTestsNeedsConfirmAndAReason() throws Exception {
        long v1 = frozenList(trade, easy);
        TestStaff assessor = fixtures.assessor();
        TestWorker worker = fixtures.worker(null);
        recordTest(assessor, worker, easy, v1);
        long v2 = created(trade, List.of(easy.taskId(), hard.taskId())).get("id").asLong();

        for (Map<String, Object> body : List.of(
                Map.<String, Object>of(),
                Map.<String, Object>of("confirm", false, "reason", "Adding the hard task"),
                Map.<String, Object>of("confirm", true),
                Map.<String, Object>of("confirm", true, "reason", "   "))) {
            freeze(v2, body).andExpect(status().isConflict());
        }
        freeze(v2, null).andExpect(status().isConflict());
        assertNull(frozenAt(v2));
        assertEquals(List.of(v1), currentIdsOf(trade));

        JsonNode frozen = tree(freeze(v2, Map.of("confirm", true, "reason", "Adding the hard task"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertTrue(frozen.get("current").asBoolean());
        JsonNode details = tree(jdbc.queryForObject("SELECT details_json FROM audit_events "
                + "WHERE action = 'PRACTICAL_TEST_LIST_FROZEN' AND entity_id = ?", String.class, String.valueOf(v2)));
        assertEquals("Adding the hard task", details.get("reason").asText());
        assertEquals(1, details.get("previousVersion").asInt());
        assertEquals(1, details.get("testsUnderPrevious").asInt());
    }

    // A freeze locks the current list for update; recording holds it shared. So a
    // test sent while the next version is being frozen waits, then finds its list
    // is no longer current, instead of landing under it uncounted.
    @Test
    void aTestSentWhileTheNextVersionIsFrozenWaitsAndIsThenRefused() throws Exception {
        long v1 = frozenList(trade, easy);
        long v2 = created(trade, List.of(easy.taskId())).get("id").asLong();
        TestStaff assessor = fixtures.assessor();
        TestWorker worker = fixtures.worker(null);
        var adminUser = users.findById(admin.userId()).orElseThrow();
        CountDownLatch frozen = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            // The freeze, held open before it commits. READ_COMMITTED, as freeze()
            // asks: joining an outer transaction, it would run at that one's level.
            TransactionTemplate held = new TransactionTemplate(transactions.getTransactionManager());
            held.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
            Future<?> freezer = pool.submit(() -> held.executeWithoutResult(status -> {
                listService.freeze(adminUser, v2, null);
                frozen.countDown();
                try {
                    release.await();
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
            }));
            assertTrue(frozen.await(30, TimeUnit.SECONDS));
            Future<ResponseEntity<JsonNode>> recorder = pool.submit(() -> http(HttpMethod.POST,
                    "/api/v1/pilot/practical-tests", assessor.token(), Map.of(
                            "workerProfileId", worker.workerProfileId(), "taskId", easy.taskId(), "listId", v1,
                            "score", 70, "conductedAt", now.toString())));
            Thread.sleep(1000);
            assertFalse(recorder.isDone(), "the test should wait for the freeze");

            release.countDown();
            freezer.get(30, TimeUnit.SECONDS);
            ResponseEntity<JsonNode> answer = recorder.get(30, TimeUnit.SECONDS);
            assertEquals(409, answer.getStatusCode().value());
            assertEquals("Practical test list changed (version 2 is current): reload",
                    answer.getBody().get("message").asText());
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM practical_tests WHERE worker_profile_id = ?",
                Integer.class, worker.workerProfileId()));
    }

    @Test
    void theNextVersionNeedsNoConfirmWhileNoTestIsUnderTheCurrentOne() throws Exception {
        frozenList(trade, easy);
        long v2 = created(trade, List.of(hard.taskId())).get("id").asLong();
        JsonNode frozen = tree(freeze(v2, null).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertTrue(frozen.get("current").asBoolean());
        JsonNode details = tree(jdbc.queryForObject("SELECT details_json FROM audit_events "
                + "WHERE action = 'PRACTICAL_TEST_LIST_FROZEN' AND entity_id = ?", String.class, String.valueOf(v2)));
        assertEquals(1, details.get("previousVersion").asInt());
        assertEquals(0, details.get("testsUnderPrevious").asInt());
        assertFalse(details.has("reason"));
    }

    // Asked for or not, a reason given is kept.
    @Test
    void aReasonGivenIsAuditedEvenWhenNoneIsNeeded() throws Exception {
        long id = created(trade, List.of(easy.taskId())).get("id").asLong();

        freeze(id, Map.of("reason", "  First cohort  ")).andExpect(status().isOk());

        JsonNode details = tree(jdbc.queryForObject("SELECT details_json FROM audit_events "
                + "WHERE action = 'PRACTICAL_TEST_LIST_FROZEN' AND entity_id = ?", String.class, String.valueOf(id)));
        assertEquals("First cohort", details.get("reason").asText());
    }

    // What the database itself says for a second (trade, version): H2 here, MySQL in CI.
    @Test
    void theDatabasesDuplicateVersionErrorIsRecognised() {
        listRepository.saveAndFlush(new PracticalTestList(trade.tradeId(), 1, now, admin.userId()));

        DataIntegrityViolationException refused = assertThrows(DataIntegrityViolationException.class,
                () -> listRepository.saveAndFlush(
                        new PracticalTestList(trade.tradeId(), 1, now, admin.userId())));

        assertTrue(PracticalTestListService.isDuplicateVersion(refused), refused.getMessage());
    }

    @Test
    void theCurrentListsAreEachTradesHighestFrozenVersion() throws Exception {
        TradeRef other = fixtures.trade();
        TaskRef otherTask = fixtures.task(other.tradeId(), 2, false);
        long mine = frozenList(trade, easy);
        long theirs = frozenList(other, otherTask);
        created(other, List.of(otherTask.taskId()));

        JsonNode current = tree(ok(get(LISTS + "/current"), fixtures.assessor().token()));
        Map<Long, Long> byTrade = new HashMap<>();
        current.forEach(list -> {
            assertTrue(list.get("current").asBoolean());
            assertNull(byTrade.put(list.get("tradeId").asLong(), list.get("id").asLong()));
        });
        assertEquals(mine, byTrade.get(trade.tradeId()));
        assertEquals(theirs, byTrade.get(other.tradeId()));
    }

    // The list is meant to be independent of evidence: no worker, mentor or customer sees it.
    @Test
    void onlyAdminsAndAssessorsReadTheLists() throws Exception {
        long id = frozenList(trade, easy);
        TestStaff assessor = fixtures.assessor();
        TestStaff mentor = fixtures.mentor(trade.tradeId());
        TestWorker worker = fixtures.worker(null);
        String customer = fixtures.customer().token();
        List<String> reads = List.of(LISTS + "?tradeId=" + trade.tradeId(), LISTS + "/current");

        for (String url : reads) {
            for (String token : List.of(admin.token(), assessor.token())) {
                mvc.perform(get(url).header("Authorization", "Bearer " + token)).andExpect(status().isOk());
            }
            for (String token : List.of(mentor.token(), worker.token(), customer)) {
                mvc.perform(get(url).header("Authorization", "Bearer " + token)).andExpect(status().isForbidden());
                mvc.perform(head(url).header("Authorization", "Bearer " + token)).andExpect(status().isForbidden());
            }
            mvc.perform(get(url)).andExpect(status().isUnauthorized());
            ResponseEntity<JsonNode> real = http(HttpMethod.GET, url, worker.token(), null);
            assertEquals(403, real.getStatusCode().value());
            assertFalse(real.getBody().toString().contains(easy.code()));
        }

        long draft = created(fixtures.trade(), List.of()).get("id").asLong();
        // Builders, not requests: a builder keeps the headers it was given.
        List<java.util.function.Supplier<MockHttpServletRequestBuilder>> writes = List.of(
                () -> post(ADMIN_LISTS), () -> put(ADMIN_LISTS + "/" + draft + "/tasks"),
                () -> post(ADMIN_LISTS + "/" + draft + "/freeze"));
        for (var write : writes) {
            for (String token : List.of(assessor.token(), mentor.token(), worker.token(), customer)) {
                call(write.get(), token, Map.of("tradeId", trade.tradeId(), "taskIds", List.of(easy.taskId())))
                        .andExpect(status().isForbidden());
            }
            mvc.perform(write.get().contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isUnauthorized());
        }
        assertNull(frozenAt(draft));
        assertEquals(1, lists(trade));
        assertEquals(List.of(), taskIdsOf(draft));
    }

    @Test
    void anUnknownTradeIs400AndAnUnknownListIs404() throws Exception {
        call(post(ADMIN_LISTS), admin.token(), Map.of("tradeId", Long.MAX_VALUE)).andExpect(status().isBadRequest());
        call(post(ADMIN_LISTS), admin.token(), Map.of()).andExpect(status().isBadRequest());
        call(put(ADMIN_LISTS + "/" + Long.MAX_VALUE + "/tasks"), admin.token(), Map.of("taskIds", List.of()))
                .andExpect(status().isNotFound());
        freeze(Long.MAX_VALUE, null).andExpect(status().isNotFound());
        mvc.perform(get(LISTS).header("Authorization", "Bearer " + admin.token())).andExpect(status().isBadRequest());
    }

    // ---- helpers ----

    private long frozenList(TradeRef of, TaskRef... tasks) {
        return fixtures.frozenList(of.tradeId(), java.util.Arrays.stream(tasks).map(TaskRef::taskId).toArray(Long[]::new));
    }

    private void recordTest(TestStaff assessor, TestWorker worker, TaskRef task, long listId) throws Exception {
        call(post("/api/v1/pilot/practical-tests"), assessor.token(), Map.of(
                "workerProfileId", worker.workerProfileId(), "taskId", task.taskId(), "listId", listId,
                "score", 70, "conductedAt", now.toString())).andExpect(status().isCreated());
    }

    private ResultActions create(TradeRef of, List<Long> taskIds) throws Exception {
        return call(post(ADMIN_LISTS), admin.token(), Map.of("tradeId", of.tradeId(), "taskIds", taskIds));
    }

    private JsonNode created(TradeRef of, List<Long> taskIds) throws Exception {
        return tree(create(of, taskIds).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private ResultActions freeze(long id, Map<String, Object> body) throws Exception {
        MockHttpServletRequestBuilder request = post(ADMIN_LISTS + "/" + id + "/freeze")
                .header("Authorization", "Bearer " + admin.token());
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mvc.perform(request);
    }

    private ResultActions call(MockHttpServletRequestBuilder request, String token, Object body) throws Exception {
        return mvc.perform(request.header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body)));
    }

    private String ok(MockHttpServletRequestBuilder request, String token) throws Exception {
        return mvc.perform(request.header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private List<Long> currentIdsOf(TradeRef of) throws Exception {
        List<Long> ids = new ArrayList<>();
        tree(ok(get(LISTS + "/current"), admin.token())).forEach(list -> {
            if (list.get("tradeId").asLong() == of.tradeId()) ids.add(list.get("id").asLong());
        });
        return ids;
    }

    private int lists(TradeRef of) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM practical_test_lists WHERE trade_id = ?",
                Integer.class, of.tradeId());
    }

    private List<Long> taskIdsOf(long listId) {
        return jdbc.queryForList("SELECT task_id FROM practical_test_list_tasks WHERE list_id = ? ORDER BY task_id",
                Long.class, listId);
    }

    private Object frozenAt(long listId) {
        return jdbc.queryForObject("SELECT frozen_at FROM practical_test_lists WHERE id = ?", Object.class, listId);
    }

    private static List<String> codes(JsonNode list) {
        List<String> codes = new ArrayList<>();
        list.get("tasks").forEach(task -> codes.add(task.get("code").asText()));
        return codes;
    }

    private static List<String> texts(JsonNode array) {
        List<String> texts = new ArrayList<>();
        array.forEach(each -> texts.add(each.asText()));
        return texts;
    }

    /** As the server computes it: the codes sorted, one per line, UTF-8. */
    private static String sha256(String... codes) throws Exception {
        String joined = String.join("\n", java.util.Arrays.stream(codes).sorted().toList());
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(joined.getBytes(StandardCharsets.UTF_8)));
    }

    private JsonNode content(ResultActions result) throws Exception {
        return tree(result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private JsonNode tree(String body) {
        try {
            return json.readTree(body);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    // The default client throws instead of returning a 401 to a POST.
    private ResponseEntity<JsonNode> http(HttpMethod method, String path, String token, Object body) {
        RestTemplate client = new RestTemplate(new JdkClientHttpRequestFactory());
        client.setErrorHandler(new NoOpResponseErrorHandler());
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (token != null) headers.setBearerAuth(token);
        return client.exchange(http.getRootUri() + path, method, new HttpEntity<>(body, headers), JsonNode.class);
    }
}
