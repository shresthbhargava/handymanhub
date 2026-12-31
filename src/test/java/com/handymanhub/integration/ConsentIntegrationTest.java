package com.handymanhub.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.audit.AuditService;
import com.handymanhub.audit.model.AuditEvent;
import com.handymanhub.audit.repository.AuditEventRepository;
import com.handymanhub.identity.ConsentMethod;
import com.handymanhub.identity.ConsentRegistry;
import com.handymanhub.identity.User;
import com.handymanhub.identity.model.Consent;
import com.handymanhub.identity.repository.ConsentRepository;
import com.handymanhub.identity.repository.UserRepository;
import com.handymanhub.shared.ConflictException;
import com.handymanhub.support.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class ConsentIntegrationTest extends AbstractIntegrationTest {

    private static final String VERSION = "consent-v1";

    @Autowired ConsentRegistry registry;
    @Autowired ConsentRepository consents;
    @Autowired UserRepository users;
    @Autowired AuditEventRepository events;
    @Autowired AuditService audit;
    @Autowired MockMvc mvc;
    @Autowired TestRestTemplate http;
    @Autowired ObjectMapper json;
    @Autowired MutableClock clock;

    private Instant start;

    @BeforeEach
    void setTime() {
        start = Instant.now().truncatedTo(ChronoUnit.MICROS);
        clock.set(start);
    }

    @Test
    void recordsWitnessedConsent() throws Exception {
        User worker = user(User.Role.WORKER);
        User mentor = user(User.Role.MENTOR);
        assertFalse(registry.hasActiveConsent(worker.getId()));

        Long id = registry.record(worker.getId(), VERSION, "hi", ConsentMethod.WITNESSED, mentor.getId());

        assertTrue(registry.hasActiveConsent(worker.getId()));
        Consent consent = consents.findById(id).orElseThrow();
        assertEquals(worker.getId(), consent.getWorkerUserId());
        assertEquals(VERSION, consent.getVersion());
        assertEquals("hi", consent.getLanguage());
        assertEquals(ConsentMethod.WITNESSED, consent.getMethod());
        assertEquals(mentor.getId(), consent.getWitnessUserId());
        assertEquals(start, consent.getGivenAt());
        assertNull(consent.getWithdrawnAt());

        AuditEvent row = onlyAuditRow(id);
        assertEquals(mentor.getId(), row.getActorUserId());
        assertEquals("MENTOR", row.getActorRole());
        assertEquals(Map.of("version", VERSION, "language", "hi", "method", "WITNESSED"),
                json.readValue(row.getDetailsJson(), Map.class));
    }

    @Test
    void selfConsentIsAuditedUnderThePseudonym() throws Exception {
        User worker = user(User.Role.WORKER);

        Long id = registry.record(worker.getId(), VERSION, "en", ConsentMethod.SELF, null);

        AuditEvent row = onlyAuditRow(id);
        assertNull(row.getActorUserId());
        assertEquals("WORKER", row.getActorRole());
        assertEquals(audit.workerPseudonym(worker.getId()), row.getActorPseudonym());
        assertEquals(Map.of("version", VERSION, "language", "en", "method", "SELF"),
                json.readValue(row.getDetailsJson(), Map.class));
    }

    @Test
    void anAdminMayWitness() {
        User worker = user(User.Role.WORKER);
        registry.record(worker.getId(), VERSION, "hi", ConsentMethod.WITNESSED, user(User.Role.ADMIN).getId());
        assertTrue(registry.hasActiveConsent(worker.getId()));
    }

    @Test
    void witnessedNeedsAWitness() {
        rejected("A witnessed consent needs a witness",
                user(User.Role.WORKER).getId(), VERSION, "hi", ConsentMethod.WITNESSED, null);
    }

    @Test
    void selfConsentHasNoWitness() {
        rejected("A self consent has no witness", user(User.Role.WORKER).getId(), VERSION, "hi",
                ConsentMethod.SELF, user(User.Role.MENTOR).getId());
    }

    @Test
    void witnessMustBeStaffAndNotTheWorker() {
        Long worker = user(User.Role.WORKER).getId();
        for (User.Role role : List.of(User.Role.CUSTOMER, User.Role.WORKER, User.Role.ASSESSOR)) {
            rejected("The witness must be an admin or a mentor",
                    worker, VERSION, "hi", ConsentMethod.WITNESSED, user(role).getId());
        }
        rejected("The witness cannot be the worker", worker, VERSION, "hi", ConsentMethod.WITNESSED, worker);
        rejected("Unknown witness", worker, VERSION, "hi", ConsentMethod.WITNESSED, Long.MAX_VALUE);
    }

    @Test
    void onlyAWorkerCanConsent() {
        rejected("Consent can only be recorded for a worker",
                user(User.Role.MENTOR).getId(), VERSION, "hi", ConsentMethod.SELF, null);
        rejected("Unknown worker", Long.MAX_VALUE, VERSION, "hi", ConsentMethod.SELF, null);
    }

    @Test
    void staleVersionIsRejected() {
        rejected("Consent version must be " + VERSION,
                user(User.Role.WORKER).getId(), "consent-v0", "hi", ConsentMethod.SELF, null);
    }

    @Test
    void languageAndMethodAreChecked() {
        Long worker = user(User.Role.WORKER).getId();
        rejected("Consent language must be hi or en", worker, VERSION, "fr", ConsentMethod.SELF, null);
        rejected("Consent language must be hi or en", worker, VERSION, null, ConsentMethod.SELF, null);
        rejected("Consent method is required", worker, VERSION, "hi", null, null);
    }

    @Test
    void secondActiveConsentIs409() {
        User worker = user(User.Role.WORKER);
        registry.record(worker.getId(), VERSION, "hi", ConsentMethod.SELF, null);

        ConflictException e = assertThrows(ConflictException.class,
                () -> registry.record(worker.getId(), VERSION, "en", ConsentMethod.SELF, null));

        assertEquals("Worker already has active consent", e.getMessage());
    }

    @Test
    void withdrawThenRecordAgainWorks() {
        User worker = user(User.Role.WORKER);
        Long first = registry.record(worker.getId(), VERSION, "hi", ConsentMethod.SELF, null);
        clock.advance(Duration.ofDays(1));

        registry.withdraw(worker.getId());

        assertFalse(registry.hasActiveConsent(worker.getId()));
        assertEquals(start.plus(Duration.ofDays(1)), consents.findById(first).orElseThrow().getWithdrawnAt());

        clock.advance(Duration.ofDays(1));
        registry.withdraw(worker.getId());
        assertEquals(start.plus(Duration.ofDays(1)), consents.findById(first).orElseThrow().getWithdrawnAt());

        Long second = registry.record(worker.getId(), VERSION, "hi", ConsentMethod.SELF, null);
        assertNotEquals(first, second);
        assertTrue(registry.hasActiveConsent(worker.getId()));
    }

    @Test
    void activeVersionIsTheVersionConsentedToAndEmptyAfterWithdrawal() {
        User worker = user(User.Role.WORKER);
        assertEquals(Optional.empty(), registry.activeVersion(worker.getId()));
        registry.record(worker.getId(), VERSION, "hi", ConsentMethod.SELF, null);
        assertEquals(Optional.of(VERSION), registry.activeVersion(worker.getId()));

        registry.withdraw(worker.getId());

        assertEquals(Optional.empty(), registry.activeVersion(worker.getId()));
    }

    // No constraint stops two active rows (a manual fix could add one); the
    // passport and booking-photo checks must still answer, not fail with a 500.
    @Test
    void activeVersionIsTheNewestWhenTwoConsentsAreActive() {
        User worker = user(User.Role.WORKER);
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        consents.saveAndFlush(new Consent(worker.getId(), "consent-old", "hi", ConsentMethod.SELF, null,
                now.minus(Duration.ofDays(1))));
        consents.saveAndFlush(new Consent(worker.getId(), "consent-new", "hi", ConsentMethod.SELF, null, now));

        assertEquals(Optional.of("consent-new"), registry.activeVersion(worker.getId()));
    }

    @Test
    void withdrawWithoutConsentDoesNothing() {
        User worker = user(User.Role.WORKER);
        assertDoesNotThrow(() -> registry.withdraw(worker.getId()));
        assertFalse(registry.hasActiveConsent(worker.getId()));
    }

    // Several rounds: a single race can be won by luck even without the lock.
    @Test
    void concurrentRecordsLeaveExactlyOneActiveConsent() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 20; round++) {
                Long worker = user(User.Role.WORKER).getId();
                CountDownLatch go = new CountDownLatch(1);
                List<Future<Boolean>> results = new ArrayList<>();
                for (int i = 0; i < 2; i++) {
                    results.add(pool.submit(() -> {
                        go.await();
                        try {
                            registry.record(worker, VERSION, "hi", ConsentMethod.SELF, null);
                            return true;
                        } catch (ConflictException e) {
                            return false;
                        }
                    }));
                }
                go.countDown();

                int recorded = 0;
                for (Future<Boolean> result : results) if (result.get()) recorded++;
                assertEquals(1, recorded, "round " + round);
                assertEquals(1, consents.findAll().stream()
                        .filter(c -> c.getWorkerUserId().equals(worker)).count(), "round " + round);
            }
        } finally {
            pool.shutdown();
        }
    }

    @Test
    void currentTextIsPublicInHindiAndEnglish() throws Exception {
        for (String lang : List.of("hi", "en")) {
            mvc.perform(get("/api/v1/consent/current").param("lang", lang))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.version").value(VERSION))
                    .andExpect(jsonPath("$.language").value(lang))
                    .andExpect(jsonPath("$.text").value(org.hamcrest.Matchers.startsWith(
                            "DRAFT — wording to be approved by the owner and the ethics committee")));
        }
        mvc.perform(get("/api/v1/consent/current").param("lang", "hi"))
                .andExpect(jsonPath("$.text").value(org.hamcrest.Matchers.containsString("सहमति")));
    }

    // The nightly bias model can change a worker's level with no new work
    // (docs/runbook.md, Mentor bias correction), so the consent says so. The
    // Hindi sentence is a draft translation and is marked for a native speaker.
    @Test
    void theTextSaysRatingsAreAdjustedForEachMentor() throws Exception {
        mvc.perform(get("/api/v1/consent/current").param("lang", "en"))
                .andExpect(jsonPath("$.text").value(org.hamcrest.Matchers.containsString(
                        "Mentors' ratings are adjusted for how generously each mentor rates compared with the"
                                + " others, so your level can change even without new work.")));
        mvc.perform(get("/api/v1/consent/current").param("lang", "hi"))
                .andExpect(jsonPath("$.text").value(org.hamcrest.Matchers.allOf(
                        org.hamcrest.Matchers.containsString(HINDI_ADJUSTMENT),
                        org.hamcrest.Matchers.containsString("DRAFT — native speaker to check the sentence \""
                                + HINDI_ADJUSTMENT.substring(0, 20)))));
    }

    private static final String HINDI_ADJUSTMENT =
            "मेंटरों की रेटिंग इस हिसाब से सुधारी जाती है कि हर मेंटर बाकी मेंटरों के मुकाबले कितनी खुलकर अंक"
                    + " देता है, इसलिए नए काम के बिना भी आपका स्तर बदल सकता है।";

    @Test
    void missingOrUnsupportedLanguageIs400() throws Exception {
        for (String lang : List.of("fr", "", "HI", "../x")) {
            mvc.perform(get("/api/v1/consent/current").param("lang", lang))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(get("/api/v1/consent/current")).andExpect(status().isBadRequest());
    }

    @Test
    void onlyReadingTheTextIsPublic() throws Exception {
        mvc.perform(post("/api/v1/consent/current")).andExpect(status().isUnauthorized());
    }

    @Test
    void currentTextOverRealHttp() {
        ResponseEntity<JsonNode> ok = http.getForEntity("/api/v1/consent/current?lang=en", JsonNode.class);
        assertEquals(HttpStatus.OK, ok.getStatusCode());
        assertEquals(VERSION, ok.getBody().get("version").asText());
        assertEquals("en", ok.getBody().get("language").asText());

        ResponseEntity<JsonNode> bad = http.getForEntity("/api/v1/consent/current?lang=fr", JsonNode.class);
        assertEquals(HttpStatus.BAD_REQUEST, bad.getStatusCode());
        assertEquals("lang must be hi or en", bad.getBody().get("message").asText());
    }

    private void rejected(String message, Long worker, String version, String language,
                          ConsentMethod method, Long witness) {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> registry.record(worker, version, language, method, witness));
        assertEquals(message, e.getMessage());
    }

    private AuditEvent onlyAuditRow(Long consentId) {
        List<AuditEvent> rows = events.findByEntityTypeAndEntityIdOrderByIdAsc("consent", String.valueOf(consentId));
        assertEquals(1, rows.size());
        assertEquals("CONSENT_RECORDED", rows.get(0).getAction());
        return rows.get(0);
    }

    private User user(User.Role role) {
        User user = User.builder().name("Consent User").password(UUID.randomUUID().toString()).role(role).build();
        user.setPhone("8" + String.format("%09d", ThreadLocalRandom.current().nextInt(1_000_000_000)));
        return users.save(user);
    }
}
