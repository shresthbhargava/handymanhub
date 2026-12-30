package com.handymanhub.integration;

import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.support.PilotFixtures;
import com.handymanhub.support.PilotFixtures.TestWorker;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// The pilot server (application-pilot.yml) has app.passport.enabled=false until
// a consent version covers sharing a passport: every passport endpoint is a 404.
@AutoConfigureMockMvc
@TestPropertySource(properties = "app.passport.enabled=false")
class PassportDisabledIntegrationTest extends AbstractIntegrationTest {

    @Autowired PilotFixtures fixtures;
    @Autowired MockMvc mvc;

    @Test
    void everyPassportEndpointIsNotFound() throws Exception {
        TestWorker worker = fixtures.worker(null);

        mvc.perform(post("/api/v1/me/passport").header("Authorization", "Bearer " + worker.token())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"FULL\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/me/passport/revoke").header("Authorization", "Bearer " + worker.token()))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/passport/status").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pid\":\"AAAAAAAAAAAAAAAAAAAAAA\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/passport/keys")).andExpect(status().isNotFound());
        mvc.perform(head("/api/v1/passport/keys")).andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/admin/workers/" + worker.workerProfileId() + "/passports/revoke")
                        .header("Authorization", "Bearer " + fixtures.admin().token()))
                .andExpect(status().isNotFound());
    }
}
