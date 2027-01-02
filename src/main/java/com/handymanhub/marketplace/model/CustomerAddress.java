package com.handymanhub.marketplace.model;

import jakarta.persistence.*;

import java.time.Instant;

/**
 * An address a customer saved to book with again. A booking copies its text,
 * so changing or deleting this never changes a booking already made.
 */
@Entity
@Table(name = "customer_addresses")
public class CustomerAddress {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private Long customerId;

    @Column(nullable = false, length = 40)
    private String label;

    @Column(name = "address_text", nullable = false, length = 300)
    private String addressText;

    @Column(nullable = false, length = 6)
    private String pincode;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected CustomerAddress() {}

    public CustomerAddress(Long customerId, String label, String addressText, String pincode, Instant now) {
        this.customerId = customerId;
        this.label = label;
        this.addressText = addressText;
        this.pincode = pincode;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void change(String label, String addressText, String pincode, Instant now) {
        this.label = label;
        this.addressText = addressText;
        this.pincode = pincode;
        this.updatedAt = now;
    }

    public Long getId()             { return id; }
    public Long getCustomerId()     { return customerId; }
    public String getLabel()        { return label; }
    public String getAddressText()  { return addressText; }
    public String getPincode()      { return pincode; }
    public Instant getCreatedAt()   { return createdAt; }
    public Instant getUpdatedAt()   { return updatedAt; }

    // Never the address: a log line must not carry where someone lives.
    @Override
    public String toString() {
        return "CustomerAddress[id=" + id + ", customerId=" + customerId + "]";
    }
}
