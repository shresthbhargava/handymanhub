package com.handymanhub.passport.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

// One issued passport. The token is not stored; this row only says whether
// the passport is still current. A withdrawal deletes the worker's rows.
@Entity
@Table(name = "passports")
public class Passport {

    // WITHDRAWN is no longer written (a withdrawal deletes the rows); kept so
    // a row written before that still reads.
    public enum EndReason { SUPERSEDED, REVOKED, WITHDRAWN }

    @Id
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(length = 22)
    private String pid;

    @Column(name = "worker_profile_id")
    private Long workerProfileId;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, length = 8)
    private String kid;

    @Column(name = "issued_at", nullable = false)
    private Instant issuedAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "ended_at")
    private Instant endedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "end_reason", length = 10)
    private EndReason endReason;

    protected Passport() {}

    public Passport(String pid, Long workerProfileId, String kid, Instant issuedAt, Instant expiresAt) {
        this.pid = pid;
        this.workerProfileId = workerProfileId;
        this.kid = kid;
        this.issuedAt = issuedAt;
        this.expiresAt = expiresAt;
    }

    public String getPid()             { return pid; }
    public Long getWorkerProfileId()   { return workerProfileId; }
    public String getKid()             { return kid; }
    public Instant getIssuedAt()       { return issuedAt; }
    public Instant getExpiresAt()      { return expiresAt; }
    public Instant getEndedAt()        { return endedAt; }
    public EndReason getEndReason()    { return endReason; }

    public boolean isCurrentAt(Instant now) {
        return endedAt == null && now.isBefore(expiresAt);
    }
}
