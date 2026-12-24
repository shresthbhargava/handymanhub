package com.handymanhub.audit.model;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

// Insert-only: every column is updatable = false and there are no setters.
@Entity
@Table(name = "audit_events",
        indexes = @Index(name = "idx_audit_events_entity", columnList = "entity_type, entity_id"))
public class AuditEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(updatable = false)
    private Long id;

    @Column(nullable = false, updatable = false)
    private Instant at;

    @Column(name = "actor_user_id", updatable = false)
    private Long actorUserId;

    @Column(name = "actor_role", nullable = false, updatable = false, length = 20)
    private String actorRole;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "actor_pseudonym", updatable = false, length = 64)
    private String actorPseudonym;

    @Column(nullable = false, updatable = false, length = 60)
    private String action;

    @Column(name = "entity_type", nullable = false, updatable = false, length = 40)
    private String entityType;

    @Column(name = "entity_id", nullable = false, updatable = false, length = 64)
    private String entityId;

    @Column(name = "details_json", updatable = false, columnDefinition = "TEXT")
    private String detailsJson;

    protected AuditEvent() {}

    public AuditEvent(Instant at, Long actorUserId, String actorRole, String actorPseudonym,
                      String action, String entityType, String entityId, String detailsJson) {
        this.at = at;
        this.actorUserId = actorUserId;
        this.actorRole = actorRole;
        this.actorPseudonym = actorPseudonym;
        this.action = action;
        this.entityType = entityType;
        this.entityId = entityId;
        this.detailsJson = detailsJson;
    }

    public Long getId()               { return id; }
    public Instant getAt()            { return at; }
    public Long getActorUserId()      { return actorUserId; }
    public String getActorRole()      { return actorRole; }
    public String getActorPseudonym() { return actorPseudonym; }
    public String getAction()         { return action; }
    public String getEntityType()     { return entityType; }
    public String getEntityId()       { return entityId; }
    public String getDetailsJson()    { return detailsJson; }
}
