package com.handymanhub.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.evidence.media.MediaStore;
import com.handymanhub.support.EvidenceFlows;
import com.handymanhub.support.PilotFixtures;
import com.handymanhub.support.PilotFixtures.TaskRef;
import com.handymanhub.support.PilotFixtures.TestStaff;
import com.handymanhub.support.PilotFixtures.TestWorker;
import com.handymanhub.support.PilotFixtures.TradeRef;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// The test profile signs with the public RFC 8032 TEST 1 pair and allows it.
// As in a real deployment (allow-test-key unset, false): issuing answers 503
// and the key is not published.
@AutoConfigureMockMvc
@TestPropertySource(properties = "app.passport.allow-test-key=false")
class PassportTestKeyRefusedIntegrationTest extends AbstractIntegrationTest {

    @Autowired PilotFixtures fixtures;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired MediaStore store;
    @Autowired JdbcTemplate jdbc;

    @Test
    void issuingIsUnavailableAndTheKeyIsNotPublished() throws Exception {
        TradeRef trade = fixtures.trade();
        TaskRef task = fixtures.task(trade.tradeId(), 3, false);
        TestStaff mentor = fixtures.mentor(trade.tradeId());
        TestWorker worker = fixtures.worker(null);
        EvidenceFlows flows = new EvidenceFlows(mvc, json, store);
        flows.assess(mentor.token(), flows.submit(worker.token(), null, task.taskId(), "2001-02-03T04:05:06Z"),
                Map.of("decision", "APPROVED", "rating", 4, "confidence", 4)).andExpect(status().isCreated());

        mvc.perform(post("/api/v1/me/passport").header("Authorization", "Bearer " + worker.token())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"FULL\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("RFC 8032 test key")));
        mvc.perform(get("/api/v1/passport/keys"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-cache"))
                .andExpect(jsonPath("$.keys.length()").value(0));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM passports WHERE worker_profile_id = ?",
                Integer.class, worker.workerProfileId()));
    }
}
