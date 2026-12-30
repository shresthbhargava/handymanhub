package com.handymanhub.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.audit.model.AuditEvent;
import com.handymanhub.audit.repository.AuditEventRepository;
import com.handymanhub.evidence.media.MediaStore;
import com.handymanhub.identity.ConsentRegistry;
import com.handymanhub.pilot.service.Pseudonymiser;
import com.handymanhub.scoring.BiasModel;
import com.handymanhub.scoring.BiasModelService;
import com.handymanhub.shared.NotConfiguredException;
import com.handymanhub.support.ControllableSampler;
import com.handymanhub.support.EvidenceFlows;
import com.handymanhub.support.MutableClock;
import com.handymanhub.support.PilotFixtures;
import com.handymanhub.support.PilotFixtures.TaskRef;
import com.handymanhub.support.PilotFixtures.TestStaff;
import com.handymanhub.support.PilotFixtures.TestWorker;
import com.handymanhub.support.PilotFixtures.TradeRef;
import org.junit.jupiter.api.Nested;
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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class PilotExportIntegrationTest extends AbstractIntegrationTest {

    private static final String COMPETENCY = "/api/v1/pilot/export/competency.csv";
    private static final String RATINGS = "/api/v1/pilot/export/ratings.csv";
    private static final String BIAS_MODEL = "/api/v1/pilot/export/bias_model.csv";
    private static final String COMPETENCY_HEADER = "worker_pid,trade_code,task_code,difficulty,safety_critical,"
            + "task_score,task_score_raw,bias_model,n_eff,counted_evidence,practical_test_score,practical_test_date,"
            + "practical_test_list_version";
    private static final String RATINGS_HEADER = "evidence_pid,worker_pid,task_code,capture_mode,mentor_pid,"
            + "assignment_reason,decision,rating,confidence,assessed_at,superseded";
    private static final String BIAS_MODEL_HEADER = "run_id,method,computed_at,items_used,mentor_pid,n,leniency,shrunk";
    private static final String COMMENT = "secret mentor comment";
    private static final Set<String> NUMERIC_COLUMNS = Set.of("difficulty", "task_score", "task_score_raw", "n_eff",
            "counted_evidence", "practical_test_score", "rating", "confidence", "run_id", "items_used", "n",
            "leniency", "shrunk");

    @Autowired PilotFixtures fixtures;
    @Autowired MediaStore store;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired TestRestTemplate http;
    @Autowired ObjectMapper json;
    @Autowired MutableClock clock;
    @Autowired ControllableSampler sampler;
    @Autowired Pseudonymiser pseudonymiser;
    @Autowired ConsentRegistry consents;
    @Autowired AuditEventRepository auditEvents;
    @Autowired BiasModelService biasModels;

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

    @Test
    void exportIsAdminOnly() throws Exception {
        Scenario s = scenario();
        List<String> refused = List.of(s.mentor().token(), s.worker().token(),
                fixtures.assessor().token(), fixtures.customer().token());

        for (String url : List.of(COMPETENCY, RATINGS, BIAS_MODEL)) {
            for (String token : refused) {
                mvc.perform(get(url).header("Authorization", "Bearer " + token)).andExpect(status().isForbidden());
                assertEquals(HttpStatus.FORBIDDEN, fetch(token, url).getStatusCode());
            }
            mvc.perform(get(url)).andExpect(status().isUnauthorized());
            assertEquals(HttpStatus.UNAUTHORIZED, http.getForEntity(url, String.class).getStatusCode());
        }
        assertTrue(exportsBy(s.admin(), "competency.csv").isEmpty());
    }

    @Test
    void headersAreExact() {
        Scenario s = scenario();

        for (String[] expected : new String[][] {
                {COMPETENCY, "competency.csv", COMPETENCY_HEADER}, {RATINGS, "ratings.csv", RATINGS_HEADER},
                {BIAS_MODEL, "bias_model.csv", BIAS_MODEL_HEADER}}) {
            ResponseEntity<byte[]> response = fetch(s.admin().token(), expected[0]);

            assertEquals(HttpStatus.OK, response.getStatusCode());
            assertEquals(new MediaType("text", "csv", StandardCharsets.UTF_8),
                    response.getHeaders().getContentType());
            assertEquals("attachment; filename=\"" + expected[1] + "\"",
                    response.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION));
            String body = new String(response.getBody(), StandardCharsets.UTF_8);
            assertTrue(body.startsWith(expected[2] + "\r\n"), body);
        }
    }

    @Test
    void rowsCarryTheScoresRatingsAndPracticalTest() throws Exception {
        Scenario s = scenario();
        UUID evidence = submit(s);
        approve(s.mentor(), evidence, 4, 5, null);
        approve(s.second(), evidence, 5, 4, null);
        TestStaff assessor = fixtures.assessor();
        Instant conductedAt = clock.instant().minus(Duration.ofDays(1)).truncatedTo(ChronoUnit.SECONDS);
        mvc.perform(post("/api/v1/pilot/practical-tests")
                        .header("Authorization", "Bearer " + assessor.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("workerProfileId", s.worker().workerProfileId(),
                                "taskId", s.task().taskId(), "listId", fixtures.listFor(s.task().taskId()),
                                "score", 72, "conductedAt", conductedAt.toString(), "notes", "=private note"))))
                .andExpect(status().isCreated());

        List<Map<String, String>> scores = ownCompetency(s);
        List<Map<String, String>> ratings = ownRatings(s);

        assertEquals(1, scores.size());
        Map<String, String> score = scores.get(0);
        assertEquals(s.trade().code(), score.get("trade_code"));
        assertEquals(s.task().code(), score.get("task_code"));
        assertEquals("3", score.get("difficulty"));
        assertEquals("true", score.get("safety_critical"));
        assertTrue(score.get("task_score").matches("0\\.\\d{6}"), score.get("task_score"));
        assertTrue(score.get("task_score_raw").matches("0\\.\\d{6}"), score.get("task_score_raw"));
        assertEquals(biasModels.current().label(), score.get("bias_model"));
        assertTrue(score.get("n_eff").matches("\\d+\\.\\d{6}"), score.get("n_eff"));
        assertEquals("1", score.get("counted_evidence"));
        assertEquals("72", score.get("practical_test_score"));
        assertEquals(conductedAt.toString(), score.get("practical_test_date"));
        assertEquals("1", score.get("practical_test_list_version"));

        assertEquals(2, ratings.size());
        Map<String, String> primary = byMentor(ratings, s.mentor());
        assertEquals("PRIMARY", primary.get("assignment_reason"));
        assertEquals(s.task().code(), primary.get("task_code"));
        assertEquals("SELF", primary.get("capture_mode"));
        assertEquals("APPROVED", primary.get("decision"));
        assertEquals("4", primary.get("rating"));
        assertEquals("5", primary.get("confidence"));
        assertEquals(clock.instant().toString(), primary.get("assessed_at"));
        assertEquals("false", primary.get("superseded"));
        assertEquals("SECOND_RATER", byMentor(ratings, s.second()).get("assignment_reason"));
    }

    /*
     * single: m1 alone rates 5. a: m1 rates 5, m2 rates 3. Confidence 5, all fresh: weight 3 each.
     * One co-rated item: m1 leniency +2, n 1, shrunk 2/6 = 0.3333; m2 shrunk -0.3333.
     * corrected: single 5 - 0.3333 = 4.6667 → 0.916675; a (4.6667 + 3.3333)/2 = 4 → 0.75
     * task_score     = (3*0.916675 + 3*0.75 + 1) / (6 + 2) = 6.000025/8 = 0.750003125
     * task_score_raw = (3*1 + 3*0.75 + 1) / 8 = 6.25/8 = 0.78125
     */
    @Test
    void competencyHasTheCorrectedAndTheRawScoreAndNamesTheModel() throws Exception {
        clock.set(Instant.now().truncatedTo(ChronoUnit.MICROS));
        sampler.set(false);
        TradeRef trade = fixtures.trade();
        TaskRef task = fixtures.task(trade.tradeId(), 3, false);
        TestStaff m1 = fixtures.mentor(trade.tradeId());
        TestWorker worker = fixtures.worker(null);
        TestStaff admin = fixtures.admin();
        Scenario s = new Scenario(trade, task, m1, null, worker, admin);
        approve(m1, submit(s), 5, 5, null);                     // m1 is the trade's only mentor
        TestStaff m2 = fixtures.mentor(trade.tradeId());
        sampler.set(true);
        UUID a = submit(s);
        sampler.set(false);
        approve(m1, a, 5, 5, null);
        approve(m2, a, 3, 5, null);
        mvc.perform(post("/api/v1/admin/bias-model/recompute").header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isOk());

        List<Map<String, String>> scores = ownCompetency(s);

        assertEquals(1, scores.size());
        assertEquals("0.750003", scores.get(0).get("task_score"));
        assertEquals("0.781250", scores.get(0).get("task_score_raw"));
        assertEquals("dev-shrink-1 run " + biasModels.current().runId(), scores.get(0).get("bias_model"));
    }

    /*
     * Three tasks in the worker's trade, by code; evidence only on the middle one.
     * All three and a task in another trade are tested; one more task in the trade
     * has neither. Each tested task without evidence gets a row with no score, in
     * trade and task order among the worker's other rows, not after them.
     */
    // A row's version is its own list's, not the trade's current one.
    @Test
    void aTestKeepsItsListVersionAfterTheNextIsFrozen() throws Exception {
        Scenario s = scenario();
        TaskRef second = fixtures.task(s.trade().tradeId(), 2, false);
        TestStaff assessor = fixtures.assessor();
        Instant early = clock.instant().minus(Duration.ofDays(1)).truncatedTo(ChronoUnit.SECONDS);
        practicalTest(assessor, s.worker(), s.task(), 61, early);

        String admin = fixtures.admin().token();
        long v2 = json.readTree(mvc.perform(post("/api/v1/admin/practical-test-lists")
                        .header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("tradeId", s.trade().tradeId(),
                                "taskIds", List.of(s.task().taskId(), second.taskId())))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).get("id").asLong();
        mvc.perform(post("/api/v1/admin/practical-test-lists/" + v2 + "/freeze")
                        .header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("confirm", true, "reason", "Next cohort"))))
                .andExpect(status().isOk());
        practicalTest(assessor, s.worker(), second, 62, clock.instant());

        List<Map<String, String>> rows = ownCompetency(s);
        assertEquals("61", byTask(rows, s.task()).get("practical_test_score"));
        assertEquals("1", byTask(rows, s.task()).get("practical_test_list_version"));
        assertEquals("62", byTask(rows, second).get("practical_test_score"));
        assertEquals("2", byTask(rows, second).get("practical_test_list_version"));
    }

    // Dev and demo databases may hold tests from before V28: their version is
    // blank, and the analysis refuses them (README amendment 19).
    @Test
    void aTestFromBeforeTheListsHasABlankVersion() throws Exception {
        Scenario s = scenario();
        TestStaff assessor = fixtures.assessor();
        Instant at = clock.instant().minus(Duration.ofDays(1)).truncatedTo(ChronoUnit.SECONDS);
        jdbc.update("INSERT INTO practical_tests (worker_profile_id, task_id, assessor_user_id, score, conducted_at, "
                        + "created_at) VALUES (?, ?, ?, 44, ?, ?)", s.worker().workerProfileId(), s.task().taskId(),
                assessor.userId(), java.sql.Timestamp.from(at), java.sql.Timestamp.from(at));

        Map<String, String> row = byTask(ownCompetency(s), s.task());
        assertEquals("44", row.get("practical_test_score"));
        assertEquals("", row.get("practical_test_list_version"));
    }

    @Test
    void testedTasksWithoutEvidenceGetARowInTradeAndTaskOrder() throws Exception {
        Scenario s = scenario();
        TradeRef other = fixtures.trade();
        TaskRef elsewhere = fixtures.task(other.tradeId(), 4, true);
        Map<TaskRef, String> kinds = Map.of(s.task(), "3,true", fixtures.task(s.trade().tradeId(), 2, false),
                "2,false", fixtures.task(s.trade().tradeId(), 1, false), "1,false", elsewhere, "4,true");
        List<TaskRef> tasks = kinds.keySet().stream().filter(t -> !t.equals(elsewhere))
                .sorted(Comparator.comparing(TaskRef::code)).toList();
        fixtures.task(s.trade().tradeId(), 1, false);           // neither evidence nor a test: no row
        UUID evidence = flows().submit(s.worker().token(), null, tasks.get(1).taskId(), "2001-02-03T04:05:06Z");
        approve(s.mentor(), evidence, 4, 5, null);
        approve(s.second(), evidence, 5, 4, null);              // a supervised worker's item counts with both
        TestStaff assessor = fixtures.assessor();
        Instant conductedAt = clock.instant().minus(Duration.ofDays(1)).truncatedTo(ChronoUnit.SECONDS);
        int score = 50;
        for (TaskRef task : List.of(elsewhere, tasks.get(2), tasks.get(1), tasks.get(0))) {
            practicalTest(assessor, s.worker(), task, score++, conductedAt);
        }

        List<Map<String, String>> rows = ownCompetency(s);

        List<String> expected = Stream.of(s.trade().code() + "/" + tasks.get(0).code(),
                        s.trade().code() + "/" + tasks.get(1).code(), s.trade().code() + "/" + tasks.get(2).code(),
                        other.code() + "/" + elsewhere.code())
                .sorted(Comparator.comparing((String key) -> key.substring(0, key.indexOf('/')))
                        .thenComparing(key -> key.substring(key.indexOf('/') + 1)))
                .toList();
        assertEquals(expected, rows.stream().map(r -> r.get("trade_code") + "/" + r.get("task_code")).toList());
        Map<String, String> scored = byTask(rows, tasks.get(1));
        assertTrue(scored.get("task_score").matches("0\\.\\d{6}"), scored.get("task_score"));
        assertEquals("1", scored.get("counted_evidence"));
        assertEquals("52", scored.get("practical_test_score"));
        for (TaskRef task : List.of(tasks.get(0), tasks.get(2), elsewhere)) {
            Map<String, String> row = byTask(rows, task);
            for (String empty : List.of("task_score", "task_score_raw", "bias_model", "n_eff")) {
                assertEquals("", row.get(empty), task.code() + " " + empty);
            }
            assertEquals("0", row.get("counted_evidence"));
            assertEquals(kinds.get(task), row.get("difficulty") + "," + row.get("safety_critical"));
            assertEquals(conductedAt.toString(), row.get("practical_test_date"));
        }
        assertEquals("50", byTask(rows, elsewhere).get("practical_test_score"));
        assertEquals("51", byTask(rows, tasks.get(2)).get("practical_test_score"));
        assertEquals("53", byTask(rows, tasks.get(0)).get("practical_test_score"));
    }

    /*
     * The run of the test above: m1's leniency is +2 over 1 co-rated item, shrunk 2/6;
     * m2's is −2, shrunk −2/6. bias_model.csv is the run competency.csv names, and its
     * mentor_pid is the pseudonym ratings.csv uses.
     */
    @Test
    void biasModelIsTheCurrentRunWithTheRatingsPseudonyms() throws Exception {
        clock.set(Instant.now().truncatedTo(ChronoUnit.MICROS));
        sampler.set(false);
        TradeRef trade = fixtures.trade();
        TaskRef task = fixtures.task(trade.tradeId(), 3, false);
        TestStaff m1 = fixtures.mentor(trade.tradeId());
        TestWorker worker = fixtures.worker(null);
        TestStaff admin = fixtures.admin();
        Scenario s = new Scenario(trade, task, m1, null, worker, admin);
        approve(m1, submit(s), 5, 5, null);
        TestStaff m2 = fixtures.mentor(trade.tradeId());
        sampler.set(true);
        UUID a = submit(s);
        sampler.set(false);
        approve(m1, a, 5, 5, null);
        approve(m2, a, 3, 5, null);
        recompute(admin);

        List<Map<String, String>> model = rows(download(admin, BIAS_MODEL));
        BiasModel current = biasModels.current();

        assertFalse(model.isEmpty());
        assertEquals(model.size(), current.mentors().size());
        for (Map<String, String> row : model) {
            assertEquals(String.valueOf(current.runId()), row.get("run_id"));
            assertEquals("dev-shrink-1", row.get("method"));
            assertEquals(current.computedAt().toString(), row.get("computed_at"));
            assertEquals(String.valueOf(current.itemsUsed()), row.get("items_used"));
        }
        List<String> pids = model.stream().map(r -> r.get("mentor_pid")).toList();
        assertEquals(pids.stream().sorted().toList(), pids);
        Map<String, String> first = byMentor(model, m1);
        assertEquals(List.of("1", "2.0000", "0.3333"), List.of(first.get("n"), first.get("leniency"), first.get("shrunk")));
        Map<String, String> second = byMentor(model, m2);
        assertEquals(List.of("1", "-2.0000", "-0.3333"),
                List.of(second.get("n"), second.get("leniency"), second.get("shrunk")));
        assertEquals(byMentor(ownRatings(s), m2).get("mentor_pid"), second.get("mentor_pid"));
        Map<String, String> row = model.get(0);
        assertEquals(row.get("method") + " run " + row.get("run_id"), ownCompetency(s).get(0).get("bias_model"));
    }

    @Test
    void noRawIdsNamesOrPhonesAppear() throws Exception {
        Scenario s = scenario();
        UUID evidence = submit(s);
        approve(s.mentor(), evidence, 4, 5, COMMENT);
        flows().assess(s.second().token(), evidence, Map.of("decision", "NEEDS_MORE", "confidence", 3,
                        "comment", COMMENT, "rubricScores", Map.of("secretRubric", 1)))
                .andExpect(status().isCreated());
        UUID coRated = submit(s);
        approve(s.mentor(), coRated, 5, 5, null);
        approve(s.second(), coRated, 3, 5, null);
        recompute(s.admin());                                   // so bias_model.csv has these mentors' rows
        TestStaff assessor = fixtures.assessor();

        Set<String> ids = Stream.of(s.worker().userId(), s.worker().workerProfileId(),
                        s.worker().workerListingId(), s.mentor().userId(), s.mentor().mentorProfileId(),
                        s.second().userId(), s.second().mentorProfileId(), s.admin().userId(), assessor.userId())
                .map(String::valueOf).collect(java.util.stream.Collectors.toSet());

        for (String url : List.of(COMPETENCY, RATINGS, BIAS_MODEL)) {
            String body = download(s.admin(), url);
            for (String secret : List.of(evidence.toString(), "Test Worker", "Test Mentor", "Test Admin",
                    "Test Assessor", s.worker().phone(), s.mentor().phone(), s.second().phone(), COMMENT,
                    "secretRubric", "a note", "evidence/")) {
                assertFalse(body.contains(secret), url + " leaks " + secret);
            }
            List<Map<String, String>> rows = rows(body);
            assertFalse(rows.isEmpty());
            for (Map<String, String> row : rows) {
                row.forEach((column, cell) -> {
                    if (column.endsWith("_pid")) {
                        assertTrue(cell.matches("^[0-9a-f]{16}$"), column + " = " + cell);
                    }
                    if (!NUMERIC_COLUMNS.contains(column)) {
                        assertFalse(ids.contains(cell), column + " = " + cell);
                    }
                });
            }
        }
    }

    @Test
    void theSameWorkerHasTheSamePseudonymInBothFiles() throws Exception {
        Scenario s = scenario();
        UUID evidence = submit(s);
        approve(s.mentor(), evidence, 4, 5, null);

        Map<String, String> score = ownCompetency(s).get(0);
        Map<String, String> rating = ownRatings(s).get(0);

        assertEquals(score.get("worker_pid"), rating.get("worker_pid"));
        assertEquals(pseudonymiser.of("worker", s.worker().workerProfileId()), rating.get("worker_pid"));
        assertEquals(pseudonymiser.of("mentor", s.mentor().mentorProfileId()), rating.get("mentor_pid"));
        assertEquals(pseudonymiser.of("evidence", evidence), rating.get("evidence_pid"));
    }

    @Test
    void aDifferentKeyGivesDifferentPseudonyms() {
        Pseudonymiser first = new Pseudonymiser("key-one");
        Pseudonymiser second = new Pseudonymiser("key-two");

        // printf 'worker:42' | openssl dgst -sha256 -hmac key-one | cut -c1-16
        assertEquals("4b72bbcbe6a34994", first.of("worker", 42L));
        assertNotEquals(first.of("worker", 42L), second.of("worker", 42L));
        assertNotEquals(first.of("worker", 42L), first.of("mentor", 42L));
        for (String blank : new String[] {null, "", "  "}) {
            Pseudonymiser unset = new Pseudonymiser(blank);
            NotConfiguredException e = assertThrows(NotConfiguredException.class, () -> unset.of("worker", 1L));
            assertEquals("PILOT_EXPORT_KEY is not configured", e.getMessage());
        }
    }

    @Test
    void supersededRatingsAreIncludedAndFlagged() throws Exception {
        Scenario s = scenario();
        UUID evidence = submit(s);
        long first = approve(s.mentor(), evidence, 2, 3, null);
        clock.set(clock.instant().plusSeconds(60));
        flows().assess(s.mentor().token(), evidence,
                        Map.of("decision", "APPROVED", "rating", 5, "confidence", 4, "supersedesId", first))
                .andExpect(status().isCreated());

        List<Map<String, String>> ratings = ownRatings(s);

        assertEquals(List.of("2", "5"), ratings.stream().map(r -> r.get("rating")).toList());
        assertEquals(List.of("true", "false"), ratings.stream().map(r -> r.get("superseded")).toList());
        assertEquals(List.of("PRIMARY", "PRIMARY"),
                ratings.stream().map(r -> r.get("assignment_reason")).toList());
    }

    @Test
    void workersWithoutActiveConsentAreExcluded() throws Exception {
        Scenario s = scenario();
        approve(s.mentor(), submit(s), 4, 5, null);
        practicalTest(fixtures.assessor(), s.worker(), fixtures.task(s.trade().tradeId(), 1, false), 60,
                clock.instant().minus(Duration.ofDays(1)));          // tested, no evidence: a row of its own
        assertEquals(2, ownCompetency(s).size());
        assertEquals(1, ownRatings(s).size());

        consents.withdraw(s.worker().userId());

        assertEquals(List.of(), ownCompetency(s));
        assertEquals(List.of(), ownRatings(s));
    }

    @Test
    void withdrawnEvidenceHasNoRatingRows() throws Exception {
        Scenario s = scenario();
        UUID evidence = submit(s);
        approve(s.mentor(), evidence, 4, 5, null);

        jdbc.update("UPDATE evidence SET status = 'WITHDRAWN' WHERE id = ?", evidence.toString());

        assertEquals(List.of(), ownRatings(s));
    }

    @Test
    void everyDownloadIsAudited() throws Exception {
        Scenario s = scenario();
        approve(s.mentor(), submit(s), 4, 5, null);
        Instant first = clock.instant();

        String competencyBody = download(s.admin(), COMPETENCY);
        clock.set(first.plusSeconds(1));
        String ratingsBody = download(s.admin(), RATINGS);
        clock.set(first.plusSeconds(2));
        download(s.admin(), RATINGS);
        clock.set(first.plusSeconds(3));
        String modelBody = download(s.admin(), BIAS_MODEL);

        List<AuditEvent> competency = exportsBy(s.admin(), "competency.csv");
        assertEquals(1, competency.size());
        assertEquals("EXPORT_DOWNLOADED", competency.get(0).getAction());
        assertEquals("ADMIN", competency.get(0).getActorRole());
        assertEquals(details(competencyBody, first), json.readTree(competency.get(0).getDetailsJson()));
        List<AuditEvent> ratings = exportsBy(s.admin(), "ratings.csv");
        assertEquals(2, ratings.size());
        assertEquals(details(ratingsBody, first.plusSeconds(1)), json.readTree(ratings.get(0).getDetailsJson()));
        assertEquals(first.plusSeconds(2).toString(),
                json.readTree(ratings.get(1).getDetailsJson()).get("exportedAt").asText());
        List<AuditEvent> model = exportsBy(s.admin(), "bias_model.csv");
        assertEquals(1, model.size());
        assertEquals(details(modelBody, first.plusSeconds(3)), json.readTree(model.get(0).getDetailsJson()));
    }

    /** What a download's audit row holds: its row count, the server's instant and the body's SHA-256. */
    private JsonNode details(String body, Instant at) throws Exception {
        String sha256 = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(body.getBytes(StandardCharsets.UTF_8)));
        return json.valueToTree(Map.of("rows", rows(body).size(), "exportedAt", at.toString(), "sha256", sha256));
    }

    /** A second application context, started without the key. */
    @Nested
    @TestPropertySource(properties = "pilot.export-key=")
    class WithoutAKey {

        @Autowired PilotFixtures ownFixtures;
        @Autowired MockMvc ownMvc;
        @Autowired TestRestTemplate ownHttp;
        @Autowired AuditEventRepository ownAuditEvents;

        @Test
        void missingKeyIs503() throws Exception {
            TestStaff admin = ownFixtures.admin();

            for (String url : List.of(COMPETENCY, RATINGS, BIAS_MODEL)) {
                ownMvc.perform(get(url).header("Authorization", "Bearer " + admin.token()))
                        .andExpect(status().isServiceUnavailable());
                HttpHeaders headers = new HttpHeaders();
                headers.setBearerAuth(admin.token());
                ResponseEntity<String> real =
                        ownHttp.exchange(url, HttpMethod.GET, new HttpEntity<>(headers), String.class);
                assertEquals(HttpStatus.SERVICE_UNAVAILABLE, real.getStatusCode());
                assertTrue(real.getBody().contains("PILOT_EXPORT_KEY is not configured"), real.getBody());
            }
            for (String file : List.of("competency.csv", "ratings.csv", "bias_model.csv")) {
                assertTrue(ownAuditEvents.findByEntityTypeAndEntityIdOrderByIdAsc("pilot_export", file).stream()
                        .noneMatch(e -> admin.userId().equals(e.getActorUserId())));
            }
        }
    }

    private EvidenceFlows flows() {
        return new EvidenceFlows(mvc, json, store);
    }

    private UUID submit(Scenario s) throws Exception {
        return flows().submit(s.worker().token(), null, s.task().taskId(), "2001-02-03T04:05:06Z");
    }

    /** Returns the assessment's id. */
    private long approve(TestStaff by, UUID evidenceId, int rating, int confidence, String comment)
            throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("decision", "APPROVED");
        body.put("rating", rating);
        body.put("confidence", confidence);
        body.put("comment", comment);
        String response = flows().assess(by.token(), evidenceId, body)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(response).get("id").asLong();
    }

    private void practicalTest(TestStaff assessor, TestWorker worker, TaskRef task, int score, Instant conductedAt)
            throws Exception {
        mvc.perform(post("/api/v1/pilot/practical-tests")
                        .header("Authorization", "Bearer " + assessor.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("workerProfileId", worker.workerProfileId(),
                                "taskId", task.taskId(), "listId", fixtures.listFor(task.taskId()),
                                "score", score, "conductedAt", conductedAt.toString()))))
                .andExpect(status().isCreated());
    }

    private static Map<String, String> byTask(List<Map<String, String>> rows, TaskRef task) {
        return rows.stream().filter(r -> task.code().equals(r.get("task_code"))).findFirst().orElseThrow();
    }

    private void recompute(TestStaff admin) throws Exception {
        mvc.perform(post("/api/v1/admin/bias-model/recompute").header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isOk());
    }

    private ResponseEntity<byte[]> fetch(String token, String url) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return http.exchange(url, HttpMethod.GET, new HttpEntity<>(headers), byte[].class);
    }

    private String download(TestStaff admin, String url) {
        ResponseEntity<byte[]> response = fetch(admin.token(), url);
        assertEquals(HttpStatus.OK, response.getStatusCode());
        return new String(response.getBody(), StandardCharsets.UTF_8);
    }

    // The export covers the whole shared database: these pick out this test's rows.
    private List<Map<String, String>> ownCompetency(Scenario s) {
        return ownRows(s, COMPETENCY);
    }

    private List<Map<String, String>> ownRatings(Scenario s) {
        return ownRows(s, RATINGS);
    }

    private List<Map<String, String>> ownRows(Scenario s, String url) {
        String pid = pseudonymiser.of("worker", s.worker().workerProfileId());
        return rows(download(s.admin(), url)).stream().filter(r -> pid.equals(r.get("worker_pid"))).toList();
    }

    private Map<String, String> byMentor(List<Map<String, String>> ratings, TestStaff mentor) {
        String pid = pseudonymiser.of("mentor", mentor.mentorProfileId());
        return ratings.stream().filter(r -> pid.equals(r.get("mentor_pid"))).findFirst().orElseThrow();
    }

    private List<AuditEvent> exportsBy(TestStaff admin, String file) {
        return auditEvents.findByEntityTypeAndEntityIdOrderByIdAsc("pilot_export", file).stream()
                .filter(e -> admin.userId().equals(e.getActorUserId()))
                .toList();
    }

    /** RFC 4180: the header row names the cells of the others. */
    private static List<Map<String, String>> rows(String csv) {
        List<List<String>> records = new ArrayList<>();
        List<String> record = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < csv.length(); i++) {
            char c = csv.charAt(i);
            if (quoted) {
                if (c != '"') {
                    cell.append(c);
                } else if (i + 1 < csv.length() && csv.charAt(i + 1) == '"') {
                    cell.append('"');
                    i++;
                } else {
                    quoted = false;
                }
            } else if (c == '"') {
                quoted = true;
            } else if (c == ',' || c == '\r') {
                record.add(cell.toString());
                cell.setLength(0);
                if (c == '\r') {
                    assertEquals('\n', csv.charAt(++i));
                    records.add(record);
                    record = new ArrayList<>();
                }
            } else {
                cell.append(c);
            }
        }
        assertTrue(record.isEmpty() && cell.isEmpty() && !quoted, "unterminated last record");
        List<String> header = records.get(0);
        return records.stream().skip(1).map(values -> {
            assertEquals(header.size(), values.size());
            Map<String, String> row = new LinkedHashMap<>();
            for (int i = 0; i < header.size(); i++) {
                row.put(header.get(i), values.get(i));
            }
            return row;
        }).toList();
    }
}
