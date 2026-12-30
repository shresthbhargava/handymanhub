package com.handymanhub.pilot.model;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;

/**
 * The tasks every worker in a trade is tested on, as one version. A draft
 * (frozenAt null) can be edited; once frozen it never changes. The trade's
 * current list is its highest frozen version.
 */
@Entity
@Table(name = "practical_test_lists", uniqueConstraints = @UniqueConstraint(
        name = "uq_practical_test_lists_trade_version", columnNames = {"trade_id", "version"}))
public class PracticalTestList {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "trade_id", nullable = false, updatable = false)
    private Long tradeId;

    @Column(nullable = false, updatable = false)
    private int version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "created_by", nullable = false, updatable = false)
    private Long createdBy;

    @Column(name = "frozen_at")
    private Instant frozenAt;

    @Column(name = "frozen_by")
    private Long frozenBy;

    @ElementCollection
    @CollectionTable(name = "practical_test_list_tasks", joinColumns = @JoinColumn(name = "list_id"))
    @Column(name = "task_id", nullable = false)
    private Set<Long> taskIds = new HashSet<>();

    protected PracticalTestList() {}

    public PracticalTestList(Long tradeId, int version, Instant createdAt, Long createdBy) {
        this.tradeId = tradeId;
        this.version = version;
        this.createdAt = createdAt;
        this.createdBy = createdBy;
    }

    public boolean isFrozen() {
        return frozenAt != null;
    }

    /** Only a draft's tasks change; the caller has checked it is one. */
    public void replaceTasks(Set<Long> tasks) {
        if (isFrozen()) {
            throw new IllegalStateException("A frozen list never changes");
        }
        taskIds.clear();
        taskIds.addAll(tasks);
    }

    public void freeze(Instant at, Long by) {
        if (isFrozen()) {
            throw new IllegalStateException("Already frozen");
        }
        this.frozenAt = at;
        this.frozenBy = by;
    }

    public Long getId() { return id; }
    public Long getTradeId() { return tradeId; }
    public int getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Long getCreatedBy() { return createdBy; }
    public Instant getFrozenAt() { return frozenAt; }
    public Long getFrozenBy() { return frozenBy; }
    public Set<Long> getTaskIds() { return Set.copyOf(taskIds); }
}
