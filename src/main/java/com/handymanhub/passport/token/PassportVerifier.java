package com.handymanhub.passport.token;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Collection;
import java.util.Optional;

/**
 * Checks a passport the way /verify/ does on the phone. The signature is
 * checked over the bytes received, never over a re-serialised payload. A
 * token whose key is unknown, or no longer trusted, cannot be checked: that is
 * never "not genuine".
 */
public final class PassportVerifier {

    public enum Verdict { GENUINE, EXPIRED, NOT_GENUINE, CANNOT_CHECK }

    /** payload is set for GENUINE and EXPIRED only. */
    public record Verification(Verdict verdict, PassportPayload payload) {}

    private static final Verification NOT_GENUINE = new Verification(Verdict.NOT_GENUINE, null);
    private static final Verification CANNOT_CHECK = new Verification(Verdict.CANNOT_CHECK, null);

    private PassportVerifier() {}

    public static Verification verify(String token, Collection<PassportKey> keys, Instant now) {
        String[] parts = token == null ? new String[0] : token.split("\\.", -1);
        if (parts.length != 3) {
            return NOT_GENUINE;
        }
        PassportJson.Header header;
        byte[] signature;
        try {
            header = PassportJson.MAPPER.readValue(Ed25519.fromB64url(parts[0]), PassportJson.Header.class);
            signature = Ed25519.fromB64url(parts[2]);
        } catch (IOException | IllegalArgumentException e) {
            return NOT_GENUINE;
        }
        if (header == null || !PassportJson.ALG.equals(header.alg())) {
            return NOT_GENUINE;
        }
        Optional<PassportKey> key = keys.stream()
                .filter(k -> k.kid().equals(header.kid()) && k.trustedAt(now))
                .findFirst();
        if (key.isEmpty()) {
            return CANNOT_CHECK;
        }
        byte[] input = (parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII);
        if (!Ed25519.verify(key.get().publicKey(), input, signature)) {
            return NOT_GENUINE;
        }
        PassportPayload payload;
        try {
            payload = PassportJson.MAPPER.readValue(Ed25519.fromB64url(parts[1]), PassportPayload.class);
        } catch (IOException | IllegalArgumentException e) {
            return NOT_GENUINE;
        }
        boolean expired = now.getEpochSecond() >= payload.exp();
        return new Verification(expired ? Verdict.EXPIRED : Verdict.GENUINE, payload);
    }
}
