package com.handymanhub.assessment.model;

import jakarta.persistence.*;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

// One mentor asked to assess one piece of evidence. Evidence and mentors belong
// to other modules, so they are ids here (foreign keys in the database).
@Entity
@Table(name = "assessment_assignments",
        uniqueConstraints = @UniqueConstraint(columnNames = {"evidence_id", "mentor_profile_id"}))
public class AssessmentAssignment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "evidence_id", nullable = false, length = 36)
    private UUID evidenceId;

    @Column(name = "mentor_profile_id", nullable = false)
    private Long mentorProfileId;

    @Column(name = "assigned_at", nullable = false)
    private Instant assignedAt;

    @Column(name = "due_at", nullable = false)
    private Instant dueAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private AssignmentReason reason;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private AssignmentStatus status = AssignmentStatus.OPEN;

    // On the PRIMARY row: the item was supervised or sampled for audit, so it
    // wanted a second rater whether or not one was eligible.
    // The default matches V25's, for rows written by SQL without the column.
    @ColumnDefault("false")
    @Column(name = "second_rater_wanted", nullable = false)
    private boolean secondRaterWanted;

    protected AssessmentAssignment() {}

    /** A new open assignment. */
    public AssessmentAssignment(UUID evidenceId, Long mentorProfileId, AssignmentReason reason,
                                Instant assignedAt, Instant dueAt) {
        this.evidenceId = evidenceId;
        this.mentorProfileId = mentorProfileId;
        this.reason = reason;
        this.assignedAt = assignedAt;
        this.dueAt = dueAt;
    }

    /** The item wanted a second rater; set before the row is first saved. */
    public void wantSecondRater() {
        this.secondRaterWanted = true;
    }

    /** The mentor has assessed the item. */
    public void done() {
        this.status = AssignmentStatus.DONE;
    }

    /** The item was withdrawn before the mentor assessed it. */
    public void cancel() {
        this.status = AssignmentStatus.CANCELLED;
    }

    public Long getId()                  { return id; }
    public UUID getEvidenceId()          { return evidenceId; }
    public Long getMentorProfileId()     { return mentorProfileId; }
    public Instant getAssignedAt()       { return assignedAt; }
    public Instant getDueAt()            { return dueAt; }
    public AssignmentReason getReason()  { return reason; }
    public AssignmentStatus getStatus()  { return status; }
    public boolean isSecondRaterWanted() { return secondRaterWanted; }
}
