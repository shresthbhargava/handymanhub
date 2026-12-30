package com.handymanhub.pilot.repository;

import com.handymanhub.pilot.model.PracticalTestList;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface PracticalTestListRepository extends JpaRepository<PracticalTestList, Long> {

    /** Edit and freeze: one at a time per list. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT l FROM PracticalTestList l WHERE l.id = :id")
    Optional<PracticalTestList> findForUpdate(@Param("id") Long id);

    /**
     * Recording a test: many at once, but not while the next version is being
     * frozen, which locks this row for update.
     */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("SELECT l FROM PracticalTestList l WHERE l.id = :id")
    Optional<PracticalTestList> findForShare(@Param("id") Long id);

    /** Newest first. */
    List<PracticalTestList> findByTradeIdOrderByVersionDesc(Long tradeId);

    @Query("SELECT MAX(l.version) FROM PracticalTestList l WHERE l.tradeId = :tradeId")
    Optional<Integer> maxVersion(@Param("tradeId") Long tradeId);

    Optional<PracticalTestList> findFirstByTradeIdAndFrozenAtIsNull(Long tradeId);

    /** The trade's current list: its highest frozen version. */
    Optional<PracticalTestList> findFirstByTradeIdAndFrozenAtIsNotNullOrderByVersionDesc(Long tradeId);

    /** Every trade's current list. */
    @Query("SELECT l FROM PracticalTestList l WHERE l.frozenAt IS NOT NULL AND l.version = "
            + "(SELECT MAX(m.version) FROM PracticalTestList m WHERE m.tradeId = l.tradeId AND m.frozenAt IS NOT NULL)")
    List<PracticalTestList> findCurrent();
}
