package com.handymanhub.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.shared.config.CorsConfig;
import com.handymanhub.support.PilotFixtures;
import com.handymanhub.support.PilotFixtures.TestStaff;
import com.handymanhub.support.PilotFixtures.TestWorker;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.filter.CorsFilter;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Base64;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@AutoConfigureMockMvc
class TokenLifetimeAndCorsIntegrationTest extends AbstractIntegrationTest {

    private static final String ALLOWED = "http://localhost:3000";
    private static final String FOREIGN = "https://evil.example";

    @Autowired PilotFixtures fixtures;
    @Autowired MockMvc mvc;
    @Autowired TestRestTemplate http;
    @Autowired ObjectMapper json;
    @LocalServerPort int port;

    // The test profile sets no jwt.expiration, so this is application.yml's default.
    @Test
    void accessTokenLastsFifteenMinutes() throws Exception {
        String token = fixtures.worker(null).token();

        JsonNode claims = json.readTree(Base64.getUrlDecoder().decode(token.split("\\.")[1]));

        assertEquals(900, claims.get("exp").asLong() - claims.get("iat").asLong());
    }

    @Test
    void withdrawnUserTokenIsRefusedImmediately() throws Exception {
        TestWorker worker = fixtures.worker(null);
        TestStaff admin = fixtures.admin();
        String bearer = "Bearer " + worker.token();
        mvc.perform(get("/api/v1/me/evidence").header("Authorization", bearer))
                .andExpect(status().isOk());

        mvc.perform(post("/api/v1/admin/workers/" + worker.workerProfileId() + "/consent-withdrawal")
                        .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isNoContent());

        mvc.perform(get("/api/v1/me/evidence").header("Authorization", bearer))
                .andExpect(status().isUnauthorized());
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(worker.token());
        assertEquals(HttpStatus.UNAUTHORIZED, http.exchange("/api/v1/me/evidence", HttpMethod.GET,
                new HttpEntity<>(headers), String.class).getStatusCode());
    }

    @Test
    void corsAllowsTheConfiguredOriginOnly() throws Exception {
        mvc.perform(preflight(ALLOWED))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", ALLOWED))
                .andExpect(header().doesNotExist("Access-Control-Allow-Credentials"));
        mvc.perform(preflight(FOREIGN))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    // Through the real server, where every CORS filter and mapping applies.
    // java.net.http, because HttpURLConnection silently drops the Origin header.
    @Test
    void corsAllowsTheConfiguredOriginOnlyOverHttp() throws Exception {
        HttpResponse<String> allowed = preflightOverHttp(ALLOWED);
        assertEquals(200, allowed.statusCode());
        assertEquals(Optional.of(ALLOWED), allowed.headers().firstValue("Access-Control-Allow-Origin"));

        HttpResponse<String> foreign = preflightOverHttp(FOREIGN);
        assertEquals(403, foreign.statusCode());
        assertEquals(Optional.empty(), foreign.headers().firstValue("Access-Control-Allow-Origin"));
    }

    @Test
    void corsOriginSettingIsACommaSeparatedList() throws Exception {
        CorsFilter filter = new CorsConfig().corsFilter("https://a.example, https://b.example");

        for (String origin : new String[] {"https://a.example", "https://b.example"}) {
            MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/trades");
            request.addHeader("Origin", origin);
            MockHttpServletResponse response = new MockHttpServletResponse();
            filter.doFilter(request, response, new MockFilterChain());
            assertEquals(origin, response.getHeader("Access-Control-Allow-Origin"));
        }
    }

    private static org.springframework.test.web.servlet.RequestBuilder preflight(String origin) {
        return options("/api/v1/auth/pin-login")
                .header("Origin", origin)
                .header("Access-Control-Request-Method", "POST")
                .header("Access-Control-Request-Headers", "authorization,content-type");
    }

    private HttpResponse<String> preflightOverHttp(String origin) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest
                .newBuilder(URI.create("http://localhost:" + port + "/api/v1/auth/pin-login"))
                .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                .header("Origin", origin)
                .header("Access-Control-Request-Method", "POST")
                .header("Access-Control-Request-Headers", "authorization,content-type")
                .build();
        return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
    }
}
