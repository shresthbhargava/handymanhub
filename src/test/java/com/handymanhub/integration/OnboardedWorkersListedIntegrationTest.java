package com.handymanhub.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.marketplace.model.Skill;
import com.handymanhub.marketplace.repository.SkillRepository;
import com.handymanhub.marketplace.service.WorkerSkillService;
import com.handymanhub.support.PilotFixtures;
import com.handymanhub.support.PilotFixtures.TestCustomer;
import com.handymanhub.support.PilotFixtures.TestWorker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * With app.marketplace.list-onboarded-workers on, a customer finds and books a
 * worker who can log in, and that worker takes the job: the whole hire flow.
 * Off (the default, WorkerListingPrivacyIntegrationTest) such a listing is private.
 */
@TestPropertySource(properties = "app.marketplace.list-onboarded-workers=true")
class OnboardedWorkersListedIntegrationTest extends AbstractIntegrationTest {

    private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");

    @Autowired PilotFixtures fixtures;
    @Autowired WorkerSkillService workerSkillService;
    @Autowired SkillRepository skills;
    @Autowired TestRestTemplate http;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    private TestCustomer customer;
    private TestWorker worker;
    private Long skillId;
    private String pincode;

    @BeforeEach
    void setUp() {
        http.getRestTemplate().setRequestFactory(new JdkClientHttpRequestFactory());
        customer = fixtures.customer();
        worker = fixtures.worker(null);
        pincode = String.valueOf(100_000 + new Random().nextInt(900_000));
        jdbc.update("UPDATE workers SET pincode = ? WHERE id = ?", pincode, worker.workerListingId());
        Skill skill = new Skill();
        skill.setName("Listed skill " + UUID.randomUUID());
        skill.setCategory("Test");
        skillId = skills.save(skill).getId();
        workerSkillService.assign(worker.workerListingId(), skillId, 3);
    }

    @Test
    void aCustomerFindsBooksAndHearsBackFromAWorkerWhoLogsIn() throws Exception {
        JsonNode found = json.readTree(send(HttpMethod.GET,
                "/api/v1/workers/search?skillId=" + skillId + "&pincode=" + pincode, customer.token(), null).getBody());
        assertEquals(1, found.size());
        assertEquals(worker.workerListingId(), found.get(0).get("workerId").asLong());
        ResponseEntity<String> profile = send(HttpMethod.GET, "/api/v1/workers/" + worker.workerListingId(),
                customer.token(), null);
        assertEquals(HttpStatus.OK, profile.getStatusCode());
        assertFalse(json.readTree(profile.getBody()).has("phone"));

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("customerId", customer.customerId());
        body.put("workerId", worker.workerListingId());
        body.put("skillId", skillId);
        body.put("scheduledDate", LocalDate.now(INDIA).toString());
        body.put("durationDays", 2);
        ResponseEntity<String> booked = send(HttpMethod.POST, "/api/v1/bookings", customer.token(), body);
        assertEquals(HttpStatus.CREATED, booked.getStatusCode(), booked.getBody());
        long id = json.readTree(booked.getBody()).get("id").asLong();

        assertEquals(HttpStatus.OK, send(HttpMethod.POST, "/api/v1/me/bookings/" + id + "/status", worker.token(),
                Map.of("next", "CONFIRMED")).getStatusCode());
        assertEquals(HttpStatus.CREATED, send(HttpMethod.POST, "/api/v1/bookings/" + id + "/messages",
                worker.token(), Map.of("body", "See you tomorrow")).getStatusCode());
        JsonNode mine = json.readTree(send(HttpMethod.GET, "/api/v1/bookings/" + id, customer.token(), null).getBody());
        assertEquals("CONFIRMED", mine.get("status").asText());
    }

    @Test
    void aWithdrawnListingStaysHidden() {
        jdbc.update("UPDATE workers SET withdrawn_at = CURRENT_TIMESTAMP WHERE id = ?", worker.workerListingId());

        assertEquals(HttpStatus.NOT_FOUND, send(HttpMethod.GET, "/api/v1/workers/" + worker.workerListingId(),
                customer.token(), null).getStatusCode());
        assertEquals("[]", send(HttpMethod.GET, "/api/v1/workers/search?skillId=" + skillId + "&pincode=" + pincode,
                customer.token(), null).getBody());
    }

    private ResponseEntity<String> send(HttpMethod method, String url, String token, Object body) {
        HttpHeaders headers = new HttpHeaders();
        if (token != null) {
            headers.setBearerAuth(token);
        }
        if (body != null) {
            headers.setContentType(MediaType.APPLICATION_JSON);
        }
        return http.exchange(url, method, new HttpEntity<>(body, headers), String.class);
    }
}
