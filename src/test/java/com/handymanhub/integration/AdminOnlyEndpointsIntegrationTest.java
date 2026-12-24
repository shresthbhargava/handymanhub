package com.handymanhub.integration;

import com.handymanhub.marketplace.model.Customer;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.identity.User;
import com.handymanhub.identity.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Self-registration hands out CUSTOMER tokens to anyone, so "authenticated"
 * must not mean "may edit the catalogue" or "may read other customers' PII".
 */
@AutoConfigureMockMvc
class AdminOnlyEndpointsIntegrationTest extends AbstractIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserRepository userRepository;
    @Autowired PasswordEncoder passwordEncoder;

    private String customerToken;
    private String adminToken;

    @BeforeEach
    void setUp() throws Exception {
        String run = UUID.randomUUID().toString().substring(0, 8);
        customerToken = token(mvc.perform(post("/api/v1/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of(
                        "name", "Customer", "email", "c-" + run + "@example.com", "password", "StrongPass123!"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString());

        String adminEmail = "admin2-" + run + "@example.com";
        userRepository.save(User.builder().name("Admin").email(adminEmail)
                .password(passwordEncoder.encode("AdminPass123!")).role(User.Role.ADMIN).build());
        adminToken = token(mvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", adminEmail, "password", "AdminPass123!"))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    private String token(String authResponse) throws Exception {
        return json.readTree(authResponse).get("token").asText();
    }

    @Test
    void customerCannotListAllCustomers() throws Exception {
        mvc.perform(get("/api/v1/customers").header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void customerCannotReadAnotherCustomerById() throws Exception {
        mvc.perform(get("/api/v1/customers/1").header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void customerCannotCreateWorker() throws Exception {
        String body = json.writeValueAsString(Map.of("name", "Fake", "phone", "9000000001", "pincode", "462001"));
        mvc.perform(post("/api/v1/workers").header("Authorization", "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
    }

    @Test
    void customerCannotToggleWorkerAvailability() throws Exception {
        mvc.perform(patch("/api/v1/workers/1/availability").header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void customerCannotCreateOrEditSkills() throws Exception {
        String body = json.writeValueAsString(Map.of("name", "Hacking", "category", "X"));
        mvc.perform(post("/api/v1/skills").header("Authorization", "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/v1/skills/1").header("Authorization", "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
    }

    @Test
    void customerCannotCreateContractor() throws Exception {
        String body = json.writeValueAsString(Map.of("name", "Fake Co", "phone", "9000000002"));
        mvc.perform(post("/api/v1/contractors").header("Authorization", "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminCanListCustomers() throws Exception {
        mvc.perform(get("/api/v1/customers").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());
    }

    @Test
    void publicCatalogueReadsStillWorkWithoutLogin() throws Exception {
        mvc.perform(get("/api/v1/skills")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/workers")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/contractors/verified")).andExpect(status().isOk());
    }

    @Test
    void adminCanToggleWorkerAvailability() throws Exception {
        int code = mvc.perform(patch("/api/v1/workers/1/availability")
                        .header("Authorization", "Bearer " + adminToken))
                .andReturn().getResponse().getStatus();
        // 200 if seeded worker 1 exists, 404 otherwise — but never blocked by auth.
        assertNotEquals(403, code);
        assertNotEquals(401, code);
    }
}
