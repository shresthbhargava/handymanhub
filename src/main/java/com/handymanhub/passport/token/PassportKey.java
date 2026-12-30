package com.handymanhub.passport.token;

import java.security.PublicKey;
import java.time.Instant;

/**
 * A public key that verifies passports. x is the raw 32-byte Ed25519 key in
 * base64url, as a JWK has it. notAfter is null for the current key; a retired
 * key is trusted until then.
 */
public record PassportKey(String kid, PublicKey publicKey, String x, Instant notAfter) {

    public boolean trustedAt(Instant now) {
        return notAfter == null || !now.isAfter(notAfter);
    }
}
