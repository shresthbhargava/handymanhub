package com.handymanhub.security;

import com.handymanhub.model.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;

import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;

class JwtUtilTest {

    // 32 random bytes, hex-encoded. Test-only key.
    private static final String VALID_SECRET =
            "8f3c1a9d2b7e4f6a0c5d8e1b3a7f9c2d4e6b8a0c1d3f5e7a9b2c4d6e8f0a1b3c";
    private static final long ONE_HOUR = 3_600_000L;

    @Test
    void rejectsBlankSecretWithActionableMessage() {
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> new JwtUtil("", ONE_HOUR));
        assertTrue(ex.getMessage().contains("JWT_SECRET"), ex.getMessage());
    }

    @Test
    void rejectsNonHexSecret() {
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> new JwtUtil("not-a-hex-string-at-all-not-a-hex-string-at-all-not-a-hex-12345", ONE_HOUR));
        assertTrue(ex.getMessage().contains("hex"), ex.getMessage());
    }

    @Test
    void rejectsSecretShorterThan256Bits() {
        String sixteenBytes = "00112233445566778899aabbccddeeff";
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> new JwtUtil(sixteenBytes, ONE_HOUR));
        assertTrue(ex.getMessage().contains("256"), ex.getMessage());
    }

    @Test
    void validSecretRoundTripsToken() {
        JwtUtil jwt = new JwtUtil(VALID_SECRET, ONE_HOUR);
        User user = User.builder().name("A").email("a@example.com").password("x").build();

        String token = jwt.generateToken(user);

        assertEquals("a@example.com", jwt.extractEmail(token));
        assertTrue(jwt.isTokenValid(token, "a@example.com"));
    }

    @Test
    void tokenSignedWithDifferentKeyIsRejected() {
        JwtUtil attacker = new JwtUtil(
                "ffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff", ONE_HOUR);
        JwtUtil server = new JwtUtil(VALID_SECRET, ONE_HOUR);
        User admin = User.builder().name("Admin").email("admin@example.com")
                .password("x").role(User.Role.ADMIN).build();

        String forged = attacker.generateToken(admin);

        assertFalse(server.isTokenValid(forged, "admin@example.com"));
    }

    // Guard: a hardcoded fallback in application.yml means a deploy that forgets
    // JWT_SECRET silently signs tokens with a key published on GitHub.
    @Test
    void applicationYmlHasNoFallbackJwtSecret() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application.yml"));
        Properties props = yaml.getObject();

        assertNotNull(props);
        assertEquals("${JWT_SECRET}", props.getProperty("jwt.secret"));
    }
}
