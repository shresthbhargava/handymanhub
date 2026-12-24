package com.handymanhub.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.evidence.media.InMemoryMediaStore;
import com.handymanhub.evidence.media.MediaStore;
import com.handymanhub.evidence.model.EvidenceMedia;
import com.handymanhub.evidence.repository.EvidenceMediaRepository;
import com.handymanhub.shared.ResourceNotFoundException;
import com.handymanhub.support.MutableClock;
import com.handymanhub.support.PilotFixtures;
import com.handymanhub.support.PilotFixtures.TaskRef;
import com.handymanhub.support.PilotFixtures.TestStaff;
import com.handymanhub.support.PilotFixtures.TestWorker;
import com.handymanhub.support.PilotFixtures.TradeRef;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class MediaUploadIntegrationTest extends AbstractIntegrationTest {

    private static final String JPEG = "image/jpeg";

    @Autowired PilotFixtures fixtures;
    @Autowired EvidenceMediaRepository media;
    @Autowired MediaStore store;
    // The bean the application configured; `store` is the test wrapper round it.
    @Autowired @Qualifier("mediaStore") MediaStore configuredStore;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired TestRestTemplate http;
    @Autowired ObjectMapper json;
    @Autowired MutableClock clock;

    private Instant now;
    private TradeRef trade;
    private TaskRef task;
    private TestWorker worker;
    private UUID evidenceId;

    @BeforeEach
    void setUp() throws Exception {
        now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        clock.set(now);
        trade = fixtures.trade();
        task = fixtures.task(trade.tradeId(), 3, false);
        worker = fixtures.worker(null);
        evidenceId = draft(worker.token(), null);
    }

    @Test
    void capturerGetsAFiveMinutePutUrl() throws Exception {
        UUID mediaId = UUID.randomUUID();

        upload(worker.token(), evidenceId, mediaId, "image/webp", 2_097_152)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.mediaId").value(mediaId.toString()))
                .andExpect(jsonPath("$.uploadUrl").value("memory://evidence/" + evidenceId + "/" + mediaId))
                .andExpect(jsonPath("$.method").value("PUT"))
                .andExpect(jsonPath("$.headers['Content-Type']").value("image/webp"))
                .andExpect(jsonPath("$.expiresAt").value(now.plus(Duration.ofMinutes(5)).toString()));

        EvidenceMedia row = media.findById(mediaId).orElseThrow();
        assertEquals(evidenceId, row.getEvidenceId());
        assertEquals("evidence/" + evidenceId + "/" + mediaId, row.getObjectKey());
        assertEquals("image/webp", row.getMime());
        assertEquals(2_097_152, row.getBytes());
        assertEquals(EvidenceMedia.Status.PENDING, row.getStatus());
        assertEquals(now, row.getCreatedAt());
        assertNull(row.getSha256());
    }

    @Test
    void createdAtIsKeptToTheMicrosecond() throws Exception {
        clock.set(Instant.parse("2026-03-04T05:06:07.123456789Z"));
        UUID mediaId = UUID.randomUUID();

        upload(worker.token(), evidenceId, mediaId, JPEG, 10).andExpect(status().isCreated());

        assertEquals(Instant.parse("2026-03-04T05:06:07.123456Z"),
                media.findById(mediaId).orElseThrow().getCreatedAt());
    }

    @Test
    void mentorCapturerMayUploadButTheWorkerMayNot() throws Exception {
        TestStaff mentor = fixtures.mentor(trade.tradeId());
        UUID assisted = draft(mentor.token(), worker.workerProfileId());

        upload(mentor.token(), assisted, UUID.randomUUID(), JPEG, 10).andExpect(status().isCreated());
        upload(worker.token(), assisted, UUID.randomUUID(), JPEG, 10).andExpect(status().isForbidden());
    }

    @Test
    void retryWithTheSameMediaIdAddsNoRow() throws Exception {
        UUID mediaId = UUID.randomUUID();
        upload(worker.token(), evidenceId, mediaId, JPEG, 1000).andExpect(status().isCreated());
        clock.advance(Duration.ofHours(1));

        upload(worker.token(), evidenceId, mediaId, JPEG, 1000)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.uploadUrl").value("memory://evidence/" + evidenceId + "/" + mediaId))
                .andExpect(jsonPath("$.expiresAt")
                        .value(now.plus(Duration.ofHours(1)).plus(Duration.ofMinutes(5)).toString()));

        assertEquals(1, rows(evidenceId));
        assertEquals(now, media.findById(mediaId).orElseThrow().getCreatedAt());
        // The retry used up no slot: three more photos still fit.
        for (int i = 0; i < 3; i++) {
            upload(worker.token(), evidenceId, UUID.randomUUID(), JPEG, 10).andExpect(status().isCreated());
        }
        assertEquals(4, rows(evidenceId));
    }

    @Test
    void knownMediaIdWithDifferentContentIs409() throws Exception {
        UUID mediaId = UUID.randomUUID();
        upload(worker.token(), evidenceId, mediaId, JPEG, 1000).andExpect(status().isCreated());
        UUID other = draft(worker.token(), null);
        String message = "Media " + mediaId + " already exists with different content";

        for (ResultActions changed : List.of(
                upload(worker.token(), evidenceId, mediaId, "image/webp", 1000),
                upload(worker.token(), evidenceId, mediaId, "image/png", 1000),
                upload(worker.token(), evidenceId, mediaId, JPEG, 1001),
                upload(worker.token(), other, mediaId, JPEG, 1000))) {
            changed.andExpect(status().isConflict()).andExpect(jsonPath("$.message").value(message));
        }

        assertEquals(1, rows(evidenceId));
        assertEquals(0, rows(other));
    }

    @Test
    void fifthPhotoIs409() throws Exception {
        UUID first = UUID.randomUUID();
        upload(worker.token(), evidenceId, first, JPEG, 10).andExpect(status().isCreated());
        for (int i = 0; i < 3; i++) {
            upload(worker.token(), evidenceId, UUID.randomUUID(), JPEG, 10).andExpect(status().isCreated());
        }

        upload(worker.token(), evidenceId, UUID.randomUUID(), JPEG, 10)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("At most 4 photos per evidence"));
        // A full item still answers the retry of a photo it already holds.
        upload(worker.token(), evidenceId, first, JPEG, 10).andExpect(status().isCreated());

        assertEquals(4, rows(evidenceId));
    }

    @Test
    void unsupportedTypeIs400() throws Exception {
        for (String type : List.of("application/pdf", "image/png")) {
            upload(worker.token(), evidenceId, UUID.randomUUID(), type, 10)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("contentType must be image/jpeg or image/webp"));
        }
        assertEquals(0, rows(evidenceId));
    }

    @Test
    void overTwoMegabytesIs400() throws Exception {
        for (long bytes : new long[] {2_097_153, 0, -1, 4_294_967_297L}) {
            upload(worker.token(), evidenceId, UUID.randomUUID(), JPEG, bytes)
                    .andExpect(status().isBadRequest());
        }
        assertEquals(0, rows(evidenceId));
    }

    @Test
    void missingOrMalformedFieldsAre400() throws Exception {
        for (String body : List.of(
                "{\"contentType\":\"image/jpeg\",\"bytes\":10}",
                "{\"mediaId\":\"" + UUID.randomUUID() + "\",\"bytes\":10}",
                "{\"mediaId\":\"" + UUID.randomUUID() + "\",\"contentType\":\"image/jpeg\"}",
                "{\"mediaId\":\"../../x\",\"contentType\":\"image/jpeg\",\"bytes\":10}")) {
            mvc.perform(post(url(evidenceId))
                            .header("Authorization", "Bearer " + worker.token())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isBadRequest());
        }
        assertEquals(0, rows(evidenceId));
    }

    @Test
    void onlyTheCapturerMayUpload() throws Exception {
        for (String token : List.of(fixtures.worker(null).token(), fixtures.mentor(trade.tradeId()).token(),
                fixtures.admin().token())) {
            upload(token, evidenceId, UUID.randomUUID(), JPEG, 10)
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.message").value("Only the capturer can upload photos"));
        }
        for (String token : List.of(fixtures.customer().token(), fixtures.assessor().token())) {
            upload(token, evidenceId, UUID.randomUUID(), JPEG, 10).andExpect(status().isForbidden());
        }
        assertEquals(0, rows(evidenceId));
    }

    @Test
    void anonymousIs401() throws Exception {
        mvc.perform(post(url(evidenceId)).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void unknownEvidenceIs404() throws Exception {
        upload(worker.token(), UUID.randomUUID(), UUID.randomUUID(), JPEG, 10)
                .andExpect(status().isNotFound());
    }

    @Test
    void submittedEvidenceTakesNoMorePhotos() throws Exception {
        UUID mediaId = UUID.randomUUID();
        upload(worker.token(), evidenceId, mediaId, JPEG, 10).andExpect(status().isCreated());
        // Submitting arrives in Task 8 and the entity has no way to change status yet.
        jdbc.update("UPDATE evidence SET status = 'SUBMITTED' WHERE id = ?", evidenceId.toString());

        for (UUID id : List.of(mediaId, UUID.randomUUID())) {
            upload(worker.token(), evidenceId, id, JPEG, 10)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.message").value("Photos can only be added to a draft"));
        }
        assertEquals(1, rows(evidenceId));
    }

    @Test
    void uploadRequestsAreNotAudited() throws Exception {
        long before = auditRows();

        upload(worker.token(), evidenceId, UUID.randomUUID(), JPEG, 10).andExpect(status().isCreated());

        assertEquals(before, auditRows());
    }

    // Without the lock on the evidence row, each request would count the photos
    // before any of the others had committed.
    @Test
    void concurrentNewPhotosNeverExceedFour() throws Exception {
        for (int round = 0; round < 10; round++) {
            UUID id = draft(worker.token(), null);

            List<Integer> statuses = race(6, i -> exchange(worker.token(), id, UUID.randomUUID()));

            assertEquals(List.of(201, 201, 201, 201, 409, 409), statuses, "round " + round);
            assertEquals(4, rows(id), "round " + round);
        }
    }

    @Test
    void concurrentRetriesOfOnePhotoCreateOneRow() throws Exception {
        for (int round = 0; round < 10; round++) {
            UUID id = draft(worker.token(), null);
            UUID mediaId = UUID.randomUUID();

            List<Integer> statuses = race(2, i -> exchange(worker.token(), id, mediaId));

            assertEquals(List.of(201, 201), statuses, "round " + round);
            assertEquals(1, rows(id), "round " + round);
        }
    }

    // Different evidence rows, so the row lock does not put these two in a queue.
    @Test
    void concurrentUseOfOneMediaIdOnTwoItemsGivesOne201AndOne409() throws Exception {
        for (int round = 0; round < 20; round++) {
            List<UUID> items = List.of(draft(worker.token(), null), draft(worker.token(), null));
            UUID mediaId = UUID.randomUUID();

            List<Integer> statuses = race(2, i -> exchange(worker.token(), items.get(i), mediaId));

            assertEquals(List.of(201, 409), statuses, "round " + round);
            assertEquals(1, rows(items.get(0)) + rows(items.get(1)), "round " + round);
        }
    }

    @Test
    void uploadRequestOverRealHttpThenBytesIntoTheMemoryStore() {
        assertInstanceOf(InMemoryMediaStore.class, configuredStore);
        UUID mediaId = UUID.randomUUID();

        ResponseEntity<JsonNode> response = exchange(worker.token(), evidenceId, mediaId);

        assertEquals(HttpStatus.CREATED, response.getStatusCode());
        String key = response.getBody().get("uploadUrl").asText().substring("memory://".length());
        assertEquals("evidence/" + evidenceId + "/" + mediaId, key);
        assertThrows(ResourceNotFoundException.class, () -> store.fetch(key));
        store.put(key, new byte[] {1, 2, 3}, JPEG);
        assertArrayEquals(new byte[] {1, 2, 3}, store.fetch(key));
        assertEquals("memory://" + key, store.presignGet(key, Duration.ofMinutes(5)).toString());
        store.delete(key);
        assertThrows(ResourceNotFoundException.class, () -> store.fetch(key));
    }

    private interface Call {
        ResponseEntity<JsonNode> send(int caller);
    }

    /** Sends the calls at once and returns their statuses, sorted. */
    private static List<Integer> race(int callers, Call call) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(callers);
        try {
            CountDownLatch go = new CountDownLatch(1);
            List<Future<ResponseEntity<JsonNode>>> results = new ArrayList<>();
            for (int i = 0; i < callers; i++) {
                int caller = i;
                results.add(pool.submit(() -> {
                    go.await();
                    return call.send(caller);
                }));
            }
            go.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<ResponseEntity<JsonNode>> result : results) {
                statuses.add(result.get(30, TimeUnit.SECONDS).getStatusCode().value());
            }
            return statuses.stream().sorted().toList();
        } finally {
            pool.shutdown();
        }
    }

    private static String url(UUID evidence) {
        return "/api/v1/evidence/" + evidence + "/media-uploads";
    }

    private UUID draft(String token, Long workerProfileId) throws Exception {
        UUID id = UUID.randomUUID();
        Map<String, Object> body = new java.util.HashMap<>();
        body.put("workerProfileId", workerProfileId);
        body.put("taskId", task.taskId());
        mvc.perform(put("/api/v1/evidence/" + id)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(body)))
                .andExpect(status().isCreated());
        return id;
    }

    private ResultActions upload(String token, UUID evidence, UUID mediaId, String contentType, long bytes)
            throws Exception {
        return mvc.perform(post(url(evidence))
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(
                        Map.of("mediaId", mediaId, "contentType", contentType, "bytes", bytes))));
    }

    private ResponseEntity<JsonNode> exchange(String token, UUID evidence, UUID mediaId) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        Map<String, Object> body = Map.of("mediaId", mediaId, "contentType", JPEG, "bytes", 10);
        return http.exchange(url(evidence), HttpMethod.POST, new HttpEntity<>(body, headers), JsonNode.class);
    }

    private Long auditRows() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM audit_events", Long.class);
    }

    private long rows(UUID evidence) {
        return media.findAll().stream().filter(m -> m.getEvidenceId().equals(evidence)).count();
    }
}
