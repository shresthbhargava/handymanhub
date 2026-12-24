package com.handymanhub.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.audit.AuditService;
import com.handymanhub.audit.model.AuditEvent;
import com.handymanhub.audit.repository.AuditEventRepository;
import com.handymanhub.identity.User;
import com.handymanhub.identity.repository.UserRepository;
import com.handymanhub.identity.security.JwtService;
import com.handymanhub.support.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.client.NoOpResponseErrorHandler;
import org.springframework.web.client.RestTemplate;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class PinLoginIntegrationTest extends AbstractIntegrationTest {

    private static final String PIN = "482913";
    private static final String WRONG_PIN = "000000";
    private static final String REJECTED = "Invalid phone or PIN";

    @Autowired MockMvc mvc;
    @Autowired TestRestTemplate http;
    @Autowired ObjectMapper json;
    @Autowired UserRepository users;
    @Autowired AuditEventRepository events;
    @Autowired AuditService audit;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired JwtService jwt;
    @Autowired MutableClock clock;

    private Instant start;

    @BeforeEach
    void setTime() {
        start = Instant.now().truncatedTo(ChronoUnit.MICROS);
        clock.set(start);
    }

    @Test
    void correctPinLogsIn() throws Exception {
        User worker = pinUser(User.Role.WORKER);

        String body = login(worker.getPhone(), PIN)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("WORKER"))
                .andExpect(jsonPath("$.name").value("Pin User"))
                .andExpect(jsonPath("$.userId").value(worker.getId()))
                .andExpect(jsonPath("$.customerId").isEmpty())
                .andExpect(jsonPath("$.email").isEmpty())
                .andExpect(jsonPath("$.refreshToken").isNotEmpty())
                .andReturn().getResponse().getContentAsString();

        assertEquals(worker.getId(), jwt.extractUserId(json.readTree(body).get("token").asText()));
    }

    @Test
    void mentorsAndAssessorsCanPinLogInToo() throws Exception {
        for (User.Role role : List.of(User.Role.MENTOR, User.Role.ASSESSOR)) {
            login(pinUser(role).getPhone(), PIN)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.role").value(role.name()));
        }
    }

    @Test
    void customersAndAdminsCannotPinLogIn() throws Exception {
        for (User.Role role : List.of(User.Role.CUSTOMER, User.Role.ADMIN)) {
            expectRejected(pinUser(role).getPhone(), PIN);
        }
    }

    @Test
    void accountWithoutPinCannotPinLogIn() throws Exception {
        User user = pinUser(User.Role.WORKER);
        user.setPinHash(null);
        users.save(user);

        expectRejected(user.getPhone(), PIN);
    }

    @Test
    void wrongPinAndUnknownPhoneGiveTheSameAnswer() throws Exception {
        expectRejected(pinUser(User.Role.WORKER).getPhone(), WRONG_PIN);
        expectRejected(randomPhone(), PIN);
    }

    @Test
    void fifthFailureLocksForFifteenMinutes() throws Exception {
        User worker = pinUser(User.Role.WORKER);
        for (int i = 0; i < 5; i++) expectRejected(worker.getPhone(), WRONG_PIN);

        expectRejected(worker.getPhone(), PIN);
        clock.set(start.plus(Duration.ofMinutes(14).plusSeconds(59)));
        expectRejected(worker.getPhone(), PIN);
        clock.set(start.plus(Duration.ofMinutes(15).plusSeconds(1)));
        login(worker.getPhone(), PIN).andExpect(status().isOk());
    }

    @Test
    void attemptsDuringTheLockChangeNothing() throws Exception {
        User worker = pinUser(User.Role.WORKER);
        for (int i = 0; i < 5; i++) expectRejected(worker.getPhone(), WRONG_PIN);

        clock.advance(Duration.ofMinutes(10));
        for (int i = 0; i < 6; i++) expectRejected(worker.getPhone(), WRONG_PIN);
        expectRejected(worker.getPhone(), PIN);

        User locked = users.findById(worker.getId()).orElseThrow();
        assertEquals(0, locked.getFailedLogins());
        assertEquals(start.plus(Duration.ofMinutes(15)), locked.getLockedUntil());
        assertEquals(1, lockEvents(worker).size());
    }

    @Test
    void lockIsAuditedWithoutThePhone() throws Exception {
        User mentor = pinUser(User.Role.MENTOR);
        for (int i = 0; i < 4; i++) expectRejected(mentor.getPhone(), WRONG_PIN);
        assertEquals(0, lockEvents(mentor).size());
        expectRejected(mentor.getPhone(), WRONG_PIN);

        List<AuditEvent> rows = lockEvents(mentor);
        assertEquals(1, rows.size());
        assertEquals("LOGIN_LOCKED", rows.get(0).getAction());
        assertEquals(mentor.getId(), rows.get(0).getActorUserId());
        assertEquals("MENTOR", rows.get(0).getActorRole());
        JsonNode details = json.readTree(rows.get(0).getDetailsJson());
        assertEquals(1, details.size());
        assertEquals(start.plus(Duration.ofMinutes(15)).toString(), details.get("lockedUntil").asText());
    }

    // The audit table is INSERT-only, so a row pairing a worker's pseudonym with
    // their id would identify all their rows, permanently.
    @Test
    void workerLockAuditNeverStoresTheRawId() throws Exception {
        User worker = pinUser(User.Role.WORKER);
        for (int i = 0; i < 5; i++) expectRejected(worker.getPhone(), WRONG_PIN);

        String pseudonym = audit.workerPseudonym(worker.getId());
        List<AuditEvent> rows = events.findByEntityTypeAndEntityIdOrderByIdAsc("user", pseudonym);
        assertEquals(1, rows.size());
        AuditEvent row = rows.get(0);
        assertEquals("LOGIN_LOCKED", row.getAction());
        assertNull(row.getActorUserId());
        assertEquals(pseudonym, row.getActorPseudonym());
        assertEquals(pseudonym, row.getEntityId());
        assertEquals(Map.of("lockedUntil", start.plus(Duration.ofMinutes(15)).toString()),
                json.readValue(row.getDetailsJson(), Map.class));
        assertEquals(0, events.findByEntityTypeAndEntityIdOrderByIdAsc("user", String.valueOf(worker.getId()))
                .stream().filter(e -> "WORKER".equals(e.getActorRole())).count());
    }

    @Test
    void successResetsTheCounter() throws Exception {
        User worker = pinUser(User.Role.WORKER);
        for (int i = 0; i < 4; i++) expectRejected(worker.getPhone(), WRONG_PIN);
        login(worker.getPhone(), PIN).andExpect(status().isOk());
        for (int i = 0; i < 4; i++) expectRejected(worker.getPhone(), WRONG_PIN);
        login(worker.getPhone(), PIN).andExpect(status().isOk());
    }

    @Test
    void concurrentWrongPinsStillLock() throws Exception {
        User worker = pinUser(User.Role.WORKER);
        ExecutorService pool = Executors.newFixedThreadPool(5);
        try {
            CountDownLatch go = new CountDownLatch(1);
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < 5; i++) {
                results.add(pool.submit(() -> {
                    go.await();
                    return login(worker.getPhone(), WRONG_PIN).andReturn().getResponse().getStatus();
                }));
            }
            go.countDown();
            for (Future<Integer> result : results) assertEquals(401, result.get());
        } finally {
            pool.shutdown();
        }

        expectRejected(worker.getPhone(), PIN);
        assertEquals(1, lockEvents(worker).size());
    }

    @Test
    void malformedPinOrPhoneIs400() throws Exception {
        String phone = randomPhone();
        for (String pin : List.of("12345", "abcdef", "1234567")) {
            login(phone, pin).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors.pin").exists());
        }
        for (String bad : List.of("12345", "5876543210", "98765432101")) {
            login(bad, PIN).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors.phone").exists());
        }
        mvc.perform(post("/api/v1/auth/pin-login").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.phone").exists())
                .andExpect(jsonPath("$.fieldErrors.pin").exists());
    }

    // A phone-only account has no email: nothing that compares emails may throw
    // or treat "no email" as a match.
    @Test
    void phoneOnlyAccountCanUseItsTokensAndSeesNobodysBookings() throws Exception {
        User worker = pinUser(User.Role.WORKER);
        ResponseEntity<JsonNode> session = pinLoginOverHttp(worker.getPhone(), PIN);

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(session.getBody().get("token").asText());
        ResponseEntity<JsonNode> bookings = http.exchange("/api/v1/bookings", HttpMethod.GET,
                new HttpEntity<>(headers), JsonNode.class);
        assertEquals(HttpStatus.OK, bookings.getStatusCode());
        assertEquals(0, bookings.getBody().get("totalElements").asInt());

        ResponseEntity<JsonNode> refreshed = http.postForEntity("/api/v1/auth/refresh",
                Map.of("refreshToken", session.getBody().get("refreshToken").asText()), JsonNode.class);
        assertEquals(HttpStatus.OK, refreshed.getStatusCode());
        assertEquals("WORKER", refreshed.getBody().get("role").asText());
    }

    @Test
    void pinLoginOverRealHttp() {
        User worker = pinUser(User.Role.WORKER);

        ResponseEntity<JsonNode> good = pinLoginOverHttp(worker.getPhone(), PIN);
        assertEquals(HttpStatus.OK, good.getStatusCode());
        assertEquals("WORKER", good.getBody().get("role").asText());

        ResponseEntity<JsonNode> bad = pinLoginOverHttp(worker.getPhone(), WRONG_PIN);
        assertEquals(HttpStatus.UNAUTHORIZED, bad.getStatusCode());
        assertEquals(401, bad.getBody().get("status").asInt());
        assertEquals(REJECTED, bad.getBody().get("message").asText());
    }

    private ResultActions login(String phone, String pin) throws Exception {
        return mvc.perform(post("/api/v1/auth/pin-login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("phone", phone, "pin", pin))));
    }

    private void expectRejected(String phone, String pin) throws Exception {
        login(phone, pin)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value(REJECTED));
    }

    // The default client (HttpURLConnection) throws instead of returning a 401 to
    // a POST, so these calls use the JDK's HttpClient.
    private ResponseEntity<JsonNode> pinLoginOverHttp(String phone, String pin) {
        RestTemplate client = new RestTemplate(new JdkClientHttpRequestFactory());
        client.setErrorHandler(new NoOpResponseErrorHandler());
        return client.postForEntity(http.getRootUri() + "/api/v1/auth/pin-login",
                Map.of("phone", phone, "pin", pin), JsonNode.class);
    }

    private List<AuditEvent> lockEvents(User user) {
        String entityId = user.getRole() == User.Role.WORKER
                ? audit.workerPseudonym(user.getId())
                : String.valueOf(user.getId());
        return events.findByEntityTypeAndEntityIdOrderByIdAsc("user", entityId);
    }

    private User pinUser(User.Role role) {
        User user = User.builder()
                .name("Pin User")
                .password(passwordEncoder.encode(UUID.randomUUID().toString()))
                .role(role)
                .build();
        user.setPhone(randomPhone());
        user.setPinHash(passwordEncoder.encode(PIN));
        return users.save(user);
    }

    private static String randomPhone() {
        return "9" + String.format("%09d", ThreadLocalRandom.current().nextInt(1_000_000_000));
    }
}
