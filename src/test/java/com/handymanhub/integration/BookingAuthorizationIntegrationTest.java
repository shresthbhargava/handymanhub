package com.handymanhub.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.marketplace.model.Skill;
import com.handymanhub.identity.User;
import com.handymanhub.marketplace.model.Worker;
import com.handymanhub.marketplace.repository.SkillRepository;
import com.handymanhub.identity.repository.UserRepository;
import com.handymanhub.marketplace.repository.WorkerRepository;
import com.handymanhub.support.PilotFixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Object-level authorization for bookings (OWASP API1: Broken Object Level Authorization).
 * Being logged in is not enough: a customer may only see and change their own bookings.
 * On these endpoints, lifecycle transitions other than cancel are ADMIN-only. A worker moves
 * their own bookings under /me/bookings (MyBookingsIntegrationTest).
 */
@AutoConfigureMockMvc
class BookingAuthorizationIntegrationTest extends AbstractIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserRepository userRepository;
    @Autowired SkillRepository skillRepository;
    @Autowired WorkerRepository workerRepository;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired PilotFixtures fixtures;

    private Session alice;
    private Session bob;
    private Session admin;
    private Long skillId;
    private Long workerId;

    private record Session(String token, Long customerId) {}

    @BeforeEach
    void setUp() throws Exception {
        String run = UUID.randomUUID().toString().substring(0, 8);
        alice = register("alice-" + run + "@example.com");
        bob = register("bob-" + run + "@example.com");
        admin = adminSession("admin-" + run + "@example.com");

        Skill skill = new Skill();
        skill.setName("Electrician-" + run);
        skill.setCategory("Electrical");
        skillId = skillRepository.save(skill).getId();

        Worker worker = Worker.builder()
                .name("Ramu " + run)
                .phone(String.valueOf(Math.abs(run.hashCode())))
                .pincode("462001")
                .dailyRate(new BigDecimal("500"))
                .available(true)
                .build();
        workerId = workerRepository.save(worker).getId();
    }

    // ── create ───────────────────────────────────────────────────

    @Test
    void customerCannotCreateBookingForAnotherCustomer() throws Exception {
        mvc.perform(post("/api/v1/bookings")
                        .header("Authorization", "Bearer " + bob.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bookingBody(alice.customerId(), LocalDate.now().plusDays(3))))
                .andExpect(status().isForbidden());
    }

    @Test
    void customerCanCreateOwnBooking() throws Exception {
        createBooking(alice, LocalDate.now().plusDays(3));
    }

    // ── read ─────────────────────────────────────────────────────

    @Test
    void customerCannotReadAnotherCustomersBooking() throws Exception {
        long id = createBooking(alice, LocalDate.now().plusDays(4));

        mvc.perform(get("/api/v1/bookings/" + id)
                        .header("Authorization", "Bearer " + bob.token()))
                .andExpect(status().isForbidden());
    }

    @Test
    void customerCannotListAnotherCustomersBookings() throws Exception {
        mvc.perform(get("/api/v1/bookings/customer/" + alice.customerId())
                        .header("Authorization", "Bearer " + bob.token()))
                .andExpect(status().isForbidden());
    }

    @Test
    void bookingListForCustomerContainsOnlyTheirOwnBookings() throws Exception {
        long aliceBooking = createBooking(alice, LocalDate.now().plusDays(5));

        MvcResult res = mvc.perform(get("/api/v1/bookings?size=100")
                        .header("Authorization", "Bearer " + bob.token()))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode content = json.readTree(res.getResponse().getContentAsString()).get("content");
        for (JsonNode b : content) {
            assertNotEquals(aliceBooking, b.get("id").asLong(), "Bob can see Alice's booking");
            assertEquals(bob.customerId(), b.get("customerId").asLong());
        }
    }

    @Test
    void adminBookingListIncludesEveryonesBookings() throws Exception {
        long aliceBooking = createBooking(alice, LocalDate.now().plusDays(6));

        MvcResult res = mvc.perform(get("/api/v1/bookings?size=1000")
                        .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode content = json.readTree(res.getResponse().getContentAsString()).get("content");
        boolean found = false;
        for (JsonNode b : content) {
            if (b.get("id").asLong() == aliceBooking) found = true;
        }
        assertTrue(found, "Admin should see Alice's booking");
    }

    @Test
    void workerBookingHistoryIsNotPublic() throws Exception {
        createBooking(alice, LocalDate.now().plusDays(7));

        // Contains customer names and home addresses.
        mvc.perform(get("/api/v1/bookings/worker/" + workerId))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/bookings/worker/" + workerId)
                        .header("Authorization", "Bearer " + bob.token()))
                .andExpect(status().isForbidden());
    }

    // Spring MVC answers HEAD with the GET handler, so HEAD must close with GET.
    @Test
    void workerBookingHistoryIsClosedToHeadToo() throws Exception {
        createBooking(alice, LocalDate.now().plusDays(7));
        PilotFixtures.TestWorker otherWorker = fixtures.worker(null);

        for (String token : new String[]{bob.token(), otherWorker.token()}) {
            mvc.perform(head("/api/v1/bookings/worker/" + workerId)
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isForbidden());
        }
    }

    // ── status changes ───────────────────────────────────────────

    @Test
    void customerCannotChangeStatusOfAnotherCustomersBooking() throws Exception {
        long id = createBooking(alice, LocalDate.now().plusDays(8));

        mvc.perform(patch("/api/v1/bookings/" + id + "/status?status=CANCELLED")
                        .header("Authorization", "Bearer " + bob.token()))
                .andExpect(status().isForbidden());
    }

    @Test
    void customerCannotCancelAnotherCustomersBooking() throws Exception {
        long id = createBooking(alice, LocalDate.now().plusDays(9));

        mvc.perform(patch("/api/v1/bookings/" + id + "/cancel")
                        .header("Authorization", "Bearer " + bob.token()))
                .andExpect(status().isForbidden());
    }

    @Test
    void customerCannotConfirmEvenTheirOwnBooking() throws Exception {
        long id = createBooking(alice, LocalDate.now().plusDays(10));

        // Otherwise a customer could walk their own booking to COMPLETED and review it.
        mvc.perform(patch("/api/v1/bookings/" + id + "/status?status=CONFIRMED")
                        .header("Authorization", "Bearer " + alice.token()))
                .andExpect(status().isForbidden());
    }

    @Test
    void customerCannotStartOrCompleteTheirOwnBooking() throws Exception {
        long id = createBooking(alice, LocalDate.now().plusDays(14));
        mvc.perform(patch("/api/v1/bookings/" + id + "/status?status=CONFIRMED")
                        .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isOk());

        for (String next : new String[]{"IN_PROGRESS", "COMPLETED"}) {
            mvc.perform(patch("/api/v1/bookings/" + id + "/status?status=" + next)
                            .header("Authorization", "Bearer " + alice.token()))
                    .andExpect(status().isForbidden());
            mvc.perform(post("/api/v1/me/bookings/" + id + "/status")
                            .header("Authorization", "Bearer " + alice.token())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json.writeValueAsString(Map.of("next", next))))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void customerCanCancelOwnBookingViaStatusEndpoint() throws Exception {
        long id = createBooking(alice, LocalDate.now().plusDays(11));

        // The frontend dashboard cancels through PATCH /status?status=CANCELLED.
        mvc.perform(patch("/api/v1/bookings/" + id + "/status?status=CANCELLED")
                        .header("Authorization", "Bearer " + alice.token()))
                .andExpect(status().isOk());
    }

    @Test
    void adminCanMoveBookingThroughLifecycle() throws Exception {
        long id = createBooking(alice, LocalDate.now().plusDays(12));

        for (String next : new String[]{"CONFIRMED", "IN_PROGRESS", "COMPLETED"}) {
            mvc.perform(patch("/api/v1/bookings/" + id + "/status?status=" + next)
                            .header("Authorization", "Bearer " + admin.token()))
                    .andExpect(status().isOk());
        }
    }

    // ── reviews ──────────────────────────────────────────────────

    @Test
    void onlyTheBookingsCustomerCanReviewIt() throws Exception {
        long id = createBooking(alice, LocalDate.now().plusDays(13));
        for (String next : new String[]{"CONFIRMED", "IN_PROGRESS", "COMPLETED"}) {
            mvc.perform(patch("/api/v1/bookings/" + id + "/status?status=" + next)
                            .header("Authorization", "Bearer " + admin.token()))
                    .andExpect(status().isOk());
        }
        String review = json.writeValueAsString(Map.of("bookingId", id, "rating", 1, "comment", "fake"));

        mvc.perform(post("/api/v1/reviews")
                        .header("Authorization", "Bearer " + bob.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(review))
                .andExpect(status().isForbidden());

        mvc.perform(post("/api/v1/reviews")
                        .header("Authorization", "Bearer " + alice.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(review))
                .andExpect(status().isCreated());
    }

    // ── helpers ──────────────────────────────────────────────────

    private long createBooking(Session who, LocalDate date) throws Exception {
        MvcResult res = mvc.perform(post("/api/v1/bookings")
                        .header("Authorization", "Bearer " + who.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bookingBody(who.customerId(), date)))
                .andExpect(status().isCreated())
                .andReturn();
        return json.readTree(res.getResponse().getContentAsString()).get("id").asLong();
    }

    private String bookingBody(Long customerId, LocalDate date) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("customerId", customerId);
        body.put("workerId", workerId);
        body.put("skillId", skillId);
        body.put("scheduledDate", date.toString());
        body.put("durationDays", 1);
        body.put("address", "12 MG Road, Bhopal");
        return json.writeValueAsString(body);
    }

    private Session register(String email) throws Exception {
        String body = json.writeValueAsString(Map.of(
                "name", "Test", "email", email, "password", "StrongPass123!"));
        MvcResult res = mvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode node = json.readTree(res.getResponse().getContentAsString());
        return new Session(node.get("token").asText(), node.get("customerId").asLong());
    }

    private Session adminSession(String email) throws Exception {
        userRepository.save(User.builder()
                .name("Admin").email(email)
                .password(passwordEncoder.encode("AdminPass123!"))
                .role(User.Role.ADMIN).build());
        String body = json.writeValueAsString(Map.of("email", email, "password", "AdminPass123!"));
        MvcResult res = mvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode node = json.readTree(res.getResponse().getContentAsString());
        return new Session(node.get("token").asText(), node.get("customerId").asLong());
    }
}
