package com.handymanhub.catalogue.service;

import com.handymanhub.catalogue.dto.TradeResponseDto;
import com.handymanhub.shared.ConflictException;

/** A new trade matches one already in the catalogue; the answer names that one, so it can be chosen. */
public class TradeExistsException extends ConflictException {

    private final transient TradeResponseDto existing;

    public TradeExistsException(String message, TradeResponseDto existing) {
        super(message);
        this.existing = existing;
    }

    public TradeResponseDto getExisting() {
        return existing;
    }
}
