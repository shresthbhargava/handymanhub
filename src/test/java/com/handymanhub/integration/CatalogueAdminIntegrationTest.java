package com.handymanhub.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.audit.model.AuditEvent;
import com.handymanhub.audit.repository.AuditEventRepository;
import com.handymanhub.catalogue.TaskInfo;
import com.handymanhub.catalogue.TradeCatalogue;
import com.handymanhub.catalogue.repository.TradeRepository;
import com.handymanhub.support.PilotFixtures;
import com.handymanhub.support.PilotFixtures.TaskRef;
import com.handymanhub.support.PilotFixtures.TestStaff;
import com.handymanhub.support.PilotFixtures.TradeRef;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.client.NoOpResponseErrorHandler;
import org.springframework.web.client.RestTemplate;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class CatalogueAdminIntegrationTest extends AbstractIntegrationTest {

    private static final String TRADES = "/api/v1/admin/trades";
    private static final String TASKS = "/api/v1/admin/tasks/";
    private static final String RUBRIC = "[{\"id\":\"isolate\",\"textEn\":\"Isolates supply\",\"textHi\":\"बिजली बंद करता है\"},"
            + "{\"id\":\"test\",\"textEn\":\"Tests the circuit\",\"textHi\":\"सर्किट जाँचता है\"}]";
    private static final String RUBRIC_ERROR = "rubricJson must be an array of {id, textEn, textHi}";
    private static final long NO_SUCH_ID = 999_999_999L;

    @Autowired PilotFixtures fixtures;
    @Autowired MockMvc mvc;
    @Autowired TestRestTemplate http;
    @Autowired ObjectMapper json;
    @Autowired AuditEventRepository events;
    @Autowired TradeCatalogue catalogue;
    @Autowired TradeRepository trades;

    private TestStaff admin;

    @BeforeEach
    void setUp() {
        admin = fixtures.admin();
    }

    @Test
    void adminCreatesTradeAndTask() throws Exception {
        String tradeCode = code();
        JsonNode trade = body(call(post(TRADES), admin.token(), trade(tradeCode)).andExpect(status().isCreated()));
        assertEquals(tradeCode, trade.get("code").asText());
        assertEquals(nfc("नलसाज़ " + tradeCode.substring(3)), trade.get("nameHi").asText());

        String taskCode = code();
        Map<String, Object> request = task(taskCode, 4, true);
        request.put("nosCode", "PSC/N0101");
        request.put("rubricJson", RUBRIC);
        JsonNode task = body(call(post(tasksOf(tradeCode)), admin.token(), request).andExpect(status().isCreated()));

        mvc.perform(get("/api/v1/trades/" + tradeCode + "/tasks"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(task.get("id").asLong()))
                .andExpect(jsonPath("$[0].code").value(taskCode))
                .andExpect(jsonPath("$[0].difficulty").value(4))
                .andExpect(jsonPath("$[0].safetyCritical").value(true))
                .andExpect(jsonPath("$[0].nosCode").value("PSC/N0101"));
        TaskInfo info = catalogue.findTask(task.get("id").asLong()).orElseThrow();
        assertEquals(trade.get("id").asLong(), info.tradeId());
        assertEquals(RUBRIC, info.rubricJson());

        assertAudit("trade", trade.get("id").asLong(), "TRADE_CREATED", Map.of("code", tradeCode));
        assertAudit("task", task.get("id").asLong(), "TASK_CREATED",
                Map.of("code", taskCode, "difficulty", 4, "safetyCritical", true));
    }

    @Test
    void taskListIncludesTheRubric() throws Exception {
        TradeRef trade = fixtures.trade();
        Map<String, Object> request = task(code(), 2, false);
        request.put("rubricJson", RUBRIC);

        call(post(tasksOf(trade.code())), admin.token(), request)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.rubricJson").value(RUBRIC));

        mvc.perform(get("/api/v1/trades/" + trade.code() + "/tasks"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].rubricJson").value(RUBRIC));
    }

    @Test
    void putWithoutRubricKeepsIt() throws Exception {
        TradeRef trade = fixtures.trade();
        TaskRef existing = fixtures.task(trade.tradeId(), 2, false);
        Map<String, Object> withRubric = update(2, false);
        withRubric.put("rubricJson", RUBRIC);
        call(put(TASKS + existing.taskId()), admin.token(), withRubric).andExpect(status().isOk());
        Map<String, Object> explicitNull = update(4, false);
        explicitNull.put("rubricJson", null);

        for (Map<String, Object> request : List.of(update(3, false), explicitNull)) {
            call(put(TASKS + existing.taskId()), admin.token(), request)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.rubricJson").value(RUBRIC));
        }

        assertEquals(RUBRIC, catalogue.findTask(existing.taskId()).orElseThrow().rubricJson());
        List<AuditEvent> rows =
                events.findByEntityTypeAndEntityIdOrderByIdAsc("task", String.valueOf(existing.taskId()));
        assertEquals(3, rows.size());
        for (AuditEvent row : rows.subList(1, 3)) {
            assertFalse(json.readTree(row.getDetailsJson()).get("rubricChanged").asBoolean());
        }
    }

    @Test
    void putWithEmptyRubricClearsIt() throws Exception {
        TradeRef trade = fixtures.trade();
        TaskRef existing = fixtures.task(trade.tradeId(), 2, false);
        Map<String, Object> withRubric = update(2, false);
        withRubric.put("rubricJson", RUBRIC);
        call(put(TASKS + existing.taskId()), admin.token(), withRubric).andExpect(status().isOk());
        Map<String, Object> empty = update(2, false);
        empty.put("rubricJson", "[]");

        call(put(TASKS + existing.taskId()), admin.token(), empty)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rubricJson").value("[]"));

        assertEquals("[]", catalogue.findTask(existing.taskId()).orElseThrow().rubricJson());
        mvc.perform(get("/api/v1/trades/" + trade.code() + "/tasks"))
                .andExpect(jsonPath("$[0].rubricJson").value("[]"));
    }

    @Test
    void duplicateCodeIs409() throws Exception {
        String tradeCode = code();
        String otherCode = code();
        String taskCode = code();
        call(post(TRADES), admin.token(), trade(tradeCode)).andExpect(status().isCreated());
        call(post(TRADES), admin.token(), trade(otherCode)).andExpect(status().isCreated());
        call(post(tasksOf(tradeCode)), admin.token(), task(taskCode, 2, false)).andExpect(status().isCreated());

        call(post(TRADES), admin.token(), trade(tradeCode)).andExpect(status().isConflict());
        // Task codes are unique across the whole catalogue, not per trade.
        call(post(tasksOf(tradeCode)), admin.token(), task(taskCode, 2, false))
                .andExpect(status().isConflict());
        call(post(tasksOf(otherCode)), admin.token(), task(taskCode, 2, false))
                .andExpect(status().isConflict());
    }

    @Test
    void tradeNamesAndCodesAreUniqueIgnoringCaseSpacesAndSpelling() throws Exception {
        String tradeCode = code();
        String suffix = tradeCode.substring(3);
        // ज़ written as one character (U+095B); NFC spells it ज + nukta.
        JsonNode first = body(call(post(TRADES), admin.token(),
                trade(tradeCode, "Tile fitter " + suffix, "टाइल \u095B " + suffix))
                .andExpect(status().isCreated()));
        assertEquals("टाइल \u091C\u093C " + suffix, first.get("nameHi").asText());

        List<Map<String, Object>> clashes = List.of(
                trade("  " + tradeCode + " ", "Other " + suffix, "दूसरा " + suffix),
                trade(code(), "  tile   FITTER " + suffix.toLowerCase() + " ", "दूसरा " + suffix),
                trade(code(), "Other " + suffix, "  टाइल  \u091C\u093C " + suffix.toLowerCase()));
        for (Map<String, Object> clash : clashes) {
            call(post(TRADES), admin.token(), clash)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.existing.id").value(first.get("id").asLong()))
                    .andExpect(jsonPath("$.existing.code").value(tradeCode));
        }
        // A stored code of any case is still taken.
        TradeRef lower = fixtures.trade();
        call(post(TRADES), admin.token(), trade(lower.code().toUpperCase()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.existing.code").value(lower.code()));
        // Only the first was written, and audited.
        assertAudit("trade", first.get("id").asLong(), "TRADE_CREATED", Map.of("code", tradeCode));
        for (Map<String, Object> clash : clashes) {
            String clashCode = String.valueOf(clash.get("code")).strip();
            if (!clashCode.equals(tradeCode)) assertTrue(trades.findByCode(clashCode).isEmpty());
        }
    }

    @Test
    void tradeNamesAreStoredTrimmedAndInNfc() throws Exception {
        String tradeCode = code();
        String suffix = tradeCode.substring(3);
        call(post(TRADES), admin.token(), trade(" " + tradeCode, "  Well   digger " + suffix + " ", " कुआँ  \u095B " + suffix))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value(tradeCode))
                .andExpect(jsonPath("$.nameEn").value("Well digger " + suffix))
                .andExpect(jsonPath("$.nameHi").value(nfc("कुआँ \u095B " + suffix)));
    }

    @Test
    void tradeNamesMustBeInTheirOwnScript() throws Exception {
        String hi = "बढ़ई";
        List<Map<String, Object>> bad = List.of(
                trade(code(), "बढ़ई", hi),
                trade(code(), "<b>Carpenter</b>", hi),
                trade(code(), "C", hi),
                trade(code(), "1 Carpenter", hi),
                trade(code(), "Carpenter", "Carpenter"),
                trade(code(), "Carpenter", "बढ़ई<script>"),
                trade(code(), "Carpenter", "ब"));
        for (Map<String, Object> request : bad) {
            call(post(TRADES), admin.token(), request).andExpect(status().isBadRequest());
        }
        String suffix = code().substring(3);
        call(post(TRADES), admin.token(), trade(code(), "AC & fridge repair " + suffix, "AC और फ्रिज मरम्मत " + suffix))
                .andExpect(status().isCreated());
    }

    @Test
    void concurrentDuplicateTradeIs409() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            for (int round = 0; round < 5; round++) {
                Map<String, Object> request = trade(code());
                CountDownLatch start = new CountDownLatch(1);
                List<Future<Integer>> results = new ArrayList<>();
                for (int i = 0; i < 4; i++) {
                    results.add(pool.submit(() -> {
                        start.await();
                        return http(HttpMethod.POST, TRADES, admin.token(), request).getStatusCode().value();
                    }));
                }
                start.countDown();
                List<Integer> statuses = new ArrayList<>();
                for (Future<Integer> result : results) statuses.add(result.get());
                assertEquals(List.of(201, 409, 409, 409), statuses.stream().sorted().toList());
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void invalidRubricIs400() throws Exception {
        TradeRef trade = fixtures.trade();
        TaskRef existing = fixtures.task(trade.tradeId(), 2, false);
        String item = "{\"id\":\"a\",\"textEn\":\"x\",\"textHi\":\"y\"}";
        List<String> bad = List.of("", "{}", "not json", "null", "[1]", "[null]", "[{\"id\":1}]",
                "[" + item + "," + item + "]",
                "[{\"id\":1,\"textEn\":\"x\",\"textHi\":\"y\"},{\"id\":\"1\",\"textEn\":\"x\",\"textHi\":\"y\"}]",
                "[{\"id\":\"\",\"textEn\":\"x\",\"textHi\":\"y\"}]",
                "[{\"id\":true,\"textEn\":\"x\",\"textHi\":\"y\"}]",
                "[{\"id\":\"a\",\"textEn\":\" \",\"textHi\":\"y\"}]",
                "[{\"id\":\"a\",\"textEn\":\"x\",\"textHi\":2}]",
                "[" + item + "] trailing");

        for (String rubric : bad) {
            Map<String, Object> create = task(code(), 2, false);
            create.put("rubricJson", rubric);
            call(post(tasksOf(trade.code())), admin.token(), create)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value(RUBRIC_ERROR));
            Map<String, Object> update = update(2, false);
            update.put("rubricJson", rubric);
            call(put(TASKS + existing.taskId()), admin.token(), update)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value(RUBRIC_ERROR));
        }

        assertNull(catalogue.findTask(existing.taskId()).orElseThrow().rubricJson());
        mvc.perform(get("/api/v1/trades/" + trade.code() + "/tasks"))
                .andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void difficultyOutsideOneToFiveIs400() throws Exception {
        TradeRef trade = fixtures.trade();
        TaskRef existing = fixtures.task(trade.tradeId(), 2, false);

        for (Integer difficulty : new Integer[]{0, 6, -1, null}) {
            call(post(tasksOf(trade.code())), admin.token(), task(code(), difficulty, false))
                    .andExpect(status().isBadRequest());
            call(put(TASKS + existing.taskId()), admin.token(), update(difficulty, false))
                    .andExpect(status().isBadRequest());
        }
        assertEquals(2, catalogue.findTask(existing.taskId()).orElseThrow().difficulty());
    }

    @Test
    void fractionalDifficultyIs400() throws Exception {
        TradeRef trade = fixtures.trade();
        TaskRef existing = fixtures.task(trade.tradeId(), 2, false);
        String newCode = code();
        Map<String, Object> create = task(newCode, 2, false);
        create.put("difficulty", 4.9);
        Map<String, Object> change = update(2, false);
        change.put("difficulty", 4.9);

        call(post(tasksOf(trade.code())), admin.token(), create).andExpect(status().isBadRequest());
        call(put(TASKS + existing.taskId()), admin.token(), change).andExpect(status().isBadRequest());

        assertEquals(2, catalogue.findTask(existing.taskId()).orElseThrow().difficulty());
        // Nothing was written under the refused code, so it is still free.
        call(post(tasksOf(trade.code())), admin.token(), task(newCode, 2, false)).andExpect(status().isCreated());
    }

    @Test
    void badCodesAndOverlongFieldsAre400() throws Exception {
        TradeRef trade = fixtures.trade();
        TaskRef existing = fixtures.task(trade.tradeId(), 2, false);

        // trades.code is VARCHAR(40); tasks.code is VARCHAR(60).
        for (String bad : new String[]{null, "A", "abc_def", "1ABC", "AB-C", "T" + "A".repeat(40)}) {
            call(post(TRADES), admin.token(), trade(bad)).andExpect(status().isBadRequest());
        }
        for (String bad : new String[]{null, "A", "abc_def", "T" + "A".repeat(60)}) {
            call(post(tasksOf(trade.code())), admin.token(), task(bad, 2, false))
                    .andExpect(status().isBadRequest());
        }

        for (String field : List.of("nameEn", "nameHi")) {
            Map<String, Object> newTrade = trade(code());
            newTrade.put(field, "x".repeat(101));
            call(post(TRADES), admin.token(), newTrade).andExpect(status().isBadRequest());
            newTrade.put(field, " ");
            call(post(TRADES), admin.token(), newTrade).andExpect(status().isBadRequest());
        }
        // rubric_json is TEXT: 65535 bytes, and Hindi takes three per character.
        Map<String, String> tooLong = Map.of(
                "nameEn", "x".repeat(151),
                "nameHi", "x".repeat(151),
                "nosCode", "x".repeat(31),
                "rubricJson", "[{\"id\":\"a\",\"textEn\":\"x\",\"textHi\":\"" + "क".repeat(22_000) + "\"}]");
        for (Map.Entry<String, String> field : tooLong.entrySet()) {
            Map<String, Object> create = task(code(), 2, false);
            create.put(field.getKey(), field.getValue());
            call(post(tasksOf(trade.code())), admin.token(), create).andExpect(status().isBadRequest());
            Map<String, Object> update = update(2, false);
            update.put(field.getKey(), field.getValue());
            call(put(TASKS + existing.taskId()), admin.token(), update).andExpect(status().isBadRequest());
        }

        Map<String, Object> noFlag = update(2, false);
        noFlag.remove("safetyCritical");
        call(put(TASKS + existing.taskId()), admin.token(), noFlag).andExpect(status().isBadRequest());
    }

    @Test
    void unknownTradeOrTaskIs404() throws Exception {
        call(post(tasksOf(code())), admin.token(), task(code(), 2, false)).andExpect(status().isNotFound());
        call(put(TASKS + NO_SUCH_ID), admin.token(), update(2, false)).andExpect(status().isNotFound());
    }

    @Test
    void taskUpdateIsAuditedWithOldAndNewDifficulty() throws Exception {
        TradeRef trade = fixtures.trade();
        TaskRef existing = fixtures.task(trade.tradeId(), 2, false);
        Map<String, Object> request = update(5, false);
        request.put("nameEn", "Renamed task");
        request.put("nosCode", "PSC/N0102");
        request.put("rubricJson", RUBRIC);

        call(put(TASKS + existing.taskId()), admin.token(), request)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(existing.code()))
                .andExpect(jsonPath("$.nameEn").value("Renamed task"))
                .andExpect(jsonPath("$.difficulty").value(5))
                .andExpect(jsonPath("$.nosCode").value("PSC/N0102"));

        TaskInfo info = catalogue.findTask(existing.taskId()).orElseThrow();
        assertEquals(5, info.difficulty());
        assertEquals("Renamed task", info.nameEn());
        assertEquals(RUBRIC, info.rubricJson());
        // Exactly these keys: the rubric text stays out of the audit log.
        assertAudit("task", existing.taskId(), "TASK_UPDATED", Map.of(
                "oldDifficulty", 2, "newDifficulty", 5,
                "oldSafetyCritical", false, "newSafetyCritical", false,
                "rubricChanged", true));
    }

    @Test
    void safetyCriticalChangeIsAudited() throws Exception {
        TradeRef trade = fixtures.trade();
        TaskRef existing = fixtures.task(trade.tradeId(), 3, false);

        call(put(TASKS + existing.taskId()), admin.token(), update(3, true))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.safetyCritical").value(true));

        assertTrue(catalogue.findTask(existing.taskId()).orElseThrow().safetyCritical());
        assertAudit("task", existing.taskId(), "TASK_UPDATED", Map.of(
                "oldDifficulty", 3, "newDifficulty", 3,
                "oldSafetyCritical", false, "newSafetyCritical", true,
                "rubricChanged", false));
    }

    @Test
    void updateCannotChangeTheCode() throws Exception {
        TradeRef trade = fixtures.trade();
        TaskRef existing = fixtures.task(trade.tradeId(), 3, false);
        Map<String, Object> request = update(3, false);
        request.put("code", code());

        call(put(TASKS + existing.taskId()), admin.token(), request).andExpect(status().isBadRequest());
        assertEquals(existing.code(), catalogue.findTask(existing.taskId()).orElseThrow().code());
    }

    @Test
    void adminWritesOverRealHttp() {
        String tradeCode = code();
        ResponseEntity<JsonNode> trade = http(HttpMethod.POST, TRADES, admin.token(), trade(tradeCode));
        assertEquals(HttpStatus.CREATED, trade.getStatusCode());

        ResponseEntity<JsonNode> task =
                http(HttpMethod.POST, tasksOf(tradeCode), admin.token(), task(code(), 2, false));
        assertEquals(HttpStatus.CREATED, task.getStatusCode());

        ResponseEntity<JsonNode> updated = http(HttpMethod.PUT, TASKS + task.getBody().get("id").asLong(),
                admin.token(), update(4, false));
        assertEquals(HttpStatus.OK, updated.getStatusCode());
        assertEquals(4, updated.getBody().get("difficulty").asInt());
    }

    @Test
    void nonAdminsGet403() throws Exception {
        TradeRef trade = fixtures.trade();
        TaskRef existing = fixtures.task(trade.tradeId(), 2, false);
        String mentor = fixtures.mentor(trade.tradeId()).token();
        String customer = fixtures.customer().token();

        for (String token : List.of(mentor, customer)) {
            call(post(TRADES), token, trade(code())).andExpect(status().isForbidden());
            call(post(tasksOf(trade.code())), token, task(code(), 2, false)).andExpect(status().isForbidden());
            call(put(TASKS + existing.taskId()), token, update(5, true)).andExpect(status().isForbidden());
        }
        assertEquals(HttpStatus.FORBIDDEN,
                http(HttpMethod.POST, TRADES, mentor, trade(code())).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN,
                http(HttpMethod.POST, tasksOf(trade.code()), mentor, task(code(), 2, false)).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN,
                http(HttpMethod.PUT, TASKS + existing.taskId(), mentor, update(5, true)).getStatusCode());
        assertEquals(HttpStatus.UNAUTHORIZED,
                http(HttpMethod.POST, TRADES, null, trade(code())).getStatusCode());
        assertEquals(2, catalogue.findTask(existing.taskId()).orElseThrow().difficulty());
    }

    private void assertAudit(String entityType, long entityId, String action, Map<String, Object> details)
            throws Exception {
        List<AuditEvent> rows = events.findByEntityTypeAndEntityIdOrderByIdAsc(entityType, String.valueOf(entityId));
        assertEquals(1, rows.size());
        AuditEvent row = rows.get(0);
        assertEquals(action, row.getAction());
        assertEquals(admin.userId(), row.getActorUserId());
        assertEquals("ADMIN", row.getActorRole());
        assertEquals(json.valueToTree(details), json.readTree(row.getDetailsJson()));
    }

    private static String code() {
        return "CA_" + UUID.randomUUID().toString().replace("-", "").toUpperCase();
    }

    private static String tasksOf(String tradeCode) {
        return TRADES + "/" + tradeCode + "/tasks";
    }

    // Names are unique too, so each trade gets its own from the code.
    private static Map<String, Object> trade(String code) {
        String suffix = code == null || code.length() < 4 ? "X" : code.substring(3);
        return trade(code, "Plumber " + suffix, "नलसाज़ " + suffix);
    }

    private static Map<String, Object> trade(String code, String nameEn, String nameHi) {
        Map<String, Object> body = new HashMap<>();
        body.put("code", code);
        body.put("nameEn", nameEn);
        body.put("nameHi", nameHi);
        return body;
    }

    private static String nfc(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFC);
    }

    private static Map<String, Object> update(Integer difficulty, boolean safetyCritical) {
        Map<String, Object> body = new HashMap<>();
        body.put("nameEn", "Fix a leaking tap");
        body.put("nameHi", "टपकता नल ठीक करना");
        body.put("difficulty", difficulty);
        body.put("safetyCritical", safetyCritical);
        return body;
    }

    private static Map<String, Object> task(String code, Integer difficulty, boolean safetyCritical) {
        Map<String, Object> body = update(difficulty, safetyCritical);
        body.put("code", code);
        return body;
    }

    private ResultActions call(MockHttpServletRequestBuilder request, String token, Object body) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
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
