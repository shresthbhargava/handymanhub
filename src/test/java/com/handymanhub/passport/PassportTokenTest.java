package com.handymanhub.passport;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.passport.token.PassportKey;
import com.handymanhub.passport.token.PassportKeys;
import com.handymanhub.passport.token.PassportPayload;
import com.handymanhub.passport.token.PassportTrade;
import com.handymanhub.passport.token.PassportVerifier;
import com.handymanhub.passport.token.PassportVerifier.Verdict;
import com.handymanhub.passport.token.PassportVerifier.Verification;
import com.handymanhub.shared.NotConfiguredException;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

// The signed passport (spec 5.5): a compact JWS, EdDSA over Ed25519. Golden
// values use the RFC 8032 section 7.1 TEST 1 key pair, a public test vector.
class PassportTokenTest {

    static final String RFC_TEST_1_PKCS8 = "MC4CAQAwBQYDK2VwBCIEIJ1hsZ3v/VpguoRK9JLsLMREScVpezJpGXA7rAMcrn9g";
    static final String RFC_TEST_1_SPKI = "MCowBQYDK2VwAyEA11qYAYKxCrfVS/7TyWQHOg7hcvPapiMlrwIaaPcHURo=";
    // RFC 8032 section 7.1 TEST 2: a different key pair.
    static final String RFC_TEST_2_PKCS8 = "MC4CAQAwBQYDK2VwBCIEIEzNCJso/5banbbDRuwRTg9bijGfNaumJNqM9u1PuKb7";
    static final String RFC_TEST_2_SPKI = "MCowBQYDK2VwAyEAPUAXw+hDiVqStwqnTRt+vJyYLM8uxJaMwM1V8Sr0Zgw=";
    // RFC 8032 section 7.1 TEST 1: the signature of the empty message.
    private static final String RFC_TEST_1_EMPTY_SIGNATURE = "e5564300c360ac729086e2cc806e828a84877f1eb8e5d974"
            + "d873e065224901555fb8821590a33bacc61e39701cf9b46bd25bf5f0595bbe24655141438e7a100b";

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final long IAT = 1_798_761_600L; // 2027-01-01T00:00:00Z
    private static final long DAYS_90 = 90L * 24 * 60 * 60;

    // allowTestKey: a deployment refuses this public pair (PassportTestKeyTest).
    private final PassportKeys keys = new PassportKeys(RFC_TEST_1_PKCS8, RFC_TEST_1_SPKI, List.of(), true, true);

    @Test
    void theRfcKeySignsTheRfcVector() {
        assertEquals(RFC_TEST_1_EMPTY_SIGNATURE, HexFormat.of().formatHex(keys.signer().signBytes(new byte[0])));
    }

    // The same bytes as golden-token.json, which openssl produced and the
    // frontend's verifier also checks.
    @Test
    void goldenToken() throws IOException {
        JsonNode golden = golden();
        assertEquals(golden.get("kid").asText(), keys.current().orElseThrow().kid());
        assertEquals(golden.get("publicKeyRaw").asText(), keys.current().orElseThrow().x());

        String token = keys.signer().sign(goldenPayload());

        assertEquals(golden.get("token").asText(), token);
        assertTrue(golden.get("_comment").asText().contains("PassportTokenTest.goldenToken"));
        String[] parts = token.split("\\.");
        assertEquals(golden.get("headerJson").asText(), decode(parts[0]));
        assertEquals(golden.get("payloadJson").asText(), decode(parts[1]));
        assertTrue(decode(parts[1]).contains("\"name\":\"सुनीता देवी\""), "raw UTF-8, not \\u escapes");
    }

    @Test
    void kidIsTheStartOfTheHashOfTheRawKey() throws Exception {
        byte[] raw = Base64.getDecoder().decode(RFC_TEST_1_SPKI);
        byte[] hash = java.security.MessageDigest.getInstance("SHA-256")
                .digest(java.util.Arrays.copyOfRange(raw, 12, 44));
        assertEquals(Base64.getUrlEncoder().withoutPadding().encodeToString(hash).substring(0, 8),
                keys.current().orElseThrow().kid());
    }

    @Test
    void signedThenVerified() {
        String token = keys.signer().sign(goldenPayload());

        Verification checked = PassportVerifier.verify(token, published(), Instant.ofEpochSecond(IAT + 60));

        assertEquals(Verdict.GENUINE, checked.verdict());
        assertEquals(goldenPayload(), checked.payload());
    }

