package com.handymanhub.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.evidence.repository.EvidenceRepository;
import com.handymanhub.marketplace.model.Booking;
import com.handymanhub.marketplace.model.Skill;
import com.handymanhub.marketplace.repository.BookingRepository;
import com.handymanhub.marketplace.repository.CustomerRepository;
import com.handymanhub.marketplace.repository.SkillRepository;
import com.handymanhub.marketplace.repository.WorkerRepository;
import com.handymanhub.support.PilotFixtures;
import com.handymanhub.support.PilotFixtures.TaskRef;
import com.handymanhub.support.PilotFixtures.TestWorker;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// The pilot server's setting (application-pilot.yml).
@AutoConfigureMockMvc
@TestPropertySource(properties = "app.booking-evidence.enabled=false")
class BookingEvidenceDisabledIntegrationTest extends AbstractIntegrationTest {

    @Autowired PilotFixtures fixtures;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired EvidenceRepository evidence;
    @Autowired SkillRepository skills;
    @Autowired BookingRepository bookings;
    @Autowired CustomerRepository customers;
    @Autowired WorkerRepository workers;

    @Test
    void theAttachableListIs404() throws Exception {
        TestWorker worker = fixtures.worker(null);

        mvc.perform(get("/api/v1/me/bookings/attachable").header("Authorization", "Bearer " + worker.token()))
                .andExpect(status().isNotFound());
    }

    @Test
    void anyBookingOnCaptureIs404AndPlainCaptureStillWorks() throws Exception {
        Long tradeId = fixtures.trade().tradeId();
        TaskRef task = fixtures.task(tradeId, 3, false);
        TestWorker worker = fixtures.worker(null);
        UUID id = UUID.randomUUID();
        // A booking that would be accepted with the switch on: the 404 is the switch's.
        long booking = completedBooking(worker, tradeId);
        Map<String, Object> body = Map.of("taskId", task.taskId(), "bookingId", booking,
                "customerAgreedToPhotos", true);

        put(id, worker.token(), body).andExpect(status().isNotFound());
        put(id, fixtures.mentor(tradeId).token(), Map.of("taskId", task.taskId(), "bookingId", booking,
                "workerProfileId", worker.workerProfileId())).andExpect(status().isNotFound());
        assertFalse(evidence.existsById(id));

        put(id, worker.token(), Map.of("taskId", task.taskId())).andExpect(status().isCreated());
    }

    private long completedBooking(TestWorker worker, Long tradeId) {
        Skill skill = new Skill();
        skill.setName("Switched-off skill " + UUID.randomUUID());
        skill.setCategory("Test");
        skill.setTradeId(tradeId);
        Booking booking = Booking.builder()
                .customer(customers.findById(fixtures.customer().customerId()).orElseThrow())
                .worker(workers.findById(worker.workerListingId()).orElseThrow())
                .skill(skills.save(skill))
                .scheduledDate(LocalDate.now().minusDays(1))
                .status(Booking.Status.COMPLETED)
                .build();
        booking.setCompletedAt(Instant.now());
        return bookings.save(booking).getId();
    }

    private org.springframework.test.web.servlet.ResultActions put(UUID id, String token, Object body)
            throws Exception {
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .put("/api/v1/evidence/" + id)
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body)));
    }
}
