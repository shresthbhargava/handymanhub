package com.handymanhub.passport.token;

import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Collection;
import java.util.Optional;
import java.util.Set;

/**
 * Checks a passport the way /verify/ does on the phone. The signature is
 * checked over the bytes received, never over a re-serialised payload. A
 * token whose key is unknown, or no longer trusted, or whose signed payload
 * is not version 1 or can't be read, cannot be checked: that is never "not
 * genuine". The header must be exactly {alg, kid}.
 */
public final class PassportVerifier {

    public enum Verdict { GENUINE, EXPIRED, NOT_GENUINE, CANNOT_CHECK }

    /** payload is set for GENUINE and EXPIRED only. */
    public record Verification(Verdict verdict, PassportPayload payload) {}

    private static final Verification NOT_GENUINE = new Verification(Verdict.NOT_GENUINE, null);
    private static final Verification CANNOT_CHECK = new Verification(Verdict.CANNOT_CHECK, null);

    private static final Set<String> HEADER_FIELDS = Set.of("alg", "kid");

    private PassportVerifier() {}

    // alg and kid, both strings, and nothing else: no crit, typ, b64 or other
    // parameter this verifier would have to understand.
    private static PassportJson.Header header(byte[] json) throws IOException {
        JsonNode tree = PassportJson.MAPPER.readTree(json);
        if (tree == null || !tree.isObject() || tree.size() != HEADER_FIELDS.size()) {
            return null;
        }
        for (String field : HEADER_FIELDS) {
            if (!tree.path(field).isTextual()) {
                return null;
            }
        }
        return new PassportJson.Header(tree.get("alg").textValue(), tree.get("kid").textValue());
    }

    public static Verification verify(String token, Collection<PassportKey> keys, Instant now) {
        String[] parts = token == null ? new String[0] : token.split("\\.", -1);
        if (parts.length != 3) {
            return NOT_GENUINE;
        }
        PassportJson.Header header;
        byte[] signature;
        try {
            header = header(Ed25519.fromB64url(parts[0]));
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
            JsonNode tree = PassportJson.MAPPER.readTree(Ed25519.fromB64url(parts[1]));
            // Signed by us, but in a format this verifier doesn't know.
            JsonNode version = tree == null ? null : tree.get("v");
            if (version == null || !version.isInt() || version.intValue() != PassportPayload.VERSION) {
                return CANNOT_CHECK;
            }
            payload = PassportJson.MAPPER.treeToValue(tree, PassportPayload.class);
        } catch (IOException | IllegalArgumentException e) {
            // The signature is valid, so nothing was tampered with: a payload we
            // signed but can't read is our bug, never "not genuine".
            return CANNOT_CHECK;
        }
        boolean expired = now.getEpochSecond() >= payload.exp();
        return new Verification(expired ? Verdict.EXPIRED : Verdict.GENUINE, payload);
    }
}
