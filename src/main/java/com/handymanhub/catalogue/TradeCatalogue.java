package com.handymanhub.catalogue;

import com.handymanhub.catalogue.repository.TradeRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The catalogue's API for other modules. */
@Service
public class TradeCatalogue {

    private final TradeRepository tradeRepository;

    public TradeCatalogue(TradeRepository tradeRepository) {
        this.tradeRepository = tradeRepository;
    }

    @Transactional(readOnly = true)
    public boolean tradeExists(Long tradeId) {
        return tradeId != null && tradeRepository.existsById(tradeId);
    }
}
