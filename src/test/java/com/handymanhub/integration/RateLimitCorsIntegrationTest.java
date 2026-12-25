package com.handymanhub.integration;

import com.handymanhub.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.TestPropertySource;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

// A browser hides a response without CORS headers from the page, which then
// can't tell "too many attempts" or "log in again" from having no network.
// Real HTTP, because the order of the servlet filters is what is under test.
// java.net.http, because HttpURLConnection silently drops the Origin header.
// The low limit gives this class its own context, and so its own rate buckets.
@TestPropertySource(properties = "rate-limit.max-requests=1")
class RateLimitCorsIntegrationTest extends AbstractIntegrationTest {

    private static final String ALLOWED = "http://localhost:3000";

    @LocalServerPort int port;

    @Test
    void rateLimitedResponseCarriesCorsHeaders() throws Exception {
        pinLogin();
        HttpResponse<String> limited = pinLogin();

        assertEquals(429, limited.statusCode());
        assertEquals(Optional.of(ALLOWED), allowOrigin(limited));
    }

    // A JSON POST is preflighted first, so a refused preflight would hide the 429 too.
    @Test
    void preflightStillSucceedsOnceTheLimitIsReached() throws Exception {
        pinLogin();
        assertEquals(429, pinLogin().statusCode());

        HttpResponse<String> preflight = send(request("/api/v1/auth/pin-login")
                .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                .header("Access-Control-Request-Method", "POST")
                .header("Access-Control-Request-Headers", "content-type"));

        assertEquals(200, preflight.statusCode());
        assertEquals(Optional.of(ALLOWED), allowOrigin(preflight));
    }

    @Test
    void unauthorizedResponseCarriesCorsHeaders() throws Exception {
        HttpResponse<String> refused = send(request("/api/v1/me/evidence").GET());

        assertEquals(401, refused.statusCode());
        assertEquals(Optional.of(ALLOWED), allowOrigin(refused));
    }

    private HttpResponse<String> pinLogin() throws IOException, InterruptedException {
        return send(request("/api/v1/auth/pin-login")
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{}")));
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Origin", ALLOWED);
    }

    private static HttpResponse<String> send(HttpRequest.Builder request)
            throws IOException, InterruptedException {
        return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static Optional<String> allowOrigin(HttpResponse<?> response) {
        return response.headers().firstValue("Access-Control-Allow-Origin");
    }
}
