package com.handymanhub.passport.token;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;

/**
 * Passport JSON. Its own mapper, so that nothing configured for the API can
 * change a passport's bytes: compact, fields in @JsonPropertyOrder order,
 * non-ASCII as raw UTF-8.
 */
final class PassportJson {

    static final ObjectMapper MAPPER = JsonMapper.builder()
            // A later version may add fields; this one reads what it knows.
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    @JsonPropertyOrder({"alg", "kid"})
    record Header(String alg, String kid) {}

    static final String ALG = "EdDSA";

    private PassportJson() {}
}
