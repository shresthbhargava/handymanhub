package com.handymanhub.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.identity.ConsentMethod;
import com.handymanhub.identity.User;
import com.handymanhub.identity.model.Consent;
import com.handymanhub.identity.repository.ConsentRepository;
import com.handymanhub.identity.repository.UserRepository;
import com.handymanhub.identity.service.PinLoginService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// The release that moves consent.current-version: a worker who agreed to
// consent-v1 is behind until they agree to the new text. Its own database, so
// that starting this context doesn't recreate the other tests' tables. The whole
// datasource is pinned, as in FlywayOnH2IntegrationTest: CI's MySQL job sets the
// driver, dialect and schema handling through environment variables.
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "consent.current-version=consent-test-v2",
        "spring.datasource.url=jdbc:h2:mem:reconsent_v2;MODE=MySQL",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect",
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop"})
class ReconsentNewVersionIntegrationTest extends AbstractIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserRepository users;
    @Autowired ConsentRepository consents;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired PinLoginService pinLogin;

    @Test
    void aWorkerBehindReadsTheNewTextAndAgrees() throws Exception {
        String phone = "8" + String.format("%09d", ThreadLocalRandom.current().nextInt(1_000_000_000));
        User user = User.builder().name("Behind Worker").password(UUID.randomUUID().toString())
                .role(User.Role.WORKER).build();
        user.setPhone(phone);
        user.setPinHash(passwordEncoder.encode("246813"));
        Long userId = users.save(user).getId();
        consents.save(new Consent(userId, "consent-v1", "hi", ConsentMethod.SELF, null,
                Instant.now().truncatedTo(ChronoUnit.MICROS)));
        String bearer = "Bearer " + pinLogin.login(phone, "246813").getToken();

        mvc.perform(get("/api/v1/me/consent").header("Authorization", bearer))
                .andExpect(jsonPath("$.activeVersion").value("consent-v1"))
                .andExpect(jsonPath("$.currentVersion").value("consent-test-v2"))
                .andExpect(jsonPath("$.upToDate").value(false));
        mvc.perform(get("/api/v1/consent/current").param("lang", "en"))
                .andExpect(jsonPath("$.version").value("consent-test-v2"));

        agree(bearer, "consent-v1").andExpect(status().isBadRequest());
        agree(bearer, "consent-test-v2").andExpect(status().isCreated());

        mvc.perform(get("/api/v1/me/consent").header("Authorization", bearer))
                .andExpect(jsonPath("$.activeVersion").value("consent-test-v2"))
                .andExpect(jsonPath("$.upToDate").value(true));
        agree(bearer, "consent-test-v2").andExpect(status().isOk());
    }

    private org.springframework.test.web.servlet.ResultActions agree(String bearer, String version)
            throws Exception {
        return mvc.perform(post("/api/v1/me/consent").header("Authorization", bearer)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":\"" + version + "\",\"language\":\"en\"}"));
    }
}
