package com.handymanhub.identity.dto.request;

import jakarta.validation.constraints.NotNull;

/**
 * A password change. refreshToken is the caller's own, so that this session
 * stays signed in while every other one ends; it may be left out.
 */
public record PasswordChangeRequestDto(@NotNull(message = "Current password is required") String currentPassword,
                                       @NotNull(message = "New password is required") String newPassword,
                                       String refreshToken) {

    // Never the passwords or the token: a log line must not carry them.
    @Override
    public String toString() {
        return "PasswordChangeRequestDto[]";
    }
}
