package com.handymanhub.marketplace.repository;

import com.handymanhub.marketplace.model.WorkerSkill;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface WorkerSkillRepository extends JpaRepository<WorkerSkill, Long> {

    List<WorkerSkill> findByWorkerId(Long workerId);

    Optional<WorkerSkill> findByWorkerIdAndSkillId(Long workerId, Long skillId);

    boolean existsByWorkerIdAndSkillId(Long workerId, Long skillId);

    // Public: leaves out withdrawn listings and those in `linked` (see WorkerRepository).
    @Query("SELECT ws FROM WorkerSkill ws " +
            "WHERE ws.skill.id = :skillId " +
            "AND ws.worker.available = true " +
            "AND ws.worker.withdrawnAt IS NULL " +
            "AND ws.worker.pincode = :pincode " +
            "AND (:noLinked = true OR ws.worker.id NOT IN :linked)")
    List<WorkerSkill> findAvailableWorkersBySkillAndPincode(
            @Param("skillId") Long skillId,
            @Param("pincode") String pincode,
            @Param("noLinked") boolean noLinked,
            @Param("linked") Collection<Long> linked);

    default List<WorkerSkill> findAvailableWorkersBySkillAndPincode(Long skillId, String pincode, Set<Long> linked) {
        return findAvailableWorkersBySkillAndPincode(skillId, pincode,
                LinkedListings.none(linked), LinkedListings.inClause(linked));
    }
}