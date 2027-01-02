package com.handymanhub.catalogue.repository;

import com.handymanhub.catalogue.model.Trade;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface TradeRepository extends JpaRepository<Trade, Long> {
    Optional<Trade> findByCode(String code);

    /**
     * Every trade, locked. On MySQL the locking scan also holds the gaps, so a second
     * new trade waits until the first is committed and then sees it.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from Trade t order by t.id")
    List<Trade> findAllForUpdate();
}
