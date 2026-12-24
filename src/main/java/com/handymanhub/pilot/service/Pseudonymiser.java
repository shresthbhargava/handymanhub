package com.handymanhub.pilot.service;

import com.handymanhub.shared.NotConfiguredException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;
import java.util.UUID;

/**
 * What stands for an id in the research export: the first 16 hex characters of
 * HMAC-SHA256(PILOT_EXPORT_KEY, kind + ":" + id). The app starts without the
 * key; only the export needs it.
 */
@Component
public class Pseudonymiser {

    private static final String HMAC = "HmacSHA256";

    private final String key;

    public Pseudonymiser(@Value("${pilot.export-key:}") String key) {
        this.key = key;
    }

    public void requireKey() {
        if (key == null || key.isBlank()) {
            throw new NotConfiguredException("PILOT_EXPORT_KEY is not configured");
        }
    }

    public String of(String kind, Long id) {
        return hash(kind + ":" + id.toString());
    }

    public String of(String kind, UUID id) {
        return hash(kind + ":" + id.toString());
    }

    private String hash(String value) {
        requireKey();
        try {
            Mac mac = Mac.getInstance(HMAC);
            mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), HMAC));
            return HexFormat.of().formatHex(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)), 0, 8);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
