package com.handymanhub.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.audit.AuditService;
import com.handymanhub.evidence.EvidenceSubmitted;
import com.handymanhub.evidence.media.MediaStore;
import com.handymanhub.evidence.model.EvidenceMedia;
import com.handymanhub.evidence.model.EvidenceStatus;
import com.handymanhub.evidence.repository.EvidenceMediaRepository;
import com.handymanhub.evidence.repository.EvidenceRepository;
import com.handymanhub.evidence.service.EvidenceService;
import com.handymanhub.shared.ResourceNotFoundException;
import com.handymanhub.support.MutableClock;
import com.handymanhub.support.PilotFixtures;
import com.handymanhub.support.PilotFixtures.TaskRef;
import com.handymanhub.support.PilotFixtures.TestStaff;
import com.handymanhub.support.PilotFixtures.TestWorker;
import com.handymanhub.support.PilotFixtures.TradeRef;
import com.handymanhub.support.TestPhotos;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.ApplicationListener;
import org.springframework.context.PayloadApplicationEvent;
import org.springframework.context.event.ApplicationEventMulticaster;
import org.springframework.context.support.AbstractApplicationContext;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HexFormat;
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
@RecordApplicationEvents
class EvidenceSubmitIntegrationTest extends AbstractIntegrationTest {

    private static final String JPEG = "image/jpeg";
    private static final String WEBP = "image/webp";

    @Autowired PilotFixtures fixtures;
    @Autowired EvidenceRepository evidence;
    @Autowired EvidenceMediaRepository media;
    @Autowired EvidenceService evidenceService;
    @Autowired MediaStore store;
    @Autowired AuditService audit;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired TestRestTemplate http;
    @Autowired ObjectMapper json;
    @Autowired MutableClock clock;
    @Autowired ApplicationEvents events;
    @Autowired AbstractApplicationContext context;

    private Instant now;
    private TradeRef trade;
    private TaskRef task;
    private TestStaff supervisor;
    private TestWorker worker;
    private UUID evidenceId;

    @BeforeEach
    void setUp() throws Exception {
        now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        clock.set(now);
        trade = fixtures.trade();
        task = fixtures.task(trade.tradeId(), 3, false);
        supervisor = fixtures.mentor(trade.tradeId());
        worker = fixtures.worker(supervisor.mentorProfileId());
        evidenceId = draft(worker.token(), null);
    }

