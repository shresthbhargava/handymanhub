package com.handymanhub.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.audit.AuditService;
import com.handymanhub.audit.model.AuditEvent;
import com.handymanhub.audit.repository.AuditEventRepository;
import com.handymanhub.identity.ConsentMethod;
import com.handymanhub.identity.ConsentRegistry;
import com.handymanhub.identity.model.Consent;
import com.handymanhub.identity.repository.ConsentRepository;
import com.handymanhub.support.MutableClock;
import com.handymanhub.support.PilotFixtures;
import com.handymanhub.support.PilotFixtures.TestStaff;
import com.handymanhub.support.PilotFixtures.TestWorker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

// The configured version is consent-v1, so a worker who is behind is one whose
// consent row names an older one. ReconsentNewVersionIntegrationTest moves the
// configured version instead.
@AutoConfigureMockMvc
class ReconsentIntegrationTest extends AbstractIntegrationTest {

    private static final String CURRENT = "consent-v1";
    private static final String OLD = "consent-v0";

    @Autowired PilotFixtures fixtures;
    @Autowired MockMvc mvc;
    @Autowired TestRestTemplate http;
    @Autowired ObjectMapper json;
    @Autowired MutableClock clock;
    @Autowired JdbcTemplate jdbc;
    @Autowired ConsentRegistry registry;
    @Autowired AuditEventRepository events;
    @Autowired AuditService audit;
    @Autowired ConsentRepository consents;
    @Autowired PlatformTransactionManager transactionManager;

    private Instant start;

    @BeforeEach
    void setTime() {
        start = Instant.now().truncatedTo(ChronoUnit.MICROS);
        clock.set(start);
    }

    // ── superseding ──────────────────────────────────────────────

    @Test
    void reconsentSupersedesTheOldConsent() throws Exception {
        TestWorker worker = behind();
        Long old = activeIds(worker).get(0);

        Long id = consentId(agree(worker, CURRENT, "en"), 201);

        assertNotEquals(old, id);
        assertEquals(List.of(id), activeIds(worker));
        assertEquals(Optional.of(CURRENT), registry.activeVersion(worker.userId()));
        assertEquals(start, consent(old).getSupersededAt());
        assertNull(consent(old).getWithdrawnAt());
        assertNull(consent(id).getSupersededAt());
        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM consents WHERE id = ?", id);
        assertEquals("en", row.get("LANGUAGE"));
        assertEquals("SELF", row.get("METHOD"));
        assertNull(row.get("WITNESS_USER_ID"));

        AuditEvent event = onlyAuditRow(id);
        assertNull(event.getActorUserId());
        assertEquals(audit.workerPseudonym(worker.userId()), event.getActorPseudonym());
        assertEquals(Map.of("version", CURRENT, "language", "en", "method", "SELF", "supersedes", OLD),
                json.readValue(event.getDetailsJson(), Map.class));
    }

    @Test
    void aRepeatChangesNothing() throws Exception {
        TestWorker worker = behind();
        Long id = consentId(agree(worker, CURRENT, "hi"), 201);
        int rows = rows(worker);

        assertEquals(id, consentId(agree(worker, CURRENT, "en"), 200));

        assertEquals(List.of(id), activeIds(worker));
        assertEquals(rows, rows(worker));
        onlyAuditRow(id);
    }

    @Test
    void anUpToDateWorkerKeepsTheConsentTheyHave() throws Exception {
        TestWorker worker = fixtures.worker(null);
        Long id = activeIds(worker).get(0);

        assertEquals(id, consentId(agree(worker, CURRENT, "hi"), 200));

        assertEquals(1, rows(worker));
    }

    @Test
    void reconsentIsNotOnboarding() throws Exception {
        TestWorker worker = fixtures.worker(null);
        jdbc.update("DELETE FROM consents WHERE worker_user_id = ?", worker.userId());

        agree(worker, CURRENT, "hi").andExpect(result -> assertConflictConsentNeeded(result));
        TestStaff admin = fixtures.admin();
        record(admin, worker, CURRENT, "hi", "WITNESSED", admin.userId())
                .andExpect(result -> assertConflictConsentNeeded(result));

        assertEquals(0, rows(worker));
    }