    @Test
    void anyChangedCharacterIsNotGenuine() {
        String token = keys.signer().sign(goldenPayload());
        int kidEnd = token.indexOf('.');
        List<Integer> changed = new ArrayList<>();
        // Every character of the payload and the signature.
        for (int i = kidEnd + 1; i < token.length(); i++) {
            if (token.charAt(i) == '.') {
                continue;
            }
            char swapped = token.charAt(i) == 'A' ? 'B' : 'A';
            String tampered = token.substring(0, i) + swapped + token.substring(i + 1);
            Verdict verdict = PassportVerifier.verify(tampered, published(), Instant.ofEpochSecond(IAT)).verdict();
            if (verdict != Verdict.NOT_GENUINE) {
                changed.add(i);
            }
        }
        // The last signature character carries 4 unused bits; a lenient decoder
        // would read the same signature from several spellings. The verifier
        // accepts only canonical base64url, so every change is caught.
        assertEquals(List.of(), changed);
    }

    // The verifier checks the bytes it received: a payload that Jackson would
    // write differently (spaces, another order) still verifies once signed.
    @Test
    void verificationIsOverTheReceivedBytes() {
        String header = b64("{\"alg\":\"EdDSA\",\"kid\":\"" + keys.current().orElseThrow().kid() + "\"}");
        String payload = b64("{ \"exp\": " + (IAT + DAYS_90) + ", \"v\": 1, \"pid\": \"AAECAwQFBgcICQoLDA0ODw\","
                + " \"name\": \"A\", \"trades\": [], \"iat\": " + IAT + " }");
        String input = header + "." + payload;
        String token = input + "." + Base64.getUrlEncoder().withoutPadding()
                .encodeToString(keys.signer().signBytes(input.getBytes(StandardCharsets.US_ASCII)));

        assertEquals(Verdict.GENUINE, PassportVerifier.verify(token, published(), Instant.ofEpochSecond(IAT)).verdict());
    }

    // The reference verifier, which /verify/ mirrors, is strict about the
    // header: alg and kid, nothing else (no crit, no typ), both present.
    @Test
    void aHeaderWithAnythingButAlgAndKidIsNotGenuine() {
        String kid = keys.current().orElseThrow().kid();
        String payload = "{\"v\":1,\"pid\":\"AAECAwQFBgcICQoLDA0ODw\",\"name\":\"A\",\"trades\":[],\"iat\":" + IAT
                + ",\"exp\":" + (IAT + DAYS_90) + "}";
        assertEquals(Verdict.GENUINE, verdictOf(signed("{\"alg\":\"EdDSA\",\"kid\":\"" + kid + "\"}", payload)));
        for (String header : List.of(
                "{\"alg\":\"EdDSA\",\"kid\":\"" + kid + "\",\"crit\":[\"exp\"]}",
                "{\"alg\":\"EdDSA\",\"kid\":\"" + kid + "\",\"typ\":\"JWT\"}",
                "{\"kid\":\"" + kid + "\",\"alg\":\"EdDSA\",\"b64\":false}",
                "{\"alg\":\"EdDSA\"}",
                "{\"alg\":\"EdDSA\",\"kid\":7}",
                "[\"EdDSA\"]")) {
            assertEquals(Verdict.NOT_GENUINE, verdictOf(signed(header, payload)), header);
        }
    }

    // A version this verifier doesn't know: signed by us, but it can't say what
    // the passport claims. Never "not genuine" for that.
    @Test
    void anotherPayloadVersionCannotBeChecked() {
        String header = "{\"alg\":\"EdDSA\",\"kid\":\"" + keys.current().orElseThrow().kid() + "\"}";
        String v2 = "{\"v\":2,\"pid\":\"AAECAwQFBgcICQoLDA0ODw\",\"name\":\"A\",\"trades\":[{\"trade\":\"X\","
                + "\"level\":\"L3\"}],\"iat\":" + IAT + ",\"exp\":" + (IAT + DAYS_90) + "}";
        assertEquals(Verdict.CANNOT_CHECK, verdictOf(signed(header, v2)));
        assertEquals(Verdict.CANNOT_CHECK, verdictOf(signed(header, v2.replace("\"v\":2", "\"v\":\"1\""))));
        assertEquals(Verdict.CANNOT_CHECK, verdictOf(signed(header, v2.replace("\"v\":2,", ""))));
        // ...but a broken signature on it is still not genuine.
        String[] parts = signed(header, v2).split("\\.");
        String forged = parts[0] + "." + parts[1] + "." + keys.signer().sign(goldenPayload()).split("\\.")[2];
        assertEquals(Verdict.NOT_GENUINE, verdictOf(forged));
    }

