package com.handymanhub.security;

import com.handymanhub.identity.security.JwtUtil;

import com.handymanhub.identity.User;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;

import javax.crypto.SecretKey;
import java.util.ArrayList;
import java.util.Date;
import java.util.HexFormat;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.*;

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
        User user = userWithId(7L);

        String token = jwt.generateToken(user);

        assertEquals(7L, jwt.extractUserId(token));
        assertTrue(jwt.isTokenValid(token, user));
        assertFalse(jwt.isTokenValid(token, userWithId(8L)));
    }

    @Test
    void subjectIsTheUserId() {
        String token = new JwtUtil(VALID_SECRET, ONE_HOUR).generateToken(userWithId(42L));

        assertEquals("42", Jwts.parser().verifyWith(testKey()).build()
                .parseSignedClaims(token).getPayload().getSubject());
    }

    @Test
    void tokenWithNonNumericSubjectIsInvalid() {
        // Shaped like a pre-change token, with the target user's own id as a claim.
        String token = Jwts.builder()
                .subject("a@b.com")
                .claim("role", "CUSTOMER")
                .claim("name", "A")
                .claim("userId", 42L)
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + ONE_HOUR))
                .signWith(testKey())
                .compact();

        assertFalse(new JwtUtil(VALID_SECRET, ONE_HOUR).isTokenValid(token, userWithId(42L)));
    }

    private static User userWithId(long id) {
        User user = User.builder().name("A").email("a@example.com").password("x").build();
        user.setId(id);
        return user;
    }

    private static SecretKey testKey() {
        return Keys.hmacShaKeyFor(HexFormat.of().parseHex(VALID_SECRET));
    }

    @Test
    void tokenSignedWithDifferentKeyIsRejected() {
        JwtUtil attacker = new JwtUtil(
                "ffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff", ONE_HOUR);
        JwtUtil server = new JwtUtil(VALID_SECRET, ONE_HOUR);
        User admin = User.builder().name("Admin").email("admin@example.com")
                .password("x").role(User.Role.ADMIN).build();
        admin.setId(1L);

        String forged = attacker.generateToken(admin);

        assertFalse(server.isTokenValid(forged, admin));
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

    // Every authenticated request parses a token, so this runs concurrently
    // in production. JJWT 0.12.3 shared a java.util.ServiceLoader across
    // threads (jwtk/jjwt#873): under load a valid token could throw
    // NoSuchElementException in JwtFilter and the client saw a 401.
    // Services.reload() clears JJWT's cache so each round re-opens the race.
    @Test
    void parsingIsSafeUnderConcurrentFirstUse() throws Exception {
        String token = new JwtUtil(VALID_SECRET, ONE_HOUR).generateToken(userWithId(42L));
        int threads = 32;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            for (int round = 0; round < 200; round++) {
                io.jsonwebtoken.impl.lang.Services.reload();
                JwtUtil jwt = new JwtUtil(VALID_SECRET, ONE_HOUR);
                CountDownLatch go = new CountDownLatch(1);
                List<Future<Long>> results = new ArrayList<>();
                for (int t = 0; t < threads; t++) {
                    results.add(pool.submit(() -> {
                        go.await();
                        Long userId = null;
                        for (int i = 0; i < 5; i++) userId = jwt.extractUserId(token);
                        return userId;
                    }));
                }
                go.countDown();
                for (Future<Long> f : results) {
                    assertEquals(42L, f.get(10, TimeUnit.SECONDS));
                }
            }
        } finally {
            pool.shutdownNow();
        }
    }
}
