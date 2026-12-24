package com.handymanhub.identity.security;

import com.handymanhub.identity.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.util.Date;
import java.util.HexFormat;

// The subject is the user id, not the email: workers log in by phone and may
// have no email. The role, name and userId claims are there for the frontend.
@Component
public class JwtUtil implements JwtService  {

    private final SecretKey secretKey;
    private final long expiration;
    // Built once: JwtParser is immutable and thread-safe. Building it per
    // request repeated provider lookups on every authenticated call.
    private final JwtParser parser;

    public JwtUtil(
            @Value("${jwt.secret}") String secret,
            @Value("${jwt.expiration}") long expiration) {
        this.secretKey = Keys.hmacShaKeyFor(decodeSecret(secret));
        this.expiration = expiration;
        this.parser = Jwts.parser().verifyWith(secretKey).build();
    }

    // Fail at startup with a message that says how to fix it, instead of a
    // library exception — and never fall back to a default key.
    private static byte[] decodeSecret(String secret) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException(
                    "JWT_SECRET is not set. Generate one with: openssl rand -hex 32");
        }
        byte[] keyBytes;
        try {
            keyBytes = HexFormat.of().parseHex(secret.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException(
                    "JWT_SECRET must be a hex string. Generate one with: openssl rand -hex 32");
        }
        if (keyBytes.length < 32) {
            throw new IllegalStateException(
                    "JWT_SECRET must be at least 256 bits (64 hex characters) for HS256; got "
                            + (keyBytes.length * 8) + " bits");
        }
        return keyBytes;
    }

    public String generateToken(User user) {
        // One clock reading, so exp - iat is exactly the configured lifetime.
        long now = System.currentTimeMillis();
        return Jwts.builder()
                .subject(String.valueOf(user.getId()))
                .claim("role", user.getRole().name())
                .claim("name", user.getName())
                .claim("userId", user.getId())
                .issuedAt(new Date(now))
                .expiration(new Date(now + expiration))
                .signWith(secretKey)
                .compact();
    }

    public String extractRole(String token) {
        return extractClaims(token).get("role", String.class);
    }

    // Throws NumberFormatException (an IllegalArgumentException) when the
    // subject is not a user id, e.g. a token issued with an email subject.
    public Long extractUserId(String token) {
        return Long.valueOf(extractClaims(token).getSubject());
    }

    public boolean isTokenValid(String token, User user) {
        try {
            return extractUserId(token).equals(user.getId()) && !isTokenExpired(token);
        } catch (Exception e) {
            return false;
        }
    }

    private boolean isTokenExpired(String token) {
        return extractClaims(token).getExpiration().before(new Date());
    }

    private Claims extractClaims(String token) {
        return parser.parseSignedClaims(token).getPayload();
    }
}