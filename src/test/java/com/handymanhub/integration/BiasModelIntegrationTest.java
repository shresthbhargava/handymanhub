package com.handymanhub.integration;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.audit.AuditActor;
import com.handymanhub.audit.model.AuditEvent;
import com.handymanhub.audit.repository.AuditEventRepository;
import com.handymanhub.evidence.media.MediaStore;
import com.handymanhub.scoring.BiasCorrection;
import com.handymanhub.scoring.BiasModel;
import com.handymanhub.scoring.BiasModelService;
import com.handymanhub.scoring.MentorLeniency;
import com.handymanhub.scoring.service.BiasModelStore;
import com.handymanhub.scoring.service.NightlyBiasModelJob;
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
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/*
 * The bias model is global: a run reads every submitted item in the shared test
 * database. Each test's mentors are new, so their rows come from that test's
 * items alone, and assertions are about them.
 *
 * Scenario: one task of difficulty 3, every rating with confidence 5, all at
 * the same instant (so every weight is 3 * 1 * 1 = 3).
 *   single: m1 alone, rating 5.
 *   a, b:   m1 rates 5 and m2 rates 3.
 * m1: deviations 5 - 3 = 2 on a and b: leniency 2, n 2, shrunk 2 * 2/7 = 0.571428… → 0.5714
 * m2: -2 and -2: leniency -2, shrunk -0.5714.
 * Corrected: single 5 - 0.5714 = 4.4286 → rating 3.4286/4 = 0.85715 (raw 1)
 *            a, b   (4.4286 + 3.5714)/2 = 4 → 0.75 (raw 0.75)
 * score = (3*0.85715 + 3*0.75 + 3*0.75 + 2*0.5) / (9 + 2) = 8.07145/11 = 0.7337681818…
 * raw   = (3 + 2.25 + 2.25 + 1) / 11 = 8.5/11
 */
@AutoConfigureMockMvc
class BiasModelIntegrationTest extends AbstractIntegrationTest {

    private static final String MODEL = "/api/v1/admin/bias-model";
    private static final String RECOMPUTE = MODEL + "/recompute";
    private static final String DEVICE_TIME = "2001-02-03T04:05:06Z";
    private static final double SINGLE_CORRECTED = (5 - 0.5714 - 1) / 4;
    private static final double SCORE = (3 * SINGLE_CORRECTED + 3 * 0.75 + 3 * 0.75 + 1) / 11;

    @Autowired PilotFixtures fixtures;
    @Autowired MediaStore store;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired TestRestTemplate http;
    @Autowired ObjectMapper json;
    @Autowired MutableClock clock;
    @Autowired ControllableSampler sampler;
    @Autowired BiasModelService biasModels;
    @Autowired BiasModelStore runs;
    @Autowired AuditEventRepository auditEvents;
    @Autowired ApplicationContext context;

    private EvidenceFlows flows;
    private TestStaff admin;

    private record Scenario(TestWorker worker, TestStaff m1, TestStaff m2, UUID single, UUID a, UUID b) {}

    @BeforeEach
    void setUp() {
        clock.set(Instant.now().truncatedTo(ChronoUnit.MICROS));
        sampler.set(false);
        flows = new EvidenceFlows(mvc, json, store);
        admin = fixtures.admin();
    }

    private Scenario scenario() throws Exception {
        TradeRef trade = fixtures.trade();
        TaskRef task = fixtures.task(trade.tradeId(), 3, false);
        TestStaff m1 = fixtures.mentor(trade.tradeId());
        TestWorker worker = fixtures.worker(null);
        UUID single = submit(worker, task);                     // m1 is the trade's only mentor
        approve(m1, single, 5);
        TestStaff m2 = fixtures.mentor(trade.tradeId());
        sampler.set(true);                                      // sampled for audit: a second rater
        UUID a = submit(worker, task);
        UUID b = submit(worker, task);
        sampler.set(false);
        for (UUID item : List.of(a, b)) {
            approve(m1, item, 5);
            approve(m2, item, 3);
        }
        return new Scenario(worker, m1, m2, single, a, b);
    }

