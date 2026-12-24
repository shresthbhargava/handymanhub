package com.handymanhub.pilot.repository;

import com.handymanhub.pilot.model.PracticalTest;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface PracticalTestRepository extends JpaRepository<PracticalTest, Long> {

    List<PracticalTest> findByWorkerProfileIdOrderByConductedAtAscIdAsc(Long workerProfileId);

    /** Oldest first, so that the last row seen for a (worker, task) is its latest result. */
    List<PracticalTest> findByWorkerProfileIdInOrderByConductedAtAscIdAsc(Collection<Long> workerProfileIds);
}