    @Test
    void aWrongVersionOrLanguageIs400AndChangesNothing() throws Exception {
        TestWorker worker = behind();
        List<Long> before = activeIds(worker);

        for (String version : new String[] {OLD, "consent-v9", null}) {
            assertEquals(400, status(agree(worker, version, "hi")), String.valueOf(version));
        }
        for (String language : new String[] {"fr", null}) {
            assertEquals(400, status(agree(worker, CURRENT, language)), String.valueOf(language));
        }

        assertEquals(before, activeIds(worker));
        assertEquals(1, rows(worker));
    }

    // A row superseded or withdrawn is history, however new it looks.
    @Test
    void aSupersededRowIsNotAnActiveConsent() throws Exception {
        TestWorker worker = fixtures.worker(null);
        jdbc.update("UPDATE consents SET superseded_at = ? WHERE worker_user_id = ?",
                java.sql.Timestamp.from(start), worker.userId());

        assertFalse(registry.hasActiveConsent(worker.userId()));
        assertEquals(Optional.empty(), registry.activeVersion(worker.userId()));
        agree(worker, CURRENT, "hi").andExpect(result -> assertConflictConsentNeeded(result));
        // Onboarding's record sees no active consent either.
        registry.record(worker.userId(), CURRENT, "hi", ConsentMethod.SELF, null);
        assertTrue(registry.hasActiveConsent(worker.userId()));
    }

    // ── staff recording for a worker ─────────────────────────────

    @Test
    void anAdminRecordsAWitnessedReconsent() throws Exception {
        TestWorker worker = behind();
        TestStaff admin = fixtures.admin();
        TestStaff mentor = fixtures.mentor(fixtures.trade().tradeId());

        Long id = consentId(record(admin, worker, CURRENT, "hi", "WITNESSED", mentor.userId()), 201);

        assertEquals(List.of(id), activeIds(worker));
        assertEquals(mentor.userId(), jdbc.queryForObject(
                "SELECT witness_user_id FROM consents WHERE id = ?", Long.class, id));
        // The witness attests; the admin who keyed it in is recorded too.
        List<AuditEvent> rows = auditRows(id);
        assertEquals(List.of("CONSENT_RECORDED", "CONSENT_RECORDED_FOR_WORKER"),
                rows.stream().map(AuditEvent::getAction).toList());
        assertEquals(mentor.userId(), rows.get(0).getActorUserId());
        assertEquals("MENTOR", rows.get(0).getActorRole());
        assertEquals(admin.userId(), rows.get(1).getActorUserId());
        assertEquals("ADMIN", rows.get(1).getActorRole());
        assertEquals(Map.of("version", CURRENT, "witnessUserId", mentor.userId().intValue()),
                json.readValue(rows.get(1).getDetailsJson(), Map.class));
        long audits = auditCount();

        assertEquals(id, consentId(record(admin, worker, CURRENT, "hi", "WITNESSED", admin.userId()), 200));

        assertEquals(audits, auditCount());
    }

    // A worker who can read agrees on their own phone.
    @Test
    void staffCannotRecordASelfConsent() throws Exception {
        TestWorker worker = behind();
        TestStaff admin = fixtures.admin();
        long audits = auditCount();

        for (Long witness : new Long[] {null, admin.userId()}) {
            assertEquals(400, status(record(admin, worker, CURRENT, "hi", "SELF", witness)));
        }

        assertEquals(1, rows(worker));
        assertEquals(audits, auditCount());
    }

    @Test
    void theWitnessRulesAreThoseOfOnboarding() throws Exception {
        TestWorker worker = behind();
        TestStaff admin = fixtures.admin();
        Long assessor = fixtures.assessor().userId();
        Long customer = fixtures.customer().userId();

        refused("A witnessed consent needs a witness", admin, worker, "WITNESSED", null);
        refused("The witness cannot be the worker", admin, worker, "WITNESSED", worker.userId());
        refused("The witness must be an admin or a mentor", admin, worker, "WITNESSED", assessor);
        refused("The witness must be an admin or a mentor", admin, worker, "WITNESSED", customer);
        refused("Unknown witness", admin, worker, "WITNESSED", Long.MAX_VALUE);
        assertEquals(400, status(record(admin, worker, CURRENT, "hi", "SHOUTED", null)));
        assertEquals(400, status(record(admin, worker, CURRENT, "hi", null, null)));

        assertEquals(1, rows(worker));
    }