    @Test
    void recomputeStoresAModelAndScoresUseIt() throws Exception {
        Scenario s = scenario();
        JsonNode before = term(explanation(admin.token(), s), s.single());
        assertEquals(1.0, before.get("rating").asDouble(), 1e-12, "no correction before any run");

        JsonNode posted = read(mvc.perform(asAdmin(post(RECOMPUTE))).andExpect(status().isOk()));
        long runId = posted.get("runId").asLong();
        JsonNode explainedRightAfter = explanation(admin.token(), s);

        assertEquals("dev-shrink-1", posted.get("version").asText());
        assertEquals(clock.instant(), Instant.parse(posted.get("computedAt").asText()));
        assertTrue(posted.get("itemsUsed").asInt() >= 2);
        assertEquals(List.of("runId", "version", "computedAt", "itemsUsed", "mentors"), fieldNames(posted));
        JsonNode m1 = mentor(posted, s.m1());
        assertEquals(List.of("mentorProfileId", "leniency", "coRatedItems", "shrunk"), fieldNames(m1));
        assertEquals(new BigDecimal("2.0000"), m1.get("leniency").decimalValue());
        assertEquals(2, m1.get("coRatedItems").asInt());
        assertEquals(new BigDecimal("0.5714"), m1.get("shrunk").decimalValue());
        assertEquals(new BigDecimal("-0.5714"), mentor(posted, s.m2()).get("shrunk").decimalValue());
        // Stored as DECIMAL(6,4), exactly.
        Map<String, Object> row = jdbc.queryForMap("SELECT leniency, co_rated_items, shrunk FROM mentor_leniency "
                + "WHERE run_id = ? AND mentor_profile_id = ?", runId, s.m1().mentorProfileId());
        assertEquals(new BigDecimal("2.0000"), row.get("leniency"));
        assertEquals(2, ((Number) row.get("co_rated_items")).intValue());
        assertEquals(new BigDecimal("0.5714"), row.get("shrunk"));
        assertEquals("dev-shrink-1", jdbc.queryForObject(
                "SELECT model_version FROM bias_model_runs WHERE id = ?", String.class, runId));
        assertEquals(posted, read(mvc.perform(asAdmin(get(MODEL))).andExpect(status().isOk())));

        JsonNode task = explainedRightAfter.get("trades").get(0).get("tasks").get(0);
        assertEquals(SINGLE_CORRECTED, term(explainedRightAfter, s.single()).get("rating").asDouble(), 1e-12);
        assertEquals(1.0, term(explainedRightAfter, s.single()).get("rawRating").asDouble(), 1e-12);
        for (UUID item : List.of(s.a(), s.b())) {
            assertEquals(0.75, term(explainedRightAfter, item).get("rating").asDouble(), 1e-12);
            assertEquals(0.75, term(explainedRightAfter, item).get("rawRating").asDouble(), 1e-12);
        }
        assertEquals(SCORE, task.get("score").asDouble(), 1e-12);
        assertEquals(0.7337681818181818, task.get("score").asDouble(), 1e-12);
        assertEquals(List.of("version", "runId"), fieldNames(explainedRightAfter.get("biasModel")));
        assertEquals("dev-shrink-1", explainedRightAfter.get("biasModel").get("version").asText());
        assertEquals(runId, explainedRightAfter.get("biasModel").get("runId").asLong());

        // The worker sees the corrected score too, and the run it came from.
        JsonNode card = fetch(s.worker().token(), "/api/v1/me/skill-card");
        assertEquals(List.of("formulaVersion", "biasModel", "experimental", "trades"), fieldNames(card));
        assertEquals(explainedRightAfter.get("biasModel"), card.get("biasModel"));
        assertEquals(SCORE, card.get("trades").get(0).get("tasks").get(0).get("score").asDouble(), 1e-12);

        // Later, the same stored rows give the same scores, to the bit.
        assertEquals(explainedRightAfter, explanation(admin.token(), s));
        assertEquals(runId, biasModels.current().runId());

        // Scores read the stored value, not one held from the computation.
        jdbc.update("UPDATE mentor_leniency SET shrunk = 1.0000 WHERE run_id = ? AND mentor_profile_id = ?",
                runId, s.m1().mentorProfileId());
        assertEquals(0.75, term(explanation(admin.token(), s), s.single()).get("rating").asDouble(), 1e-12);
    }

