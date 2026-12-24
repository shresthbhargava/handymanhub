package com.handymanhub.integration;

import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.catalogue.model.Trade;
import com.handymanhub.catalogue.repository.TradeRepository;
import com.handymanhub.identity.ProfileProvisioning;
import com.handymanhub.identity.User;
import com.handymanhub.identity.model.MentorProfile;
import com.handymanhub.identity.model.WorkerProfile;
import com.handymanhub.identity.repository.UserRepository;
import com.handymanhub.marketplace.model.Worker;
import com.handymanhub.marketplace.repository.WorkerRepository;
import com.handymanhub.shared.ResourceNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A worker's login is linked to their marketplace listing by foreign key, not
 * by matching emails, and only through these rules.
 */
class ProfileProvisioningIntegrationTest extends AbstractIntegrationTest {

    @Autowired ProfileProvisioning provisioning;
    @Autowired UserRepository userRepository;
    @Autowired WorkerRepository workerRepository;
    @Autowired TradeRepository tradeRepository;

    User mentorUser;
    User workerUser;
    User secondWorkerUser;
    User customerUser;
    Long existingWorkerId;
    Long otherWorkerId;
    Long electricianTradeId;

    @BeforeEach
    void setUp() {
        mentorUser = user(User.Role.MENTOR);
        workerUser = user(User.Role.WORKER);
        secondWorkerUser = user(User.Role.WORKER);
        customerUser = user(User.Role.CUSTOMER);
        existingWorkerId = workerListing();
        otherWorkerId = workerListing();
        electricianTradeId = tradeRepository.findByCode("ELECTRICIAN")
                .map(Trade::getId)
                .orElseGet(() -> {
                    Trade t = new Trade();
                    t.setCode("ELECTRICIAN");
                    t.setNameEn("Electrician");
                    t.setNameHi("बिजली मिस्त्री");
                    return tradeRepository.save(t).getId();
                });
    }

    @Test
    void linksAWorkerLoginToItsListing() {
        MentorProfile m = provisioning.createMentorProfile(mentorUser.getId(), electricianTradeId, 12);
        WorkerProfile w = provisioning.linkWorker(workerUser.getId(), existingWorkerId, m.getId(), "Sehore", "hi");

        assertEquals(existingWorkerId, w.getWorkerId());
        assertEquals(m.getId(), w.getSupervisingMentorId());
        assertEquals(Optional.of(w.getId()),
                provisioning.findWorkerProfileByUserId(workerUser.getId()).map(WorkerProfile::getId));
    }

    @Test
    void linkingAUserOrWorkerTwiceIsRejected() {
        provisioning.linkWorker(workerUser.getId(), existingWorkerId, null, "Sehore", "hi");

        var sameUser = assertThrows(IllegalArgumentException.class,
                () -> provisioning.linkWorker(workerUser.getId(), otherWorkerId, null, "Sehore", "hi"));
        assertEquals("User " + workerUser.getId() + " already has a worker profile", sameUser.getMessage());

        var sameWorker = assertThrows(IllegalArgumentException.class,
                () -> provisioning.linkWorker(secondWorkerUser.getId(), existingWorkerId, null, "Sehore", "hi"));
        assertEquals("Worker " + existingWorkerId + " is already linked to a login", sameWorker.getMessage());
    }

    @Test
    void rejectsWrongRoles() {
        var notWorker = assertThrows(IllegalArgumentException.class,
                () -> provisioning.linkWorker(customerUser.getId(), existingWorkerId, null, "Sehore", "hi"));
        assertEquals("User " + customerUser.getId() + " is not a WORKER", notWorker.getMessage());

        var notMentor = assertThrows(IllegalArgumentException.class,
                () -> provisioning.createMentorProfile(workerUser.getId(), electricianTradeId, 5));
        assertEquals("User " + workerUser.getId() + " is not a MENTOR", notMentor.getMessage());
    }

    @Test
    void rejectsUnknownUserTradeWorkerAndMentor() {
        var noUser = assertThrows(ResourceNotFoundException.class,
                () -> provisioning.linkWorker(999_999L, existingWorkerId, null, "Sehore", "hi"));
        assertEquals("User not found: 999999", noUser.getMessage());

        var noTrade = assertThrows(IllegalArgumentException.class,
                () -> provisioning.createMentorProfile(mentorUser.getId(), 999_999L, 5));
        assertEquals("Trade not found: 999999", noTrade.getMessage());

        var noWorker = assertThrows(IllegalArgumentException.class,
                () -> provisioning.linkWorker(workerUser.getId(), 999_999L, null, "Sehore", "hi"));
        assertEquals("Worker not found: 999999", noWorker.getMessage());

        var noMentor = assertThrows(IllegalArgumentException.class,
                () -> provisioning.linkWorker(workerUser.getId(), existingWorkerId, 999_999L, "Sehore", "hi"));
        assertEquals("Mentor profile not found: 999999", noMentor.getMessage());
    }

    @Test
    void rejectsUnsupportedLanguage() {
        var e = assertThrows(IllegalArgumentException.class,
                () -> provisioning.linkWorker(workerUser.getId(), existingWorkerId, null, "Sehore", "fr"));
        assertEquals("Unsupported language: fr", e.getMessage());
    }

    @Test
    void mentorProfileRulesHold() {
        var negative = assertThrows(IllegalArgumentException.class,
                () -> provisioning.createMentorProfile(mentorUser.getId(), electricianTradeId, -1));
        assertEquals("Years of experience cannot be negative", negative.getMessage());

        provisioning.createMentorProfile(mentorUser.getId(), electricianTradeId, 8);
        var twice = assertThrows(IllegalArgumentException.class,
                () -> provisioning.createMentorProfile(mentorUser.getId(), electricianTradeId, 8));
        assertEquals("User " + mentorUser.getId() + " already has a mentor profile", twice.getMessage());
    }

    // ── helpers ──────────────────────────────────────────────────

    private User user(User.Role role) {
        String email = role.name().toLowerCase() + "-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
        return userRepository.save(User.builder().name("Test " + role).email(email)
                .password("not-used").role(role).build());
    }

    private Long workerListing() {
        String run = UUID.randomUUID().toString().substring(0, 8);
        return workerRepository.save(Worker.builder().name("W " + run)
                .phone(String.valueOf(Math.abs(run.hashCode()))).pincode("466001")
                .dailyRate(new BigDecimal("600")).available(true).build()).getId();
    }
}
