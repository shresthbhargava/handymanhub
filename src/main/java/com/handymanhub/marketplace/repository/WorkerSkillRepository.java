package com.handymanhub.marketplace.repository;

import com.handymanhub.marketplace.model.WorkerSkill;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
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

    // The find-workers search (WorkerSearchService): the filters a row holds. Public
    // like the search above. :district is the district match's listing ids, used
    // only when byDistrict; LIKE gets digits only (WorkerSearchCriteria checks).
    @Query("SELECT ws FROM WorkerSkill ws JOIN FETCH ws.worker w JOIN FETCH ws.skill s " +
            "WHERE w.available = true AND w.withdrawnAt IS NULL " +
            "AND (:skillId IS NULL OR s.id = :skillId) " +
            "AND (:pincode IS NULL OR w.pincode = :pincode) " +
            "AND (:prefix IS NULL OR w.pincode LIKE CONCAT(:prefix, '%')) " +
            "AND (:byDistrict = false OR w.id IN :district) " +
            "AND (:minRate IS NULL OR w.dailyRate >= :minRate) " +
            "AND (:maxRate IS NULL OR w.dailyRate <= :maxRate) " +
            "AND (:noLinked = true OR w.id NOT IN :linked)")
    List<WorkerSkill> findForSearch(@Param("skillId") Long skillId,
                                    @Param("pincode") String pincode,
                                    @Param("prefix") String prefix,
                                    @Param("byDistrict") boolean byDistrict,
                                    @Param("district") Collection<Long> district,
                                    @Param("minRate") BigDecimal minRate,
                                    @Param("maxRate") BigDecimal maxRate,
                                    @Param("noLinked") boolean noLinked,
                                    @Param("linked") Collection<Long> linked);

    /** {@code district} null for no district match; an empty set matches no listing. */
    default List<WorkerSkill> findForSearch(Long skillId, String pincode, String prefix, Set<Long> district,
                                            BigDecimal minRate, BigDecimal maxRate, Set<Long> linked) {
        return findForSearch(skillId, pincode, prefix, district != null,
                LinkedListings.inClause(district == null ? Set.of() : district), minRate, maxRate,
                LinkedListings.none(linked), LinkedListings.inClause(linked));
    }

    // Customer reviews per listing: {workerId, average, count}. Listings with none are left out.
    @Query("SELECT r.worker.id, AVG(r.rating), COUNT(r) FROM Review r " +
            "WHERE r.worker.id IN :workerIds GROUP BY r.worker.id")
    List<Object[]> ratingsOf(@Param("workerIds") Collection<Long> workerIds);
}
