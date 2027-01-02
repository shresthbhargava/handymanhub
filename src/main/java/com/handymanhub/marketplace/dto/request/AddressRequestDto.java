package com.handymanhub.marketplace.dto.request;

import jakarta.validation.constraints.NotNull;

/**
 * A saved address: a label of 1 to 40 characters ("Home", "Shop" or the
 * customer's own), the address of 5 to 300, and a 6-digit PIN code (checked by
 * the service, once trimmed).
 */
public record AddressRequestDto(@NotNull(message = "Label is required") String label,
                                @NotNull(message = "Address is required") String addressText,
                                @NotNull(message = "PIN code is required") String pincode) {

    @Override
    public String toString() {
        return "AddressRequestDto[]";
    }
}
