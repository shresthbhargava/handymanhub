package com.handymanhub.catalogue.repository;

import com.handymanhub.catalogue.model.Trade;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface TradeRepository extends JpaRepository<Trade, Long> {
    Optional<Trade> findByCode(String code);
}
