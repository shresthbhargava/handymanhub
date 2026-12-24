package com.handymanhub.identity.security;

import com.handymanhub.identity.User;

public interface JwtService {
    String generateToken(User user);
    String extractEmail(String token);
    String extractRole(String token);
    boolean isTokenValid(String token, String email);
    Long extractUserId(String token);
}