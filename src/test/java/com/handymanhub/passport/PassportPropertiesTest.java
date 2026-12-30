package com.handymanhub.passport;

import com.handymanhub.passport.config.PassportConfig;
import com.handymanhub.passport.config.PassportProperties;
import com.handymanhub.passport.token.PassportKey;
import com.handymanhub.passport.token.PassportKeys;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

// The runbook rotates keys with environment variables in the compose file:
// they must bind to app.passport.*, retired keys included.
class PassportPropertiesTest {

    // deploy/vm/docker-compose.yml passes PASSPORT_RETIRED_PUBLIC_KEY and
    // PASSPORT_RETIRED_NOT_AFTER through as the first slot, empty when unset:
    // the app must still start, with no retired key.
    @Test
    void anEmptyRetiredSlotStillStarts() {
        new ApplicationContextRunner(() -> context(Map.of(
                        "APP_PASSPORT_RETIREDKEYS_0_PUBLICKEY", "",
                        "APP_PASSPORT_RETIREDKEYS_0_NOTAFTER", "")))
                .withUserConfiguration(PassportConfig.class)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(PassportKeys.class).published(Instant.now())).isEmpty();
                });
    }

    // A typo in PASSPORT_RETIRED_NOT_AFTER must not stop the app starting: that
    // retired key is ignored, with a warning, and the current key still works.
    @Test
    void aMalformedNotAfterIgnoresThatRetiredKeyAndStillStarts() {
        new ApplicationContextRunner(() -> context(Map.of(
                        "APP_PASSPORT_SIGNINGKEY", PassportTokenTest.RFC_TEST_2_PKCS8,
                        "APP_PASSPORT_PUBLICKEY", PassportTokenTest.RFC_TEST_2_SPKI,
                        "APP_PASSPORT_RETIREDKEYS_0_PUBLICKEY", PassportTokenTest.RFC_TEST_1_SPKI,
                        "APP_PASSPORT_RETIREDKEYS_0_NOTAFTER", "2027-07-01")))
                .withUserConfiguration(PassportConfig.class)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    PassportKeys keys = context.getBean(PassportKeys.class);
                    assertThat(keys.problem()).isEmpty();
                    assertThat(keys.published(Instant.parse("2027-01-01T00:00:00Z"))).hasSize(1);
                });
    }

    // A deployment that sets nothing refuses the public RFC 8032 TEST 1 key.
    @Test
    void theTestKeyIsRefusedUnlessAllowed() {
        new ApplicationContextRunner(() -> context(Map.of(
                        "APP_PASSPORT_SIGNINGKEY", PassportTokenTest.RFC_TEST_1_PKCS8,
                        "APP_PASSPORT_PUBLICKEY", PassportTokenTest.RFC_TEST_1_SPKI)))
                .withUserConfiguration(PassportConfig.class)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(PassportProperties.class).allowTestKey()).isFalse();
                    PassportKeys keys = context.getBean(PassportKeys.class);
                    assertThat(keys.problem()).hasValueSatisfying(p -> assertThat(p).contains("RFC 8032 test key"));
                    assertThat(keys.published(Instant.now())).isEmpty();
                });
    }

    private static org.springframework.context.annotation.AnnotationConfigApplicationContext context(
            Map<String, Object> variables) {
        var context = new org.springframework.context.annotation.AnnotationConfigApplicationContext();
        StandardEnvironment env = new StandardEnvironment();
        env.getPropertySources().addFirst(new SystemEnvironmentPropertySource(
                "test-" + StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, variables));
        context.setEnvironment(env);
        return context;
    }

    @Test
    void environmentVariablesAsTheRunbookWritesThem() {
        new ApplicationContextRunner(() -> {
                    var context = new org.springframework.context.annotation.AnnotationConfigApplicationContext();
                    StandardEnvironment env = new StandardEnvironment();
                    env.getPropertySources().addFirst(new SystemEnvironmentPropertySource(
                            // Spring Boot maps a source as environment variables by this name.
                            "test-" + StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, Map.of(
                            "APP_PASSPORT_SIGNINGKEY", PassportTokenTest.RFC_TEST_1_PKCS8,
                            "APP_PASSPORT_PUBLICKEY", PassportTokenTest.RFC_TEST_1_SPKI,
                            // The tests' key is the public RFC 8032 one.
                            "APP_PASSPORT_ALLOWTESTKEY", "true",
                            "APP_PASSPORT_RETIREDKEYS_0_PUBLICKEY", PassportTokenTest.RFC_TEST_2_SPKI,
                            "APP_PASSPORT_RETIREDKEYS_0_NOTAFTER", "2027-07-01T00:00:00Z")));
                    context.setEnvironment(env);
                    return context;
                })
                .withUserConfiguration(PassportConfig.class)
                .run(context -> {
                    PassportProperties properties = context.getBean(PassportProperties.class);
                    assertThat(properties.enabled()).isTrue();
                    assertThat(properties.allowTestKey()).isTrue();
                    assertThat(properties.toString()).doesNotContain(PassportTokenTest.RFC_TEST_1_PKCS8);
                    PassportKeys keys = context.getBean(PassportKeys.class);
                    assertThat(keys.problem()).isEmpty();
                    assertThat(keys.published(Instant.parse("2027-07-01T00:00:00Z")))
                            .extracting(PassportKey::notAfter)
                            .containsExactly(null, Instant.parse("2027-07-01T00:00:00Z"));
                });
    }
}
