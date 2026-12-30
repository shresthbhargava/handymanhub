package com.handymanhub.passport.token;

import com.handymanhub.shared.NotConfiguredException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The passport keys: the signing key (PASSPORT_SIGNING_KEY, base64 PKCS#8),
 * its public key (PASSPORT_PUBLIC_KEY, base64 X.509 SPKI; JDK 17 cannot derive
 * it) and the retired public keys still trusted. At construction a fixed probe
 * is signed and verified. Missing keys, unreadable keys or a pair that does
 * not match leave the app running and make issuing answer 503, and so does the
 * public RFC 8032 TEST 1 pair unless app.passport.allow-test-key is set (the
 * tests and the e2e stack only); that key is then not published either, even
 * as a retired key. Keys are never logged.
 */
public class PassportKeys {

    /**
     * A retired public key (base64 SPKI) and the last instant it is trusted
     * (ISO-8601, e.g. 2027-07-01T00:00:00Z). notAfter is bound as text and
     * parsed here, so a malformed one ignores that key instead of stopping
     * the app starting.
     */
    public record Retired(String publicKey, String notAfter) {}

    private static final Logger log = LoggerFactory.getLogger(PassportKeys.class);
    private static final byte[] PROBE = "HunarSetu passport key probe".getBytes(StandardCharsets.US_ASCII);

    private final PassportSigner signer;
    private final PassportKey current;
    private final List<PassportKey> retired;
    private final String problem;

    /**
     * The kid of the RFC 8032 section 7.1 TEST 1 public key. Its private key is
     * published, so anyone could sign a passport with it.
     */
    public static final String TEST_KEY_KID = "If4x36FU";
    /** The raw TEST 1 public key, base64url (a JWK's x). */
    static final String TEST_KEY_X = "11qYAYKxCrfVS_7TyWQHOg7hcvPapiMlrwIaaPcHURo";
    static final String TEST_KEY_PROBLEM = "PASSPORT_PUBLIC_KEY is the public RFC 8032 test key, whose private key "
            + "anyone can read; generate a real pair (docs/runbook.md, Passport keys)";

    /** As where passports are enabled, in a real deployment: the test key is refused. */
    public PassportKeys(String signingKey, String publicKey, List<Retired> retiredKeys) {
        this(signingKey, publicKey, retiredKeys, true);
    }

    /** In a real deployment: the test key is refused. */
    public PassportKeys(String signingKey, String publicKey, List<Retired> retiredKeys, boolean enabled) {
        this(signingKey, publicKey, retiredKeys, enabled, false);
    }

    /**
     * {@code enabled} only changes the startup log: where passports are off
     * (the pilot server) missing keys are expected, so no 503 warning.
     * {@code allowTestKey} (app.passport.allow-test-key, only for the tests
     * and the e2e stack) lets the RFC 8032 TEST 1 key be used.
     */
    public PassportKeys(String signingKey, String publicKey, List<Retired> retiredKeys, boolean enabled,
                        boolean allowTestKey) {
        PassportSigner readySigner = null;
        PassportKey readyKey = null;
        String trouble = null;
        if (blank(signingKey) || blank(publicKey)) {
            trouble = "PASSPORT_SIGNING_KEY or PASSPORT_PUBLIC_KEY is not configured";
        } else {
            try {
                PrivateKey privateKey = Ed25519.privateKey(signingKey);
                PublicKey pub = Ed25519.publicKey(publicKey);
                if (!Ed25519.verify(pub, PROBE, Ed25519.sign(privateKey, PROBE))) {
                    trouble = "PASSPORT_SIGNING_KEY and PASSPORT_PUBLIC_KEY are not one key pair";
                } else if (!allowTestKey && isTestKey(Ed25519.raw(pub))) {
                    trouble = TEST_KEY_PROBLEM;
                } else {
                    byte[] raw = Ed25519.raw(pub);
                    readyKey = new PassportKey(Ed25519.kid(raw), pub, Ed25519.b64url(raw), null);
                    readySigner = new PassportSigner(privateKey, readyKey.kid());
                }
            } catch (GeneralSecurityException | IllegalArgumentException | IllegalStateException e) {
                // Not the exception's message: it might quote the key.
                trouble = "PASSPORT_SIGNING_KEY or PASSPORT_PUBLIC_KEY is not a valid Ed25519 key";
            }
        }
        this.signer = readySigner;
        this.current = readyKey;
        this.problem = trouble;
        this.retired = retired(retiredKeys, allowTestKey);
        if (!enabled) {
            log.info("Passports are off (app.passport.enabled=false)");
        } else if (trouble != null) {
            log.warn("Passports cannot be issued (503): {}", trouble);
        } else {
            log.info("Passport signing key kid={}, {} retired key(s)", current.kid(), retired.size());
        }
    }

    public Optional<String> problem() {
        return Optional.ofNullable(problem);
    }

    /** @throws NotConfiguredException (503) unless the key pair passed the probe. */
    public PassportSigner signer() {
        if (problem != null) {
            throw new NotConfiguredException(problem);
        }
        return signer;
    }

    public Optional<PassportKey> current() {
        return Optional.ofNullable(current);
    }

    /** The current key, if usable, then the retired keys still trusted at {@code now}. */
    public List<PassportKey> published(Instant now) {
        List<PassportKey> keys = new ArrayList<>();
        current().ifPresent(keys::add);
        retired.stream().filter(k -> k.trustedAt(now)).forEach(keys::add);
        return keys;
    }

    private static List<PassportKey> retired(List<Retired> configured, boolean allowTestKey) {
        List<PassportKey> keys = new ArrayList<>();
        for (Retired entry : configured == null ? List.<Retired>of() : configured) {
            // An empty slot (the compose file passes one through, empty when unset).
            if (entry == null || blank(entry.publicKey()) && blank(entry.notAfter())) {
                continue;
            }
            try {
                if (blank(entry.notAfter())) {
                    throw new IllegalArgumentException("no notAfter");
                }
                // Inside the catch: a DateTimeParseException is a RuntimeException.
                Instant notAfter = Instant.parse(entry.notAfter().trim());
                PublicKey key = Ed25519.publicKey(entry.publicKey());
                byte[] raw = Ed25519.raw(key);
                if (!allowTestKey && isTestKey(raw)) {
                    log.warn("A retired passport key is the public RFC 8032 test key; it is ignored");
                    continue;
                }
                keys.add(new PassportKey(Ed25519.kid(raw), key, Ed25519.b64url(raw), notAfter));
            } catch (GeneralSecurityException | RuntimeException e) {
                log.warn("A retired passport key is not a valid Ed25519 SPKI with an ISO-8601 not-after "
                        + "(such as 2027-07-01T00:00:00Z); it is ignored");
            }
        }
        return List.copyOf(keys);
    }

    // By the key itself, not only its kid (a hash prefix).
    private static boolean isTestKey(byte[] raw) {
        return TEST_KEY_X.equals(Ed25519.b64url(raw));
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
