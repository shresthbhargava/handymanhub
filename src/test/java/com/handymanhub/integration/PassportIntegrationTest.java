package com.handymanhub.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.evidence.media.MediaStore;
import com.handymanhub.audit.AuditService;
import com.handymanhub.identity.AccountErasure;
import com.handymanhub.identity.User;
import com.handymanhub.identity.UserDirectory;
import com.handymanhub.passport.service.PassportName;
import com.handymanhub.passport.service.PassportService;
import com.handymanhub.pilot.service.ConsentWithdrawalService;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;
import com.handymanhub.identity.ConsentRegistry;
import com.handymanhub.passport.token.PassportKey;
import com.handymanhub.passport.token.PassportKeys;
import com.handymanhub.passport.token.PassportVerifier;
import com.handymanhub.passport.token.PassportVerifier.Verdict;
import com.handymanhub.passport.token.PassportVerifier.Verification;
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
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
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
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// The skill passport (spec 5.5, counts only): issuing, status, keys, revoking.
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class PassportIntegrationTest extends AbstractIntegrationTest {

    private static final String ISSUE = "/api/v1/me/passport";
    private static final String REVOKE = "/api/v1/me/passport/revoke";
    private static final String STATUS = "/api/v1/passport/status";
    private static final String KEYS = "/api/v1/passport/keys";
    private static final String DEVICE_TIME = "2001-02-03T04:05:06Z";
    private static final byte[] SPKI_PREFIX = HexFormat.of().parseHex("302a300506032b6570032100");

    @Autowired PilotFixtures fixtures;
    @Autowired MediaStore store;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired TestRestTemplate http;
    @Autowired ObjectMapper json;
    @Autowired MutableClock clock;
    @Autowired ControllableSampler sampler;
    @Autowired ConsentRegistry consents;
    @Autowired AccountErasure accounts;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired AuditService auditService;
    @Autowired LoggingSystem loggingSystem;
    @Autowired PassportService passportService;
    @Autowired ConsentWithdrawalService withdrawals;
    @Autowired UserDirectory users;

    private EvidenceFlows flows;
    private TradeRef trade;
    private TaskRef task;
    private TestStaff mentor;

    @BeforeEach
    void setUp() {
        clock.set(Instant.now().truncatedTo(ChronoUnit.MICROS));
        sampler.set(false);
        flows = new EvidenceFlows(mvc, json, store);
        trade = fixtures.trade();
        task = fixtures.task(trade.tradeId(), 3, false);
        mentor = fixtures.mentor(trade.tradeId());
    }

    // ── issuing ──────────────────────────────────────────────────

    @Test
    void aWorkerIssuesAPassportThatVerifiesWithThePublishedKeys() throws Exception {
        TestWorker worker = workerWithEvidence(2);
        long audits = audits("PASSPORT_ISSUED");

        JsonNode issued = issued(worker, "FULL");

        String token = issued.get("token").asText();
        String pid = issued.get("pid").asText();
        Verification checked = PassportVerifier.verify(token, publishedKeys(), clock.instant());
        assertEquals(Verdict.GENUINE, checked.verdict());
        assertEquals(1, checked.payload().v());
        assertEquals(pid, checked.payload().pid());
        assertEquals(22, pid.length());
        assertEquals(16, Base64.getUrlDecoder().decode(pid).length);
        assertEquals("Test Worker", checked.payload().name());
        assertEquals(1, checked.payload().trades().size());
        assertEquals(trade.code(), checked.payload().trades().get(0).trade());
        assertEquals(2, checked.payload().trades().get(0).items());
        assertEquals(1, checked.payload().trades().get(0).mentors());
        assertEquals(Duration.ofDays(90).toSeconds(), checked.payload().exp() - checked.payload().iat());
        // The issue day only: 00:00 Asia/Kolkata.
        assertEquals(PassportService.issueDay(clock.instant()).getEpochSecond(), checked.payload().iat());
        assertEquals(Instant.ofEpochSecond(checked.payload().exp()), Instant.parse(issued.get("expiresAt").asText()));

        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM passports WHERE pid = ?", pid);
        assertEquals(worker.workerProfileId(), ((Number) row.get("WORKER_PROFILE_ID")).longValue());
        assertEquals(List.of("PID", "WORKER_PROFILE_ID", "KID", "ISSUED_AT", "EXPIRES_AT", "ENDED_AT", "END_REASON")
                .stream().sorted().toList(),
                // H2 reports column names upper case, MySQL lower case; the lookups below are
                // case-insensitive already (queryForMap returns a LinkedCaseInsensitiveMap).
                row.keySet().stream().map(k -> k.toUpperCase(java.util.Locale.ROOT)).sorted().toList());
        assertEquals(checked.payload().pid(), row.get("PID"));
        assertEquals(publishedKeys().get(0).kid(), row.get("KID"));
        assertEquals(audits + 1, audits("PASSPORT_ISSUED"));
        // By the system, with counts only: its time is the token's iat, so a row
        // naming the worker would link a passport someone was shown to them.
        assertAnonymous(latestAudit("PASSPORT_ISSUED"), worker, pid);
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM audit_events WHERE entity_id = ? "
                + "OR details_json LIKE ?", Integer.class, pid, "%" + pid + "%"));
        assertEquals("current", statusOf(pid));
    }

    // An exact iat could be matched to the PASSPORT_ISSUED audit row's time, and
    // from there to the worker's rows near it: the passport carries the day only.
    @Test
    void theIssueTimeIsMidnightInIndiaOnTheIssueDay() throws Exception {
        TestWorker worker = workerWithEvidence(1);
        Instant midnight = Instant.parse("2027-01-14T18:30:00Z"); // 2027-01-15 00:00 IST

        clock.set(Instant.parse("2027-01-15T09:00:00+05:30"));
        JsonNode morning = issued(worker, "FULL");
        clock.set(Instant.parse("2027-01-15T17:00:00+05:30"));
        JsonNode evening = issued(worker, "FULL");

        for (JsonNode issued : List.of(morning, evening)) {
            JsonNode payload = payload(issued);
            assertEquals(midnight.getEpochSecond(), payload.get("iat").asLong());
            assertEquals(midnight.plus(Duration.ofDays(90)).getEpochSecond(), payload.get("exp").asLong());
            assertEquals(midnight.plus(Duration.ofDays(90)), Instant.parse(issued.get("expiresAt").asText()));
            assertEquals(java.sql.Timestamp.from(midnight), jdbc.queryForObject(
                    "SELECT issued_at FROM passports WHERE pid = ?", java.sql.Timestamp.class,
                    issued.get("pid").asText()));
        }
        assertEquals("not_current", statusOf(morning.get("pid").asText()));
        assertEquals("current", statusOf(evening.get("pid").asText()));
        // 23:59 IST is still that day; 00:00 the next one.
        clock.set(Instant.parse("2027-01-15T23:59:59+05:30"));
        assertEquals(midnight.getEpochSecond(), payload(issued(worker, "FULL")).get("iat").asLong());
        clock.set(Instant.parse("2027-01-16T00:00:00+05:30"));
        assertEquals(midnight.plus(Duration.ofDays(1)).getEpochSecond(),
                payload(issued(worker, "FULL")).get("iat").asLong());
    }

    // Counts and a name: no phone, no internal ids, no practical-test fields.
    @Test
    void thePayloadHoldsOnlyTheNameAndCounts() throws Exception {
        TestWorker worker = workerWithEvidence(1);
        TestStaff assessor = fixtures.assessor();
        mvc.perform(post("/api/v1/pilot/practical-tests")
                        .header("Authorization", "Bearer " + assessor.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("workerProfileId", worker.workerProfileId(),
                                "taskId", task.taskId(), "listId", fixtures.listFor(task.taskId()),
                                "score", 91, "conductedAt", clock.instant().toString(),
                                "notes", "secret note"))))
                .andExpect(status().isCreated());

        String payload = payloadJson(issued(worker, "FULL").get("token").asText());

        JsonNode node = json.readTree(payload);
        // The exact fields, so nothing else (phone, ids, score, level, district) is there.
        assertEquals(List.of("v", "pid", "name", "trades", "iat", "exp"), fieldNames(node));
        assertEquals(1, node.get("trades").size());
        JsonNode only = node.get("trades").get(0);
        assertEquals(List.of("trade", "items", "mentors"), fieldNames(only));
        assertEquals(1, only.get("items").intValue());
        assertEquals(1, only.get("mentors").intValue());
        assertEquals("Test Worker", node.get("name").textValue());
        // No value anywhere is the practical test's score or note, or the phone.
        // (Compared as values: "91" can turn up inside a pid, code or timestamp.)
        for (JsonNode value : values(node)) {
            assertFalse(value.isNumber() && value.asLong() == 91, payload);
            assertFalse(value.isTextual() && List.of("91", "secret note", worker.phone()).contains(value.textValue()),
                    payload);
        }
    }

    @Test
    void theWorkerMayShowTheFirstNameOnly() throws Exception {
        TestWorker worker = workerWithEvidence(1);
        jdbc.update("UPDATE users SET name = ? WHERE id = ?", "सुनीता देवी", worker.userId());

        assertEquals("सुनीता देवी", payload(issued(worker, "FULL")).get("name").asText());
        assertEquals("सुनीता", payload(issued(worker, "FIRST")).get("name").asText());
    }

    @Test
    void aNameThatCouldDisplayAsSomethingElseIsRefused() throws Exception {
        TestWorker worker = workerWithEvidence(1);
        jdbc.update("UPDATE users SET name = ? WHERE id = ?", "Ram\u202eKumar", worker.userId());

        issue(worker.token(), "FULL").andExpect(status().isBadRequest());
        issue(worker.token(), "SOMEONE ELSE").andExpect(status().isBadRequest());
        mvc.perform(post(ISSUE).header("Authorization", "Bearer " + worker.token())
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isBadRequest());
        assertEquals(0, passportRows(worker));
    }

    // Owner decision, 2026-12-30: a safety-capped trade is left off.
    @Test
    void safetyCappedTradesAndTradesWithNothingCountedAreLeftOff() throws Exception {
        TestWorker worker = workerWithEvidence(1);
        TradeRef capped = fixtures.trade();
        TaskRef dangerous = fixtures.task(capped.tradeId(), 3, true);
        TestStaff cappedMentor = fixtures.mentor(capped.tradeId());
        approve(cappedMentor, flows.submit(worker.token(), null, dangerous.taskId(), DEVICE_TIME), 1);
        TradeRef rejected = fixtures.trade();
        TaskRef plain = fixtures.task(rejected.tradeId(), 2, false);
        TestStaff rejecting = fixtures.mentor(rejected.tradeId());
        flows.assess(rejecting.token(), flows.submit(worker.token(), null, plain.taskId(), DEVICE_TIME),
                Map.of("decision", "REJECTED", "confidence", 4, "comment", "redo")).andExpect(status().isCreated());

        JsonNode trades = payload(issued(worker, "FULL")).get("trades");

        assertEquals(1, trades.size());
        assertEquals(trade.code(), trades.get(0).get("trade").asText());
    }

    @Test
    void withNoTradeToShowIssuingIsAConflict() throws Exception {
        TestWorker nothing = fixtures.worker(null);
        issue(nothing.token(), "FULL").andExpect(status().isConflict());

        TestWorker onlyCapped = fixtures.worker(null);
        TaskRef dangerous = fixtures.task(trade.tradeId(), 3, true);
        approve(mentor, flows.submit(onlyCapped.token(), null, dangerous.taskId(), DEVICE_TIME), 1);
        issue(onlyCapped.token(), "FULL").andExpect(status().isConflict());

        assertEquals(0, passportRows(nothing) + passportRows(onlyCapped));
    }

    @Test
    void reissuingSupersedesTheEarlierPassport() throws Exception {
        TestWorker worker = workerWithEvidence(1);
        String first = issued(worker, "FULL").get("pid").asText();

        String second = issued(worker, "FIRST").get("pid").asText();

        assertNotEquals(first, second);
        assertEquals("not_current", statusOf(first));
        assertEquals("current", statusOf(second));
        assertEquals("SUPERSEDED", jdbc.queryForObject("SELECT end_reason FROM passports WHERE pid = ?",
                String.class, first));
    }

    @Test
    void aWorkerWithoutActiveConsentCannotIssue() throws Exception {
        TestWorker worker = workerWithEvidence(1);
        jdbc.update("UPDATE consents SET withdrawn_at = ? WHERE worker_user_id = ?",
                java.sql.Timestamp.from(clock.instant()), worker.userId());

        issue(worker.token(), "FULL").andExpect(status().isForbidden());
        assertEquals(0, passportRows(worker));
    }

    // application-test.yml lists consent-v1, which the fixtures' workers hold.
    @Test
    void aListedVersionIssuesAsBefore() throws Exception {
        TestWorker worker = workerWithEvidence(1);

        String pid = issued(worker, "FULL").get("pid").asText();

        assertEquals("current", statusOf(pid));
        assertEquals(1, passportRows(worker));
    }

    // A list with versions in it is not enough: the worker's own must be one.
    @Test
    void aVersionOtherThanTheListedOnesCannotIssue() throws Exception {
        TestWorker worker = workerWithEvidence(1);
        jdbc.update("UPDATE consents SET version = 'consent-v0' WHERE worker_user_id = ?", worker.userId());

        issue(worker.token(), "FULL").andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("consentDoesNotCoverPassports"));
        assertEquals(0, passportRows(worker));
    }

    // ── status ───────────────────────────────────────────────────

    @Test
    void statusSaysOnlyCurrentOrNotCurrent() throws Exception {
        TestWorker worker = workerWithEvidence(1);
        String pid = issued(worker, "FULL").get("pid").asText();
        long audited = jdbc.queryForObject("SELECT COUNT(*) FROM audit_events", Long.class);

        for (String body : List.of("{\"pid\":\"" + pid + "\"}")) {
            mvc.perform(post(STATUS).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(content("{\"status\":\"current\"}"));
        }
        // Unknown, malformed or missing: the same answer.
        for (String body : List.of("{\"pid\":\"AAAAAAAAAAAAAAAAAAAAAA\"}", "{\"pid\":\"short\"}", "{\"pid\":null}",
                "{}", "{\"pid\":7}", "not json " + pid, "[]")) {
            mvc.perform(post(STATUS).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isOk())
                    .andExpect(content("{\"status\":\"not_current\"}"));
        }
        assertEquals(audited, jdbc.queryForObject("SELECT COUNT(*) FROM audit_events", Long.class));
    }

    // Not even the SQL log (its parameters are "?") or an error log names a pid
    // someone asked about.
    @Test
    void statusIsNotLogged(CapturedOutput output) throws Exception {
        TestWorker worker = workerWithEvidence(1);
        String pid = issued(worker, "FULL").get("pid").asText();
        String unknown = "ZzZzZzZzZzZzZzZzZzZzZz";
        // So that a debug or trace line in the module would be caught too.
        loggingSystem.setLogLevel("com.handymanhub.passport", LogLevel.TRACE);
        try {
            assertEquals("current", statusOf(pid));
            assertEquals("not_current", statusOf(unknown));
            mvc.perform(post(STATUS).contentType(MediaType.APPLICATION_JSON).content(unknown + " not json"))
                    .andExpect(status().isOk());
        } finally {
            loggingSystem.setLogLevel("com.handymanhub.passport", null);
        }

        assertFalse(output.getAll().contains(pid));
        assertFalse(output.getAll().contains(unknown));
    }

    // The other direction: an issue holds the worker's lock, and the withdrawal
    // waits for it; once it gets it, the new passport is revoked with the rest.
    @Test
    void aWithdrawalWaitsForAnIssueInProgressAndRevokesIt() throws Exception {
        TestWorker worker = workerWithEvidence(1);
        User workerUser = users.byIds(List.of(worker.userId())).get(worker.userId());
        User admin = users.byIds(List.of(fixtures.admin().userId())).values().iterator().next();
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            TransactionTemplate issuing = new TransactionTemplate(transactionManager);
            issuing.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
            CompletableFuture<Void> withdrawal = new CompletableFuture<>();
            String pid = issuing.execute(tx -> {
                String issuedPid = passportService.issue(workerUser, PassportName.Form.FULL).pid();
                withdrawal.completeAsync(() -> {
                    withdrawals.withdraw(admin, worker.workerProfileId());
                    return null;
                }, pool);
                assertThrows(TimeoutException.class, () -> withdrawal.get(500, TimeUnit.MILLISECONDS),
                        "the withdrawal did not wait for the issue's lock");
                return issuedPid;
            });
            withdrawal.get(20, TimeUnit.SECONDS);

            assertEquals("not_current", statusOf(pid));
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM passports WHERE pid = ?", Integer.class, pid));
            assertEquals(0, passportRows(worker));
        } finally {
            pool.shutdownNow();
        }
    }

    // pid is base64url, so case matters. On MySQL a case-insensitive collation
    // would read this as the issued passport and refuse it as a duplicate key
    // (CI's MySQL job runs this against V27).
    @Test
    void aPidDifferingOnlyInCaseIsAnotherPid() throws Exception {
        TestWorker worker = workerWithEvidence(1);
        String pid = issued(worker, "FULL").get("pid").asText();
        String flipped = flipCase(pid);
        assertNotEquals(pid, flipped);

        assertEquals("not_current", statusOf(flipped));
        assertEquals("current", statusOf(pid));
        jdbc.update("INSERT INTO passports (pid, worker_profile_id, kid, issued_at, expires_at) "
                        + "VALUES (?, NULL, ?, ?, ?)", flipped, flipCase(publishedKeys().get(0).kid()),
                java.sql.Timestamp.from(clock.instant()), java.sql.Timestamp.from(clock.instant().plusSeconds(60)));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM passports WHERE pid = ?", Integer.class, pid));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM passports WHERE pid = ?", Integer.class, flipped));
    }

    private static String flipCase(String value) {
        StringBuilder out = new StringBuilder(value);
        for (int i = 0; i < out.length(); i++) {
            char c = out.charAt(i);
            if (Character.isLetter(c)) {
                out.setCharAt(i, Character.isUpperCase(c) ? Character.toLowerCase(c) : Character.toUpperCase(c));
                return out.toString();
            }
        }
        return value;
    }

    @Test
    void anExpiredPassportIsNotCurrent() throws Exception {
        TestWorker worker = workerWithEvidence(1);
        String pid = issued(worker, "FULL").get("pid").asText();
        Instant issuedAt = PassportService.issueDay(clock.instant());

        clock.set(issuedAt.plus(Duration.ofDays(90)).minusSeconds(2));
        assertEquals("current", statusOf(pid));
        clock.set(issuedAt.plus(Duration.ofDays(90)));
        assertEquals("not_current", statusOf(pid));
    }

    // ── revoking ─────────────────────────────────────────────────

    @Test
    void theWorkerCanRevokeTheirPassports() throws Exception {
        TestWorker worker = workerWithEvidence(1);
        String pid = issued(worker, "FULL").get("pid").asText();

        mvc.perform(post(REVOKE).header("Authorization", "Bearer " + worker.token()))
                .andExpect(status().isNoContent());

        assertEquals("not_current", statusOf(pid));
        assertEquals("REVOKED", jdbc.queryForObject("SELECT end_reason FROM passports WHERE pid = ?",
                String.class, pid));
        assertEquals(worker.workerProfileId(), jdbc.queryForObject(
                "SELECT worker_profile_id FROM passports WHERE pid = ?", Long.class, pid));
        // By the system, with a count only, as PASSPORT_ISSUED.
        assertAnonymous(latestAudit("PASSPORT_REVOKED"), worker, pid);
        // Nothing left to revoke: still a 204.
        mvc.perform(post(REVOKE).header("Authorization", "Bearer " + worker.token()))
                .andExpect(status().isNoContent());
    }

    // The rows are deleted, not ended: an ended row's issued_at (the token's
    // iat) and ended_at (next to CONSENT_WITHDRAWN's time) would link a pid
    // someone was shown to the worker. An unknown pid is not current anyway.
    // A lost phone: an admin makes the worker's passports not current.
    @Test
    void anAdminCanRevokeAWorkersPassports() throws Exception {
        TestWorker worker = workerWithEvidence(1);
        String superseded = issued(worker, "FULL").get("pid").asText();
        String current = issued(worker, "FULL").get("pid").asText();
        TestWorker other = workerWithEvidence(1);
        String others = issued(other, "FULL").get("pid").asText();
        TestStaff admin = fixtures.admin();
        long revokes = audits("PASSPORT_REVOKED");

        mvc.perform(post(adminRevoke(worker)).header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isNoContent());

        assertEquals("not_current", statusOf(current));
        assertEquals("not_current", statusOf(superseded));
        assertEquals("current", statusOf(others));
        assertEquals("REVOKED", jdbc.queryForObject("SELECT end_reason FROM passports WHERE pid = ?",
                String.class, current));
        assertEquals("SUPERSEDED", jdbc.queryForObject("SELECT end_reason FROM passports WHERE pid = ?",
                String.class, superseded));
        assertEquals(revokes + 1, audits("PASSPORT_REVOKED"));
        // By the admin, who did it; never the worker, their pseudonym or a pid.
        Map<String, Object> audit = latestAudit("PASSPORT_REVOKED");
        assertEquals("ADMIN", audit.get("actor_role"));
        assertEquals(admin.userId(), ((Number) audit.get("actor_user_id")).longValue());
        assertEquals("passport", audit.get("entity_type"));
        for (Object value : audit.values()) {
            assertFalse(String.valueOf(value).contains(auditService.workerPseudonym(worker.userId())));
            assertFalse(String.valueOf(value).contains(current));
        }
        assertNotEquals(String.valueOf(worker.workerProfileId()), audit.get("entity_id"));
        assertEquals("{\"revoked\":1}", audit.get("details_json"));

        // Nothing left to revoke: still a 204, and no audit row.
        mvc.perform(post(adminRevoke(worker)).header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isNoContent());
        assertEquals(revokes + 1, audits("PASSPORT_REVOKED"));
        // The worker can issue a new one, which is current.
        assertEquals("current", statusOf(issued(worker, "FULL").get("pid").asText()));
    }

    @Test
    void onlyAnAdminRevokesAWorkersPassports() throws Exception {
        TestWorker worker = workerWithEvidence(1);
        String pid = issued(worker, "FULL").get("pid").asText();

        mvc.perform(post(adminRevoke(worker))).andExpect(status().isUnauthorized());
        for (String token : List.of(worker.token(), mentor.token(), fixtures.customer().token(),
                fixtures.assessor().token())) {
            mvc.perform(post(adminRevoke(worker)).header("Authorization", "Bearer " + token))
                    .andExpect(status().isForbidden());
        }
        assertEquals("current", statusOf(pid));
        mvc.perform(post("/api/v1/admin/workers/999999999/passports/revoke")
                        .header("Authorization", "Bearer " + fixtures.admin().token()))
                .andExpect(status().isNotFound());
    }

    @Test
    void withdrawalDeletesEveryPassportOfTheWorker() throws Exception {
        TestWorker worker = workerWithEvidence(1);
        String superseded = issued(worker, "FULL").get("pid").asText();
        String current = issued(worker, "FULL").get("pid").asText();
        TestWorker other = workerWithEvidence(1);
        String others = issued(other, "FULL").get("pid").asText();
        TestStaff admin = fixtures.admin();

        mvc.perform(post("/api/v1/admin/workers/" + worker.workerProfileId() + "/consent-withdrawal")
                .header("Authorization", "Bearer " + admin.token())).andExpect(status().isNoContent());

        assertEquals("not_current", statusOf(superseded));
        assertEquals("not_current", statusOf(current));
        assertEquals(0, passportRows(worker));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM passports WHERE pid IN (?, ?)",
                Integer.class, superseded, current));
        // Another worker's passport is untouched.
        assertEquals("current", statusOf(others));
        // The worker's access token has not expired, but it no longer issues.
        issue(worker.token(), "FULL").andExpect(status().isUnauthorized());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM passports WHERE pid IN (?, ?)",
                Integer.class, superseded, current));
    }

    // The request is authenticated before the withdrawal commits, then waits
    // for the worker's lock; once it gets it, the consent is gone.
    @Test
    void anIssueRacingAWithdrawalIsRefused() throws Exception {
        TestWorker worker = workerWithEvidence(1);

        int answer = duringAWithdrawal(worker, () -> {
            try {
                return issue(worker.token(), "FULL").andReturn().getResponse().getStatus();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });

        assertEquals(403, answer);
        assertEquals(0, passportRows(worker));
    }

    // ── access ───────────────────────────────────────────────────

    @Test
    void keysAreAnyonesAndCachedLong() throws Exception {
        mvc.perform(get(KEYS))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "max-age=86400, public"))
                .andExpect(jsonPath("$.keys[0].kid").value(publishedKeys().get(0).kid()))
                .andExpect(jsonPath("$.keys[0].kty").value("OKP"))
                .andExpect(jsonPath("$.keys[0].crv").value("Ed25519"))
                .andExpect(jsonPath("$.keys[0].x").value("11qYAYKxCrfVS_7TyWQHOg7hcvPapiMlrwIaaPcHURo"));
        mvc.perform(head(KEYS)).andExpect(status().isOk());
    }

    @Test
    void onlyWorkersIssueOrRevoke() throws Exception {
        TestStaff admin = fixtures.admin();
        for (String path : List.of(ISSUE, REVOKE)) {
            mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"FULL\"}"))
                    .andExpect(status().isUnauthorized());
            for (String token : List.of(mentor.token(), admin.token(), fixtures.customer().token(),
                    fixtures.assessor().token())) {
                mvc.perform(post(path).header("Authorization", "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"FULL\"}"))
                        .andExpect(status().isForbidden());
            }
        }
        mvc.perform(get(ISSUE).header("Authorization", "Bearer " + mentor.token())).andExpect(status().isForbidden());
    }

    // Real HTTP, for the filter chain as deployed: anonymous status, keys and
    // HEAD succeed; anonymous issue is a 401, a mentor's a 403.
    @Test
    void overRealHttp() throws Exception {
        TestWorker worker = workerWithEvidence(1);
        HttpHeaders jsonHeaders = new HttpHeaders();
        jsonHeaders.setContentType(MediaType.APPLICATION_JSON);

        ResponseEntity<String> issuedOverHttp = http.exchange(ISSUE, HttpMethod.POST,
                new HttpEntity<>("{\"name\":\"FULL\"}", bearer(worker.token())), String.class);
        assertEquals(HttpStatus.CREATED, issuedOverHttp.getStatusCode());
        String pid = json.readTree(issuedOverHttp.getBody()).get("pid").asText();
        ResponseEntity<String> anonymousStatus = http.exchange(STATUS, HttpMethod.POST,
                new HttpEntity<>("{\"pid\":\"" + pid + "\"}", jsonHeaders), String.class);
        assertEquals(HttpStatus.OK, anonymousStatus.getStatusCode());
        assertEquals("{\"status\":\"current\"}", anonymousStatus.getBody());
        assertEquals(HttpStatus.OK, http.getForEntity(KEYS, String.class).getStatusCode());
        assertEquals(HttpStatus.OK, http.exchange(KEYS, HttpMethod.HEAD, null, String.class).getStatusCode());
        assertEquals(HttpStatus.UNAUTHORIZED, http.exchange(ISSUE, HttpMethod.POST,
                new HttpEntity<>("{\"name\":\"FULL\"}", jsonHeaders), String.class).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, http.exchange(ISSUE, HttpMethod.POST,
                new HttpEntity<>("{\"name\":\"FULL\"}", bearer(mentor.token())), String.class).getStatusCode());
    }

    // ── helpers ──────────────────────────────────────────────────

    private TestWorker workerWithEvidence(int items) throws Exception {
        TestWorker worker = fixtures.worker(null);
        for (int i = 0; i < items; i++) {
            approve(mentor, flows.submit(worker.token(), null, task.taskId(), DEVICE_TIME), 4);
        }
        return worker;
    }

    private void approve(TestStaff by, UUID evidenceId, int rating) throws Exception {
        flows.assess(by.token(), evidenceId, Map.of("decision", "APPROVED", "rating", rating, "confidence", 4))
                .andExpect(status().isCreated());
    }

    private ResultActions issue(String token, String form) throws Exception {
        return mvc.perform(post(ISSUE).header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"" + form + "\"}"));
    }

    private JsonNode issued(TestWorker worker, String form) throws Exception {
        return json.readTree(issue(worker.token(), form).andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private JsonNode payload(JsonNode issued) throws Exception {
        return json.readTree(payloadJson(issued.get("token").asText()));
    }

    private static String payloadJson(String token) {
        return new String(Base64.getUrlDecoder().decode(token.split("\\.")[1]), StandardCharsets.UTF_8);
    }

    private String statusOf(String pid) throws Exception {
        return json.readTree(mvc.perform(post(STATUS).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pid\":\"" + pid + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("status").asText();
    }

    // The published keys, read as a phone reads them: from GET /passport/keys.
    private List<PassportKey> publishedKeys() throws Exception {
        JsonNode keys = json.readTree(mvc.perform(get(KEYS)).andReturn().getResponse().getContentAsString());
        List<PassportKeys.Retired> asConfig = new ArrayList<>();
        for (JsonNode key : keys.get("keys")) {
            byte[] raw = Base64.getUrlDecoder().decode(key.get("x").asText());
            byte[] spki = new byte[SPKI_PREFIX.length + raw.length];
            System.arraycopy(SPKI_PREFIX, 0, spki, 0, SPKI_PREFIX.length);
            System.arraycopy(raw, 0, spki, SPKI_PREFIX.length, raw.length);
            assertTrue(key.get("notAfter").isNull());
            asConfig.add(new PassportKeys.Retired(Base64.getEncoder().encodeToString(spki), "9999-12-31T23:59:59Z"));
        }
        // The test profile's key is the public RFC 8032 one, allowed here.
        return new PassportKeys(null, null, asConfig, true, true).published(clock.instant());
    }

    private static org.springframework.test.web.servlet.ResultMatcher content(String expected) {
        return org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().json(expected, true);
    }

    private int passportRows(TestWorker worker) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM passports WHERE worker_profile_id = ?", Integer.class,
                worker.workerProfileId());
    }

    private static String adminRevoke(TestWorker worker) {
        return "/api/v1/admin/workers/" + worker.workerProfileId() + "/passports/revoke";
    }

    private Map<String, Object> latestAudit(String action) {
        return jdbc.queryForMap("SELECT * FROM audit_events WHERE action = ? ORDER BY id DESC LIMIT 1", action);
    }

    // No user id, pseudonym or pid of the worker anywhere in the row.
    private void assertAnonymous(Map<String, Object> audit, TestWorker worker, String pid) {
        String pseudonym = auditService.workerPseudonym(worker.userId());
        assertEquals("SYSTEM", audit.get("actor_role"), audit.toString());
        assertNull(audit.get("actor_user_id"), audit.toString());
        assertNull(audit.get("actor_pseudonym"), audit.toString());
        assertEquals("passport", audit.get("entity_type"), audit.toString());
        for (Object value : audit.values()) {
            String text = String.valueOf(value);
            assertFalse(text.contains(pseudonym), audit.toString());
            assertFalse(text.contains(pid), audit.toString());
        }
        assertNotEquals(String.valueOf(worker.userId()), audit.get("entity_id"));
        assertNotEquals(String.valueOf(worker.workerProfileId()), audit.get("entity_id"));
        JsonNode details;
        try {
            details = json.readTree(String.valueOf(audit.get("details_json")));
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        // Counts and the name form only.
        details.fields().forEachRemaining(field -> assertTrue(
                Set.of("trades", "nameForm", "superseded", "revoked").contains(field.getKey()), field.getKey()));
    }

    private long audits(String action) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM audit_events WHERE action = ?", Long.class, action);
    }

    private static HttpHeaders bearer(String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        return headers;
    }

    private static List<JsonNode> values(JsonNode node) {
        List<JsonNode> all = new ArrayList<>();
        if (node.isContainerNode()) {
            node.elements().forEachRemaining(child -> all.addAll(values(child)));
        } else {
            all.add(node);
        }
        return all;
    }

    private static List<String> fieldNames(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

    // As ConsentWithdrawalIntegrationTest: takes the worker's row as a
    // withdrawal does and, with the request waiting, withdraws.
    private int duringAWithdrawal(TestWorker worker, java.util.function.Supplier<Integer> request) throws Exception {
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            TransactionTemplate withdrawal = new TransactionTemplate(transactionManager);
            withdrawal.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
            CompletableFuture<Integer> waiting = withdrawal.execute(tx -> {
                consents.lockWorker(worker.userId());
                CompletableFuture<Integer> started = CompletableFuture.supplyAsync(request, pool);
                assertThrows(TimeoutException.class, () -> started.get(500, TimeUnit.MILLISECONDS),
                        "the request did not wait for the worker's row");
                consents.withdraw(worker.userId());
                accounts.erase(worker.userId());
                return started;
            });
            return waiting.get(20, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
    }
}