    @Test
    void onlyAnAdminRecordsForAWorkerAndOnlyAWorkerAgreesForThemselves() throws Exception {
        TestWorker worker = behind();
        TestStaff admin = fixtures.admin();
        TestStaff mentor = fixtures.mentor(fixtures.trade().tradeId());
        TestStaff assessor = fixtures.assessor();

        for (String token : List.of(worker.token(), mentor.token(), assessor.token())) {
            assertEquals(403, status(record(token, worker.workerProfileId(), CURRENT, "hi", "WITNESSED",
                    mentor.userId())));
        }
        for (String token : List.of(admin.token(), mentor.token(), assessor.token())) {
            assertEquals(403, status(as(token, get("/api/v1/me/consent"))));
            assertEquals(403, status(as(token, post("/api/v1/me/consent")
                    .contentType(MediaType.APPLICATION_JSON).content(body(CURRENT, "hi")))));
        }
        assertEquals(401, status(mvc.perform(get("/api/v1/me/consent"))));
        assertEquals(404, status(record(admin.token(), Long.MAX_VALUE, CURRENT, "hi", "WITNESSED", admin.userId())));
        assertEquals(1, rows(worker));
    }

    // ── reading where a worker stands ────────────────────────────

    @Test
    void myConsentSaysWhetherItIsUpToDate() throws Exception {
        TestWorker worker = behind();

        assertEquals(Map.of("activeVersion", OLD, "currentVersion", CURRENT, "upToDate", false), myConsent(worker));

        agree(worker, CURRENT, "hi");

        assertEquals(Map.of("activeVersion", CURRENT, "currentVersion", CURRENT, "upToDate", true),
                myConsent(worker));
    }

    @Test
    void onlyAnAdminSeesEachWorkersVersionInTheList() throws Exception {
        TestWorker worker = behind();
        TestWorker upToDate = fixtures.worker(null);
        TestStaff mentor = fixtures.mentor(fixtures.trade().tradeId());

        JsonNode asAdmin = workerList(fixtures.admin().token());
        assertEquals(OLD, entry(asAdmin, worker).path("activeVersion").asText());
        assertEquals(CURRENT, entry(asAdmin, upToDate).path("activeVersion").asText());

        for (String token : List.of(mentor.token(), fixtures.assessor().token())) {
            assertFalse(entry(workerList(token), worker).has("activeVersion"));
        }
    }

    @Test
    void myConsentWithoutAnActiveConsentNamesNoVersion() throws Exception {
        TestWorker worker = fixtures.worker(null);
        jdbc.update("DELETE FROM consents WHERE worker_user_id = ?", worker.userId());

        Map<String, Object> expected = new HashMap<>();
        expected.put("activeVersion", null);
        expected.put("currentVersion", CURRENT);
        expected.put("upToDate", false);
        assertEquals(expected, myConsent(worker));
    }

    @Test
    void theWorkerListShowsTheNewestActiveVersionPastSupersededRows() throws Exception {
        TestWorker worker = behind();
        consentId(agree(worker, CURRENT, "hi"), 201);
        // History that looks newer than the active row.
        consents.saveAndFlush(new Consent(worker.userId(), "consent-gone", "hi", ConsentMethod.SELF, null,
                start.plusSeconds(3600)));
        jdbc.update("UPDATE consents SET superseded_at = ? WHERE worker_user_id = ? AND version = 'consent-gone'",
                java.sql.Timestamp.from(start), worker.userId());

        assertEquals(CURRENT, entry(workerList(fixtures.admin().token()), worker).path("activeVersion").asText());
    }

    // ── withdrawal ───────────────────────────────────────────────

    @Test
    void aReconsentIsNotAWithdrawal() throws Exception {
        TestWorker worker = behind();
        long before = withdrawals();

        consentId(agree(worker, CURRENT, "hi"), 201);

        assertEquals(before, withdrawals());
    }

    @Test
    void withdrawingAfterAReconsentLeavesNoActiveConsent() throws Exception {
        TestWorker worker = behind();
        Long old = activeIds(worker).get(0);
        Long id = consentId(agree(worker, CURRENT, "hi"), 201);
        long before = withdrawals();

        assertEquals(204, status(withdraw(fixtures.admin(), worker)));

        assertFalse(registry.hasActiveConsent(worker.userId()));
        assertEquals(List.of(), activeIds(worker));
        assertNotNull(consent(id).getWithdrawnAt());
        assertNull(consent(old).getWithdrawnAt());
        assertNotNull(consent(old).getSupersededAt());
        assertEquals(before + 1, withdrawals());
    }