    // Signed by us, so not tampered with: a payload the verifier can't read is
    // a bug on our side, and "not genuine" would be false about a real passport.
    @Test
    void aSignedPayloadThatCannotBeReadCannotBeChecked() {
        String header = b64("{\"alg\":\"EdDSA\",\"kid\":\"" + keys.current().orElseThrow().kid() + "\"}");
        String wrongType = "{\"v\":1,\"pid\":\"AAECAwQFBgcICQoLDA0ODw\",\"name\":\"A\",\"trades\":[],"
                + "\"iat\":\"today\",\"exp\":" + (IAT + DAYS_90) + "}";
        // '{' then a broken two-byte sequence: invalid UTF-8 with no byte-order
        // mark, so no decoder can guess another charset for it.
        String badUtf8 = Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[] {0x7b, (byte) 0xc3, 0x28});
        for (String payload : List.of(b64("not json"), "AAECAx", b64(wrongType), badUtf8)) {
            assertEquals(Verdict.CANNOT_CHECK, verdictOf(signedParts(header, payload)), payload);
        }
    }

    private String signed(String headerJson, String payloadJson) {
        return signedParts(b64(headerJson), b64(payloadJson));
    }

    private String signedParts(String headerPart, String payloadPart) {
        String input = headerPart + "." + payloadPart;
        return input + "." + Base64.getUrlEncoder().withoutPadding()
                .encodeToString(keys.signer().signBytes(input.getBytes(StandardCharsets.US_ASCII)));
    }

    private Verdict verdictOf(String token) {
        return PassportVerifier.verify(token, published(), Instant.ofEpochSecond(IAT)).verdict();
    }

    // A kid the verifier has no key for cannot be checked: never "not genuine".
    @Test
    void anUnknownKidCannotBeChecked() {
        PassportKeys other = new PassportKeys(RFC_TEST_2_PKCS8, RFC_TEST_2_SPKI, List.of());
        String token = other.signer().sign(goldenPayload());

        assertEquals(Verdict.CANNOT_CHECK,
                PassportVerifier.verify(token, published(), Instant.ofEpochSecond(IAT)).verdict());
        assertEquals(Verdict.CANNOT_CHECK, PassportVerifier.verify(token, List.of(), Instant.ofEpochSecond(IAT)).verdict());
    }

    // ...but a known kid on a token signed with another key is not genuine.
    @Test
    void aKnownKidWithAnotherKeysSignatureIsNotGenuine() {
        PassportKeys other = new PassportKeys(RFC_TEST_2_PKCS8, RFC_TEST_2_SPKI, List.of());
        String[] forged = other.signer().sign(goldenPayload()).split("\\.");
        String[] real = keys.signer().sign(goldenPayload()).split("\\.");
        String token = real[0] + "." + forged[1] + "." + forged[2];

        assertEquals(Verdict.NOT_GENUINE,
                PassportVerifier.verify(token, published(), Instant.ofEpochSecond(IAT)).verdict());
    }

    @Test
    void anExpiredPassportIsExpiredNotNotGenuine() {
        String token = keys.signer().sign(goldenPayload());

        Verification atExpiry = PassportVerifier.verify(token, published(), Instant.ofEpochSecond(IAT + DAYS_90));
        Verification before = PassportVerifier.verify(token, published(), Instant.ofEpochSecond(IAT + DAYS_90 - 1));

        assertEquals(Verdict.EXPIRED, atExpiry.verdict());
        assertEquals(goldenPayload(), atExpiry.payload());
        assertEquals(Verdict.GENUINE, before.verdict());
    }

    @Test
    void malformedTokensAreNotGenuine() {
        String token = keys.signer().sign(goldenPayload());
        String[] parts = token.split("\\.");
        for (String bad : List.of("", "a.b", token + ".x", parts[0] + "." + parts[1] + ".", "x." + parts[1] + "." + parts[2],
                b64("{\"alg\":\"none\",\"kid\":\"" + keys.current().orElseThrow().kid() + "\"}") + "." + parts[1] + ".")) {
            assertEquals(Verdict.NOT_GENUINE,
                    PassportVerifier.verify(bad, published(), Instant.ofEpochSecond(IAT)).verdict(), bad);
        }
    }

    // A retired key still verifies until its notAfter; then it can't be checked.
    @Test
    void aRetiredKeyVerifiesUntilItsNotAfter() {
        PassportKeys old = new PassportKeys(RFC_TEST_2_PKCS8, RFC_TEST_2_SPKI, List.of());
        String token = old.signer().sign(goldenPayload());
        Instant notAfter = Instant.ofEpochSecond(IAT + 3600);
        PassportKeys rotated = new PassportKeys(RFC_TEST_1_PKCS8, RFC_TEST_1_SPKI,
                List.of(new PassportKeys.Retired(RFC_TEST_2_SPKI, notAfter.toString())), true, true);

        assertEquals(List.of(keys.current().orElseThrow().kid(), old.current().orElseThrow().kid()),
                rotated.published(notAfter).stream().map(PassportKey::kid).toList());
        assertEquals(Verdict.GENUINE, PassportVerifier.verify(token, rotated.published(notAfter), notAfter).verdict());
        Instant later = notAfter.plusSeconds(1);
        assertEquals(1, rotated.published(later).size());
        assertEquals(Verdict.CANNOT_CHECK, PassportVerifier.verify(token, rotated.published(later), later).verdict());
    }

    // The QR code must stay small enough for a cheap phone camera: the longest
    // name (30 Devanagari letters, 3 bytes each) and six trades with big counts.
    @Test
    void theLongestRealisticTokenFitsTheQrBudget() {
        List<PassportTrade> trades = List.of("ELECTRICIAN", "PLUMBER", "CARPENTER", "MASON", "PAINTER", "WELDER")
                .stream().map(code -> new PassportTrade(code, 999, 99)).toList();
        PassportPayload longest = new PassportPayload(1, "AAECAwQFBgcICQoLDA0ODw", "ष".repeat(30), trades,
                IAT, IAT + DAYS_90);

        String token = keys.signer().sign(longest);

        assertTrue(token.length() <= PassportPayload.MAX_TOKEN_LENGTH, token.length() + " characters");
        assertEquals(760, PassportPayload.MAX_TOKEN_LENGTH);
        assertEquals(739, token.length());
    }

    @Test
    void thePayloadHasOnlyTheseFields() throws IOException {
        JsonNode payload = JSON.readTree(decode(keys.signer().sign(goldenPayload()).split("\\.")[1]));

        assertEquals(List.of("v", "pid", "name", "trades", "iat", "exp"), fieldNames(payload));
        assertEquals(List.of("trade", "items", "mentors"), fieldNames(payload.get("trades").get(0)));
        assertTrue(payload.get("iat").isIntegralNumber());
        assertTrue(payload.get("trades").get(0).get("items").isIntegralNumber());
    }

    // The app starts without keys, or with a broken pair; issuing then answers 503.
    @Test
    void missingOrMismatchedKeysAreNotConfigured() {
        for (PassportKeys broken : List.of(
                new PassportKeys("", "", List.of()),
                new PassportKeys(null, null, null),
                new PassportKeys(RFC_TEST_1_PKCS8, "", List.of()),
                new PassportKeys(RFC_TEST_1_PKCS8, RFC_TEST_2_SPKI, List.of()),
                new PassportKeys("bm90IGEga2V5", RFC_TEST_1_SPKI, List.of()),
                new PassportKeys(RFC_TEST_1_PKCS8, "not base64!", List.of()))) {
            NotConfiguredException refused = assertThrows(NotConfiguredException.class, broken::signer);
            assertTrue(refused.getMessage().startsWith("PASSPORT_SIGNING_KEY"), refused.getMessage());
            assertNotEquals(true, refused.getMessage().contains(RFC_TEST_1_PKCS8));
            assertTrue(broken.current().isEmpty());
        }
        assertTrue(new PassportKeys(RFC_TEST_1_PKCS8, RFC_TEST_2_SPKI, List.of())
                .problem().orElseThrow().contains("not one key pair"));
    }

    static PassportPayload goldenPayload() {
        return new PassportPayload(1, "AAECAwQFBgcICQoLDA0ODw", "सुनीता देवी",
                List.of(new PassportTrade("ELECTRICIAN", 12, 3), new PassportTrade("PLUMBER", 4, 1)),
                IAT, IAT + DAYS_90);
    }

    private List<PassportKey> published() {
        return keys.published(Instant.ofEpochSecond(IAT));
    }

    static JsonNode golden() throws IOException {
        try (InputStream in = PassportTokenTest.class.getResourceAsStream("/passport/golden-token.json")) {
            return JSON.readTree(in);
        }
    }

    private static String b64(String json) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }

    private static String decode(String part) {
        return new String(Base64.getUrlDecoder().decode(part), StandardCharsets.UTF_8);
    }

    private static List<String> fieldNames(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }
}
