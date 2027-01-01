package com.handymanhub.identity.model;

import com.handymanhub.identity.ConsentMethod;
import jakarta.persistence.*;

import java.time.Instant;

// A record of what a worker agreed to. Only withdrawnAt and supersededAt ever
// change, through ConsentRepository's updates, so there are no setters. It is
// active while both are null.
@Entity
@Table(name = "consents")
public class Consent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "worker_user_id", nullable = false, updatable = false)
    private Long workerUserId;

    @Column(nullable = false, updatable = false, length = 40)
    private String version;

    @Column(nullable = false, updatable = false, length = 2)
    private String language;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 10)
    private ConsentMethod method;

    @Column(name = "witness_user_id", updatable = false)
    private Long witnessUserId;

    @Column(name = "given_at", nullable = false, updatable = false)
    private Instant givenAt;

    @Column(name = "withdrawn_at")
    private Instant withdrawnAt;

    // Set when a re-consent replaced it. Not a withdrawal.
    @Column(name = "superseded_at")
    private Instant supersededAt;

    protected Consent() {}

    public Consent(Long workerUserId, String version, String language, ConsentMethod method,
                   Long witnessUserId, Instant givenAt) {
        this.workerUserId = workerUserId;
        this.version = version;
        this.language = language;
        this.method = method;
        this.witnessUserId = witnessUserId;
        this.givenAt = givenAt;
    }

    public Long getId()              { return id; }
    public Long getWorkerUserId()    { return workerUserId; }
    public String getVersion()       { return version; }
    public String getLanguage()      { return language; }
    public ConsentMethod getMethod() { return method; }
    public Long getWitnessUserId()   { return witnessUserId; }
    public Instant getGivenAt()      { return givenAt; }
    public Instant getWithdrawnAt()  { return withdrawnAt; }
    public Instant getSupersededAt() { return supersededAt; }
}
