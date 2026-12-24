package com.handymanhub.integration;

import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.identity.dto.response.AuthResponseDto;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;

import java.util.Date;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** The token's subject is the user id, so accounts without an email can log in. */
class TokenSubjectIntegrationTest extends AbstractIntegrationTest {

    @Autowired private TestRestTemplate restTemplate;
    @Value("${jwt.secret}") private String secret;

    @Test
    void tokenFromBeforeTheChangeGets401() {
        // A replica of a pre-change token for a real account: email subject, plus
        // that user's real id in the userId claim, which must not be trusted.
        String email = uniqueEmail();
        Long userId = register(email);
        String oldStyle = Jwts.builder()
                .subject(email)
                .claim("role", "CUSTOMER")
                .claim("name", "Token Subject")
                .claim("userId", userId)
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 3_600_000L))
                .signWith(Keys.hmacShaKeyFor(HexFormat.of().parseHex(secret)))
                .compact();

        ResponseEntity<String> response = getBookings(oldStyle);

        assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode());
        assertTrue(response.getBody().contains("\"status\":401"), response.getBody());
    }

    @Test
    void customerLoginStillWorksEndToEnd() {
        String email = uniqueEmail();
        register(email);
        ResponseEntity<AuthResponseDto> login = restTemplate.postForEntity("/api/v1/auth/login",
                Map.of("email", email, "password", "StrongPass123!"), AuthResponseDto.class);
        assertEquals(HttpStatus.OK, login.getStatusCode());

        assertEquals(HttpStatus.OK, getBookings(login.getBody().getToken()).getStatusCode());
    }

    private static String uniqueEmail() {
        return "token-subject-" + UUID.randomUUID() + "@example.com";
    }

    private Long register(String email) {
        ResponseEntity<AuthResponseDto> response = restTemplate.postForEntity("/api/v1/auth/register",
                Map.of("email", email, "password", "StrongPass123!", "name", "Token Subject"),
                AuthResponseDto.class);
        assertEquals(HttpStatus.CREATED, response.getStatusCode());
        return response.getBody().getUserId();
    }

    private ResponseEntity<String> getBookings(String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return restTemplate.exchange("/api/v1/bookings", HttpMethod.GET,
                new HttpEntity<>(headers), String.class);
    }
}