    @Test
    void submitVerifiesCleansAndHashes() throws Exception {
        UUID jpegId = photo(worker.token(), evidenceId, JPEG, TestPhotos.withExif(TestPhotos.jpeg(40, 30)));
        UUID webpId = photo(worker.token(), evidenceId, WEBP, TestPhotos.webp(true, true));
        clock.set(Instant.parse("2026-03-04T05:06:07.123456789Z"));

        submit(worker.token(), evidenceId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUBMITTED"))
                .andExpect(jsonPath("$.submittedAt").value("2026-03-04T05:06:07.123456Z"));

        for (UUID mediaId : List.of(jpegId, webpId)) {
            EvidenceMedia row = media.findById(mediaId).orElseThrow();
            assertEquals(EvidenceMedia.Status.VERIFIED, row.getStatus());
            // A key no presigned PUT URL was ever issued for (ruling AA).
            assertEquals("evidence/" + evidenceId + "/" + mediaId + "/verified", row.getObjectKey());
            byte[] stored = store.fetch(row.getObjectKey());
            assertEquals(sha256(stored), row.getSha256());
            assertFalse(new String(stored, StandardCharsets.ISO_8859_1).contains("Exif"));
            assertGone(originalKey(evidenceId, mediaId));
        }
        EvidenceMedia jpeg = media.findById(jpegId).orElseThrow();
        assertEquals(40, jpeg.getWidth());
        assertEquals(30, jpeg.getHeight());
        assertNull(media.findById(webpId).orElseThrow().getWidth());
        assertFalse(evidence.findById(evidenceId).orElseThrow().isDuplicateMedia());

        assertEquals(List.of(new EvidenceSubmitted(evidenceId, worker.workerProfileId(), worker.userId(),
                task.taskId(), trade.tradeId(), worker.userId(), supervisor.mentorProfileId(),
                Instant.parse("2026-03-04T05:06:07.123456Z"))), published(evidenceId));
        assertEquals(List.of("{\"photoCount\":2}"), auditDetails("EVIDENCE_SUBMITTED", evidenceId));
        assertEquals(0, auditDetails("MEDIA_RECYCLED", evidenceId).size());
        assertEquals(audit.workerPseudonym(worker.userId()), jdbc.queryForObject(
                "SELECT actor_pseudonym FROM audit_events WHERE action = 'EVIDENCE_SUBMITTED' AND entity_id = ?",
                String.class, evidenceId.toString()));
    }

    @Test
    void assistedCaptureNamesTheMentorAsCapturer() throws Exception {
        TestStaff mentor = fixtures.mentor(trade.tradeId());
        TestWorker unsupervised = fixtures.worker(null);
        UUID assisted = draft(mentor.token(), unsupervised.workerProfileId());
        photo(mentor.token(), assisted, JPEG, TestPhotos.jpeg(8, 8));

        submit(mentor.token(), assisted).andExpect(status().isOk());

        assertEquals(List.of(new EvidenceSubmitted(assisted, unsupervised.workerProfileId(), unsupervised.userId(),
                task.taskId(), trade.tradeId(), mentor.userId(), null, now)), published(assisted));
    }

    @Test
    void resubmitIsANoOp() throws Exception {
        photo(worker.token(), evidenceId, JPEG, TestPhotos.jpeg(8, 8));
        submit(worker.token(), evidenceId).andExpect(status().isOk());
        clock.advance(Duration.ofHours(1));

        submit(worker.token(), evidenceId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUBMITTED"))
                .andExpect(jsonPath("$.submittedAt").value(now.toString()));

        assertEquals(1, published(evidenceId).size());
        assertEquals(1, auditDetails("EVIDENCE_SUBMITTED", evidenceId).size());
    }

    @Test
    void withdrawnEvidenceIs409() throws Exception {
        photo(worker.token(), evidenceId, JPEG, TestPhotos.jpeg(8, 8));
        jdbc.update("UPDATE evidence SET status = 'WITHDRAWN' WHERE id = ?", evidenceId.toString());

        submit(worker.token(), evidenceId)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Withdrawn evidence cannot be submitted"));

        assertEquals(0, published(evidenceId).size());
    }

    @Test
    void submitWithoutPhotosIs409() throws Exception {
        submit(worker.token(), evidenceId)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Add at least one photo"));

        assertStillDraft(evidenceId);
    }

    @Test
    void notUploadedPhotoIs409() throws Exception {
        UUID uploaded = photo(worker.token(), evidenceId, JPEG, TestPhotos.jpeg(8, 8));
        UUID missing = reserve(worker.token(), evidenceId, JPEG, 10);

        submit(worker.token(), evidenceId)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Photo " + missing + " was not uploaded"));

        assertUntouched(evidenceId, uploaded);
    }

    @Test
    void pngDeclaredAsJpegIs400() throws Exception {
        UUID good = photo(worker.token(), evidenceId, JPEG, TestPhotos.jpeg(8, 8));
        clock.advance(Duration.ofSeconds(1));
        UUID bad = photo(worker.token(), evidenceId, JPEG, TestPhotos.png());

        submit(worker.token(), evidenceId)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Photo " + bad + " is not image/jpeg"));

        assertUntouched(evidenceId, good);
        assertUntouched(evidenceId, bad);
    }

    @Test
    void truncatedPhotoIs400() throws Exception {
        byte[] whole = TestPhotos.jpeg(16, 16);
        UUID cut = photo(worker.token(), evidenceId, JPEG, java.util.Arrays.copyOf(whole, whole.length - 20));

        submit(worker.token(), evidenceId)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Photo " + cut + " is not a valid image/jpeg"));

        assertUntouched(evidenceId, cut);
    }

    @Test
    void photoOverTwoMegabytesAtFetchIs400() throws Exception {
        // The memory store, unlike a presigned URL, takes more than was reserved.
        UUID big = reserve(worker.token(), evidenceId, JPEG, 10);
        byte[] bytes = java.util.Arrays.copyOf(TestPhotos.jpeg(8, 8), 2_097_153);
        store.put(originalKey(evidenceId, big), bytes, JPEG);

        submit(worker.token(), evidenceId)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Photo " + big + " is larger than 2097152 bytes"));

        assertUntouched(evidenceId, big);
    }

    // The two files differ only in metadata, so they are one photo once cleaned.
    @Test
    void samePhotoTwiceIs409() throws Exception {
        byte[] jpeg = TestPhotos.jpeg(8, 8);
        UUID first = photo(worker.token(), evidenceId, JPEG, jpeg);
        UUID second = photo(worker.token(), evidenceId, JPEG, TestPhotos.withExif(jpeg));

        submit(worker.token(), evidenceId)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("The same photo was added twice"));

        assertUntouched(evidenceId, first);
        assertUntouched(evidenceId, second);
    }

    @Test
    void recycledPhotoFromAnotherWorkerIsFlagged() throws Exception {
        byte[] jpeg = TestPhotos.jpeg(8, 8);
        photo(worker.token(), evidenceId, JPEG, jpeg);
        submit(worker.token(), evidenceId).andExpect(status().isOk());

        TestWorker other = fixtures.worker(null);
        UUID copy = draft(other.token(), null);
        UUID recycled = photo(other.token(), copy, JPEG, TestPhotos.withExif(jpeg));
        photo(other.token(), copy, JPEG, TestPhotos.jpeg(8, 8));

        submit(other.token(), copy)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUBMITTED"));

        assertTrue(evidence.findById(copy).orElseThrow().isDuplicateMedia());
        assertFalse(evidence.findById(evidenceId).orElseThrow().isDuplicateMedia());
        assertEquals(List.of("{\"mediaId\":\"" + recycled + "\"}"), auditDetails("MEDIA_RECYCLED", copy));
        assertEquals("evidence", jdbc.queryForObject(
                "SELECT entity_type FROM audit_events WHERE action = 'MEDIA_RECYCLED' AND entity_id = ?",
                String.class, copy.toString()));
    }

    @Test
    void aWorkersOwnEarlierPhotoIsNotRecycled() throws Exception {
        byte[] jpeg = TestPhotos.jpeg(8, 8);
        photo(worker.token(), evidenceId, JPEG, jpeg);
        submit(worker.token(), evidenceId).andExpect(status().isOk());
        UUID again = draft(worker.token(), null);
        photo(worker.token(), again, JPEG, jpeg);

        submit(worker.token(), again).andExpect(status().isOk());

        assertFalse(evidence.findById(again).orElseThrow().isDuplicateMedia());
        assertEquals(0, auditDetails("MEDIA_RECYCLED", again).size());
    }

    @Test
    void onlyTheCapturerMaySubmit() throws Exception {
        UUID mediaId = photo(worker.token(), evidenceId, JPEG, TestPhotos.jpeg(8, 8));

        for (String token : List.of(fixtures.worker(null).token(), supervisor.token(), fixtures.admin().token())) {
            submit(token, evidenceId)
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.message").value("Only the capturer can submit"));
        }
        for (String token : List.of(fixtures.customer().token(), fixtures.assessor().token())) {
            submit(token, evidenceId).andExpect(status().isForbidden());
        }
        mvc.perform(post(url(evidenceId))).andExpect(status().isUnauthorized());

        assertUntouched(evidenceId, mediaId);
    }

    @Test
    void unknownEvidenceIs404() throws Exception {
        submit(worker.token(), UUID.randomUUID()).andExpect(status().isNotFound());
    }

    // Task 9's mentor assignment runs as a listener: its failure must undo the
    // submission and leave the uploads in place for a retry.
    @Test
    void failingListenerRollsBackAndKeepsTheUploads() throws Exception {
        UUID mediaId = photo(worker.token(), evidenceId, JPEG, TestPhotos.jpeg(8, 8));
        ApplicationEventMulticaster multicaster =
                context.getBean("applicationEventMulticaster", ApplicationEventMulticaster.class);
        ApplicationListener<PayloadApplicationEvent<?>> failing = event -> {
            if (event.getPayload() instanceof EvidenceSubmitted) {
                throw new IllegalArgumentException("listener failed");
            }
        };
        multicaster.addApplicationListener(failing);
        try {
            submit(worker.token(), evidenceId).andExpect(status().isBadRequest());
        } finally {
            multicaster.removeApplicationListener(failing);
        }

        assertUntouched(evidenceId, mediaId);
        assertEquals(0, auditDetails("EVIDENCE_SUBMITTED", evidenceId).size());

        submit(worker.token(), evidenceId).andExpect(status().isOk());
        assertGone(originalKey(evidenceId, mediaId));
    }

    @Test
    void failedDeleteOfAnUploadDoesNotFailTheSubmit() throws Exception {
        UUID mediaId = photo(worker.token(), evidenceId, JPEG, TestPhotos.jpeg(8, 8));
        Object service = AopTestUtils.getUltimateTargetObject(evidenceService);
        ReflectionTestUtils.setField(service, "mediaStore", new FailingDeletes(store));
        try {
            submit(worker.token(), evidenceId)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("SUBMITTED"));
        } finally {
            ReflectionTestUtils.setField(service, "mediaStore", store);
        }

        assertEquals(EvidenceStatus.SUBMITTED, evidence.findById(evidenceId).orElseThrow().getStatus());
        store.fetch(originalKey(evidenceId, mediaId)); // orphaned, still there
    }

