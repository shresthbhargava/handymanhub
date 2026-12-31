package com.handymanhub.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.evidence.media.MediaStore;
import com.handymanhub.evidence.repository.EvidenceRepository;
import com.handymanhub.marketplace.model.Booking;
import com.handymanhub.marketplace.model.Skill;
import com.handymanhub.marketplace.repository.BookingRepository;
import com.handymanhub.marketplace.repository.CustomerRepository;
import com.handymanhub.marketplace.repository.SkillRepository;
import com.handymanhub.marketplace.repository.WorkerRepository;
import com.handymanhub.support.EvidenceFlows;
import com.handymanhub.support.PilotFixtures;
import com.handymanhub.support.PilotFixtures.TaskRef;
import com.handymanhub.support.PilotFixtures.TestStaff;
import com.handymanhub.support.PilotFixtures.TestWorker;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Both lists empty, as application.yml ships them: no consent version covers a
// passport or a booking's photos, so both refuse. The worker's consent is
// active (consent-v1) throughout.
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "app.passport.consent-versions=",
        "app.booking-evidence.consent-versions="})
class ConsentCoverageIntegrationTest extends AbstractIntegrationTest {

    @Autowired PilotFixtures fixtures;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired MediaStore store;
    @Autowired JdbcTemplate jdbc;
    @Autowired EvidenceRepository evidence;
    @Autowired SkillRepository skills;
    @Autowired BookingRepository bookings;
    @Autowired CustomerRepository customers;
    @Autowired WorkerRepository workers;

    // The worker has assessed work to show: only the consent version refuses.
    @Test
    void aConsentVersionNotListedCannotIssueAPassport() throws Exception {
        Long tradeId = fixtures.trade().tradeId();
        TaskRef task = fixtures.task(tradeId, 3, false);
        TestStaff mentor = fixtures.mentor(tradeId);
        TestWorker worker = fixtures.worker(null);
        EvidenceFlows flows = new EvidenceFlows(mvc, json, store);
        UUID item = flows.submit(worker.token(), null, task.taskId(), "2001-02-03T04:05:06Z");
        flows.assess(mentor.token(), item, Map.of("decision", "APPROVED", "rating", 4, "confidence", 4))
                .andExpect(status().isCreated());
        long audits = issuedAudits();

        mvc.perform(post("/api/v1/me/passport").header("Authorization", "Bearer " + worker.token())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"FULL\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("consentDoesNotCoverPassports"));

        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM passports WHERE worker_profile_id = ?",
                Integer.class, worker.workerProfileId()));
        assertEquals(audits, issuedAudits());
    }

    @Test
    void aConsentVersionNotListedCannotAttachABooking() throws Exception {
        Long tradeId = fixtures.trade().tradeId();
        TaskRef task = fixtures.task(tradeId, 3, false);
        TestWorker worker = fixtures.worker(null);
        UUID id = UUID.randomUUID();

        putEvidence(id, worker.token(), Map.of("taskId", task.taskId(),
                "bookingId", completedBooking(worker, tradeId), "customerAgreedToPhotos", true))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("consentDoesNotCoverBookingPhotos"));

        assertFalse(evidence.existsById(id));
    }

    // Before the booking checks: nothing is said about the booking.
    @Test
    void theVersionIsCheckedBeforeTheBooking() throws Exception {
        Long tradeId = fixtures.trade().tradeId();
        TaskRef task = fixtures.task(tradeId, 3, false);
        TestWorker worker = fixtures.worker(null);

        putEvidence(UUID.randomUUID(), worker.token(), Map.of("taskId", task.taskId(),
                "bookingId", 999_999_999L, "customerAgreedToPhotos", true))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("consentDoesNotCoverBookingPhotos"));
    }

    // Not an empty list, which would read as "no jobs".
    @Test
    void attachableIs409WhenTheVersionIsNotListed() throws Exception {
        TestWorker worker = fixtures.worker(null);
        completedBooking(worker, fixtures.trade().tradeId());

        mvc.perform(get("/api/v1/me/bookings/attachable").header("Authorization", "Bearer " + worker.token()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("consentDoesNotCoverBookingPhotos"));
    }

    @Test
    void evidenceWithoutABookingIsUnaffected() throws Exception {
        TaskRef task = fixtures.task(fixtures.trade().tradeId(), 3, false);
        TestWorker worker = fixtures.worker(null);

        putEvidence(UUID.randomUUID(), worker.token(), Map.of("taskId", task.taskId()))
                .andExpect(status().isCreated());
    }

    private long issuedAudits() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM audit_events WHERE action = 'PASSPORT_ISSUED'",
                Long.class);
    }

    private long completedBooking(TestWorker worker, Long tradeId) {
        Skill skill = new Skill();
        skill.setName("Unlisted-consent skill " + UUID.randomUUID());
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

    private ResultActions putEvidence(UUID id, String token, Object body) throws Exception {
        return mvc.perform(put("/api/v1/evidence/" + id)
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body)));
    }
}
