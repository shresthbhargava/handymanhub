package com.handymanhub.integration;

import com.handymanhub.identity.User;

import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.identity.dto.response.AuthResponseDto;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class AuthIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private JdbcTemplate jdbc;

    private Map<String, String> registerBody(String email, String password) {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("email", email);
        body.put("password", password);
        body.put("name", "Test User");
        body.put("role", "CUSTOMER");
        return body;
    }

    @Test
    void register_createsUserAndReturnsTokens() {
        ResponseEntity<AuthResponseDto> response = restTemplate.postForEntity(
                "/api/v1/auth/register", registerBody("testuser@example.com", "StrongPass123!"),
                AuthResponseDto.class);

        assertEquals(HttpStatus.CREATED, response.getStatusCode());
        assertNotNull(response.getBody());
        assertNotNull(response.getBody().getToken());
        assertNotNull(response.getBody().getRefreshToken());
        assertNotNull(response.getBody().getUserId());
    }

    @Test
    void login_returnsTokensForExistingUser() {
        restTemplate.postForEntity("/api/v1/auth/register",
                registerBody("loginuser@example.com", "StrongPass123!"), AuthResponseDto.class);

        ResponseEntity<AuthResponseDto> response = restTemplate.postForEntity(
                "/api/v1/auth/login", registerBody("loginuser@example.com", "StrongPass123!"),
                AuthResponseDto.class);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertNotNull(response.getBody().getToken());
    }

    // The sign-up page asks for 8 or more; the server holds the line too.
    @Test
    void register_needsAPasswordOfAtLeastEightCharacters() {
        String email = "short-" + UUID.randomUUID() + "@example.com";

        ResponseEntity<String> refused = restTemplate.postForEntity(
                "/api/v1/auth/register", registerBody(email, "Seven77"), String.class);

        assertEquals(HttpStatus.BAD_REQUEST, refused.getStatusCode());
        assertTrue(refused.getBody().contains("\"password\""), refused.getBody());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE email = ?", Integer.class, email));

        ResponseEntity<AuthResponseDto> created = restTemplate.postForEntity(
                "/api/v1/auth/register", registerBody(email, "Eight888"), AuthResponseDto.class);
        assertEquals(HttpStatus.CREATED, created.getStatusCode());
        assertNotNull(created.getBody().getCustomerId());
    }

    @Test
    void register_duplicateEmail_returns400() {
        restTemplate.postForEntity("/api/v1/auth/register",
                registerBody("dup@example.com", "StrongPass123!"), AuthResponseDto.class);

        ResponseEntity<String> response = restTemplate.postForEntity(
                "/api/v1/auth/register", registerBody("dup@example.com", "StrongPass123!"),
                String.class);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        // What the sign-up page tells apart from a password that is too short.
        assertTrue(response.getBody().contains("Email already registered"), response.getBody());
    }

    @Test
    void refreshToken_rotation_works() {
        ResponseEntity<AuthResponseDto> reg = restTemplate.postForEntity(
                "/api/v1/auth/register", registerBody("refresh@example.com", "StrongPass123!"),
                AuthResponseDto.class);

        String originalRefreshToken = reg.getBody().getRefreshToken();

        Map<String, String> refreshBody = new LinkedHashMap<>();
        refreshBody.put("refreshToken", originalRefreshToken);

        ResponseEntity<AuthResponseDto> refreshResponse = restTemplate.postForEntity(
                "/api/v1/auth/refresh", refreshBody, AuthResponseDto.class);

        assertEquals(HttpStatus.OK, refreshResponse.getStatusCode());
        assertNotNull(refreshResponse.getBody().getToken());

        String newRefreshToken = refreshResponse.getBody().getRefreshToken();
        assertNotEquals(originalRefreshToken, newRefreshToken, "Token should rotate");
    }

    @Test
    void refreshToken_reuse_isRejected() {
        ResponseEntity<AuthResponseDto> reg = restTemplate.postForEntity(
                "/api/v1/auth/register", registerBody("reuse@example.com", "StrongPass123!"),
                AuthResponseDto.class);

        String originalRefreshToken = reg.getBody().getRefreshToken();

        Map<String, String> refreshBody = new LinkedHashMap<>();
        refreshBody.put("refreshToken", originalRefreshToken);
        restTemplate.postForEntity("/api/v1/auth/refresh", refreshBody, AuthResponseDto.class);

        ResponseEntity<String> reuseResponse = restTemplate.postForEntity(
                "/api/v1/auth/refresh", refreshBody, String.class);

        assertTrue(reuseResponse.getStatusCode() == HttpStatus.UNAUTHORIZED
                        || reuseResponse.getStatusCode() == HttpStatus.BAD_REQUEST,
                "Reused token should be rejected");
    }

    // app.registration.enabled defaults to true: only the pilot server closes it.
    @Test
    void registrationOpenByDefault() {
        String email = "open-" + UUID.randomUUID() + "@example.com";

        ResponseEntity<AuthResponseDto> response = restTemplate.postForEntity(
                "/api/v1/auth/register", registerBody(email, "StrongPass123!"), AuthResponseDto.class);

        assertEquals(HttpStatus.CREATED, response.getStatusCode());
        assertEquals(1, usersWithEmail(email));
    }

    private int usersWithEmail(String email) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE email = ?", Integer.class, email);
    }

    /** A second application context, as on the pilot server: no self-registration. */
    @Nested
    @TestPropertySource(properties = "app.registration.enabled=false")
    class WhenRegistrationIsClosed {

        @Autowired TestRestTemplate ownHttp;
        @Autowired JdbcTemplate ownJdbc;

        @Test
        void registrationClosedReturns403AndCreatesNoUser() {
            String email = "closed-" + UUID.randomUUID() + "@example.com";

            ResponseEntity<String> response = ownHttp.postForEntity(
                    "/api/v1/auth/register", registerBody(email, "StrongPass123!"), String.class);

            assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());
            assertTrue(response.getBody().contains("\"message\":\"Registration is closed\""), response.getBody());
            assertEquals(0, ownJdbc.queryForObject("SELECT COUNT(*) FROM users WHERE email = ?",
                    Integer.class, email));
            assertEquals(0, ownJdbc.queryForObject("SELECT COUNT(*) FROM customers WHERE email = ?",
                    Integer.class, email));
        }
    }
}