    @Test
    void submitOverRealHttp() throws Exception {
        photo(worker.token(), evidenceId, JPEG, TestPhotos.jpeg(8, 8));

        ResponseEntity<JsonNode> response = exchange(worker.token(), evidenceId);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals("SUBMITTED", response.getBody().get("status").asText());
        assertEquals(evidenceId.toString(), response.getBody().get("id").asText());
    }

    // Without the lock on the evidence row, several requests would see a draft.
    @Test
    void concurrentSubmitsPublishOnce() throws Exception {
        for (int round = 0; round < 5; round++) {
            UUID id = draft(worker.token(), null);
            photo(worker.token(), id, JPEG, TestPhotos.jpeg(8, 8));
            ExecutorService pool = Executors.newFixedThreadPool(4);
            try {
                CountDownLatch go = new CountDownLatch(1);
                List<Future<Integer>> results = new ArrayList<>();
                for (int i = 0; i < 4; i++) {
                    results.add(pool.submit(() -> {
                        go.await();
                        return exchange(worker.token(), id).getStatusCode().value();
                    }));
                }
                go.countDown();
                for (Future<Integer> result : results) {
                    assertEquals(200, result.get(30, TimeUnit.SECONDS), "round " + round);
                }
            } finally {
                pool.shutdown();
            }
            // One audit row is written per publication.
            assertEquals(1, auditDetails("EVIDENCE_SUBMITTED", id).size(), "round " + round);
        }
    }

