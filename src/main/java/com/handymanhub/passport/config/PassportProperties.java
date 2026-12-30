package com.handymanhub.passport.config;

import com.handymanhub.passport.token.PassportKeys;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.List;

/**
 * app.passport.*: enabled (false on the pilot server until a consent version
 * covers sharing a passport), the key pair from PASSPORT_SIGNING_KEY and
 * PASSPORT_PUBLIC_KEY, and the retired public keys.
 */
@ConfigurationProperties("app.passport")
public record PassportProperties(@DefaultValue("true") boolean enabled, String signingKey, String publicKey,
                                 List<PassportKeys.Retired> retiredKeys) {

    // Never the signing key.
    @Override
    public String toString() {
        return "PassportProperties[enabled=" + enabled + ", retiredKeys=" + retiredKeys + "]";
    }
}
