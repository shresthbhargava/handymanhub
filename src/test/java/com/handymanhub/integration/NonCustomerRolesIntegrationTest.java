package com.handymanhub.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.identity.User;
import com.handymanhub.identity.repository.UserRepository;
import com.handymanhub.marketplace.model.Skill;
import com.handymanhub.marketplace.model.Worker;
import com.handymanhub.marketplace.repository.CustomerRepository;
import com.handymanhub.marketplace.repository.SkillRepository;
import com.handymanhub.marketplace.repository.WorkerRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Workers, mentors and assessors log in but are not customers: logging in must
 * not create a customer record for them, and the customer and admin actions
 * must stay closed to them.
 */
@AutoConfigureMockMvc
class NonCustomerRolesIntegrationTest extends AbstractIntegrationTest {

    static final String PASSWORD = "StrongPass123!";

    @Autowired MockMvc mvc;
    @Autowired TestRestTemplate http;
    @Autowired ObjectMapper json;
    @Autowired UserRepository userRepository;
    @Autowired CustomerRepository customerRepository;
    @Autowired SkillRepository skillRepository;
    @Autowired WorkerRepository workerRepository;
    @Autowired PasswordEncoder passwordEncoder;

    @ParameterizedTest
    @EnumSource(value = User.Role.class, names = {"WORKER", "MENTOR", "ASSESSOR"})
    void nonCustomerLoginHasNoCustomerAndCreatesNone(User.Role role) throws Exception {
        String email = createUser(role);
        long before = customerRepository.count();

        JsonNode auth = login(email);

        assertEquals(role.name(), auth.get("role").asText());
        assertTrue(auth.get("customerId").isNull(), "customerId should be null for " + role);
        assertEquals(before, customerRepository.count());
    }

    @Test
    void adminLoginNoLongerCreatesACustomer() throws Exception {
        String email = createUser(User.Role.ADMIN);
        long before = customerRepository.count();

        JsonNode auth = login(email);

        assertTrue(auth.get("customerId").isNull());
        assertEquals(before, customerRepository.count());
    }

    @ParameterizedTest
    @EnumSource(value = User.Role.class, names = {"WORKER", "MENTOR", "ASSESSOR"})
    void nonCustomerRolesAreForbiddenFromCustomerAndAdminActions(User.Role role) throws Exception {
        String token = login(createUser(role)).get("token").asText();
        Long someCustomerId = registerCustomer();

        mvc.perform(post("/api/v1/bookings").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bookingFor(someCustomerId)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/stats").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
    }

    // Over real HTTP a 403 goes through the /error dispatch; it must stay a 403.
    @Test
    void workerIsForbiddenNotUnauthorizedOverRealHttp() throws Exception {
        String token = login(createUser(User.Role.WORKER)).get("token").asText();
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);

        ResponseEntity<String> res = http.exchange("/api/v1/admin/stats", HttpMethod.GET,
                new HttpEntity<>(headers), String.class);

        assertEquals(HttpStatus.FORBIDDEN, res.getStatusCode());
    }

    // ── helpers ──────────────────────────────────────────────────

    private String createUser(User.Role role) {
        String email = role.name().toLowerCase() + "-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
        userRepository.save(User.builder().name("Test " + role).email(email)
                .password(passwordEncoder.encode(PASSWORD)).role(role).build());
        return email;
    }

    private JsonNode login(String email) throws Exception {
        String body = mvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", email, "password", PASSWORD))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body);
    }

    private Long registerCustomer() throws Exception {
        String email = "cust-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
        String body = mvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("name", "Customer", "email", email, "password", PASSWORD))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("customerId").asLong();
    }

    private String bookingFor(Long customerId) throws Exception {
        String run = UUID.randomUUID().toString().substring(0, 8);
        Skill skill = new Skill();
        skill.setName("Skill-" + run);
        skill.setCategory("Electrical");
        Long skillId = skillRepository.save(skill).getId();
        Long workerId = workerRepository.save(Worker.builder().name("W " + run)
                .phone(String.valueOf(Math.abs(run.hashCode()))).pincode("462001")
                .dailyRate(new BigDecimal("500")).available(true).build()).getId();

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("customerId", customerId);
        body.put("workerId", workerId);
        body.put("skillId", skillId);
        body.put("scheduledDate", LocalDate.now().plusDays(3).toString());
        body.put("durationDays", 1);
        body.put("address", "12 MG Road, Bhopal");
        return json.writeValueAsString(body);
    }
}