    private record FailingDeletes(MediaStore real) implements MediaStore {
        @Override
        public URI presignPut(String key, String contentType, long contentLength, Duration ttl) {
            return real.presignPut(key, contentType, contentLength, ttl);
        }

        @Override
        public URI presignGet(String key, Duration ttl) {
            return real.presignGet(key, ttl);
        }

        @Override
        public byte[] fetch(String key) {
            return real.fetch(key);
        }

        @Override
        public void put(String key, byte[] bytes, String contentType) {
            real.put(key, bytes, contentType);
        }

        @Override
        public void delete(String key) {
            throw new IllegalStateException("storage is down");
        }
    }

    private static String url(UUID evidence) {
        return "/api/v1/evidence/" + evidence + "/submit";
    }

    private static String originalKey(UUID evidence, UUID mediaId) {
        return "evidence/" + evidence + "/" + mediaId;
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

    private UUID reserve(String token, UUID evidence, String contentType, int bytes) throws Exception {
        UUID mediaId = UUID.randomUUID();
        mvc.perform(post("/api/v1/evidence/" + evidence + "/media-uploads")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(
                                Map.of("mediaId", mediaId, "contentType", contentType, "bytes", bytes))))
                .andExpect(status().isCreated());
        return mediaId;
    }

    /** Reserves a slot and "uploads" the bytes, as the phone would. */
    private UUID photo(String token, UUID evidence, String contentType, byte[] bytes) throws Exception {
        UUID mediaId = reserve(token, evidence, contentType, bytes.length);
        store.put(originalKey(evidence, mediaId), bytes, contentType);
        return mediaId;
    }

    private ResultActions submit(String token, UUID evidence) throws Exception {
        return mvc.perform(post(url(evidence)).header("Authorization", "Bearer " + token));
    }

    private ResponseEntity<JsonNode> exchange(String token, UUID evidence) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return http.exchange(url(evidence), HttpMethod.POST, new HttpEntity<>(headers), JsonNode.class);
    }

    private List<EvidenceSubmitted> published(UUID evidence) {
        return events.stream(EvidenceSubmitted.class).filter(e -> e.evidenceId().equals(evidence)).toList();
    }

    private List<String> auditDetails(String action, UUID evidence) {
        return jdbc.queryForList("SELECT details_json FROM audit_events WHERE action = ? AND entity_id = ?",
                String.class, action, evidence.toString());
    }

    private void assertStillDraft(UUID id) {
        assertEquals(EvidenceStatus.DRAFT, evidence.findById(id).orElseThrow().getStatus());
        assertNull(evidence.findById(id).orElseThrow().getSubmittedAt());
    }

    /** A rejected submit: still a draft, the upload where it was, no verified copy. */
    private void assertUntouched(UUID evidenceId, UUID mediaId) {
        assertStillDraft(evidenceId);
        EvidenceMedia row = media.findById(mediaId).orElseThrow();
        assertEquals(EvidenceMedia.Status.PENDING, row.getStatus());
        assertEquals(originalKey(evidenceId, mediaId), row.getObjectKey());
        assertNull(row.getSha256());
        store.fetch(row.getObjectKey());
    }

    private void assertGone(String key) {
        assertThrows(ResourceNotFoundException.class, () -> store.fetch(key));
    }

    private static String sha256(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
}