    // The withdrawal holds the worker's lock: the re-consent waits, then finds
    // nothing to supersede.
    @Test
    void aReconsentWaitingForAWithdrawalIs409() throws Exception {
        TestWorker worker = behind();
        TestStaff admin = fixtures.admin();

        int status = secondWaitsForFirst(
                () -> status(withdraw(admin, worker)),
                () -> status(record(admin, worker, CURRENT, "hi", "WITNESSED", admin.userId())),
                204);

        assertEquals(409, status);
        assertEquals(List.of(), activeIds(worker));
        assertEquals(1, rows(worker));
    }

    // The re-consent holds the lock: the withdrawal waits, then ends the new row.
    @Test
    void aWithdrawalWaitingForAReconsentEndsTheNewConsent() throws Exception {
        TestWorker worker = behind();
        TestStaff admin = fixtures.admin();

        int status = secondWaitsForFirst(
                () -> status(agree(worker, CURRENT, "hi")),
                () -> status(withdraw(admin, worker)),
                201);

        assertEquals(204, status);
        assertEquals(List.of(), activeIds(worker));
        assertEquals(2, rows(worker));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM consents WHERE worker_user_id = ? "
                + "AND withdrawn_at IS NOT NULL", Integer.class, worker.userId()));
    }

    // Unordered, over real HTTP: whichever wins, nothing stays active and nothing is a 500.
    @Test
    void racingReconsentAndWithdrawalNeverLeavesAnActiveConsent() throws Exception {
        TestStaff admin = fixtures.admin();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 10; round++) {
                TestWorker worker = behind();
                CyclicBarrier go = new CyclicBarrier(2);
                CompletableFuture<Integer> agreed = CompletableFuture.supplyAsync(() -> exchange(go,
                        "/api/v1/me/consent", worker.token(), body(CURRENT, "hi")), pool);
                CompletableFuture<Integer> withdrawn = CompletableFuture.supplyAsync(() -> exchange(go,
                        "/api/v1/admin/workers/" + worker.workerProfileId() + "/consent-withdrawal",
                        admin.token(), null), pool);

                assertEquals(204, withdrawn.get(30, TimeUnit.SECONDS), "round " + round);
                int status = agreed.get(30, TimeUnit.SECONDS);
                // 401 once the account is erased, before the request is authenticated.
                assertTrue(List.of(201, 401, 409).contains(status), "round " + round + ": " + status);
                assertEquals(List.of(), activeIds(worker), "round " + round);
            }
        } finally {
            pool.shutdown();
        }
    }

    // ── helpers ──────────────────────────────────────────────────

    private TestWorker behind() {
        TestWorker worker = fixtures.worker(null);
        jdbc.update("UPDATE consents SET version = ? WHERE worker_user_id = ?", OLD, worker.userId());
        return worker;
    }

    /**
     * Runs first in a transaction held open while second runs on another thread,
     * checks that second is still waiting, commits, and returns second's status.
     */
    private int secondWaitsForFirst(Callable<Integer> first, Callable<Integer> second, int firstStatus)
            throws Exception {
        TransactionTemplate held = new TransactionTemplate(transactionManager);
        held.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            CompletableFuture<Integer> waiting = held.execute(tx -> {
                assertEquals(firstStatus, call(first));
                CompletableFuture<Integer> other = CompletableFuture.supplyAsync(() -> call(second), pool);
                // Shorter than H2's lock timeout.
                assertThrows(TimeoutException.class, () -> other.get(500, TimeUnit.MILLISECONDS));
                return other;
            });
            return waiting.get(30, TimeUnit.SECONDS);
        } finally {
            pool.shutdown();
        }
    }

    private static <T> T call(Callable<T> task) {
        try {
            return task.call();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private int exchange(CyclicBarrier go, String path, String token, String body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        try {
            go.await(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        return http.exchange(path, HttpMethod.POST, new HttpEntity<>(body, headers), String.class)
                .getStatusCode().value();
    }

    private ResultActions as(String token,
                             org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request)
            throws Exception {
        return mvc.perform(request.header("Authorization", "Bearer " + token));
    }

    private ResultActions agree(TestWorker worker, String version, String language) throws Exception {
        return as(worker.token(), post("/api/v1/me/consent")
                .contentType(MediaType.APPLICATION_JSON).content(body(version, language)));
    }

    private ResultActions record(TestStaff admin, TestWorker worker, String version, String language,
                                 String method, Long witness) throws Exception {
        return record(admin.token(), worker.workerProfileId(), version, language, method, witness);
    }

    private ResultActions record(String token, Long workerProfileId, String version, String language,
                                 String method, Long witness) throws Exception {
        Map<String, Object> request = new HashMap<>();
        request.put("version", version);
        request.put("language", language);
        request.put("method", method);
        request.put("witnessUserId", witness);
        return as(token, post("/api/v1/admin/workers/" + workerProfileId + "/consent")
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request)));
    }

    private ResultActions withdraw(TestStaff admin, TestWorker worker) throws Exception {
        return as(admin.token(), post("/api/v1/admin/workers/" + worker.workerProfileId() + "/consent-withdrawal"));
    }

    private String body(String version, String language) {
        Map<String, Object> request = new HashMap<>();
        request.put("version", version);
        request.put("language", language);
        return call(() -> json.writeValueAsString(request));
    }

    private void refused(String message, TestStaff admin, TestWorker worker, String method, Long witness)
            throws Exception {
        MvcResult result = record(admin, worker, CURRENT, "hi", method, witness).andReturn();
        assertEquals(400, result.getResponse().getStatus(), message);
        assertEquals(message, json.readTree(result.getResponse().getContentAsString()).path("message").asText());
    }

    private void assertConflictConsentNeeded(MvcResult result) throws Exception {
        assertEquals(409, result.getResponse().getStatus());
        assertEquals("consentNeeded",
                json.readTree(result.getResponse().getContentAsString()).path("message").asText());
    }

    private static int status(ResultActions result) {
        return result.andReturn().getResponse().getStatus();
    }

    private Long consentId(ResultActions result, int expected) throws Exception {
        MvcResult response = result.andReturn();
        assertEquals(expected, response.getResponse().getStatus(), response.getResponse().getContentAsString());
        return json.readTree(response.getResponse().getContentAsString()).path("consentId").asLong();
    }

    private Map<?, ?> myConsent(TestWorker worker) throws Exception {
        MvcResult result = as(worker.token(), get("/api/v1/me/consent")).andReturn();
        assertEquals(200, result.getResponse().getStatus());
        return json.readValue(result.getResponse().getContentAsString(), Map.class);
    }

    private JsonNode workerList(String token) throws Exception {
        return json.readTree(as(token, get("/api/v1/pilot/workers")).andReturn().getResponse().getContentAsString());
    }

    private static JsonNode entry(JsonNode list, TestWorker worker) {
        for (JsonNode entry : list) {
            if (entry.path("workerProfileId").asLong() == worker.workerProfileId()) return entry;
        }
        return fail("Worker not listed");
    }

    private List<Long> activeIds(TestWorker worker) {
        return jdbc.queryForList("SELECT id FROM consents WHERE worker_user_id = ? "
                + "AND withdrawn_at IS NULL AND superseded_at IS NULL ORDER BY id", Long.class, worker.userId());
    }

    private int rows(TestWorker worker) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM consents WHERE worker_user_id = ?",
                Integer.class, worker.userId());
    }

    private long withdrawals() {
        return registry.withdrawalsBetween(Instant.EPOCH, Instant.parse("2999-01-01T00:00:00Z"));
    }

    private List<AuditEvent> auditRows(Long consentId) {
        return events.findByEntityTypeAndEntityIdOrderByIdAsc("consent", String.valueOf(consentId));
    }

    private AuditEvent onlyAuditRow(Long consentId) {
        List<AuditEvent> found = auditRows(consentId);
        assertEquals(1, found.size());
        assertEquals("CONSENT_RECORDED", found.get(0).getAction());
        return found.get(0);
    }

    private int auditCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM audit_events", Integer.class);
    }

    private Consent consent(Long id) {
        return consents.findById(id).orElseThrow();
    }
}