    @Test
    void anEmptyRunBecomesTheCurrentModel() throws Exception {
        Scenario s = scenario();
        BiasModel full = biasModels.recompute(new AuditActor(admin.userId(), "ADMIN"));
        assertEquals(new BigDecimal("0.5714"), full.shrunk(s.m1().mentorProfileId()));
        assertEquals(SINGLE_CORRECTED, term(explanation(admin.token(), s), s.single()).get("rating").asDouble(),
                1e-12);

        // A run whose input had no co-rated item: it has no mentors, and it is the model now.
        BiasModel empty = runs.save(BiasCorrection.compute(List.of()), clock.instant());

        assertTrue(empty.runId() > full.runId());
        BiasModel current = biasModels.current();
        assertEquals(empty, current);
        assertEquals(List.of(), current.mentors());
        assertEquals(0, current.itemsUsed());
        assertEquals("dev-shrink-1 run " + empty.runId(), current.label());
        JsonNode got = read(mvc.perform(asAdmin(get(MODEL))).andExpect(status().isOk()));
        assertEquals(empty.runId(), got.get("runId").asLong());
        assertEquals(0, got.get("mentors").size());
        JsonNode explained = explanation(admin.token(), s);
        assertEquals(1.0, term(explained, s.single()).get("rating").asDouble(), 1e-12, "not the stale model");
        assertEquals(empty.runId(), explained.get("biasModel").get("runId").asLong());
        assertEquals((3 + 2.25 + 2.25 + 1) / 11,
                explained.get("trades").get(0).get("tasks").get(0).get("score").asDouble(), 1e-12);
    }

    @Test
    void withNoRunTheModelIsNoneAndNothingIsCorrected() throws Exception {
        Scenario s = scenario();
        biasModels.recompute(AuditActor.system());
        jdbc.update("DELETE FROM mentor_leniency");
        jdbc.update("DELETE FROM bias_model_runs");

        assertEquals(BiasModel.EMPTY, biasModels.current());
        JsonNode got = read(mvc.perform(asAdmin(get(MODEL))).andExpect(status().isOk()));
        assertTrue(got.get("runId").isNull());
        assertEquals("none", got.get("version").asText());
        assertTrue(got.get("computedAt").isNull());
        assertEquals(0, got.get("itemsUsed").asInt());
        assertEquals(0, got.get("mentors").size());
        JsonNode explained = explanation(admin.token(), s);
        assertEquals("none", explained.get("biasModel").get("version").asText());
        assertTrue(explained.get("biasModel").get("runId").isNull());
        assertEquals(1.0, term(explained, s.single()).get("rating").asDouble(), 1e-12);
    }

