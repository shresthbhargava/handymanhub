package com.handymanhub.marketplace.model;

import jakarta.persistence.*;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
// WHY THESE RELATIONSHIPS:
//
// Booking → Review is ONE-TO-ONE (enforced by UNIQUE on booking_id).
// We use @ManyToOne because JPA doesn't have @OneToOne with
// "the child owns the foreign key" cleanly. @ManyToOne with
// UNIQUE constraint on the FK column achieves the same result.
//
// Worker/Customer/Contractor are @ManyToOne (many reviews per worker).
// We use LAZY fetching because we don't always need the full
// worker/customer object when loading a review list.
// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

@Entity
@Table(name = "reviews",
       uniqueConstraints = @UniqueConstraint(name = "uk_review_booking", columnNames = "booking_id"))
public class Review {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // One booking = one review (UNIQUE constraint in DB + here)
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "booking_id", nullable = false, unique = true)
    private Booking booking;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "customer_id", nullable = false)
    private Customer customer;

    // Nullable because a booking has EITHER worker OR contractor
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "worker_id")
    private Worker worker;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "contractor_id")
    private Contractor contractor;

    @Column(nullable = false)
    @Min(1) @Max(5)
    private Integer rating;

    // The four parts of a detailed rating, each 1-5. Null on reviews written
    // before they were asked (V45), and on any a customer left out.
    @Min(1) @Max(5)
    private Integer punctuality;

    @Min(1) @Max(5)
    @Column(name = "work_quality")
    private Integer workQuality;

    @Min(1) @Max(5)
    private Integer behaviour;

    @Min(1) @Max(5)
    private Integer cleanliness;

    @Column(columnDefinition = "TEXT")
    private String comment;

    // Set when an admin hides an abusive review: it then counts nowhere and is listed
    // to no one but admins.
    @Column(name = "hidden_at")
    private java.time.Instant hiddenAt;

    @Column(name = "hidden_by")
    private Long hiddenBy;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    public Review() {}

    // ── Getters and Setters ─────────────────────────────────────
    public Long getId()                    { return id; }
    public void setId(Long id)             { this.id = id; }

    public Booking getBooking()            { return booking; }
    public void setBooking(Booking booking) { this.booking = booking; }

    public Customer getCustomer()          { return customer; }
    public void setCustomer(Customer c)    { this.customer = c; }

    public Worker getWorker()              { return worker; }
    public void setWorker(Worker w)        { this.worker = w; }

    public Contractor getContractor()      { return contractor; }
    public void setContractor(Contractor c){ this.contractor = c; }

    public Integer getRating()             { return rating; }
    public void setRating(Integer rating)  { this.rating = rating; }

    public String getComment()             { return comment; }
    public void setComment(String comment) { this.comment = comment; }

    public Integer getPunctuality()        { return punctuality; }
    public void setPunctuality(Integer v)  { this.punctuality = v; }

    public Integer getWorkQuality()        { return workQuality; }
    public void setWorkQuality(Integer v)  { this.workQuality = v; }

    public Integer getBehaviour()          { return behaviour; }
    public void setBehaviour(Integer v)    { this.behaviour = v; }

    public Integer getCleanliness()        { return cleanliness; }
    public void setCleanliness(Integer v)  { this.cleanliness = v; }

    public java.time.Instant getHiddenAt() { return hiddenAt; }
    public Long getHiddenBy()              { return hiddenBy; }

    public void hide(java.time.Instant at, Long byUserId) {
        this.hiddenAt = at;
        this.hiddenBy = byUserId;
    }

    public LocalDateTime getCreatedAt()    { return createdAt; }

    public static Builder builder() { return new Builder(); }

    public static class Builder {
        private Booking booking;
        private Customer customer;
        private Worker worker;
        private Contractor contractor;
        private Integer rating;
        private String comment;
        private Integer punctuality;
        private Integer workQuality;
        private Integer behaviour;
        private Integer cleanliness;

        public Builder punctuality(Integer v)   { this.punctuality = v; return this; }
        public Builder workQuality(Integer v)   { this.workQuality = v; return this; }
        public Builder behaviour(Integer v)     { this.behaviour = v; return this; }
        public Builder cleanliness(Integer v)   { this.cleanliness = v; return this; }
        public Builder booking(Booking v)       { this.booking = v; return this; }
        public Builder customer(Customer v)     { this.customer = v; return this; }
        public Builder worker(Worker v)         { this.worker = v; return this; }
        public Builder contractor(Contractor v) { this.contractor = v; return this; }
        public Builder rating(Integer v)        { this.rating = v; return this; }
        public Builder comment(String v)        { this.comment = v; return this; }

        public Review build() {
            Review r = new Review();
            r.booking = this.booking;
            r.customer = this.customer;
            r.worker = this.worker;
            r.contractor = this.contractor;
            r.rating = this.rating;
            r.comment = this.comment;
            r.punctuality = this.punctuality;
            r.workQuality = this.workQuality;
            r.behaviour = this.behaviour;
            r.cleanliness = this.cleanliness;
            return r;
        }
    }
}