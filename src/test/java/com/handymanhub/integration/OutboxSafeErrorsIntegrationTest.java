package com.handymanhub.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.identity.repository.UserRepository;
import com.handymanhub.pilot.service.ConsentWithdrawalService;
import com.handymanhub.support.PilotFixtures;
import com.handymanhub.support.PilotFixtures.TaskRef;
import com.handymanhub.support.PilotFixtures.TestWorker;
import com.handymanhub.support.PilotFixtures.TradeRef;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The phone app's outbox retries anything answered with a 5xx, so a client
 * mistake must be answered with a 4xx.
 */
@AutoConfigureMockMvc
class OutboxSafeErrorsIntegrationTest extends AbstractIntegrationTest {

    @Autowired PilotFixtures fixtures;
    @Autowired ConsentWithdrawalService withdrawals;
    @Autowired UserRepository users;
    @Autowired MockMvc mvc;
    @Autowired TestRestTemplate http;
    @Autowired ObjectMapper json;

    private TaskRef task;
    private TestWorker worker;

    @BeforeEach
    void setUp() {
        task = fixtures.task(fixtures.trade().tradeId(), 3, false);
        worker = fixtures.worker(null);
    }

    @Test
    void missingRequiredParameterIs400() throws Exception {
        mvc.perform(get("/api/v1/workers/available"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message").exists())
                .andExpect(jsonPath("$.timestamp").exists());
    }

    @Test
    void wrongMethodIs405() throws Exception {
        mvc.perform(patch("/api/v1/evidence/" + UUID.randomUUID())
                        .header("Authorization", "Bearer " + worker.token()))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().string("Allow", org.hamcrest.Matchers.containsString("PUT")))
                .andExpect(jsonPath("$.status").value(405))
                .andExpect(jsonPath("$.message").exists());
    }

    @Test
    void wrongContentTypeIs415() throws Exception {
        String path = "/api/v1/evidence/" + UUID.randomUUID();
        mvc.perform(put(path)
                        .header("Authorization", "Bearer " + worker.token())
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("not json"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.status").value(415))
                .andExpect(jsonPath("$.message").exists());

        // And through the real servlet container, which MockMvc only imitates.
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(worker.token());
        headers.setContentType(MediaType.TEXT_PLAIN);
        ResponseEntity<String> real = http.exchange(path, HttpMethod.PUT,
                new HttpEntity<>("not json", headers), String.class);
        assertEquals(HttpStatus.UNSUPPORTED_MEDIA_TYPE, real.getStatusCode());
    }

    // A phone whose clock is wrong must not lose its evidence.
    @Test
    void deviceTimeOutsideTheColumnRangeIsStoredAsNull() throws Exception {
        for (String deviceTime : new String[] {"+10000-01-01T00:00:00Z", "1969-12-31T23:59:59Z"}) {
            UUID id = UUID.randomUUID();
            Map<String, Object> body = body(deviceTime);

            send(id, body)
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.deviceCapturedAt").isEmpty());
            send(id, body)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.deviceCapturedAt").isEmpty());
        }
    }

    // The withdrawn worker's own token is refused outright, so the retry that
    // still reaches the item is a mentor's, for a capture they assisted.
    @Test
    void retryOfAWithdrawnItemSaysWithdrawn() throws Exception {
        TradeRef trade = fixtures.trade();
        task = fixtures.task(trade.tradeId(), 3, false);
        String mentor = fixtures.mentor(trade.tradeId()).token();
        UUID id = UUID.randomUUID();
        Map<String, Object> body = body("2026-01-01T10:00:00Z");
        body.put("workerProfileId", worker.workerProfileId());
        send(mentor, id, body).andExpect(status().isCreated());
        withdrawals.withdraw(users.findById(fixtures.admin().userId()).orElseThrow(), worker.workerProfileId());

        send(mentor, id, body)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Evidence was withdrawn"));
    }

    private Map<String, Object> body(String deviceCapturedAt) {
        Map<String, Object> body = new HashMap<>();
        body.put("taskId", task.taskId());
        body.put("deviceCapturedAt", deviceCapturedAt);
        body.put("note", "Fan fitted");
        return body;
    }

    private ResultActions send(UUID id, Map<String, Object> body) throws Exception {
        return send(worker.token(), id, body);
    }

    private ResultActions send(String token, UUID id, Map<String, Object> body) throws Exception {
        return mvc.perform(put("/api/v1/evidence/" + id)
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body)));
    }
}
