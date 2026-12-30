package com.handymanhub.passport;

import com.handymanhub.passport.token.PassportKey;
import com.handymanhub.passport.token.PassportKeys;
import com.handymanhub.shared.NotConfiguredException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

// The RFC 8032 TEST 1 key pair is public: anyone could sign a passport with
// it. A real deployment refuses it; only the tests and the e2e stack, which
// set app.passport.allow-test-key=true, may use it.
@ExtendWith(OutputCaptureExtension.class)
class PassportTestKeyTest {

    private static final Instant NOW = Instant.parse("2027-01-01T00:00:00Z");

    @Test
    void theTestKeyIsKnownByItsKid() {
        assertThat(PassportKeys.TEST_KEY_KID).isEqualTo("If4x36FU");
    }

    @Test
    void theTestKeyIsRefusedByDefault(CapturedOutput output) {
        PassportKeys keys = new PassportKeys(PassportTokenTest.RFC_TEST_1_PKCS8, PassportTokenTest.RFC_TEST_1_SPKI,
                List.of());

        NotConfiguredException refused = assertThrows(NotConfiguredException.class, keys::signer);
        assertThat(refused.getMessage()).contains("PASSPORT_PUBLIC_KEY").contains("RFC 8032 test key");
        assertThat(keys.problem()).isPresent();
        assertThat(keys.current()).isEmpty();
        assertThat(keys.published(NOW)).isEmpty();
        assertThat(output.getOut()).contains("WARN").contains("Passports cannot be issued (503)")
                .contains("RFC 8032 test key").doesNotContain(PassportTokenTest.RFC_TEST_1_PKCS8);
    }

    @Test
    void theTestKeyIsRefusedWhereNotAllowed() {
        PassportKeys keys = new PassportKeys(PassportTokenTest.RFC_TEST_1_PKCS8, PassportTokenTest.RFC_TEST_1_SPKI,
                List.of(), true, false);

        assertThrows(NotConfiguredException.class, keys::signer);
        assertThat(keys.published(NOW)).isEmpty();
    }

    @Test
    void theTestKeyIsUsedWhereAllowed(CapturedOutput output) {
        PassportKeys keys = new PassportKeys(PassportTokenTest.RFC_TEST_1_PKCS8, PassportTokenTest.RFC_TEST_1_SPKI,
                List.of(), true, true);

        assertThat(keys.problem()).isEmpty();
        assertThat(keys.signer().kid()).isEqualTo("If4x36FU");
        assertThat(keys.published(NOW)).extracting(PassportKey::kid).containsExactly("If4x36FU");
        assertThat(output.getOut()).doesNotContain("WARN");
    }

    // Nor may it be trusted as a retired key.
    @Test
    void aRetiredTestKeyIsIgnoredUnlessAllowed(CapturedOutput output) {
        List<PassportKeys.Retired> retired = List.of(
                new PassportKeys.Retired(PassportTokenTest.RFC_TEST_1_SPKI, Instant.parse("2027-07-01T00:00:00Z")));

        PassportKeys refused = new PassportKeys(PassportTokenTest.RFC_TEST_2_PKCS8, PassportTokenTest.RFC_TEST_2_SPKI,
                retired, true, false);
        assertThat(refused.published(NOW)).extracting(PassportKey::kid).doesNotContain("If4x36FU").hasSize(1);
        assertThat(output.getOut()).contains("WARN").contains("RFC 8032 test key");

        PassportKeys allowed = new PassportKeys(PassportTokenTest.RFC_TEST_2_PKCS8, PassportTokenTest.RFC_TEST_2_SPKI,
                retired, true, true);
        assertThat(allowed.published(NOW)).extracting(PassportKey::kid).contains("If4x36FU").hasSize(2);
    }
}
