package com.handymanhub.security;

import com.handymanhub.identity.security.RateLimitFilter;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RateLimitFilterTest {

    private RateLimitFilter filter;

    @BeforeEach
    void setUp() {
        filter = new RateLimitFilter();
        ReflectionTestUtils.setField(filter, "maxRequests", 3);
        ReflectionTestUtils.setField(filter, "windowMinutes", 15);
        ReflectionTestUtils.setField(filter, "refreshMaxRequests", 5);
    }

    private int refresh(String remoteAddr) throws Exception {
        return post("/api/v1/auth/refresh", remoteAddr, null);
    }

    private int login(String remoteAddr, String forwardedFor) throws Exception {
        return post("/api/v1/auth/login", remoteAddr, forwardedFor);
    }

    private int post(String path, String remoteAddr, String forwardedFor) throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("POST", path);
        req.setRemoteAddr(remoteAddr);
        if (forwardedFor != null) req.addHeader("X-Forwarded-For", forwardedFor);
        MockHttpServletResponse res = new MockHttpServletResponse();
        filter.doFilter(req, res, new MockFilterChain());
        return res.getStatus();
    }

    @Test
    void blocksAfterLimitFromSameClient() throws Exception {
        for (int i = 0; i < 3; i++) assertEquals(200, login("203.0.113.7", null));
        assertEquals(429, login("203.0.113.7", null));
    }

    // X-Forwarded-For is a request header: the client controls it. Keying the
    // limit on its first value let an attacker rotate it and brute-force login
    // without limit. The real client IP must come from the connection (or from
    // Tomcat's RemoteIpValve, which only trusts known proxy hops).
    @Test
    void spoofedForwardedForDoesNotBypassLimit() throws Exception {
        for (int i = 0; i < 3; i++) assertEquals(200, login("203.0.113.7", "198.51.100." + i));
        assertEquals(429, login("203.0.113.7", "198.51.100.99"));
    }

    @Test
    void differentClientsHaveSeparateLimits() throws Exception {
        for (int i = 0; i < 3; i++) login("203.0.113.7", null);
        assertEquals(200, login("203.0.113.8", null));
    }

    @Test
    void pinLoginIsRateLimited() throws Exception {
        for (int i = 0; i < 3; i++) assertEquals(200, post("/api/v1/auth/pin-login", "203.0.113.7", null));
        assertEquals(429, post("/api/v1/auth/pin-login", "203.0.113.7", null));
    }

    // Phones behind one hotspot or carrier NAT share an IP and each renew their
    // token every 15 minutes; a refresh token can't be guessed, so it gets more room.
    @Test
    void refreshHasItsOwnLimit() throws Exception {
        for (int i = 0; i < 5; i++) assertEquals(200, refresh("203.0.113.7"));
        assertEquals(429, refresh("203.0.113.7"));
    }

    @Test
    void refreshesDoNotUseTheLoginQuota() throws Exception {
        for (int i = 0; i < 5; i++) refresh("203.0.113.7");
        for (int i = 0; i < 3; i++) assertEquals(200, login("203.0.113.7", null));
        assertEquals(429, login("203.0.113.7", null));
    }

    @Test
    void anExhaustedLoginQuotaDoesNotBlockRefresh() throws Exception {
        for (int i = 0; i < 3; i++) login("203.0.113.7", null);
        assertEquals(429, login("203.0.113.7", null));
        assertEquals(200, refresh("203.0.113.7"));
    }

    @Test
    void registerSharesTheLoginQuota() throws Exception {
        for (int i = 0; i < 3; i++) post("/api/v1/auth/register", "203.0.113.7", null);
        assertEquals(429, post("/api/v1/auth/pin-login", "203.0.113.7", null));
    }

    @Test
    void nonAuthPathsAreNotLimited() throws Exception {
        for (int i = 0; i < 10; i++) {
            MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/skills");
            req.setRemoteAddr("203.0.113.7");
            MockHttpServletResponse res = new MockHttpServletResponse();
            filter.doFilter(req, res, new MockFilterChain());
            assertEquals(200, res.getStatus());
        }
    }
}
