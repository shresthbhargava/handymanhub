package com.handymanhub.marketplace.controller;

import com.handymanhub.identity.User;
import com.handymanhub.marketplace.dto.request.BookingMessageRequestDto;
import com.handymanhub.marketplace.dto.response.BookingMessageResponseDto;
import com.handymanhub.marketplace.service.BookingMessageService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "Booking messages", description = "Notes between a booking's customer and its worker")
@RestController
@RequestMapping("/api/v1/bookings/{id}/messages")
public class BookingMessageController {

    private final BookingMessageService messages;

    public BookingMessageController(BookingMessageService messages) {
        this.messages = messages;
    }

    @Operation(summary = "The booking's latest messages, the newest last",
            description = "Only the booking's customer and its worker; anyone else, admins too, gets a 403.")
    @GetMapping
    public List<BookingMessageResponseDto> list(@PathVariable Long id, @AuthenticationPrincipal User actor) {
        return messages.list(id, actor);
    }

    @Operation(summary = "Send a message to the other side of the booking",
            description = """
            1 to 500 characters once trimmed. Only while the booking is PENDING, CONFIRMED or
            IN_PROGRESS (otherwise a 409). At most 20 in 10 minutes per user (then a 429).
            """)
    @PostMapping
    public ResponseEntity<BookingMessageResponseDto> post(@PathVariable Long id,
                                                          @Valid @RequestBody BookingMessageRequestDto body,
                                                          @AuthenticationPrincipal User actor) {
        return ResponseEntity.status(HttpStatus.CREATED).body(messages.post(id, body.body(), actor));
    }
}
