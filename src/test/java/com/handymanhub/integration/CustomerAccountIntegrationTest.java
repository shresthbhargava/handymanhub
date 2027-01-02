package com.handymanhub.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.support.MutableClock;
import com.handymanhub.support.PilotFixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A customer's own account: name and email, renaming, and changing the password
 * (the current one checked, the new one at least 8, every other session ended,
 * rate-limited). Only customers.
 */
@ExtendWith(OutputCaptureExtension.class)
class CustomerAccountIntegrationTest extends AbstractIntegrationTest {

    @Autowired PilotFixtures fixtures;
    @Autowired TestRestTemplate http;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired MutableClock clock;

    private String email;
    private String password;
    private JsonNode session;

    @BeforeEach
    void setUp() throws Exception {
        clock.set(Instant.now().truncatedTo(ChronoUnit.MICROS));
        http.getRestTemplate().setRequestFactory(new JdkClientHttpRequestFactory());
        email = "account-" + UUID.randomUUID() + "@test.invalid";
        password = "first-pass-" + UUID.randomUUID();
        ResponseEntity<String> registered = send(HttpMethod.POST, "/api/v1/auth/register", null,
                Map.of("name", "Asha Verma", "email", email, "password", password));
        assertEquals(HttpStatus.CREATED, registered.getStatusCode(), registered.getBody());
        session = json.readTree(registered.getBody());
    }

    @Test
    void aCustomerReadsTheirNameAndEmail() throws Exception {
        ResponseEntity<String> read = send(HttpMethod.GET, "/api/v1/me/account", token(), null);
        assertEquals(HttpStatus.OK, read.getStatusCode(), read.getBody());
        JsonNode account = json.readTree(read.getBody());
        assertEquals("Asha Verma", account.get("name").asText());
        assertEquals(email, account.get("email").asText());
        Set<String> fields = new HashSet<>();
        account.fieldNames().forEachRemaining(fields::add);
        assertEquals(Set.of("name", "email"), fields);
    }

    @Test
    void theNameIsTwoToAHundredCharactersAndRenamesTheCustomerRecordToo() throws Exception {
        for (String refused : List.of("", " ", "A", "  B  ", "x".repeat(101))) {
            assertEquals(HttpStatus.BAD_REQUEST, rename(refused).getStatusCode(), refused.length() + " characters");
        }
        assertEquals(HttpStatus.BAD_REQUEST, send(HttpMethod.PUT, "/api/v1/me/account/name", token(), Map.of())
                .getStatusCode());

        ResponseEntity<String> renamed = rename("  आशा वर्मा  ");
        assertEquals(HttpStatus.OK, renamed.getStatusCode(), renamed.getBody());
        assertEquals("आशा वर्मा", json.readTree(renamed.getBody()).get("name").asText());
        assertEquals("आशा वर्मा", jdbc.queryForObject("SELECT name FROM users WHERE email = ?", String.class, email));
        assertEquals("आशा वर्मा", jdbc.queryForObject("SELECT name FROM customers WHERE email = ?", String.class, email));
        assertEquals(HttpStatus.OK, rename("x".repeat(100)).getStatusCode());
        assertEquals(HttpStatus.OK, rename("Jo").getStatusCode());
    }

    @Test
    void changingThePasswordNeedsTheCurrentOneAndEndsEveryOtherSession() throws Exception {
        // A second phone signed in as the same customer.
        JsonNode other = login(password);
        String newPassword = "second-pass-" + UUID.randomUUID();

        ResponseEntity<String> changed = change(password, newPassword, refreshToken());
        assertEquals(HttpStatus.NO_CONTENT, changed.getStatusCode(), changed.getBody());

        // The other phone's session is over; this one's goes on.
        assertEquals(HttpStatus.UNAUTHORIZED, refresh(other.get("refreshToken").asText()).getStatusCode());
        assertEquals(HttpStatus.OK, refresh(refreshToken()).getStatusCode());
        // Only the new password logs in.
        assertEquals(HttpStatus.UNAUTHORIZED, loginResponse(password).getStatusCode());
        assertEquals(HttpStatus.OK, loginResponse(newPassword).getStatusCode());
    }

    @Test
    void withoutItsOwnTokenEverySessionEnds() {
        assertEquals(HttpStatus.NO_CONTENT, change(password, "another-pass-1", null).getStatusCode());
        assertEquals(HttpStatus.UNAUTHORIZED, refresh(refreshToken()).getStatusCode());
    }

