package com.handymanhub.passport.token;

import com.fasterxml.jackson.core.JsonProcessingException;

import java.nio.charset.StandardCharsets;
import java.security.PrivateKey;

/**
 * Signs passports with the current key: a compact JWS,
 * b64url(header) . b64url(payload) . b64url(Ed25519 over the ASCII of the
 * first two parts). Get one from {@link PassportKeys#signer()}.
 */
public final class PassportSigner {

    private final PrivateKey key;
    private final String kid;

    PassportSigner(PrivateKey key, String kid) {
        this.key = key;
        this.kid = kid;
    }

    public String kid() {
        return kid;
    }

    public String sign(PassportPayload payload) {
        String input = Ed25519.b64url(json(new PassportJson.Header(PassportJson.ALG, kid)))
                + "." + Ed25519.b64url(json(payload));
        return input + "." + Ed25519.b64url(signBytes(input.getBytes(StandardCharsets.US_ASCII)));
    }

    public byte[] signBytes(byte[] message) {
        return Ed25519.sign(key, message);
    }

    private static byte[] json(Object value) {
        try {
            return PassportJson.MAPPER.writeValueAsBytes(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    // Never the key.
    @Override
    public String toString() {
        return "PassportSigner[kid=" + kid + "]";
    }
}
