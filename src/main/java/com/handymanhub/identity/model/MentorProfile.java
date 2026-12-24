package com.handymanhub.identity.model;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

// A MENTOR login and the trade they assess. tradeId refers to the catalogue's
// trades table by id (foreign key in the database), not by a JPA relation, so
// identity does not depend on catalogue internals.
@Entity
@Table(name = "mentor_profiles")
public class MentorProfile {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false, unique = true)
    private Long userId;

    @Column(name = "trade_id", nullable = false)
    private Long tradeId;

    @Column(name = "years_experience", nullable = false)
    private Integer yearsExperience;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    public MentorProfile() {}

    public Long getId()                                { return id; }
    public Long getUserId()                            { return userId; }
    public void setUserId(Long userId)                 { this.userId = userId; }
    public Long getTradeId()                           { return tradeId; }
    public void setTradeId(Long tradeId)               { this.tradeId = tradeId; }
    public Integer getYearsExperience()                { return yearsExperience; }
    public void setYearsExperience(Integer years)      { this.yearsExperience = years; }
    public LocalDateTime getCreatedAt()                { return createdAt; }
}
