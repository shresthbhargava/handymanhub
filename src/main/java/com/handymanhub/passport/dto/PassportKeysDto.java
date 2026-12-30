package com.handymanhub.passport.dto;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.util.List;

/**
 * The keys that verify passports, as JWKs (RFC 8037): x is the raw Ed25519
 * public key in base64url. notAfter (epoch seconds) is null for the current
 * key; a retired key is trusted until then.
 */
public record PassportKeysDto(List<Key> keys) {

    @JsonPropertyOrder({"kid", "kty", "crv", "x", "notAfter"})
    public record Key(String kid, String kty, String crv, String x, Long notAfter) {}
}
