package com.handymanhub.marketplace.model;

import jakarta.persistence.*;

import java.time.Instant;

/**
 * A note on a booking from its customer or its worker. The body is what one
 * typed to the other: never logged, and not shown to admins.
 */
@Entity
@Table(name = "booking_messages")
public class BookingMessage {

    public enum Side { CUSTOMER, WORKER }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "booking_id", nullable = false, updatable = false)
    private Long bookingId;

    @Column(name = "sender_user_id", nullable = false, updatable = false)
    private Long senderUserId;

    @Enumerated(EnumType.STRING)
    @Column(name = "sender_side", nullable = false, length = 10, updatable = false)
    private Side senderSide;

    @Column(nullable = false, length = 500, updatable = false)
    private String body;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected BookingMessage() {}

    public BookingMessage(Long bookingId, Long senderUserId, Side senderSide, String body, Instant createdAt) {
        this.bookingId = bookingId;
        this.senderUserId = senderUserId;
        this.senderSide = senderSide;
        this.body = body;
        this.createdAt = createdAt;
    }

    public Long getId()             { return id; }
    public Long getBookingId()      { return bookingId; }
    public Long getSenderUserId()   { return senderUserId; }
    public Side getSenderSide()     { return senderSide; }
    public String getBody()         { return body; }
    public Instant getCreatedAt()   { return createdAt; }

    // Never the body: a log line or an exception message must not carry it.
    @Override
    public String toString() {
        return "BookingMessage[id=" + id + ", bookingId=" + bookingId + ", side=" + senderSide + "]";
    }
}
