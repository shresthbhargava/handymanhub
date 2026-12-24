package com.handymanhub.identity.repository;

import com.handymanhub.identity.model.MentorProfile;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MentorProfileRepository extends JpaRepository<MentorProfile, Long> {
    boolean existsByUserId(Long userId);
}
