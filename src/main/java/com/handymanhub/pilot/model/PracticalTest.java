package com.handymanhub.pilot.model;

import jakarta.persistence.*;

import java.time.Instant;

// One assessor's result for one worker on one task. Never updated: a repeated
// test is a new row.
@Entity
@Table(name = "practical_tests")
public class PracticalTest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "worker_profile_id", nullable = false, updatable = false)
    private Long workerProfileId;

    @Column(name = "task_id", nullable = false, updatable = false)
    private Long taskId;

    @Column(name = "assessor_user_id", nullable = false, updatable = false)
    private Long assessorUserId;

    @Column(nullable = false, updatable = false)
    private int score;

    @Column(name = "conducted_at", nullable = false, updatable = false)
    private Instant conductedAt;

    @Column(updatable = false, length = 1000)
    private String notes;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected PracticalTest() {}

    /** notes may be null. */
    public PracticalTest(Long workerProfileId, Long taskId, Long assessorUserId, int score,
                         Instant conductedAt, String notes, Instant createdAt) {
        this.workerProfileId = workerProfileId;
        this.taskId = taskId;
        this.assessorUserId = assessorUserId;
        this.score = score;
        this.conductedAt = conductedAt;
        this.notes = notes;
        this.createdAt = createdAt;
    }

    public Long getId() { return id; }
    public Long getWorkerProfileId() { return workerProfileId; }
    public Long getTaskId() { return taskId; }
    public Long getAssessorUserId() { return assessorUserId; }
    public int getScore() { return score; }
    public Instant getConductedAt() { return conductedAt; }
    public String getNotes() { return notes; }
    public Instant getCreatedAt() { return createdAt; }
}
