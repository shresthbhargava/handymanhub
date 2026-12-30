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
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

// POST /api/v1/passport/status has its own bucket per client IP (60 per 15
// minutes in production). Real HTTP, so Tomcat decodes the path as in
// production: every spelling that routes to status counts, and a 429 carries
// CORS headers so the /verify/ page can tell "too many" from "no network".
// The limit gives the class its own context and buckets: hence one test, in order.
@TestPropertySource(properties = {
        "rate-limit.passport-status-max-requests=4",
        "rate-limit.max-requests=1000"})
class PassportStatusRateLimitIntegrationTest extends AbstractIntegrationTest {

    private static final String ALLOWED = "http://localhost:3000";
    private static final String BODY = "{\"pid\":\"AAAAAAAAAAAAAAAAAAAAAA\"}";
    private static final List<String> SPELLINGS = List.of(
            "/api/v1/passport/%73tatus",
            "/api/v1/passport/STATUS",
            "/api/v1/passport/status/",
            "/api/v1/passport/status;x=y");

    @LocalServerPort int port;

    private final HttpClient client = HttpClient.newHttpClient();

    @Test
    void encodedSpellingsShareTheStatusBucketAndTheLimitAnswersWithCors() throws Exception {
        for (String path : SPELLINGS) {
            HttpResponse<String> answer = post(path);
            assertNotEquals(429, answer.statusCode(), path + ": " + answer.body());
        }
        HttpResponse<String> limited = post("/api/v1/passport/status");
        assertEquals(429, limited.statusCode());
        assertEquals(Optional.of(ALLOWED), limited.headers().firstValue("Access-Control-Allow-Origin"));
        assertEquals(Optional.of("4"), limited.headers().firstValue("X-RateLimit-Limit"));
        for (String path : SPELLINGS) {
            assertEquals(429, post(path).statusCode(), path);
        }
        // Its own bucket: logins are not affected, and keys are not limited.
        assertNotEquals(429, post("/api/v1/auth/pin-login").statusCode());
        assertEquals(200, client.send(HttpRequest.newBuilder(URI.create(url("/api/v1/passport/keys"))).GET().build(),
                HttpResponse.BodyHandlers.ofString()).statusCode());
    }

    @Test
    void theProductionLimitIsSixtyPerFifteenMinutes() throws Exception {
        assertEquals(60, readDefault("passportStatusMaxRequests"));
        assertEquals(15, readDefault("passportStatusWindowMinutes"));
    }

    private static int readDefault(String field) throws Exception {
        org.springframework.beans.factory.annotation.Value value =
                com.handymanhub.identity.security.RateLimitFilter.class.getDeclaredField(field)
                        .getAnnotation(org.springframework.beans.factory.annotation.Value.class);
        String expression = value.value();
        return Integer.parseInt(expression.substring(expression.indexOf(':') + 1, expression.length() - 1));
    }

    private HttpResponse<String> post(String path) throws IOException, InterruptedException {
        // URI.create keeps the escapes: the server receives them as written.
        HttpRequest request = HttpRequest.newBuilder(URI.create(url(path)))
                .header("Content-Type", "application/json")
                .header("Origin", ALLOWED)
                .POST(HttpRequest.BodyPublishers.ofString(BODY))
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private String url(String path) {
        return "http://localhost:" + port + path;
    }
}
