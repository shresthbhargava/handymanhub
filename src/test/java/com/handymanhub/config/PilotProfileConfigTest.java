package com.handymanhub.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.boot.DefaultBootstrapContext;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.mock.env.MockEnvironment;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

// The pilot profile means "real participants are onboarded here", whatever the
// host (vm, railway, ...). It, and only it, closes the marketplace, closes
// self-registration, turns off the demo seed and passports, and adds the
// db/pilot clean-up.
// The host profiles carry host settings only, so the protections never depend
// on which host profile a deployment happens to use.
class PilotProfileConfigTest {

    private static final String BOTH_LOCATIONS = "classpath:db/migration,classpath:db/pilot";
    private static final List<String> SWITCHES =
            List.of("app.marketplace.public", "app.registration.enabled", "app.seed.demo-data",
                    "app.passport.enabled", "app.booking-evidence.enabled");

    // db/pilot holds afterMigrate.sql, which removes the V7 demo rows.
    @Test
    void flywayAlsoRunsThePilotCleanUp() {
        assertEquals(BOTH_LOCATIONS, pilot().getProperty("spring.flyway.locations"));
    }

    @Test
    void demoDataIsNeverSeeded() {
        assertEquals("false", pilot().getProperty("app.seed.demo-data"));
    }

    // Participants are onboarded by an admin; nobody signs themselves up.
    @Test
    void selfRegistrationIsClosed() {
        assertEquals("false", pilot().getProperty("app.registration.enabled"));
    }

    // The pilot has no marketplace: worker, review, skill and contractor reads are admin-only.
    @Test
    void theMarketplaceIsClosed() {
        assertEquals("false", pilot().getProperty("app.marketplace.public"));
    }

    // A shared passport can't be recalled, and consent v1 doesn't cover sharing
    // one outside the pilot: off until a consent version does (owner decision).
    @Test
    void passportsAreOff() {
        assertEquals("false", pilot().getProperty("app.passport.enabled"));
    }

    // Customers have not agreed to photos under the pilot's consent: off there.
    @Test
    void bookingEvidenceIsOff() {
        assertEquals("false", pilot().getProperty("app.booking-evidence.enabled"));
    }

    // Host profiles hold host settings only. In particular none of them sets
    // spring.flyway.locations: a list property is replaced, never merged, by a
    // later profile, so a host profile that set it would silently drop (or add)
    // db/pilot depending on the order of SPRING_PROFILES_ACTIVE.
    @ParameterizedTest
    @ValueSource(strings = {"application-vm.yml", "application-railway.yml", "application-prod.yml"})
    void hostProfilesLeaveThePilotSettingsAlone(String file) {
        Properties host = load(file);
        for (String key : SWITCHES) {
            assertNull(host.getProperty(key), file + " sets " + key);
        }
        assertNull(host.getProperty("spring.flyway.locations"), file + " sets spring.flyway.locations");
    }

    // The profiles as Spring Boot actually merges them, in either order.
    @ParameterizedTest
    @ValueSource(strings = {"vm,pilot", "pilot,vm", "railway,pilot", "pilot,railway"})
    void aHostWithThePilotProfileGetsEveryProtection(String profiles) {
        MockEnvironment env = environment(profiles.split(","));

        assertEquals(List.of("classpath:db/migration", "classpath:db/pilot"),
                Binder.get(env).bind("spring.flyway.locations", Bindable.listOf(String.class)).get());
        for (String key : SWITCHES) {
            assertEquals("false", env.getProperty(key), profiles + ": " + key);
        }
    }

    // The defaults are open, so a host without the pilot profile is not a pilot server.
    @ParameterizedTest
    @ValueSource(strings = {"vm", "railway"})
    void aHostWithoutThePilotProfileIsOpen(String profile) {
        MockEnvironment env = environment(profile);

        assertEquals(List.of("classpath:db/migration"),
                Binder.get(env).bind("spring.flyway.locations", Bindable.listOf(String.class)).get());
        for (String key : SWITCHES) {
            assertEquals("true", env.getProperty(key), profile + ": " + key);
        }
    }

    // deploy/vm/ is the pilot's deployment (Oracle VM and home computer alike).
    @Test
    void theDeployComposeFileActivatesThePilotProfile() throws IOException {
        List<String> profiles = Arrays.asList(composeProfiles("deploy/vm/docker-compose.yml").split(","));
        assertTrue(profiles.contains("vm"), profiles.toString());
        assertTrue(profiles.contains("pilot"), profiles.toString());
    }

    // The home layer must not replace the profiles with a list lacking pilot.
    // (Read as text: its "!reset" tag is Compose's own, unknown to SnakeYAML.)
    @Test
    void theHomeLayerKeepsTheProfiles() throws IOException {
        assertFalse(Files.readString(Path.of("deploy/vm/docker-compose.home.yml")).contains("SPRING_PROFILES_ACTIVE"));
    }

    private static Properties pilot() {
        return load("application-pilot.yml");
    }

    private static Properties load(String file) {
        assertTrue(new ClassPathResource(file).exists(), file + " is missing");
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource(file));
        Properties props = yaml.getObject();
        assertNotNull(props, file);
        return props;
    }

    private static MockEnvironment environment(String... profiles) {
        MockEnvironment env = new MockEnvironment();
        ConfigDataEnvironmentPostProcessor.applyTo(env, new DefaultResourceLoader(),
                new DefaultBootstrapContext(), profiles);
        assertFalse(env.getPropertySources().stream().noneMatch(s -> s.getName().contains("application.yml")),
                "application.yml was not loaded");
        return env;
    }

    @SuppressWarnings("unchecked")
    private static String composeProfiles(String file) throws IOException {
        try (Reader reader = Files.newBufferedReader(Path.of(file))) {
            Map<String, Object> compose = new Yaml().load(reader);
            Map<String, Object> services = (Map<String, Object>) compose.get("services");
            Map<String, Object> backend = (Map<String, Object>) services.get("backend");
            Map<String, Object> environment = (Map<String, Object>) backend.get("environment");
            Object value = environment == null ? null : environment.get("SPRING_PROFILES_ACTIVE");
            return value == null ? null : value.toString();
        }
    }
}
