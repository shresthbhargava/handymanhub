package com.handymanhub.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.evidence.media.MediaStore;
import com.handymanhub.support.ControllableSampler;
import com.handymanhub.support.MutableClock;
import com.handymanhub.support.PilotFixtures;
import com.handymanhub.support.PilotFixtures.TaskRef;
import com.handymanhub.support.PilotFixtures.TradeRef;
import com.handymanhub.support.TestPhotos;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The whole pilot flow over real HTTP, with every phone request that may be
 * retried sent twice: no evidence is lost and none is duplicated.
 */
class PilotFlowRealHttpIntegrationTest extends AbstractIntegrationTest {

    @Autowired PilotFixtures fixtures;
    @Autowired TestRestTemplate http;
    @Autowired MediaStore store;
    @Autowired JdbcTemplate jdbc;
    @Autowired MutableClock clock;
    @Autowired ControllableSampler sampler;

    private record Staff(Long profileId, String token) {}

    @Test
    void onboardCaptureAssessAndScoreWithRetries() {
        clock.set(Instant.now().truncatedTo(ChronoUnit.MICROS));
        // The second rater comes from the supervisor rule, not from the random audit draw.
        sampler.set(false);
        TradeRef trade = fixtures.trade();
        TaskRef task = fixtures.task(trade.tradeId(), 3, false);
        String admin = fixtures.admin().token();

        // 1. The admin onboards two mentors of one trade and a worker they supervise.
        Staff supervisor = onboardMentor(admin, trade);
        Staff secondMentor = onboardMentor(admin, trade);
        String workerPhone = phone();
        String workerPin = "482913";
        JsonNode listing = send(HttpStatus.CREATED, admin, HttpMethod.POST, "/api/v1/workers", Map.of(
                "name", "Pilot Worker", "phone", workerPhone, "pincode", "110001", "dailyRate", 500));
        JsonNode onboarded = send(HttpStatus.CREATED, admin, HttpMethod.POST, "/api/v1/admin/workers", Map.of(
                "name", "Pilot Worker", "phone", workerPhone, "pin", workerPin,
                "workerId", listing.get("id").asLong(),
                "supervisingMentorProfileId", supervisor.profileId(),
                "district", "Test District", "preferredLanguage", "hi",
                "consent", Map.of("version", "consent-v1", "language", "hi", "method", "SELF")));
        long workerProfileId = onboarded.get("workerProfileId").asLong();

        // 2. The worker logs in with their PIN and PUTs the evidence twice.
        String worker = pinLogin(workerPhone, workerPin);
        UUID evidenceId = UUID.randomUUID();
        String item = "/api/v1/evidence/" + evidenceId;
        Map<String, Object> draft = Map.of("taskId", task.taskId(), "note", "a note",
                "deviceCapturedAt", "2026-01-02T03:04:05Z");
        JsonNode created = send(HttpStatus.CREATED, worker, HttpMethod.PUT, item, draft);
        assertEquals(created, send(HttpStatus.OK, worker, HttpMethod.PUT, item, draft));

        // 3. Two requests for one upload, then the bytes go to storage.
        UUID mediaId = UUID.randomUUID();
        byte[] photo = TestPhotos.jpeg(8, 8);
        Map<String, Object> upload = Map.of("mediaId", mediaId, "contentType", "image/jpeg", "bytes", photo.length);
        JsonNode first = send(HttpStatus.CREATED, worker, HttpMethod.POST, item + "/media-uploads", upload);
        JsonNode again = send(HttpStatus.CREATED, worker, HttpMethod.POST, item + "/media-uploads", upload);
        assertEquals(mediaId.toString(), first.get("mediaId").asText());
        assertEquals(mediaId.toString(), again.get("mediaId").asText());
        store.put("evidence/" + evidenceId + "/" + mediaId, photo, "image/jpeg");

        // 4. Submitted twice.
        JsonNode submitted = send(HttpStatus.OK, worker, HttpMethod.POST, item + "/submit", null);
        assertEquals("SUBMITTED", submitted.get("status").asText());
        assertEquals(submitted, send(HttpStatus.OK, worker, HttpMethod.POST, item + "/submit", null));

        // 5. The supervisor finds it in their queue and approves it; so does the second rater.
        for (Staff mentor : new Staff[]{supervisor, secondMentor}) {
            JsonNode queue = send(HttpStatus.OK, mentor.token(), HttpMethod.GET, "/api/v1/assessments/queue", null);
            assertEquals(1, queue.size(), queue.toString());
            assertEquals(evidenceId.toString(), queue.get(0).get("evidenceId").asText());
            assertEquals(1, queue.get(0).get("photoUrls").size());
            send(HttpStatus.CREATED, mentor.token(), HttpMethod.POST, item + "/assessments",
                    Map.of("decision", "APPROVED", "rating", 4, "confidence", 4));
        }

        // 6. The skill card counts it, once.
        JsonNode card = send(HttpStatus.OK, worker, HttpMethod.GET, "/api/v1/me/skill-card", null);
        assertEquals(1, card.get("trades").size(), card.toString());
        assertEquals(trade.code(), card.get("trades").get(0).get("tradeCode").asText());
        assertEquals(1, card.get("trades").get(0).get("evidenceCount").asInt());

        assertEquals(1, count("SELECT COUNT(*) FROM evidence WHERE worker_profile_id = ?", workerProfileId));
        assertEquals(1, count("SELECT COUNT(*) FROM evidence_media WHERE evidence_id = ?", evidenceId.toString()));
        assertEquals(2, count("SELECT COUNT(*) FROM assessments WHERE evidence_id = ?", evidenceId.toString()));
        // Both mentors were assigned once each, and the retries left no second audit row.
        assertEquals(2, count("SELECT COUNT(*) FROM assessment_assignments WHERE evidence_id = ?",
                evidenceId.toString()));
        for (String action : new String[]{"EVIDENCE_CREATED", "EVIDENCE_SUBMITTED"}) {
            assertEquals(1, count("SELECT COUNT(*) FROM audit_events WHERE action = '" + action
                    + "' AND entity_id = ?", evidenceId.toString()), action);
        }
    }

    private Staff onboardMentor(String admin, TradeRef trade) {
        String phone = phone();
        String pin = "730164";
        JsonNode created = send(HttpStatus.CREATED, admin, HttpMethod.POST, "/api/v1/admin/mentors", Map.of(
                "name", "Pilot Mentor", "phone", phone, "pin", pin,
                "tradeId", trade.tradeId(), "yearsExperience", 5));
        return new Staff(created.get("mentorProfileId").asLong(), pinLogin(phone, pin));
    }

    private String pinLogin(String phone, String pin) {
        return send(HttpStatus.OK, null, HttpMethod.POST, "/api/v1/auth/pin-login",
                Map.of("phone", phone, "pin", pin)).get("token").asText();
    }

    private JsonNode send(HttpStatus expected, String token, HttpMethod method, String url,
                          Map<String, Object> body) {
        HttpHeaders headers = new HttpHeaders();
        if (token != null) {
            headers.setBearerAuth(token);
        }
        headers.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<JsonNode> response = http.exchange(url, method,
                new HttpEntity<>(body == null ? null : new HashMap<>(body), headers), JsonNode.class);
        assertEquals(expected, response.getStatusCode(), method + " " + url + " " + response.getBody());
        return response.getBody();
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    // The test database is shared, so phone numbers are random.
    private static String phone() {
        return "8" + String.format("%09d", ThreadLocalRandom.current().nextInt(1_000_000_000));
    }
}
