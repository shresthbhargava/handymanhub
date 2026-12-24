package com.handymanhub.identity.security;

import com.handymanhub.identity.User;

public interface JwtService {
    String generateToken(User user);
    String extractRole(String token);
    boolean isTokenValid(String token, User user);
    Long extractUserId(String token);
}