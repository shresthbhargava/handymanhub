package com.handymanhub.passport.token;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.util.List;

/**
 * What a passport says, version 1: counts only, no level or score (owner
 * decision, 2026-12-29). pid is 16 random bytes in base64url; iat and exp are
 * epoch seconds. Integers only, so every verifier reads the same values.
 */
@JsonPropertyOrder({"v", "pid", "name", "trades", "iat", "exp"})
public record PassportPayload(int v, String pid, String name, List<PassportTrade> trades, long iat, long exp) {

    public static final int VERSION = 1;

    /**
     * The longest token the QR code is sized for (PassportTokenTest pins it):
     * with a /verify/ address of up to 32 characters before it, at most 792
     * bytes, the byte-mode capacity of a version 19 QR code at level L.
     */
    public static final int MAX_TOKEN_LENGTH = 760;
}
