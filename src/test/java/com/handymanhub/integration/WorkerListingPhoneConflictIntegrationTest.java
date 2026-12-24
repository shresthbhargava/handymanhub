package com.handymanhub.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.support.PilotFixtures;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import static org.junit.jupiter.api.Assertions.*;

/** A phone already on another listing is a 409 over real HTTP, not a server error. */
class WorkerListingPhoneConflictIntegrationTest extends AbstractIntegrationTest {

    @Autowired PilotFixtures fixtures;
    @Autowired TestRestTemplate http;

    @Test
    void creatingAListingWithATakenPhoneIsAConflict() {
        String admin = fixtures.admin().token();
        String taken = phone();
        send(HttpStatus.CREATED, admin, HttpMethod.POST, "/api/v1/workers", listing(taken));

        JsonNode refused = send(HttpStatus.CONFLICT, admin, HttpMethod.POST, "/api/v1/workers", listing(taken));

        assertEquals("Phone already registered: " + taken, refused.get("message").asText());
    }

    @Test
    void movingAListingToATakenPhoneIsAConflictAndChangesNothing() {
        String admin = fixtures.admin().token();
        String taken = phone();
        String own = phone();
        send(HttpStatus.CREATED, admin, HttpMethod.POST, "/api/v1/workers", listing(taken));
        long id = send(HttpStatus.CREATED, admin, HttpMethod.POST, "/api/v1/workers", listing(own))
                .get("id").asLong();
        String url = "/api/v1/workers/" + id;

        JsonNode refused = send(HttpStatus.CONFLICT, admin, HttpMethod.PUT, url, listing(taken));

        assertEquals("Phone already registered: " + taken, refused.get("message").asText());
        assertEquals(own, send(HttpStatus.OK, admin, HttpMethod.GET, url, null).get("phone").asText());
        // Its own number is not "taken".
        send(HttpStatus.OK, admin, HttpMethod.PUT, url, listing(own));
    }

    private static Map<String, Object> listing(String phone) {
        return Map.of("name", "Listed Worker", "phone", phone, "dailyRate", 500);
    }

    private JsonNode send(HttpStatus expected, String token, HttpMethod method, String url,
                          Map<String, Object> body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        ResponseEntity<JsonNode> response =
                http.exchange(url, method, new HttpEntity<>(body, headers), JsonNode.class);
        assertEquals(expected, response.getStatusCode(), String.valueOf(response.getBody()));
        return response.getBody();
    }

    private static String phone() {
        return "9" + String.format("%09d", ThreadLocalRandom.current().nextLong(1_000_000_000L));
    }
}
