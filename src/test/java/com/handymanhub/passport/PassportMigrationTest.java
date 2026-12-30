package com.handymanhub.passport;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

// pid and kid are base64url: case matters. MySQL's default utf8mb4_unicode_ci
// compares case-insensitively, so V27 gives both a binary ASCII collation. H2
// ignores it, so this pins the text; CI's MySQL job runs the behaviour
// (PassportIntegrationTest.aPidDifferingOnlyInCaseIsAnotherPid).
class PassportMigrationTest {

    @Test
    void pidAndKidCompareByteForByte() throws IOException {
        String v27 = new ClassPathResource("db/migration/V27__create_passports.sql")
                .getContentAsString(StandardCharsets.UTF_8).replaceAll("\\s+", " ");

        assertThat(v27).contains("pid CHAR(22) CHARACTER SET ascii COLLATE ascii_bin NOT NULL");
        assertThat(v27).contains("kid CHAR(8) CHARACTER SET ascii COLLATE ascii_bin NOT NULL");
    }
}
