package com.handymanhub.config;

import com.handymanhub.evidence.service.BookingEvidenceProperties;
import com.handymanhub.passport.config.PassportProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.core.io.FileSystemResource;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

// The consent versions that cover a passport and booking photos: none as
// shipped, and settable by the environment variables scripts/e2e-stack.sh uses.
class ConsentVersionListsTest {

    // src/main's file, not the one the test profile overrides.
    @Test
    void asShippedBothListsAreThereAndEmpty() throws IOException {
        var shipped = new YamlPropertySourceLoader()
                .load("application", new FileSystemResource("src/main/resources/application.yml")).get(0);
        assertNotNull(shipped.getProperty("app.passport.consent-versions"));
        assertNotNull(shipped.getProperty("app.booking-evidence.consent-versions"));

        StandardEnvironment env = environment(Map.of());

        assertEquals(List.of(), passport(env).consentVersions());
        assertEquals(List.of(), bookingEvidence(env).consentVersions());
    }

    @Test
    void theEnvironmentVariablesOverrideTheShippedEmptyLists() throws IOException {
        StandardEnvironment env = environment(Map.of(
                "APP_PASSPORT_CONSENT_VERSIONS", "consent-v1",
                "APP_BOOKING_EVIDENCE_CONSENT_VERSIONS", "consent-v1,consent-v2"));

        assertEquals(List.of("consent-v1"), passport(env).consentVersions());
        assertEquals(List.of("consent-v1", "consent-v2"), bookingEvidence(env).consentVersions());
    }

    private static PassportProperties passport(StandardEnvironment env) {
        return Binder.get(env).bindOrCreate("app.passport", PassportProperties.class);
    }

    private static BookingEvidenceProperties bookingEvidence(StandardEnvironment env) {
        return Binder.get(env).bindOrCreate("app.booking-evidence", BookingEvidenceProperties.class);
    }

    private static StandardEnvironment environment(Map<String, Object> variables) throws IOException {
        StandardEnvironment env = new StandardEnvironment();
        env.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        env.getPropertySources().replace(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                new SystemEnvironmentPropertySource(
                        StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, variables));
        new YamlPropertySourceLoader()
                .load("application", new FileSystemResource("src/main/resources/application.yml"))
                .forEach(env.getPropertySources()::addLast);
        ConfigurationPropertySources.attach(env);
        return env;
    }
}
