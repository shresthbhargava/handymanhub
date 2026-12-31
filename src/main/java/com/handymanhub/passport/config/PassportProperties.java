package com.handymanhub.passport.config;

import com.handymanhub.passport.token.PassportKeys;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.List;

/**
 * app.passport.*: enabled (false on the pilot server until a consent version
 * covers sharing a passport), the key pair from PASSPORT_SIGNING_KEY and
 * PASSPORT_PUBLIC_KEY, the retired public keys, and allow-test-key (default
 * false; true only in the tests and the e2e stack), which lets the public
 * RFC 8032 TEST 1 pair be used; and consent-versions, the consent versions
 * whose text covers a passport (empty, the default: nobody can issue one).
 */
@ConfigurationProperties("app.passport")
public record PassportProperties(@DefaultValue("true") boolean enabled, String signingKey, String publicKey,
                                 List<PassportKeys.Retired> retiredKeys, boolean allowTestKey,
                                 @DefaultValue List<String> consentVersions) {

    // Never the signing key.
    @Override
    public String toString() {
        return "PassportProperties[enabled=" + enabled + ", retiredKeys=" + retiredKeys
                + ", allowTestKey=" + allowTestKey + "]";
    }
}
