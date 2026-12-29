package com.handymanhub.scoring.model;

import jakarta.persistence.*;

import java.time.Instant;

// One computation of the bias model. Never updated.
@Entity
@Table(name = "bias_model_runs")
public class BiasModelRun {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "model_version", nullable = false, updatable = false, length = 32)
    private String modelVersion;

    @Column(name = "computed_at", nullable = false, updatable = false)
    private Instant computedAt;

    @Column(name = "items_used", nullable = false, updatable = false)
    private int itemsUsed;

    protected BiasModelRun() {}

    public BiasModelRun(String modelVersion, Instant computedAt, int itemsUsed) {
        this.modelVersion = modelVersion;
        this.computedAt = computedAt;
        this.itemsUsed = itemsUsed;
    }

    public Long getId() { return id; }
    public String getModelVersion() { return modelVersion; }
    public Instant getComputedAt() { return computedAt; }
    public int getItemsUsed() { return itemsUsed; }
}
