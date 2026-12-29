package com.handymanhub.scoring.model;

import jakarta.persistence.*;

import java.math.BigDecimal;

// One mentor's leniency in one run. Never updated.
@Entity
@Table(name = "mentor_leniency")
public class MentorLeniencyRow {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "run_id", nullable = false, updatable = false)
    private Long runId;

    @Column(name = "mentor_profile_id", nullable = false, updatable = false)
    private Long mentorProfileId;

    @Column(nullable = false, updatable = false, precision = 6, scale = 4)
    private BigDecimal leniency;

    @Column(name = "co_rated_items", nullable = false, updatable = false)
    private int coRatedItems;

    @Column(nullable = false, updatable = false, precision = 6, scale = 4)
    private BigDecimal shrunk;

    protected MentorLeniencyRow() {}

    public MentorLeniencyRow(Long runId, Long mentorProfileId, BigDecimal leniency, int coRatedItems,
                             BigDecimal shrunk) {
        this.runId = runId;
        this.mentorProfileId = mentorProfileId;
        this.leniency = leniency;
        this.coRatedItems = coRatedItems;
        this.shrunk = shrunk;
    }

    public Long getId() { return id; }
    public Long getRunId() { return runId; }
    public Long getMentorProfileId() { return mentorProfileId; }
    public BigDecimal getLeniency() { return leniency; }
    public int getCoRatedItems() { return coRatedItems; }
    public BigDecimal getShrunk() { return shrunk; }
}
