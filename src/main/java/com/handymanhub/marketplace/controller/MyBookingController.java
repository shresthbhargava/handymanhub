package com.handymanhub.marketplace.controller;

import com.handymanhub.identity.User;
import com.handymanhub.marketplace.dto.request.MyBookingStatusRequestDto;
import com.handymanhub.marketplace.dto.response.MyBookingResponseDto;
import com.handymanhub.marketplace.service.BookingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "My bookings", description = "A worker's own bookings")
@RestController
@RequestMapping("/api/v1/me/bookings")
public class MyBookingController {

    private final BookingService bookingService;

    public MyBookingController(BookingService bookingService) {
        this.bookingService = bookingService;
    }

    @Operation(summary = "The signed-in worker's bookings, the latest scheduled first",
            description = "A completed or cancelled one is listed for 30 days, without address or notes.")
    @GetMapping
    public List<MyBookingResponseDto> list(@AuthenticationPrincipal User actor) {
        return bookingService.getOwnAsWorker(actor);
    }

    @Operation(
            summary = "Move one of the signed-in worker's bookings",
            description = """
            PENDING → CONFIRMED (accept) or CANCELLED (decline), CONFIRMED → IN_PROGRESS
            (start, from the scheduled date), IN_PROGRESS → COMPLETED. Anything else is a 409.
            """
    )
    @PostMapping("/{id}/status")
    public MyBookingResponseDto move(@PathVariable Long id,
                                   @Valid @RequestBody MyBookingStatusRequestDto body,
                                   @AuthenticationPrincipal User actor) {
        return bookingService.moveAsWorker(id, body.next(), actor);
    }
}
