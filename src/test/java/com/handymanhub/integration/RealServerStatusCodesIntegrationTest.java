package com.handymanhub.integration;

import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.identity.dto.response.AuthResponseDto;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Runs over real HTTP, not MockMvc. In a servlet container a 403 is sent via
 * sendError(), which forwards to /error. If that dispatch is not permitted,
 * Spring Security sees an anonymous request and turns every 403 into a 401.
 * MockMvc does not perform error dispatches, so it cannot catch this.
 */
class RealServerStatusCodesIntegrationTest extends AbstractIntegrationTest {

    @Autowired TestRestTemplate http;

    @Test
    void forbiddenIsReportedAs403NotAs401() {
        String email = "real-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
        ResponseEntity<AuthResponseDto> reg = http.postForEntity("/api/v1/auth/register",
                Map.of("name", "Real", "email", email, "password", "StrongPass123!"), AuthResponseDto.class);
        assertEquals(HttpStatus.CREATED, reg.getStatusCode());

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(reg.getBody().getToken());
        ResponseEntity<String> res = http.exchange("/api/v1/customers", HttpMethod.GET,
                new HttpEntity<>(headers), String.class);

        assertEquals(HttpStatus.FORBIDDEN, res.getStatusCode());
    }

    @Test
    void anonymousOnProtectedEndpointIs401() {
        ResponseEntity<String> res = http.getForEntity("/api/v1/bookings", String.class);
        assertEquals(HttpStatus.UNAUTHORIZED, res.getStatusCode());
    }
}
