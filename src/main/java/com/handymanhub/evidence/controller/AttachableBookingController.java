package com.handymanhub.evidence.controller;

import com.handymanhub.evidence.dto.AttachableBookingDto;
import com.handymanhub.evidence.service.BookingEvidence;
import com.handymanhub.identity.User;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

// Under /me/bookings, but the answer depends on evidence, which marketplace
// never asks about: so it lives here.
@RestController
public class AttachableBookingController {

    private final BookingEvidence bookingEvidence;

    public AttachableBookingController(BookingEvidence bookingEvidence) {
        this.bookingEvidence = bookingEvidence;
    }

    @GetMapping("/api/v1/me/bookings/attachable")
    public List<AttachableBookingDto> attachable(@AuthenticationPrincipal User actor) {
        return bookingEvidence.attachableFor(actor);
    }
}
