package com.handymanhub.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.shared.ShowableText;
import com.handymanhub.audit.AuditService;
import com.handymanhub.audit.model.AuditEvent;
import com.handymanhub.audit.repository.AuditEventRepository;
import com.handymanhub.identity.ConsentRegistry;
import com.handymanhub.identity.User;
import com.handymanhub.identity.model.MentorProfile;
import com.handymanhub.identity.model.WorkerProfile;
import com.handymanhub.identity.repository.MentorProfileRepository;
import com.handymanhub.identity.repository.UserRepository;
import com.handymanhub.identity.repository.WorkerProfileRepository;
import com.handymanhub.marketplace.service.WorkerService;
import com.handymanhub.support.MutableClock;
import com.handymanhub.support.PilotFixtures;
import com.handymanhub.support.PilotFixtures.TestStaff;
import com.handymanhub.support.PilotFixtures.TestWorker;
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

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class AdminOnboardingIntegrationTest extends AbstractIntegrationTest {

    private static final String PIN = "482913";
    private static final String NEW_PIN = "739105";

    @Autowired PilotFixtures fixtures;
    @Autowired MockMvc mvc;
    @Autowired TestRestTemplate http;
    @Autowired ObjectMapper json;
    @Autowired UserRepository users;
    @Autowired WorkerProfileRepository workerProfiles;
    @Autowired MentorProfileRepository mentorProfiles;
    @Autowired ConsentRegistry consents;
    @Autowired AuditEventRepository events;
    @Autowired AuditService audit;
    @Autowired WorkerService workerService;
    @Autowired MutableClock clock;

    private TestStaff admin;

    @BeforeEach
    void setUp() {
        clock.set(Instant.now().truncatedTo(ChronoUnit.MICROS));
        admin = fixtures.admin();
    }

    @Test
    void onboardedWorkerCanPinLoginAndHasConsent() throws Exception {
        TestStaff mentor = fixtures.mentor(fixtures.trade().tradeId());
        String phone = phone();
        Long listing = listing(phone);

        JsonNode created = body(call(post("/api/v1/admin/workers"), admin.token(),
                worker(phone, listing, mentor.mentorProfileId(), "SELF", null))
                .andExpect(status().isCreated()));

        Long userId = created.get("userId").asLong();
        WorkerProfile profile = workerProfiles.findById(created.get("workerProfileId").asLong()).orElseThrow();
        assertEquals(userId, profile.getUserId());
        assertEquals(listing, profile.getWorkerId());
        assertEquals(mentor.mentorProfileId(), profile.getSupervisingMentorId());
        assertEquals("Pune", profile.getDistrict());
        assertEquals("hi", profile.getPreferredLanguage());
        assertTrue(consents.hasActiveConsent(userId));

        User user = users.findById(userId).orElseThrow();
        assertEquals(User.Role.WORKER, user.getRole());
        assertNull(user.getEmail());

        pinLogin(phone, PIN).andExpect(status().isOk()).andExpect(jsonPath("$.role").value("WORKER"));
    }

    @Test
    void failedConsentLeavesNoUserBehind() throws Exception {
        String phone = phone();
        Long listing = listing(phone);

        call(post("/api/v1/admin/workers"), admin.token(),
                worker(phone, listing, null, "WITNESSED", fixtures.customer().userId()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("The witness must be an admin or a mentor"));

        assertTrue(users.findByPhone(phone).isEmpty());
        // The listing is free again: no profile survived the rollback.
        call(post("/api/v1/admin/workers"), admin.token(), worker(phone, listing, null, "WITNESSED", admin.userId()))
                .andExpect(status().isCreated());
    }

    @Test
    void duplicatePhoneIs409() throws Exception {
        TestWorker existing = fixtures.worker(null);
        Long tradeId = fixtures.trade().tradeId();

        for (ResultActions result : List.of(
                call(post("/api/v1/admin/assessors"), admin.token(), staff(existing.phone())),
                call(post("/api/v1/admin/mentors"), admin.token(), mentor(existing.phone(), tradeId)),
                call(post("/api/v1/admin/workers"), admin.token(),
                        worker(existing.phone(), listing(phone()), null, "SELF", null)))) {
            result.andExpect(status().isConflict())
                    .andExpect(jsonPath("$.message").value("Phone already registered"));
        }
    }

    // Both requests can pass the lookup before either inserts; the unique key
    // must then give the same 409, not a 500.
    @Test
    void concurrentOnboardingOfOnePhoneGivesOne409() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 5; round++) {
                String phone = phone();
                CountDownLatch go = new CountDownLatch(1);
                List<Future<Integer>> results = new ArrayList<>();
                for (int i = 0; i < 2; i++) {
                    results.add(pool.submit(() -> {
                        go.await();
                        return call(post("/api/v1/admin/assessors"), admin.token(), staff(phone))
                                .andReturn().getResponse().getStatus();
                    }));
                }
                go.countDown();
                List<Integer> statuses = new ArrayList<>();
                for (Future<Integer> result : results) statuses.add(result.get());
                assertEquals(List.of(201, 409), statuses.stream().sorted().toList(), "round " + round);
            }
        } finally {
            pool.shutdown();
        }
    }

    @Test
    void mentorAndAssessorCanPinLogin() throws Exception {
        Long tradeId = fixtures.trade().tradeId();
        String mentorPhone = phone();
        JsonNode mentor = body(call(post("/api/v1/admin/mentors"), admin.token(), mentor(mentorPhone, tradeId))
                .andExpect(status().isCreated()));
        String assessorPhone = phone();
        JsonNode assessor = body(call(post("/api/v1/admin/assessors"), admin.token(), staff(assessorPhone))
                .andExpect(status().isCreated()));

        MentorProfile profile = mentorProfiles.findById(mentor.get("mentorProfileId").asLong()).orElseThrow();
        assertEquals(mentor.get("userId").asLong(), profile.getUserId());
        assertEquals(tradeId, profile.getTradeId());
        assertEquals(7, profile.getYearsExperience());

        pinLogin(mentorPhone, PIN).andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("MENTOR"))
                .andExpect(jsonPath("$.userId").value(mentor.get("userId").asLong()));
        pinLogin(assessorPhone, PIN).andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("ASSESSOR"))
                .andExpect(jsonPath("$.userId").value(assessor.get("userId").asLong()));
    }

    @Test
    void unknownTradeLeavesNoMentorUserBehind() throws Exception {
        String phone = phone();
        call(post("/api/v1/admin/mentors"), admin.token(), mentor(phone, Long.MAX_VALUE))
                .andExpect(status().isBadRequest());
        assertTrue(users.findByPhone(phone).isEmpty());
    }

    @Test
    void malformedRequestsAre400() throws Exception {
        call(post("/api/v1/admin/assessors"), admin.token(), Map.of("name", "", "phone", "12345", "pin", "12"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.name").exists())
                .andExpect(jsonPath("$.fieldErrors.phone").exists())
                .andExpect(jsonPath("$.fieldErrors.pin").exists());
        call(post("/api/v1/admin/workers"), admin.token(), worker(phone(), 1L, null, "THUMBPRINT", null))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors['consent.method']").exists());
        call(post("/api/v1/admin/users/{id}/pin", admin.userId()), admin.token(), Map.of("pin", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.pin").exists());
    }

    // The passport's rule for names (ShowableText): a name that could display as
    // something else is refused at onboarding, with a message the admin screen
    // can show, and nothing is created.
    @Test
    void aNameWithAnUnshowableCharacterIs400() throws Exception {
        for (String bad : new String[] {"Ravi\tKumar", "Ravi\u200BKumar", "Ravi\u202EKumar", "Ravi\u2028Kumar",
                "Ravi\uE000"}) {
            String phone = phone();
            Map<String, Object> body = new HashMap<>(worker(phone, listing(phone), null, "SELF", null));
            body.put("name", bad);
            call(post("/api/v1/admin/workers"), admin.token(), body)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value(ShowableText.NAME_PROBLEM));
            assertTrue(users.findByPhone(phone).isEmpty(), bad);
        }
        Map<String, Object> mentor = new HashMap<>(mentor(phone(), fixtures.trade().tradeId()));
        mentor.put("name", "Ravi\tKumar");
        call(post("/api/v1/admin/mentors"), admin.token(), mentor)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(ShowableText.NAME_PROBLEM));
    }

    // NFC first: the name is kept composed, and Devanagari's joiners are kept.
    @Test
    void theNameIsKeptInNfc() throws Exception {
        String phone = phone();
        Map<String, Object> body = new HashMap<>(worker(phone, listing(phone), null, "SELF", null));
        body.put("name", "Jose\u0301 क्\u200Dष");
        call(post("/api/v1/admin/workers"), admin.token(), body).andExpect(status().isCreated());

        assertEquals("José क्\u200Dष", users.findByPhone(phone).orElseThrow().getName());
    }

    @Test
    void nonAdminsGet403() throws Exception {
        TestStaff mentor = fixtures.mentor(fixtures.trade().tradeId());
        String customerToken = fixtures.customer().token();

        for (String token : List.of(customerToken, mentor.token())) {
            for (MockHttpServletRequestBuilder request : everyEndpoint()) {
                call(request, token, Map.of()).andExpect(status().isForbidden());
            }
        }
        for (MockHttpServletRequestBuilder request : everyEndpoint()) {
            mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isUnauthorized());
        }

        assertEquals(HttpStatus.FORBIDDEN, http(HttpMethod.POST, "/api/v1/admin/assessors",
                mentor.token(), staff(phone())).getStatusCode());
    }

    @Test
    void pinResetUnlocksAndRevokesRefreshTokens() throws Exception {
        TestWorker worker = fixtures.worker(null);
        String refreshToken = body(pinLogin(worker.phone(), worker.pin()).andExpect(status().isOk()))
                .get("refreshToken").asText();
        String wrong = worker.pin().equals("000000") ? "111111" : "000000";
        for (int i = 0; i < 5; i++) pinLogin(worker.phone(), wrong).andExpect(status().isUnauthorized());
        pinLogin(worker.phone(), worker.pin()).andExpect(status().isUnauthorized());

        call(post("/api/v1/admin/users/{id}/pin", worker.userId()), admin.token(), Map.of("pin", NEW_PIN))
                .andExpect(status().isNoContent());

        assertEquals(HttpStatus.UNAUTHORIZED, http(HttpMethod.POST, "/api/v1/auth/refresh", null,
                Map.of("refreshToken", refreshToken)).getStatusCode());
        User user = users.findById(worker.userId()).orElseThrow();
        assertEquals(0, user.getFailedLogins());
        assertNull(user.getLockedUntil());
        if (!worker.pin().equals(NEW_PIN)) {
            pinLogin(worker.phone(), worker.pin()).andExpect(status().isUnauthorized());
        }
        pinLogin(worker.phone(), NEW_PIN).andExpect(status().isOk());
    }

    @Test
    void pinResetRejectsCustomerAccounts() throws Exception {
        for (Long userId : List.of(fixtures.customer().userId(), admin.userId())) {
            call(post("/api/v1/admin/users/{id}/pin", userId), admin.token(), Map.of("pin", NEW_PIN))
                    .andExpect(status().isBadRequest());
            assertNull(users.findById(userId).orElseThrow().getPinHash());
        }
        call(post("/api/v1/admin/users/{id}/pin", Long.MAX_VALUE), admin.token(), Map.of("pin", NEW_PIN))
                .andExpect(status().isNotFound());
    }

    @Test
    void supervisorCanBeReassigned() throws Exception {
        Long tradeId = fixtures.trade().tradeId();
        TestStaff first = fixtures.mentor(tradeId);
        TestStaff second = fixtures.mentor(tradeId);
        TestWorker worker = fixtures.worker(first.mentorProfileId());

        call(put("/api/v1/admin/workers/{id}/supervisor", worker.workerProfileId()), admin.token(),
                Map.of("mentorProfileId", second.mentorProfileId()))
                .andExpect(status().isNoContent());
        assertEquals(second.mentorProfileId(), supervisorOf(worker));

        call(put("/api/v1/admin/workers/{id}/supervisor", worker.workerProfileId()), admin.token(),
                Map.of("mentorProfileId", Long.MAX_VALUE))
                .andExpect(status().isBadRequest());
        assertEquals(second.mentorProfileId(), supervisorOf(worker));

        call(put("/api/v1/admin/workers/{id}/supervisor", Long.MAX_VALUE), admin.token(),
                Map.of("mentorProfileId", second.mentorProfileId()))
                .andExpect(status().isNotFound());
    }

    @Test
    void onboardingIsAudited() throws Exception {
        Long tradeId = fixtures.trade().tradeId();
        String mentorPhone = phone();
        JsonNode mentor = body(call(post("/api/v1/admin/mentors"), admin.token(), mentor(mentorPhone, tradeId))
                .andExpect(status().isCreated()));
        Long mentorProfileId = mentor.get("mentorProfileId").asLong();
        Long assessorId = body(call(post("/api/v1/admin/assessors"), admin.token(), staff(phone()))
                .andExpect(status().isCreated())).get("userId").asLong();
        String workerPhone = phone();
        JsonNode worker = body(call(post("/api/v1/admin/workers"), admin.token(),
                worker(workerPhone, listing(workerPhone), null, "SELF", null))
                .andExpect(status().isCreated()));
        Long workerUserId = worker.get("userId").asLong();
        Long workerProfileId = worker.get("workerProfileId").asLong();
        call(put("/api/v1/admin/workers/{id}/supervisor", workerProfileId), admin.token(),
                Map.of("mentorProfileId", mentorProfileId)).andExpect(status().isNoContent());
        call(post("/api/v1/admin/users/{id}/pin", workerUserId), admin.token(), Map.of("pin", NEW_PIN))
                .andExpect(status().isNoContent());
        call(post("/api/v1/admin/users/{id}/pin", assessorId), admin.token(), Map.of("pin", NEW_PIN))
                .andExpect(status().isNoContent());

        List<AuditEvent> rows = new ArrayList<>();
        rows.add(audited("MENTOR_ONBOARDED", "mentor_profile", String.valueOf(mentorProfileId)));
        rows.add(audited("ASSESSOR_ONBOARDED", "user", String.valueOf(assessorId)));
        rows.add(audited("WORKER_ONBOARDED", "worker_profile", String.valueOf(workerProfileId)));
        rows.add(audited("SUPERVISOR_CHANGED", "worker_profile", String.valueOf(workerProfileId)));
        rows.add(audited("PIN_RESET", "user", audit.workerPseudonym(workerUserId)));
        rows.add(audited("PIN_RESET", "user", String.valueOf(assessorId)));

        for (AuditEvent row : rows) {
            assertEquals(admin.userId(), row.getActorUserId());
            assertEquals("ADMIN", row.getActorRole());
            for (String secret : List.of(mentorPhone, workerPhone, PIN, NEW_PIN, "New Person", "Pune")) {
                assertFalse(row.getDetailsJson().contains(secret), row.getAction() + " leaks " + secret);
            }
        }
        assertTrue(events.findByEntityTypeAndEntityIdOrderByIdAsc("user", String.valueOf(workerUserId))
                .stream().noneMatch(e -> e.getAction().equals("PIN_RESET")));
    }

    @Test
    void everyEndpointWorksOverRealHttp() {
        Long tradeId = fixtures.trade().tradeId();

        ResponseEntity<JsonNode> mentor = http(HttpMethod.POST, "/api/v1/admin/mentors",
                admin.token(), mentor(phone(), tradeId));
        assertEquals(HttpStatus.CREATED, mentor.getStatusCode());
        ResponseEntity<JsonNode> assessor = http(HttpMethod.POST, "/api/v1/admin/assessors",
                admin.token(), staff(phone()));
        assertEquals(HttpStatus.CREATED, assessor.getStatusCode());
        String phone = phone();
        ResponseEntity<JsonNode> worker = http(HttpMethod.POST, "/api/v1/admin/workers",
                admin.token(), worker(phone, listing(phone), null, "SELF", null));
        assertEquals(HttpStatus.CREATED, worker.getStatusCode());
        assertEquals(HttpStatus.NO_CONTENT, http(HttpMethod.PUT,
                "/api/v1/admin/workers/" + worker.getBody().get("workerProfileId").asLong() + "/supervisor",
                admin.token(), Map.of("mentorProfileId", mentor.getBody().get("mentorProfileId").asLong()))
                .getStatusCode());
        assertEquals(HttpStatus.NO_CONTENT, http(HttpMethod.POST,
                "/api/v1/admin/users/" + worker.getBody().get("userId").asLong() + "/pin",
                admin.token(), Map.of("pin", NEW_PIN)).getStatusCode());
    }

    @Test
    void fixturesCreateUsableAccounts() throws Exception {
        PilotFixtures.TradeRef trade = fixtures.trade();
        PilotFixtures.TaskRef task = fixtures.task(trade.tradeId(), 3, true);
        TestStaff mentor = fixtures.mentor(trade.tradeId());
        TestStaff assessor = fixtures.assessor();
        TestWorker worker = fixtures.worker(mentor.mentorProfileId());

        assertNotNull(task.taskId());
        assertNull(admin.phone());
        assertNull(admin.pin());
        assertNotNull(fixtures.customer().customerId());
        for (String token : List.of(mentor.token(), assessor.token(), worker.token())) {
            assertEquals(HttpStatus.OK, http(HttpMethod.GET, "/api/v1/bookings", token, null).getStatusCode());
        }
        assertTrue(consents.hasActiveConsent(worker.userId()));
    }

    private Long supervisorOf(TestWorker worker) {
        return workerProfiles.findById(worker.workerProfileId()).orElseThrow().getSupervisingMentorId();
    }

    private AuditEvent audited(String action, String entityType, String entityId) {
        List<AuditEvent> rows = events.findByEntityTypeAndEntityIdOrderByIdAsc(entityType, entityId).stream()
                .filter(e -> e.getAction().equals(action)).toList();
        assertEquals(1, rows.size(), action);
        return rows.get(0);
    }

    private static List<MockHttpServletRequestBuilder> everyEndpoint() {
        return List.of(
                post("/api/v1/admin/mentors"),
                post("/api/v1/admin/assessors"),
                post("/api/v1/admin/workers"),
                put("/api/v1/admin/workers/1/supervisor"),
                post("/api/v1/admin/users/1/pin"));
    }

    private ResultActions call(MockHttpServletRequestBuilder request, String token, Object body) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body)));
    }

    private ResultActions pinLogin(String phone, String pin) throws Exception {
        return mvc.perform(post("/api/v1/auth/pin-login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("phone", phone, "pin", pin))));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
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

    private Long listing(String phone) {
        return workerService.create("Listed Worker", phone, "411001", new BigDecimal("600"), null).getId();
    }

    private static Map<String, Object> staff(String phone) {
        return Map.of("name", "New Person", "phone", phone, "pin", PIN);
    }

    private static Map<String, Object> mentor(String phone, Long tradeId) {
        Map<String, Object> body = new HashMap<>(staff(phone));
        body.put("tradeId", tradeId);
        body.put("yearsExperience", 7);
        return body;
    }

    private static Map<String, Object> worker(String phone, Long listing, Long supervisor,
                                              String method, Long witness) {
        Map<String, Object> consent = new HashMap<>();
        consent.put("version", "consent-v1");
        consent.put("language", "hi");
        consent.put("method", method);
        consent.put("witnessUserId", witness);
        Map<String, Object> body = new HashMap<>(staff(phone));
        body.put("workerId", listing);
        body.put("supervisingMentorProfileId", supervisor);
        body.put("district", "Pune");
        body.put("preferredLanguage", "hi");
        body.put("consent", consent);
        return body;
    }

    private static String phone() {
        return "7" + String.format("%09d", ThreadLocalRandom.current().nextInt(1_000_000_000));
    }
}
