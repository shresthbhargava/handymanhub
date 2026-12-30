package com.handymanhub.identity.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UrlPathHelper;
import org.springframework.core.Ordered;

import java.io.IOException;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
// WHAT THIS DOES:
//   Intercepts requests to /auth/login, /auth/pin-login, /auth/register, /auth/refresh
//   and the public /passport/status.
//   Tracks how many times each IP has called these endpoints.
//   If an IP exceeds the limit → returns 429 without touching the controller.
//   Login, pin-login and register share one bucket per IP (rate-limit.max-requests).
//   Refresh has its own (rate-limit.refresh-max-requests): phones behind one
//   hotspot or carrier NAT share an IP and each renew their token every 15
//   minutes, and a refresh token is random, so there is nothing to guess.
//   Passport status has its own too (rate-limit.passport-status-max-requests,
//   60 per 15 minutes): anyone may call it, and a pid is random.
//
// WHY A FILTER AND NOT AN INTERCEPTOR/AOP?
//   Filter runs BEFORE Spring Security. An attacker sending 10,000
//   login attempts should be stopped at the door — we don't want
//   Spring Security running password hashing (BCrypt is intentionally
//   slow) on every attempt. The filter rejects them immediately.
//
// THREAD SAFETY:
//   ConcurrentHashMap — each IP gets its own bucket.
//   AtomicInteger inside each bucket — thread-safe counter.
//   ConcurrentHashMap.compute() — atomic per key.
//   So even if 100 requests from the same IP arrive simultaneously,
//   the counter increments correctly.
//
// PRODUCTION NOTE:
//   In production with multiple server instances, use Redis + Bucket4j
//   instead of in-memory. In-memory only works for a single instance.
//   For your Render deployment (single instance), this is perfectly fine.
//
// MEMORY LEAK PREVENTION:
//   Old bucket entries stay in the map forever. For a portfolio project
//   this is fine (thousands of IPs × ~50 bytes = negligible).
//   In production, you'd add a @Scheduled cleanup that removes
//   expired entries every hour.
// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1) // Run BEFORE Spring Security's filter chain (which has default order)
public class RateLimitFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RateLimitFilter.class);
    private static final String REFRESH_PATH = "/api/v1/auth/refresh";
    // Public, so its own bucket: a /verify/ page asks once per scan. The pid is
    // in the body, so the exact (normalised) path is enough.
    private static final String PASSPORT_STATUS_PATH = "/api/v1/passport/status";
    private static final Set<String> LIMITED_PATHS = Set.of(
            "/api/v1/auth/login",
            "/api/v1/auth/pin-login",
            "/api/v1/auth/register",
            REFRESH_PATH,
            PASSPORT_STATUS_PATH);

    // Decodes the path, drops ;params and merges repeated slashes, as routing does.
    private static final UrlPathHelper PATHS = new UrlPathHelper();

    // Key = client IP, Value = request bucket for this window
    private final ConcurrentHashMap<String, RateBucket> buckets = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, RateBucket> refreshBuckets = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, RateBucket> passportStatusBuckets = new ConcurrentHashMap<>();

    // Configurable from application.yml, or RATE_LIMIT_MAX_REQUESTS etc.
    @Value("${rate-limit.max-requests:5}")
    private int maxRequests;

    @Value("${rate-limit.refresh-max-requests:60}")
    private int refreshMaxRequests;

    @Value("${rate-limit.window-minutes:15}")
    private int windowMinutes;

    @Value("${rate-limit.passport-status-max-requests:60}")
    private int passportStatusMaxRequests;

    @Value("${rate-limit.passport-status-window-minutes:15}")
    private int passportStatusWindowMinutes;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {

        String path = endpoint(request);

        // Only rate limit authentication endpoints — skip everything else
        if (!shouldRateLimit(path)) {
            filterChain.doFilter(request, response);
            return;
        }

        String clientId = resolveClientIp(request);
        boolean refresh = path.equals(REFRESH_PATH);
        boolean passportStatus = path.equals(PASSPORT_STATUS_PATH);
        int minutes = passportStatus ? passportStatusWindowMinutes : windowMinutes;
        long windowMs = (long) minutes * 60 * 1000;
        ConcurrentHashMap<String, RateBucket> pathBuckets = refresh ? refreshBuckets
                : passportStatus ? passportStatusBuckets : buckets;
        int limit = refresh ? refreshMaxRequests : passportStatus ? passportStatusMaxRequests : maxRequests;

        // ── Get or create the bucket for this IP ──────────────────
        // ConcurrentHashMap.compute() is ATOMIC per key.
        // Only one thread's lambda executes at a time for a given IP.
        RateBucket bucket = pathBuckets.compute(clientId, (key, existing) -> {
            if (existing == null || existing.isWindowExpired(windowMs)) {
                // No bucket yet, or window expired → fresh bucket
                return new RateBucket(limit);
            }
            // Window still active → reuse existing bucket
            return existing;
        });

        // ── Try to acquire a permit ───────────────────────────────
        // AtomicInteger.incrementAndGet() is atomic — safe for concurrent requests
        if (bucket.tryAcquire()) {
            // Request allowed — add standard rate limit headers
            // These headers are industry standard (GitHub, Stripe, Cloudflare all use them)
            response.setHeader("X-RateLimit-Limit", String.valueOf(limit));
            response.setHeader("X-RateLimit-Remaining", String.valueOf(bucket.getRemaining()));
            filterChain.doFilter(request, response);
        } else {
            // Request BLOCKED — too many attempts
            log.warn("Rate limit exceeded for IP={} on path={} (limit={}/{})",
                    clientId, path, limit, minutes + "min");

            response.setStatus(429);
            response.setContentType("application/json");
            response.setCharacterEncoding("UTF-8");

            // Tell the client how long to wait before retrying
            long retryAfterSeconds = (bucket.getWindowStartMs() + windowMs) / 1000
                    - System.currentTimeMillis() / 1000;
            response.setHeader("Retry-After", String.valueOf(Math.max(1, retryAfterSeconds)));
            response.setHeader("X-RateLimit-Limit", String.valueOf(limit));
            response.setHeader("X-RateLimit-Remaining", "0");

            // Structured JSON error (matches your global exception handler style)
            Map<String, Object> errorBody = Map.of(
                    "status", 429,
                    "error", "Too Many Requests",
                    "message", "Too many attempts. Try again in " + Math.max(1, retryAfterSeconds) + " seconds."
            );
            response.getWriter().write(objectMapper.writeValueAsString(errorBody));
        }
    }

    // ── Which endpoints to rate limit ────────────────────────────
    // Be specific. /auth/refresh is limited in its own, larger bucket (above),
    // because the frontend calls it automatically every 15 minutes.
    private boolean shouldRateLimit(String path) {
        return LIMITED_PATHS.contains(path);
    }

    // The path as Spring routes it, not as it was written: Tomcat decodes it
    // first, so the raw /api/v1/auth/%6Cogin reached login without being
    // counted. Trailing slashes and letter case are dropped too, so that no
    // spelling that is or might become routed to an endpoint escapes its bucket.
    static String endpoint(HttpServletRequest request) {
        String path = PATHS.getPathWithinApplication(request).toLowerCase(Locale.ROOT);
        int end = path.length();
        while (end > 1 && path.charAt(end - 1) == '/') end--;
        return path.substring(0, end);
    }

    // ── Extract the real client IP ───────────────────────────────
    // Never read X-Forwarded-For here: it is a request header, so the client
    // controls it. Keying on its first value let an attacker rotate it and
    // brute-force login with no limit.
    //
    // Behind a proxy (Render/Railway), set server.forward-headers-strategy=native.
    // Tomcat's RemoteIpValve then rewrites getRemoteAddr() by reading
    // X-Forwarded-For from the RIGHT and trusting only private-range proxy hops,
    // so values a client prepends are ignored.
    private String resolveClientIp(HttpServletRequest request) {
        return request.getRemoteAddr();
    }

    // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
    // INNER CLASS: The "bucket" that tracks requests per window
    // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

    static class RateBucket {
        private final int maxRequests;
        private final long windowStartMs;
        private final AtomicInteger count;

        RateBucket(int maxRequests) {
            this.maxRequests = maxRequests;
            this.windowStartMs = System.currentTimeMillis();
            this.count = new AtomicInteger(0);
        }

        // Returns true if request is within limit, false if exceeded
        boolean tryAcquire() {
            return count.incrementAndGet() <= maxRequests;
        }

        // How many requests are left in this window
        int getRemaining() {
            return Math.max(0, maxRequests - count.get());
        }

        // Has this time window expired?
        boolean isWindowExpired(long windowDurationMs) {
            return (System.currentTimeMillis() - windowStartMs) >= windowDurationMs;
        }

        long getWindowStartMs() {
            return windowStartMs;
        }
    }
}