package com.handymanhub.identity.security;

import com.handymanhub.identity.security.JwtService;

import io.jsonwebtoken.JwtException;

import com.handymanhub.identity.User;
import com.handymanhub.identity.repository.UserRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

@Component
public class JwtFilter extends OncePerRequestFilter {

    private final JwtService jwtUtil;
    private final UserRepository userRepository;

    public JwtFilter(JwtService jwtUtil, UserRepository userRepository) {
        this.jwtUtil = jwtUtil;
        this.userRepository = userRepository;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain)
            throws ServletException, IOException {

        // 1. Extract Authorization header
        String authHeader = request.getHeader("Authorization");

        // 2. If no token — skip, let Security handle it
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            filterChain.doFilter(request, response);
            return;
        }

        // 3. Extract token (remove "Bearer " prefix)
        String token = authHeader.substring(7);

        // 4. Extract the user id from the token. An expired, tampered or
        //    malformed token (or one whose subject is not a user id) means
        //    "not logged in": continue anonymously and let Spring Security
        //    decide (public endpoints work, protected ones get the JSON 401).
        //    Letting the exception escape turned stale tokens into errors.
        Long userId;
        try {
            userId = jwtUtil.extractUserId(token);
        } catch (JwtException | IllegalArgumentException e) {
            filterChain.doFilter(request, response);
            return;
        }

        // 5. If user id found and not already authenticated
        if (userId != null && SecurityContextHolder.getContext().getAuthentication() == null) {

            // 6. Load user from database
            User user = userRepository.findById(userId).orElse(null);

            // 7. Validate token. A withdrawn participant is refused at once,
            //    not when the token they already hold expires.
            if (user != null && user.getWithdrawnAt() == null && jwtUtil.isTokenValid(token, user)) {

                // 8. Create authentication object
                UsernamePasswordAuthenticationToken authToken =
                        new UsernamePasswordAuthenticationToken(
                                user, null, user.getAuthorities());

                authToken.setDetails(
                        new WebAuthenticationDetailsSource().buildDetails(request));

                // 9. Set in security context — request is now authenticated
                SecurityContextHolder.getContext().setAuthentication(authToken);
            }
        }

        // 10. Continue to next filter / controller
        filterChain.doFilter(request, response);
    }
}