package com.handymanhub.integration;

import com.handymanhub.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Browsers keep stale tokens around. An expired, tampered or garbage token must
 * be treated as "not logged in", never as a server error.
 */
@AutoConfigureMockMvc
class InvalidTokenIntegrationTest extends AbstractIntegrationTest {

    @Autowired MockMvc mvc;

    // Signed with a different key, so the signature check fails.
    private static final String FORGED =
            "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJhZG1pbkBleGFtcGxlLmNvbSIsInJvbGUiOiJBRE1JTiJ9."
                    + "c2lnbmF0dXJlLXRoYXQtZG9lcy1ub3QtbWF0Y2gtYW55LWtleQ";

    @Test
    void garbageTokenOnPublicEndpointIsTreatedAsAnonymous() throws Exception {
        mvc.perform(get("/api/v1/skills").header("Authorization", "Bearer not-a-jwt"))
                .andExpect(status().isOk());
    }

    @Test
    void forgedTokenOnPublicEndpointIsTreatedAsAnonymous() throws Exception {
        mvc.perform(get("/api/v1/skills").header("Authorization", "Bearer " + FORGED))
                .andExpect(status().isOk());
    }

    @Test
    void garbageTokenOnProtectedEndpointGetsJson401() throws Exception {
        mvc.perform(get("/api/v1/bookings").header("Authorization", "Bearer not-a-jwt"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
    }
}