    @Test
    void aWrongCurrentPasswordOrAShortNewOneChangesNothing(CapturedOutput output) throws Exception {
        JsonNode other = login(password);
        assertEquals(HttpStatus.BAD_REQUEST, change("wrong-password", "new-password-1", refreshToken()).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, change(password, "short7!", refreshToken()).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, change(password, "x".repeat(73), refreshToken()).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, send(HttpMethod.POST, "/api/v1/me/account/password", token(),
                Map.of("newPassword", "new-password-1")).getStatusCode());

        assertEquals(HttpStatus.OK, loginResponse(password).getStatusCode());
        assertEquals(HttpStatus.OK, refresh(other.get("refreshToken").asText()).getStatusCode());
        assertFalse(output.getAll().contains(password), "a password reached the log");
        assertFalse(output.getAll().contains("new-password-1"), "a password reached the log");
    }

    @Test
    void atMostFiveTriesInFifteenMinutes() {
        for (int i = 0; i < 5; i++) {
            assertEquals(HttpStatus.BAD_REQUEST, change("wrong-" + i, "new-password-1", null).getStatusCode());
        }
        ResponseEntity<String> refused = change(password, "new-password-1", null);
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, refused.getStatusCode());
        assertNotNull(refused.getHeaders().getFirst("Retry-After"));
        assertEquals(HttpStatus.OK, loginResponse(password).getStatusCode());

        clock.set(clock.instant().plus(15, ChronoUnit.MINUTES).plusSeconds(1));
        assertEquals(HttpStatus.NO_CONTENT, change(password, "new-password-1", null).getStatusCode());
    }

    @Test
    void onlyCustomersHaveAnAccountHere() {
        List<String> others = List.of(fixtures.admin().token(), fixtures.worker(null).token(),
                fixtures.mentor(fixtures.trade().tradeId()).token(), fixtures.assessor().token());
        for (String other : others) {
            assertEquals(HttpStatus.FORBIDDEN, send(HttpMethod.GET, "/api/v1/me/account", other, null).getStatusCode());
            assertEquals(HttpStatus.FORBIDDEN, send(HttpMethod.PUT, "/api/v1/me/account/name", other,
                    Map.of("name", "Someone")).getStatusCode());
            assertEquals(HttpStatus.FORBIDDEN, send(HttpMethod.POST, "/api/v1/me/account/password", other,
                    Map.of("currentPassword", "x", "newPassword", "new-password-1")).getStatusCode());
        }
        assertEquals(HttpStatus.UNAUTHORIZED, send(HttpMethod.GET, "/api/v1/me/account", null, null).getStatusCode());
    }

    /** The pilot server has no marketplace: no customer account screens either. */
    @Nested
    @TestPropertySource(properties = "app.marketplace.public=false")
    class WithTheMarketplaceClosed {

        @Autowired PilotFixtures ownFixtures;
        @Autowired TestRestTemplate ownHttp;

        @Test
        void nobodyReachesThem() {
            ownHttp.getRestTemplate().setRequestFactory(new JdkClientHttpRequestFactory());
            for (String token : List.of(ownFixtures.customer().token(), ownFixtures.admin().token())) {
                for (String path : List.of("/api/v1/me/account", "/api/v1/me/addresses", "/api/v1/me/problems")) {
                    HttpHeaders headers = new HttpHeaders();
                    headers.setBearerAuth(token);
                    assertEquals(HttpStatus.FORBIDDEN, ownHttp.exchange(path, HttpMethod.GET,
                            new HttpEntity<>(headers), String.class).getStatusCode(), path);
                }
            }
        }
    }

    // ── helpers ──────────────────────────────────────────────────

    private String token() {
        return session.get("token").asText();
    }

    private String refreshToken() {
        return session.get("refreshToken").asText();
    }

    private ResponseEntity<String> rename(String name) {
        return send(HttpMethod.PUT, "/api/v1/me/account/name", token(), Map.of("name", name));
    }

    private ResponseEntity<String> change(String current, String next, String keep) {
        Map<String, Object> body = new HashMap<>();
        body.put("currentPassword", current);
        body.put("newPassword", next);
        if (keep != null) body.put("refreshToken", keep);
        return send(HttpMethod.POST, "/api/v1/me/account/password", token(), body);
    }

    private ResponseEntity<String> refresh(String refreshToken) {
        return send(HttpMethod.POST, "/api/v1/auth/refresh", null, Map.of("refreshToken", refreshToken));
    }

    private ResponseEntity<String> loginResponse(String withPassword) {
        return send(HttpMethod.POST, "/api/v1/auth/login", null, Map.of("email", email, "password", withPassword));
    }

    private JsonNode login(String withPassword) throws Exception {
        ResponseEntity<String> response = loginResponse(withPassword);
        assertEquals(HttpStatus.OK, response.getStatusCode(), response.getBody());
        return json.readTree(response.getBody());
    }

    private ResponseEntity<String> send(HttpMethod method, String url, String token, Object body) {
        HttpHeaders headers = new HttpHeaders();
        if (token != null) headers.setBearerAuth(token);
        if (body != null) headers.setContentType(MediaType.APPLICATION_JSON);
        return http.exchange(url, method, new HttpEntity<>(body, headers), String.class);
    }
}
