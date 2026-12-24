package com.handymanhub.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.marketplace.service.ContractorService;
import com.handymanhub.marketplace.service.WorkerService;
import com.handymanhub.support.PilotFixtures;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import static org.junit.jupiter.api.Assertions.*;

/** What the public worker endpoints give away: no phone numbers, and no sign of who withdrew. */
class WorkerListingPrivacyIntegrationTest extends AbstractIntegrationTest {

    @Autowired PilotFixtures fixtures;
    @Autowired WorkerService workerService;
    @Autowired ContractorService contractorService;
    @Autowired TestRestTemplate http;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    @Test
    void onlyAnAdminSeesAListingsPhone() throws Exception {
        String phone = "8" + digits(9);
        String pincode = digits(6);
        Long contractorId = contractorService.create("Contractor", "7" + digits(9), null, "110001", "Co").getId();
        Long id = workerService.create("Listed Worker", phone, pincode, new BigDecimal("500"), contractorId).getId();
        List<String> urls = List.of("/api/v1/workers?pincode=" + pincode,
                "/api/v1/workers/" + id,
                "/api/v1/workers/available?pincode=" + pincode,
                "/api/v1/workers/contractor/" + contractorId);

        List<String> others = new ArrayList<>();
        others.add(null);
        others.add(fixtures.customer().token());
        others.add(fixtures.worker(null).token());
        others.add(fixtures.mentor(fixtures.trade().tradeId()).token());
        others.add(fixtures.assessor().token());
        String admin = fixtures.admin().token();

        for (String url : urls) {
            for (String token : others) {
                ResponseEntity<String> response = read(url, token);
                assertEquals(HttpStatus.OK, response.getStatusCode(), url);
                JsonNode listing = listing(response);
                assertEquals(id, listing.get("id").asLong(), url);
                assertTrue(listing.get("phone").isNull(), url);
                assertFalse(response.getBody().contains(phone), url);
            }
            assertEquals(phone, listing(read(url, admin)).get("phone").asText(), url);
        }
    }

    @Test
    void anUnknownListingAnswersLikeAWithdrawnOne() {
        Long withdrawn = workerService.create("Gone Worker", "8" + digits(9), null, new BigDecimal("500"), null)
                .getId();
        jdbc.update("UPDATE workers SET withdrawn_at = CURRENT_TIMESTAMP WHERE id = ?", withdrawn);
        long unknown = 999_999_999L;

        for (String url : List.of("/api/v1/workers/%d", "/api/v1/workers/%d/skills",
                "/api/v1/workers/%d/rating", "/api/v1/reviews/worker/%d")) {
            ResponseEntity<String> gone = read(url.formatted(withdrawn), null);
            ResponseEntity<String> never = read(url.formatted(unknown), null);

            assertEquals(HttpStatus.NOT_FOUND, gone.getStatusCode(), url);
            assertEquals(HttpStatus.NOT_FOUND, never.getStatusCode(), url);
            // Identical but for the time and the id the caller itself sent.
            assertEquals(comparable(gone, withdrawn), comparable(never, unknown), url);
        }
    }

    private static String comparable(ResponseEntity<String> response, long id) {
        return response.getBody()
                .replaceAll("\"timestamp\":\"[^\"]*\"", "\"timestamp\":\"\"")
                .replace("id:" + id, "id:ID");
    }

    private ResponseEntity<String> read(String url, String token) {
        HttpHeaders headers = new HttpHeaders();
        if (token != null) {
            headers.setBearerAuth(token);
        }
        return http.exchange(url, HttpMethod.GET, new HttpEntity<>(headers), String.class);
    }

    /** The one listing in a single or paged response. */
    private JsonNode listing(ResponseEntity<String> response) throws Exception {
        JsonNode body = json.readTree(response.getBody());
        if (!body.has("content")) {
            return body;
        }
        assertEquals(1, body.get("content").size(), response.getBody());
        return body.get("content").get(0);
    }

    private static String digits(int count) {
        StringBuilder digits = new StringBuilder();
        for (int i = 0; i < count; i++) {
            digits.append(ThreadLocalRandom.current().nextInt(10));
        }
        return digits.toString();
    }
}
