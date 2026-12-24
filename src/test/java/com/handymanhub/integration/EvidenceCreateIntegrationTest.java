package com.handymanhub.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.audit.AuditService;
import com.handymanhub.audit.model.AuditEvent;
import com.handymanhub.audit.repository.AuditEventRepository;
import com.handymanhub.catalogue.TaskInfo;
import com.handymanhub.catalogue.TradeCatalogue;
import com.handymanhub.evidence.model.Evidence;
import com.handymanhub.evidence.repository.EvidenceRepository;
import com.handymanhub.identity.ConsentRegistry;
import com.handymanhub.identity.MentorRef;
import com.handymanhub.identity.ProfileDirectory;
import com.handymanhub.identity.WorkerRef;
import com.handymanhub.support.MutableClock;
import com.handymanhub.support.PilotFixtures;
import com.handymanhub.support.PilotFixtures.TaskRef;
import com.handymanhub.support.PilotFixtures.TestStaff;
import com.handymanhub.support.PilotFixtures.TestWorker;
import com.handymanhub.support.PilotFixtures.TradeRef;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class EvidenceCreateIntegrationTest extends AbstractIntegrationTest {

    @Autowired PilotFixtures fixtures;
    @Autowired EvidenceRepository evidence;
    @Autowired AuditEventRepository events;
    @Autowired AuditService audit;
    @Autowired ConsentRegistry consents;
    @Autowired ProfileDirectory profiles;
    @Autowired TradeCatalogue catalogue;
    @Autowired MockMvc mvc;
    @Autowired TestRestTemplate http;
    @Autowired ObjectMapper json;
    @Autowired MutableClock clock;

    private Instant now;
    private TradeRef trade;
    private TaskRef task;
    private TestWorker worker;

    @BeforeEach
    void setUp() {
        now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        clock.set(now);
        trade = fixtures.trade();
        task = fixtures.task(trade.tradeId(), 3, false);
        worker = fixtures.worker(null);
    }

    @Test
    void workerCreatesOwnDraft() throws Exception {
        UUID id = UUID.randomUUID();

        send(worker.token(), id, body(null, task.taskId(), now.minusSeconds(60), "Fan fitted"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(id.toString()))
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.captureMode").value("SELF"))
                .andExpect(jsonPath("$.workerProfileId").value(worker.workerProfileId()))
                .andExpect(jsonPath("$.capturedByUserId").value(worker.userId()))
                .andExpect(jsonPath("$.taskId").value(task.taskId()))
                .andExpect(jsonPath("$.note").value("Fan fitted"));

        Evidence row = evidence.findById(id).orElseThrow();
        assertEquals(now, row.getServerReceivedAt());
        assertNull(row.getSubmittedAt());
        assertFalse(row.isDuplicateMedia());
    }

    @Test
    void workerMayNameTheirOwnProfile() throws Exception {
        send(worker.token(), UUID.randomUUID(), body(worker.workerProfileId(), task.taskId(), null, null))
                .andExpect(status().isCreated());
    }

    @Test
    void creationIsAuditedWithoutTheNote() throws Exception {
        UUID id = UUID.randomUUID();

        send(worker.token(), id, body(null, task.taskId(), null, "Secret note")).andExpect(status().isCreated());

        AuditEvent row = onlyAuditRow(id);
        assertEquals("EVIDENCE_CREATED", row.getAction());
        assertNull(row.getActorUserId());
        assertEquals(audit.workerPseudonym(worker.userId()), row.getActorPseudonym());
        assertEquals(Map.of("taskId", task.taskId().intValue(), "captureMode", "SELF"),
                json.readValue(row.getDetailsJson(), Map.class));
    }

    @Test
    void identicalRetryReturnsTheSameRow() throws Exception {
        UUID id = UUID.randomUUID();
        Map<String, Object> body = body(null, task.taskId(), now.minusSeconds(60), "Done");
        send(worker.token(), id, body).andExpect(status().isCreated());
        clock.advance(Duration.ofHours(5));

        send(worker.token(), id, body)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.serverReceivedAt").value(now.toString()));

        assertEquals(1, rows(id));
        onlyAuditRow(id);
    }

    // The column keeps microseconds; a phone may send more digits than that.
    @Test
    void retryWithNanosecondDeviceTimeIsStillIdentical() throws Exception {
        UUID id = UUID.randomUUID();
        Map<String, Object> body = body(null, task.taskId(), Instant.parse("2026-03-04T05:06:07.123456789Z"), null);

        send(worker.token(), id, body).andExpect(status().isCreated());
        send(worker.token(), id, body).andExpect(status().isOk())
                .andExpect(jsonPath("$.deviceCapturedAt").value("2026-03-04T05:06:07.123456Z"));
    }

    // The draft exists already, so the retry collects nothing new.
    @Test
    void retryStillSucceedsAfterConsentIsWithdrawn() throws Exception {
        UUID id = UUID.randomUUID();
        Map<String, Object> body = body(null, task.taskId(), null, null);
        send(worker.token(), id, body).andExpect(status().isCreated());
        consents.withdraw(worker.userId());

        send(worker.token(), id, body).andExpect(status().isOk());
    }

    @Test
    void differentContentWithTheSameIdIs409() throws Exception {
        UUID id = UUID.randomUUID();
        Instant captured = now.minusSeconds(60);
        send(worker.token(), id, body(null, task.taskId(), captured, "Done")).andExpect(status().isCreated());
        Long otherTask = fixtures.task(trade.tradeId(), 2, false).taskId();

        for (Map<String, Object> changed : List.of(
                body(null, otherTask, captured, "Done"),
                body(null, task.taskId(), captured.plusSeconds(1), "Done"),
                body(null, task.taskId(), null, "Done"),
                body(null, task.taskId(), captured, "Changed"),
                body(null, task.taskId(), captured, null))) {
            send(worker.token(), id, changed)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.message")
                            .value("Evidence " + id + " already exists with different content"));
        }

        assertEquals("Done", evidence.findById(id).orElseThrow().getNote());
    }

    @Test
    void anotherCapturerWithTheSameContentIs409() throws Exception {
        UUID id = UUID.randomUUID();
        Map<String, Object> body = body(worker.workerProfileId(), task.taskId(), null, null);
        send(worker.token(), id, body).andExpect(status().isCreated());

        send(fixtures.mentor(trade.tradeId()).token(), id, body).andExpect(status().isConflict());
    }

    // Over real HTTP, where the request keeps one persistence context open; several
    // rounds, because a single race can be won by luck.
    @Test
    void concurrentIdenticalPutsCreateOneRow() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 20; round++) {
                UUID id = UUID.randomUUID();
                Map<String, Object> body = body(null, task.taskId(), now, "Race");
                CountDownLatch go = new CountDownLatch(1);
                List<Future<ResponseEntity<JsonNode>>> results = new ArrayList<>();
                for (int i = 0; i < 2; i++) {
                    results.add(pool.submit(() -> {
                        go.await();
                        return exchange(worker.token(), id, body);
                    }));
                }
                go.countDown();

                List<Integer> statuses = new ArrayList<>();
                for (Future<ResponseEntity<JsonNode>> result : results) {
                    statuses.add(result.get(30, TimeUnit.SECONDS).getStatusCode().value());
                }
                assertEquals(List.of(200, 201), statuses.stream().sorted().toList(), "round " + round);
                assertEquals(1, rows(id), "round " + round);
                onlyAuditRow(id);
            }
        } finally {
            pool.shutdown();
        }
    }

    // The loser must compare against the winner's row, not against its own
    // failed insert.
    @Test
    void concurrentDifferentPutsGiveOne201AndOne409() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 20; round++) {
                UUID id = UUID.randomUUID();
                CountDownLatch go = new CountDownLatch(1);
                List<Future<ResponseEntity<JsonNode>>> results = new ArrayList<>();
                for (String note : List.of("first", "second")) {
                    results.add(pool.submit(() -> {
                        go.await();
                        return exchange(worker.token(), id, body(null, task.taskId(), now, note));
                    }));
                }
                go.countDown();

                List<Integer> statuses = new ArrayList<>();
                for (Future<ResponseEntity<JsonNode>> result : results) {
                    statuses.add(result.get(30, TimeUnit.SECONDS).getStatusCode().value());
                }
                assertEquals(List.of(201, 409), statuses.stream().sorted().toList(), "round " + round);
                assertEquals(1, rows(id), "round " + round);
            }
        } finally {
            pool.shutdown();
        }
    }

    @Test
    void workerCannotCaptureForAnotherWorker() throws Exception {
        TestWorker other = fixtures.worker(null);
        UUID id = UUID.randomUUID();

        send(worker.token(), id, body(other.workerProfileId(), task.taskId(), null, null))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Workers can only capture their own evidence"));

        assertEquals(0, rows(id));
    }

    @Test
    void mentorCaptureIsAssisted() throws Exception {
        TestStaff mentor = fixtures.mentor(trade.tradeId());
        UUID id = UUID.randomUUID();

        send(mentor.token(), id, body(worker.workerProfileId(), task.taskId(), null, null))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.captureMode").value("ASSISTED"))
                .andExpect(jsonPath("$.capturedByUserId").value(mentor.userId()))
                .andExpect(jsonPath("$.workerProfileId").value(worker.workerProfileId()));

        AuditEvent row = onlyAuditRow(id);
        assertEquals(mentor.userId(), row.getActorUserId());
        assertEquals("MENTOR", row.getActorRole());
    }

    @Test
    void mentorOfAnotherTradeIs403() throws Exception {
        TestStaff mentor = fixtures.mentor(fixtures.trade().tradeId());

        send(mentor.token(), UUID.randomUUID(), body(worker.workerProfileId(), task.taskId(), null, null))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("The task is not in your trade"));
    }

    @Test
    void mentorMustNameAKnownWorker() throws Exception {
        String token = fixtures.mentor(trade.tradeId()).token();

        send(token, UUID.randomUUID(), body(null, task.taskId(), null, null))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("workerProfileId is required"));
        send(token, UUID.randomUUID(), body(Long.MAX_VALUE, task.taskId(), null, null))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Unknown worker profile: " + Long.MAX_VALUE));
    }

    @Test
    void noActiveConsentIs403() throws Exception {
        consents.withdraw(worker.userId());

        send(worker.token(), UUID.randomUUID(), body(null, task.taskId(), null, null))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Worker has no active consent"));
        send(fixtures.mentor(trade.tradeId()).token(), UUID.randomUUID(),
                body(worker.workerProfileId(), task.taskId(), null, null))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Worker has no active consent"));
    }

    @Test
    void customerAndAssessorAre403() throws Exception {
        UUID id = UUID.randomUUID();
        send(worker.token(), id, body(null, task.taskId(), null, null)).andExpect(status().isCreated());

        for (String token : List.of(fixtures.customer().token(), fixtures.assessor().token())) {
            send(token, UUID.randomUUID(), body(worker.workerProfileId(), task.taskId(), null, null))
                    .andExpect(status().isForbidden());
            mvc.perform(get("/api/v1/evidence/" + id).header("Authorization", "Bearer " + token))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void adminCannotCapture() throws Exception {
        send(fixtures.admin().token(), UUID.randomUUID(),
                body(worker.workerProfileId(), task.taskId(), null, null))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Only workers and mentors can capture evidence"));
    }

    @Test
    void anonymousIs401() throws Exception {
        String url = "/api/v1/evidence/" + UUID.randomUUID();
        mvc.perform(put(url).contentType(MediaType.APPLICATION_JSON).content("{\"taskId\":1}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(url)).andExpect(status().isUnauthorized());
    }

    @Test
    void malformedIdIs400() throws Exception {
        mvc.perform(put("/api/v1/evidence/not-a-uuid")
                        .header("Authorization", "Bearer " + worker.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(body(null, task.taskId(), null, null))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid value for id"));
    }

    @Test
    void badRequestBodiesAre400() throws Exception {
        String token = worker.token();
        send(token, UUID.randomUUID(), body(null, null, null, null)).andExpect(status().isBadRequest());
        send(token, UUID.randomUUID(), body(null, task.taskId(), null, "x".repeat(501)))
                .andExpect(status().isBadRequest());
        send(token, UUID.randomUUID(), body(null, Long.MAX_VALUE, null, null))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Unknown task: " + Long.MAX_VALUE));
        send(token, UUID.randomUUID(), Map.of("taskId", task.taskId(), "deviceCapturedAt", "yesterday"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Malformed request body"));
    }

    @Test
    void deviceTimeIsStoredButServerTimeIsUsed() throws Exception {
        UUID id = UUID.randomUUID();
        Instant wrong = now.plus(Duration.ofDays(730));

        send(worker.token(), id, body(null, task.taskId(), wrong, null)).andExpect(status().isCreated());

        Evidence row = evidence.findById(id).orElseThrow();
        assertEquals(wrong, row.getDeviceCapturedAt());
        assertEquals(now, row.getServerReceivedAt());
    }

    @Test
    void capturerWorkerAndAdminCanRead() throws Exception {
        TestStaff mentor = fixtures.mentor(trade.tradeId());
        UUID id = UUID.randomUUID();
        send(mentor.token(), id, body(worker.workerProfileId(), task.taskId(), null, "Seen"))
                .andExpect(status().isCreated());

        for (String token : List.of(mentor.token(), worker.token(), fixtures.admin().token())) {
            mvc.perform(get("/api/v1/evidence/" + id).header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(id.toString()))
                    .andExpect(jsonPath("$.note").value("Seen"));
        }
    }

    @Test
    void othersCannotRead() throws Exception {
        UUID id = UUID.randomUUID();
        send(worker.token(), id, body(null, task.taskId(), null, null)).andExpect(status().isCreated());

        for (String token : List.of(fixtures.worker(null).token(), fixtures.mentor(trade.tradeId()).token())) {
            mvc.perform(get("/api/v1/evidence/" + id).header("Authorization", "Bearer " + token))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.message").value("You cannot view this evidence"));
        }
        mvc.perform(get("/api/v1/evidence/" + UUID.randomUUID())
                        .header("Authorization", "Bearer " + worker.token()))
                .andExpect(status().isNotFound());
    }

    @Test
    void idempotentPutOverRealHttp() {
        UUID id = UUID.randomUUID();
        Map<String, Object> body = body(null, task.taskId(), now, "Over HTTP");

        ResponseEntity<JsonNode> first = exchange(worker.token(), id, body);
        ResponseEntity<JsonNode> second = exchange(worker.token(), id, body);

        assertEquals(HttpStatus.CREATED, first.getStatusCode());
        assertEquals(HttpStatus.OK, second.getStatusCode());
        assertEquals(first.getBody(), second.getBody());
    }

    @Test
    void otherModulesCanLookUpProfilesAndTasks() {
        TestStaff mentor = fixtures.mentor(trade.tradeId());
        TestWorker supervised = fixtures.worker(mentor.mentorProfileId());
        WorkerRef ref = new WorkerRef(supervised.workerProfileId(), supervised.userId(),
                supervised.workerListingId(), mentor.mentorProfileId());

        assertEquals(ref, profiles.workerByUserId(supervised.userId()).orElseThrow());
        assertEquals(ref, profiles.workerByProfileId(supervised.workerProfileId()).orElseThrow());
        assertEquals(new MentorRef(mentor.mentorProfileId(), mentor.userId(), trade.tradeId()),
                profiles.mentorByUserId(mentor.userId()).orElseThrow());
        assertTrue(profiles.workerByUserId(mentor.userId()).isEmpty());
        assertTrue(profiles.mentorByUserId(supervised.userId()).isEmpty());
        assertTrue(profiles.workerByProfileId(Long.MAX_VALUE).isEmpty());

        assertEquals(new TaskInfo(task.taskId(), trade.tradeId(), task.code(), "Test task", "परीक्षण कार्य",
                3, false, null), catalogue.findTask(task.taskId()).orElseThrow());
        assertTrue(catalogue.findTask(Long.MAX_VALUE).isEmpty());
    }

    private static Map<String, Object> body(Long workerProfileId, Long taskId, Instant deviceCapturedAt,
                                            String note) {
        Map<String, Object> body = new java.util.HashMap<>();
        body.put("workerProfileId", workerProfileId);
        body.put("taskId", taskId);
        body.put("deviceCapturedAt", deviceCapturedAt == null ? null : deviceCapturedAt.toString());
        body.put("note", note);
        return body;
    }

    private ResultActions send(String token, UUID id, Map<String, Object> body) throws Exception {
        return mvc.perform(put("/api/v1/evidence/" + id)
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body)));
    }

    private ResponseEntity<JsonNode> exchange(String token, UUID id, Map<String, Object> body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        return http.exchange("/api/v1/evidence/" + id, HttpMethod.PUT, new HttpEntity<>(body, headers),
                JsonNode.class);
    }

    private long rows(UUID id) {
        return evidence.findAll().stream().filter(e -> e.getId().equals(id)).count();
    }

    private AuditEvent onlyAuditRow(UUID id) {
        List<AuditEvent> rows = events.findByEntityTypeAndEntityIdOrderByIdAsc("evidence", id.toString());
        assertEquals(1, rows.size());
        return rows.get(0);
    }
}
