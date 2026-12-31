package com.handymanhub.evidence.service;

import com.handymanhub.identity.User;
import com.handymanhub.identity.ProfileDirectory;
import com.handymanhub.marketplace.CompletedBookings;
import com.handymanhub.shared.ResourceNotFoundException;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class BookingEvidenceRefusalsTest {

    // As moving a job under /me/bookings answers: an unknown id is 404 before
    // anything is said about whose it is.
    @Test
    void anUnknownBookingIsNotFoundEvenForAWorkerWithNoListing() {
        CompletedBookings bookings = mock(CompletedBookings.class);
        ProfileDirectory profiles = mock(ProfileDirectory.class);
        User actor = User.builder().name("x").role(User.Role.WORKER).build();
        when(profiles.workerByUserId(actor.getId())).thenReturn(Optional.empty());
        when(bookings.byId(5L)).thenReturn(Optional.empty());
        BookingEvidence rules = new BookingEvidence(bookings, null, profiles, null, Clock.systemUTC(), true,
                null, new BookingEvidenceProperties(List.of()));

        assertThrows(ResourceNotFoundException.class, () -> rules.check(actor, 5L, 1L, true));
    }
}
