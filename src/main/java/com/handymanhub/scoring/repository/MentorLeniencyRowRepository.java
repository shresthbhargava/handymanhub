package com.handymanhub.scoring.repository;

import com.handymanhub.scoring.model.MentorLeniencyRow;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface MentorLeniencyRowRepository extends JpaRepository<MentorLeniencyRow, Long> {

    List<MentorLeniencyRow> findByRunIdOrderByMentorProfileIdAsc(Long runId);
}
