package com.handymanhub.evidence.model;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.domain.Persistable;

import java.time.Instant;
import java.util.UUID;

// One photo of an evidence item. The bytes live in object storage under objectKey.
@Entity
@Table(name = "evidence_media",
        uniqueConstraints = @UniqueConstraint(columnNames = {"evidence_id", "sha256"}))
public class EvidenceMedia implements Persistable<UUID> {

    public enum Status { PENDING, VERIFIED }

    @Id
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(length = 36)
    private UUID id;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "evidence_id", nullable = false, length = 36)
    private UUID evidenceId;

    @Column(name = "object_key", nullable = false, unique = true, length = 200)
    private String objectKey;

    // Set when the server has read the uploaded file.
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(length = 64)
    private String sha256;

    @Column(nullable = false, length = 20)
    private String mime;

    @Column(nullable = false)
    private Integer bytes;

    private Integer width;

    private Integer height;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Status status = Status.PENDING;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    // The id is assigned by the phone, so Spring Data cannot tell a new row from
    // a stored one by it. Without this, save() would merge and a second insert of
    // one id would overwrite the first instead of failing.
    @Transient
    private boolean isNew = true;

    protected EvidenceMedia() {}

    @PostLoad
    @PostPersist
    private void stored() {
        isNew = false;
    }

    @Override
    public boolean isNew()           { return isNew; }

    public EvidenceMedia(UUID id, UUID evidenceId, String objectKey, String mime, int bytes, Instant createdAt) {
        this.id = id;
        this.evidenceId = evidenceId;
        this.objectKey = objectKey;
        this.mime = mime;
        this.bytes = bytes;
        this.createdAt = createdAt;
    }

    /** objectKey names the cleaned file the server wrote; width and height are null if unknown. */
    public void verified(String objectKey, String sha256, Integer width, Integer height) {
        this.objectKey = objectKey;
        this.sha256 = sha256;
        this.width = width;
        this.height = height;
        this.status = Status.VERIFIED;
    }

    /** The file is gone. The hash stays, to catch the same photo being sent again. */
    public void erased() {
        this.objectKey = "deleted:" + id;
    }

    @Override
    public UUID getId()              { return id; }
    public UUID getEvidenceId()      { return evidenceId; }
    public String getObjectKey()     { return objectKey; }
    public String getSha256()        { return sha256; }
    public String getMime()          { return mime; }
    public Integer getBytes()        { return bytes; }
    public Integer getWidth()        { return width; }
    public Integer getHeight()       { return height; }
    public Status getStatus()        { return status; }
    public Instant getCreatedAt()    { return createdAt; }
}
