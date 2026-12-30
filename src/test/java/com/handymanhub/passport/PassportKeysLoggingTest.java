package com.handymanhub.passport;

import com.handymanhub.passport.token.PassportKeys;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// What the startup log says about the passport keys.
@ExtendWith(OutputCaptureExtension.class)
class PassportKeysLoggingTest {

    // Where passports are on, missing keys are a fault the operator must see.
    @Test
    void missingKeysAreAWarningWherePassportsAreOn(CapturedOutput output) {
        new PassportKeys(null, null, List.of(), true);

        assertThat(output.getOut()).contains("WARN").contains("Passports cannot be issued (503)");
    }

    // The pilot server has passports off and no keys: that is expected, not a fault.
    @Test
    void passportsOffIsNotAWarning(CapturedOutput output) {
        new PassportKeys(null, null, List.of(), false);

        assertThat(output.getOut()).doesNotContain("WARN").doesNotContain("503").contains("Passports are off");
    }

    @Test
    void aMalformedNotAfterIsAWarningAndThatKeyIsIgnored(CapturedOutput output) {
        PassportKeys keys = new PassportKeys(PassportTokenTest.RFC_TEST_2_PKCS8, PassportTokenTest.RFC_TEST_2_SPKI,
                List.of(new PassportKeys.Retired(PassportTokenTest.RFC_TEST_1_SPKI, "1 July 2027")), true, true);

        assertThat(keys.problem()).isEmpty();
        assertThat(keys.published(java.time.Instant.parse("2027-01-01T00:00:00Z"))).hasSize(1);
        assertThat(output.getOut()).contains("WARN").contains("A retired passport key")
                .doesNotContain(PassportTokenTest.RFC_TEST_1_SPKI);
    }

    // The compose file passes the one retired-key slot through even when .env
    // leaves it empty: an empty slot is no key, and nothing to warn about.
    @Test
    void anEmptyRetiredSlotIsIgnoredQuietly(CapturedOutput output) {
        PassportKeys keys = new PassportKeys(PassportTokenTest.RFC_TEST_1_PKCS8, PassportTokenTest.RFC_TEST_1_SPKI,
                List.of(new PassportKeys.Retired("", null)), true, true);

        assertThat(keys.published(java.time.Instant.now())).hasSize(1);
        assertThat(output.getOut()).doesNotContain("WARN");
    }
}