    @Test
    void nonAdminCannotSeeTheModel() throws Exception {
        Scenario s = scenario();
        long runsBefore = runCount();

        for (String token : List.of(s.worker().token(), s.m1().token(), fixtures.assessor().token(),
                fixtures.customer().token())) {
            mvc.perform(get(MODEL).header("Authorization", "Bearer " + token)).andExpect(status().isForbidden());
            mvc.perform(post(RECOMPUTE).header("Authorization", "Bearer " + token))
                    .andExpect(status().isForbidden());
            assertEquals(HttpStatus.FORBIDDEN, exchange(token, HttpMethod.GET, MODEL));
            assertEquals(HttpStatus.FORBIDDEN, exchange(token, HttpMethod.POST, RECOMPUTE));
        }
        mvc.perform(get(MODEL)).andExpect(status().isUnauthorized());
        mvc.perform(post(RECOMPUTE)).andExpect(status().isUnauthorized());
        assertEquals(HttpStatus.UNAUTHORIZED, exchange(null, HttpMethod.POST, RECOMPUTE));
        assertEquals(runsBefore, runCount(), "a refused recompute stores nothing");
    }

    @Test
    void recomputeIsAuditedWithTheAdmin() throws Exception {
        JsonNode posted = read(mvc.perform(asAdmin(post(RECOMPUTE))).andExpect(status().isOk()));

        List<AuditEvent> events = auditEvents.findByEntityTypeAndEntityIdOrderByIdAsc(
                "bias_model_run", posted.get("runId").asText());
        assertEquals(1, events.size());
        AuditEvent event = events.get(0);
        assertEquals("BIAS_MODEL_RECOMPUTED", event.getAction());
        assertEquals(admin.userId(), event.getActorUserId());
        assertEquals("ADMIN", event.getActorRole());
        JsonNode details = json.readTree(event.getDetailsJson());
        assertEquals("dev-shrink-1", details.get("modelVersion").asText());
        assertEquals(posted.get("itemsUsed").asInt(), details.get("itemsUsed").asInt());
        assertEquals(posted.get("mentors").size(), details.get("mentors").asInt());
    }

    @Test
    void theNightlyRunIsAuditedAsTheSystem() throws Exception {
        Scenario s = scenario();

        new NightlyBiasModelJob(biasModels).recompute();

        BiasModel current = biasModels.current();
        assertEquals(new BigDecimal("0.5714"), current.shrunk(s.m1().mentorProfileId()));
        List<AuditEvent> events = auditEvents.findByEntityTypeAndEntityIdOrderByIdAsc(
                "bias_model_run", String.valueOf(current.runId()));
        assertEquals(1, events.size());
        assertEquals("BIAS_MODEL_RECOMPUTED", events.get(0).getAction());
        assertNull(events.get(0).getActorUserId());
        assertEquals("SYSTEM", events.get(0).getActorRole());
    }

    // Tests run with app.scheduling.enabled=false, so the nightly job never fires mid-test.
    // The same switch turns off Spring Modulith's moments, which enable scheduling too.
    @Test
    void schedulingIsOffInTests() {
        assertEquals("false", context.getEnvironment().getProperty("app.scheduling.enabled"));
        assertEquals(0, context.getBeanNamesForType(NightlyBiasModelJob.class).length);
        assertEquals(0, context.getBeanNamesForType(ScheduledAnnotationBeanPostProcessor.class).length);
    }

    // The run and its audit event commit together: if the audit write fails, no run is left behind.
    @Test
    void aFailedRecomputeStoresNothing() throws Exception {
        Scenario s = scenario();
        biasModels.recompute(AuditActor.system());
        BiasModel before = biasModels.current();
        long runsBefore = runCount();
        long rowsBefore = jdbc.queryForObject("SELECT COUNT(*) FROM mentor_leniency", Long.class);

        // A worker actor with no id: AuditService refuses it after the run and its rows are written.
        assertThrows(IllegalArgumentException.class,
                () -> biasModels.recompute(new AuditActor(null, "WORKER")));

        assertEquals(runsBefore, runCount());
        assertEquals(rowsBefore, jdbc.queryForObject("SELECT COUNT(*) FROM mentor_leniency", Long.class));
        assertEquals(before, biasModels.current());
        assertEquals(new BigDecimal("0.5714"), biasModels.current().shrunk(s.m1().mentorProfileId()));
    }

