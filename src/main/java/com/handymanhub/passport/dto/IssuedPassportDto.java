package com.handymanhub.passport.dto;

import java.time.Instant;

/** A new passport: the signed token for the QR code, its id and when it expires. */
public record IssuedPassportDto(String token, String pid, Instant expiresAt) {}
