package com.handymanhub.identity.model;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

// A WORKER login linked to its marketplace listing. workerId refers to the
// marketplace's workers table by id (foreign key in the database), not by a
// JPA relation, so identity does not depend on marketplace internals.
@Entity
@Table(name = "worker_profiles")
public class WorkerProfile {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false, unique = true)
    private Long userId;

    @Column(name = "worker_id", nullable = false, unique = true)
    private Long workerId;

    @Column(name = "supervising_mentor_id")
    private Long supervisingMentorId;

    @Column(nullable = false, length = 80)
    private String district;

    @Column(name = "preferred_language", nullable = false, length = 5)
    private String preferredLanguage = "hi";

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    public WorkerProfile() {}

    public Long getId()                                    { return id; }
    public Long getUserId()                                { return userId; }
    public void setUserId(Long userId)                     { this.userId = userId; }
    public Long getWorkerId()                              { return workerId; }
    public void setWorkerId(Long workerId)                 { this.workerId = workerId; }
    public Long getSupervisingMentorId()                   { return supervisingMentorId; }
    public void setSupervisingMentorId(Long mentorId)      { this.supervisingMentorId = mentorId; }
    public String getDistrict()                            { return district; }
    public void setDistrict(String district)               { this.district = district; }
    public String getPreferredLanguage()                   { return preferredLanguage; }
    public void setPreferredLanguage(String language)      { this.preferredLanguage = language; }
    public LocalDateTime getCreatedAt()                    { return createdAt; }
}