    // The POST and the nightly run may overlap: each writes its own run, whole.
    @Test
    void overlappingRecomputesEachStoreAWholeRun() throws Exception {
        Scenario s = scenario();
        CyclicBarrier start = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<BiasModel> first = pool.submit(() -> {
                start.await();
                return biasModels.recompute(AuditActor.system());
            });
            Future<BiasModel> second = pool.submit(() -> {
                start.await();
                return biasModels.recompute(new AuditActor(admin.userId(), "ADMIN"));
            });
            BiasModel one = first.get(30, TimeUnit.SECONDS);
            BiasModel two = second.get(30, TimeUnit.SECONDS);

            assertNotEquals(one.runId(), two.runId());
            for (BiasModel run : List.of(one, two)) {
                assertEquals(run.mentors().size(), jdbc.queryForObject(
                        "SELECT COUNT(*) FROM mentor_leniency WHERE run_id = ?", Integer.class, run.runId()));
                assertEquals(new BigDecimal("0.5714"), run.shrunk(s.m1().mentorProfileId()));
            }
            assertEquals(Math.max(one.runId(), two.runId()), biasModels.current().runId());
            List<MentorLeniency> ours = biasModels.current().mentors().stream()
                    .filter(m -> m.mentorProfileId().equals(s.m1().mentorProfileId())
                            || m.mentorProfileId().equals(s.m2().mentorProfileId()))
                    .toList();
            assertEquals(2, ours.size());
        } finally {
            pool.shutdownNow();
        }
    }

    private long runCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM bias_model_runs", Long.class);
    }

    private UUID submit(TestWorker worker, TaskRef task) throws Exception {
        return flows.submit(worker.token(), null, task.taskId(), DEVICE_TIME);
    }

    private void approve(TestStaff mentor, UUID evidenceId, int rating) throws Exception {
        flows.assess(mentor.token(), evidenceId, Map.of("decision", "APPROVED", "rating", rating, "confidence", 5))
                .andExpect(status().isCreated());
    }

    private MockHttpServletRequestBuilder asAdmin(MockHttpServletRequestBuilder request) {
        return request.header("Authorization", "Bearer " + admin.token());
    }

    private JsonNode explanation(String token, Scenario s) throws Exception {
        return fetch(token, "/api/v1/workers/" + s.worker().workerListingId() + "/competency");
    }

    private JsonNode fetch(String token, String url) throws Exception {
        return read(mvc.perform(get(url).header("Authorization", "Bearer " + token)).andExpect(status().isOk()));
    }

    // Decimals as written, so that 2.0000 stays 2.0000.
    private JsonNode read(org.springframework.test.web.servlet.ResultActions result) throws Exception {
        return json.copy().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                .setNodeFactory(JsonNodeFactory.withExactBigDecimals(true))
                .readTree(result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private static JsonNode term(JsonNode explanation, UUID evidenceId) {
        for (JsonNode term : explanation.get("trades").get(0).get("tasks").get(0).get("terms")) {
            if (term.get("evidenceId").asText().equals(evidenceId.toString())) {
                return term;
            }
        }
        throw new AssertionError("no term for " + evidenceId);
    }

    private static JsonNode mentor(JsonNode model, TestStaff mentor) {
        for (JsonNode row : model.get("mentors")) {
            if (row.get("mentorProfileId").asLong() == mentor.mentorProfileId()) {
                return row;
            }
        }
        throw new AssertionError("no row for mentor " + mentor.mentorProfileId());
    }

    private HttpStatus exchange(String token, HttpMethod method, String url) {
        HttpHeaders headers = new HttpHeaders();
        if (token != null) {
            headers.setBearerAuth(token);
        }
        return HttpStatus.valueOf(http.exchange(url, method, new HttpEntity<>(headers), String.class)
                .getStatusCode().value());
    }

    private static List<String> fieldNames(JsonNode node) {
        List<String> names = new java.util.ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }
}
