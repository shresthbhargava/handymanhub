package com.handymanhub.marketplace.model;

import jakarta.persistence.*;

import java.time.Instant;

/**
 * A problem a customer reported, perhaps about one of their bookings. Read by
 * that customer and by admins. The description is never logged or audited.
 */
@Entity
@Table(name = "problem_reports")
public class ProblemReport {

    public enum Category { NO_SHOW, QUALITY, BEHAVIOUR, PAYMENT, APP, OTHER }

    public enum Status { OPEN, REVIEWING, RESOLVED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private Long customerId;

    @Column(name = "booking_id", updatable = false)
    private Long bookingId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20, updatable = false)
    private Category category;

    @Column(nullable = false, length = 1000, updatable = false)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Status status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected ProblemReport() {}

    public ProblemReport(Long customerId, Long bookingId, Category category, String description, Instant now) {
        this.customerId = customerId;
        this.bookingId = bookingId;
        this.category = category;
        this.description = description;
        this.status = Status.OPEN;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void moveTo(Status next, Instant now) {
        this.status = next;
        this.updatedAt = now;
    }

    public Long getId()             { return id; }
    public Long getCustomerId()     { return customerId; }
    public Long getBookingId()      { return bookingId; }
    public Category getCategory()   { return category; }
    public String getDescription()  { return description; }
    public Status getStatus()       { return status; }
    public Instant getCreatedAt()   { return createdAt; }
    public Instant getUpdatedAt()   { return updatedAt; }

    // Never the description.
    @Override
    public String toString() {
        return "ProblemReport[id=" + id + ", category=" + category + ", status=" + status + "]";
    }
}
