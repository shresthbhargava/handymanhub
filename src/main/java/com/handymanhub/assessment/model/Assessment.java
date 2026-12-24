package com.handymanhub.assessment.model;

import com.handymanhub.assessment.Decision;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

// One mentor's verdict. Never updated: a mentor who changes their mind writes a
// new row that names the one it supersedes.
@Entity
@Table(name = "assessments")
public class Assessment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "evidence_id", nullable = false, updatable = false, length = 36)
    private UUID evidenceId;

    @Column(name = "mentor_profile_id", nullable = false, updatable = false)
    private Long mentorProfileId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 12)
    private Decision decision;

    @Column(updatable = false)
    private Integer rating;

    @Column(nullable = false, updatable = false)
    private int confidence;

    @Column(name = "rubric_scores_json", updatable = false, columnDefinition = "TEXT")
    private String rubricScoresJson;

    @Column(updatable = false, length = 1000)
    private String comment;

    @Column(name = "supersedes_id", updatable = false, unique = true)
    private Long supersedesId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected Assessment() {}

    public Long getId()                  { return id; }
    public UUID getEvidenceId()          { return evidenceId; }
    public Long getMentorProfileId()     { return mentorProfileId; }
    public Decision getDecision()        { return decision; }
    public Integer getRating()           { return rating; }
    public int getConfidence()           { return confidence; }
    public String getRubricScoresJson()  { return rubricScoresJson; }
    public String getComment()           { return comment; }
    public Long getSupersedesId()        { return supersedesId; }
    public Instant getCreatedAt()        { return createdAt; }
}
