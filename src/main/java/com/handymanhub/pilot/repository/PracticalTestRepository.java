package com.handymanhub.pilot.repository;

import com.handymanhub.pilot.model.PracticalTest;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

public interface PracticalTestRepository extends JpaRepository<PracticalTest, Long> {

    List<PracticalTest> findByWorkerProfileIdOrderByConductedAtAscIdAsc(Long workerProfileId);

    List<PracticalTest> findByWorkerProfileIdAndAssessorUserIdOrderByConductedAtAscIdAsc(
            Long workerProfileId, Long assessorUserId);

    /** Oldest first, so that the last row seen for a (worker, task) is its latest result. */
    List<PracticalTest> findByWorkerProfileIdInOrderByConductedAtAscIdAsc(Collection<Long> workerProfileIds);

    long countByCreatedAtGreaterThanEqualAndCreatedAtLessThan(Instant from, Instant to);

    long countByListId(Long listId);

    /** [list id, number of tests recorded under it], for the lists that have any. */
    @Query("SELECT t.listId, COUNT(t) FROM PracticalTest t WHERE t.listId IN :listIds GROUP BY t.listId")
    List<Object[]> countByListIds(@Param("listIds") Collection<Long> listIds);

    // A bulk update: the entity itself is never changed after it is written.
    @Modifying(flushAutomatically = true)
    @Query("UPDATE PracticalTest t SET t.notes = NULL WHERE t.workerProfileId = :workerProfileId")
    void eraseNotes(@Param("workerProfileId") Long workerProfileId);
}
