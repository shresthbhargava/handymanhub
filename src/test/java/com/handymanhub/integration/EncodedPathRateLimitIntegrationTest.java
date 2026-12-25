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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

// Tomcat decodes a path before Spring routes it, so /api/v1/auth/%6Cogin reaches
// the login controller. The limiter matched the raw URI and let it through
// without counting: the admin's password could be guessed without limit.
// Real HTTP, so the path is decoded by Tomcat exactly as in production. Every
// request comes from 127.0.0.1, and these limits give the class its own
// context and so its own buckets: hence one test, in order.
@TestPropertySource(properties = {
        "rate-limit.max-requests=7",
        "rate-limit.refresh-max-requests=3",
        "rate-limit.window-minutes=15"})
class EncodedPathRateLimitIntegrationTest extends AbstractIntegrationTest {

    private static final String AUTH = "/api/v1/auth/";
    private static final String LOGIN_BODY = "{\"email\":\"nobody@example.com\",\"password\":\"x\"}";
    private static final String REFRESH_BODY = "{\"refreshToken\":\"not-a-token\"}";

    // Each is login, pin-login or register once decoded and normalized.
    private static final List<String> LOGIN_BUCKET = List.of(
            AUTH + "%6Cogin",
            AUTH + "%6cogin",
            AUTH + "%4C%4F%47%49%4E",
            AUTH + "login/",
            AUTH + "login;jsessionid=abc",
            AUTH + "pin-%6Cogin",
            AUTH + "%72egister");

    private static final List<String> REFRESH_BUCKET = List.of(
            AUTH + "refres%68",
            AUTH + "refresh/",
            AUTH + "%72efresh;x=y");

    @LocalServerPort int port;

    private final HttpClient client = HttpClient.newHttpClient();

    @Test
    void encodedAndNormalizedPathsCountTowardsTheirEndpointsBucket() throws Exception {
        // Seven spellings use up the login limit of seven.
        for (String path : LOGIN_BUCKET) {
            HttpResponse<String> answer = post(path, LOGIN_BODY);
            assertNotEquals(429, answer.statusCode(), path + ": " + answer.body());
        }
        assertEquals(429, post(AUTH + "login", LOGIN_BODY).statusCode(), "plain login after seven spellings");
        for (String path : LOGIN_BUCKET) {
            assertEquals(429, post(path, LOGIN_BODY).statusCode(), path);
        }

        // Refresh spellings land in the refresh bucket, which the logins left alone.
        for (String path : REFRESH_BUCKET) {
            HttpResponse<String> answer = post(path, REFRESH_BODY);
            assertNotEquals(429, answer.statusCode(), path + ": " + answer.body());
        }
        assertEquals(429, post(AUTH + "refresh", REFRESH_BODY).statusCode(), "plain refresh after three spellings");
        for (String path : REFRESH_BUCKET) {
            assertEquals(429, post(path, REFRESH_BODY).statusCode(), path);
        }
    }

    private HttpResponse<String> post(String path, String json) throws IOException, InterruptedException {
        // URI.create keeps the escapes: the server receives them as written.
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
