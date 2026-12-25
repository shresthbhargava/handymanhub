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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

// Pilot phones behind one hotspot or carrier NAT share an IP, and each renews
// its token every 15 minutes. With refresh in the login bucket, the sixth phone
// was refused. Real HTTP, so the filter is the one Spring registers, with the
// production limits (the test profile raises them). Every request here comes
// from 127.0.0.1, and this class's properties give it its own context and so
// its own buckets: hence one test, in order.
@TestPropertySource(properties = {
        "rate-limit.max-requests=5",
        "rate-limit.refresh-max-requests=60",
        "rate-limit.window-minutes=15"})
class RefreshRateLimitIntegrationTest extends AbstractIntegrationTest {

    @LocalServerPort int port;

    @Test
    void refreshHasItsOwnBucketAndLeavesTheLoginQuotaAlone() throws Exception {
        // Six phones on one IP renew. The tokens are not real: refused, but not rate limited.
        for (int i = 0; i < 6; i++) {
            HttpResponse<String> refreshed = post("/api/v1/auth/refresh", "{\"refreshToken\":\"not-a-token-" + i + "\"}");
            assertNotEquals(429, refreshed.statusCode(), "refresh " + (i + 1) + ": " + refreshed.body());
        }

        // Those used none of the login quota: five logins still reach the controller.
        for (int i = 0; i < 5; i++) {
            HttpResponse<String> login = pinLogin();
            assertNotEquals(429, login.statusCode(), "login " + (i + 1) + ": " + login.body());
        }
        assertEquals(429, pinLogin().statusCode());
        assertEquals(429, post("/api/v1/auth/login", "{\"email\":\"nobody@example.com\",\"password\":\"x\"}").statusCode());

        // And an exhausted login quota leaves refresh open.
        assertNotEquals(429, post("/api/v1/auth/refresh", "{\"refreshToken\":\"not-a-token\"}").statusCode());
    }

    private HttpResponse<String> pinLogin() throws IOException, InterruptedException {
        return post("/api/v1/auth/pin-login", "{\"phone\":\"9000000000\",\"pin\":\"000000\"}");
    }

    private HttpResponse<String> post(String path, String json) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build();
        return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
    }
}
