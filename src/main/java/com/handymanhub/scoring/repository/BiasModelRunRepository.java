package com.handymanhub.scoring.repository;

import com.handymanhub.scoring.model.BiasModelRun;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface BiasModelRunRepository extends JpaRepository<BiasModelRun, Long> {

    /** The current model: the highest id, so the order is total and needs no clock. */
    Optional<BiasModelRun> findTopByOrderByIdDesc();
}
