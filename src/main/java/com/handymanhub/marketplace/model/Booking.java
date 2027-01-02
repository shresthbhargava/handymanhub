package com.handymanhub.marketplace.model;

import com.handymanhub.marketplace.model.Contractor;
import com.handymanhub.marketplace.model.Customer;
import com.handymanhub.marketplace.model.Skill;
import com.handymanhub.marketplace.model.Worker;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "bookings")
public class Booking {

    public enum Status {
        PENDING,
        CONFIRMED,
        IN_PROGRESS,
        COMPLETED,
        CANCELLED
    }

    /** Who cancelled a CANCELLED booking: WORKER means the worker declined it. */
    public enum CancelledBy {
        CUSTOMER,
        WORKER,
        ADMIN
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "customer_id", nullable = false)
    private Customer customer;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "worker_id")
    private Worker worker;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "contractor_id")
    private Contractor contractor;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "skill_id", nullable = false)
    private Skill skill;

    @Column(name = "scheduled_date", nullable = false)
    private LocalDate scheduledDate;

    @Column(name = "duration_days", nullable = false)
    private Integer durationDays = 1;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.PENDING;

    @Column(columnDefinition = "TEXT")
    private String address;

    @Column(columnDefinition = "TEXT")
    private String notes;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "cancelled_by", length = 20)
    private CancelledBy cancelledBy;

    // The quote at creation (Quote): never updated, so a later rate change leaves it.
    @Column(name = "quoted_daily_rate", precision = 10, scale = 2, updatable = false)
    private BigDecimal quotedDailyRate;

    @Column(name = "quoted_total", precision = 12, scale = 2, updatable = false)
    private BigDecimal quotedTotal;

    public Booking() {}

    public Long getId()                        { return id; }
    public void setId(Long id)                 { this.id = id; }

    public Customer getCustomer()              { return customer; }
    public void setCustomer(Customer c)        { this.customer = c; }

    public Worker getWorker()                  { return worker; }
    public void setWorker(Worker w)            { this.worker = w; }

    public Contractor getContractor()          { return contractor; }
    public void setContractor(Contractor c)    { this.contractor = c; }

    public Skill getSkill()                    { return skill; }
    public void setSkill(Skill s)              { this.skill = s; }

    public LocalDate getScheduledDate()        { return scheduledDate; }
    public void setScheduledDate(LocalDate d)  { this.scheduledDate = d; }

    public Integer getDurationDays()           { return durationDays; }
    public void setDurationDays(Integer d)     { this.durationDays = d; }

    public Status getStatus()                  { return status; }
    public void setStatus(Status status)       { this.status = status; }

    public String getAddress()                 { return address; }
    public void setAddress(String address)     { this.address = address; }

    public String getNotes()                   { return notes; }
    public void setNotes(String notes)         { this.notes = notes; }

    public LocalDateTime getCreatedAt()        { return createdAt; }

    public Instant getCompletedAt()            { return completedAt; }
    public void setCompletedAt(Instant at)     { this.completedAt = at; }

    public Instant getCancelledAt()            { return cancelledAt; }
    public void setCancelledAt(Instant at)     { this.cancelledAt = at; }

    public BigDecimal getQuotedDailyRate()     { return quotedDailyRate; }
    public BigDecimal getQuotedTotal()         { return quotedTotal; }
    public void setQuote(BigDecimal dailyRate, BigDecimal total) {
        this.quotedDailyRate = dailyRate;
        this.quotedTotal = total;
    }

    public CancelledBy getCancelledBy()        { return cancelledBy; }
    public void setCancelledBy(CancelledBy by) { this.cancelledBy = by; }

    public static Builder builder()            { return new Builder(); }

    public static class Builder {
        private Customer customer;
        private Worker worker;
        private Contractor contractor;
        private Skill skill;
        private LocalDate scheduledDate;
        private Integer durationDays = 1;
        private Status status = Status.PENDING;
        private String address, notes;

        public Builder customer(Customer v)        { this.customer = v; return this; }
        public Builder worker(Worker v)            { this.worker = v; return this; }
        public Builder contractor(Contractor v)    { this.contractor = v; return this; }
        public Builder skill(Skill v)              { this.skill = v; return this; }
        public Builder scheduledDate(LocalDate v)  { this.scheduledDate = v; return this; }
        public Builder durationDays(Integer v)     { this.durationDays = v; return this; }
        public Builder status(Status v)            { this.status = v; return this; }
        public Builder address(String v)           { this.address = v; return this; }
        public Builder notes(String v)             { this.notes = v; return this; }

        public Booking build() {
            Booking b = new Booking();
            b.customer = this.customer;
            b.worker = this.worker;
            b.contractor = this.contractor;
            b.skill = this.skill;
            b.scheduledDate = this.scheduledDate;
            b.durationDays = this.durationDays;
            b.status = this.status;
            b.address = this.address;
            b.notes = this.notes;
            return b;
        }
    }
}