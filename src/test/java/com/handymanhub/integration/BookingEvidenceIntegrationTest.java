package com.handymanhub.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.audit.repository.AuditEventRepository;
import com.handymanhub.evidence.media.MediaStore;
import com.handymanhub.evidence.model.EvidenceStatus;
import com.handymanhub.evidence.repository.EvidenceRepository;
import com.handymanhub.identity.repository.UserRepository;
import com.handymanhub.marketplace.model.Booking;
import com.handymanhub.marketplace.model.Contractor;
import com.handymanhub.marketplace.model.Skill;
import com.handymanhub.marketplace.repository.BookingRepository;
import com.handymanhub.marketplace.repository.ContractorRepository;
import com.handymanhub.marketplace.repository.CustomerRepository;
import com.handymanhub.marketplace.repository.SkillRepository;
import com.handymanhub.marketplace.repository.WorkerRepository;
import com.handymanhub.pilot.service.ConsentWithdrawalService;
import com.handymanhub.shared.ResourceNotFoundException;
import com.handymanhub.support.EvidenceFlows;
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
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Day 4 (spec 4.7): a completed booking becomes evidence. */
@AutoConfigureMockMvc
class BookingEvidenceIntegrationTest extends AbstractIntegrationTest {

    private static final String ATTACHABLE = "/api/v1/me/bookings/attachable";

    @Autowired PilotFixtures fixtures;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired MutableClock clock;
    @Autowired MediaStore store;
    @Autowired SkillRepository skills;
    @Autowired BookingRepository bookings;
    @Autowired CustomerRepository customers;
    @Autowired WorkerRepository workers;
    @Autowired ContractorRepository contractors;
    @Autowired EvidenceRepository evidence;
    @Autowired AuditEventRepository events;
    @Autowired UserRepository users;
    @Autowired ConsentWithdrawalService withdrawals;

    private Instant now;
    private TradeRef trade;
    private TaskRef task;
    private TestStaff admin;
    private TestWorker worker;
    private Long mappedSkill;

    private record Answer(int status, JsonNode body) {
        String message() {
            return body.path("message").asText();
        }
    }

    @BeforeEach
    void setUp() throws Exception {
        now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        clock.set(now);
        trade = fixtures.trade();
        task = fixtures.task(trade.tradeId(), 3, false);
        admin = fixtures.admin();
        worker = fixtures.worker(null);
        mappedSkill = skill();
        assertEquals(200, mapSkill(admin.token(), mappedSkill, trade.tradeId()).status());
    }

    // ── skill to trade ───────────────────────────────────────────

    @Test
    void anAdminMapsASkillToATradeAndUnmapsIt() throws Exception {
        Long skill = skill();

        Answer mapped = mapSkill(admin.token(), skill, trade.tradeId());

        assertEquals(200, mapped.status());
        assertEquals(trade.tradeId().longValue(), mapped.body().get("tradeId").asLong());
        Answer read = call(HttpMethod.GET, "/api/v1/skills/" + skill, admin.token(), null);
        assertEquals(trade.tradeId().longValue(), read.body().get("tradeId").asLong());

        assertEquals(200, mapSkill(admin.token(), skill, null).status());
        assertNull(skills.findById(skill).orElseThrow().getTradeId());
    }

    @Test
    void renamingASkillKeepsItsTrade() throws Exception {
        String name = "Renamed " + UUID.randomUUID();

        assertEquals(200, call(HttpMethod.PUT, "/api/v1/skills/" + mappedSkill, admin.token(),
                Map.of("name", name, "category", "Test")).status());

        assertEquals(trade.tradeId(), skills.findById(mappedSkill).orElseThrow().getTradeId());
    }

    @Test
    void anUnknownTradeIs400AndOnlyAnAdminMaps() throws Exception {
        assertEquals(400, mapSkill(admin.token(), mappedSkill, 999_999_999L).status());
        assertEquals(403, mapSkill(worker.token(), mappedSkill, trade.tradeId()).status());
        assertEquals(404, mapSkill(admin.token(), 999_999_999L, trade.tradeId()).status());
        assertEquals(trade.tradeId(), skills.findById(mappedSkill).orElseThrow().getTradeId());
    }

    // A body without the key, or with a misspelt one, must not unmap the skill.
    @Test
    void aPatchWithoutTheTradeIdKeyIs400AndKeepsTheTrade() throws Exception {
        for (Map<String, Object> body : List.of(Map.<String, Object>of(), Map.<String, Object>of("tradeid", 1))) {
            assertEquals(400, call(HttpMethod.PATCH, "/api/v1/skills/" + mappedSkill, admin.token(), body).status(),
                    body.toString());
        }
        assertEquals(trade.tradeId(), skills.findById(mappedSkill).orElseThrow().getTradeId());
    }

    // ── the attachable list ──────────────────────────────────────

    @Test
    void listsACompletedMappedBookingWithItsTradesTasks() throws Exception {
        long booking = completed(worker, mappedSkill, now.minus(Duration.ofDays(1)));

        Answer answer = attachable(worker.token());

        assertEquals(200, answer.status());
        assertEquals(1, answer.body().size(), answer.body().toString());
        JsonNode item = answer.body().get(0);
        assertEquals(booking, item.get("id").asLong());
        assertEquals(skills.findById(mappedSkill).orElseThrow().getName(), item.get("skillName").asText());
        assertEquals(bookings.findById(booking).orElseThrow().getScheduledDate().toString(),
                item.get("scheduledDate").asText());
        assertEquals(trade.tradeId().longValue(), item.get("trade").get("id").asLong());
        assertEquals("Test trade", item.get("trade").get("nameEn").asText());
        assertEquals(1, item.get("tasks").size());
        assertEquals(task.taskId().longValue(), item.get("tasks").get(0).get("id").asLong());
        assertEquals(trade.tradeId().longValue(), item.get("tasks").get(0).get("tradeId").asLong());
    }

    @Test
    void aBookingCompletedExactly30DaysAgoIsStillListed() throws Exception {
        long booking = completed(worker, mappedSkill, now.minus(Duration.ofDays(30)));

        assertEquals(List.of(booking), listedIds(worker));
    }

    @Test
    void anOldBookingIsNotListed() throws Exception {
        completed(worker, mappedSkill, now.minus(Duration.ofDays(30)).minusSeconds(1));

        assertEquals(List.of(), listedIds(worker));
    }

    @Test
    void aBookingOfAnUnmappedSkillIsNotListed() throws Exception {
        completed(worker, skill(), now);

        assertEquals(List.of(), listedIds(worker));
    }

    @Test
    void aContractorsBookingIsNotListed() throws Exception {
        contractorBooking();

        assertEquals(List.of(), listedIds(worker));
    }

    @Test
    void aBookingWithNoCompletionTimeIsNotListed() throws Exception {
        booking(worker, mappedSkill, Booking.Status.COMPLETED, null);

        assertEquals(List.of(), listedIds(worker));
    }

    @Test
    void anUnfinishedBookingIsNotListed() throws Exception {
        for (Booking.Status status : Booking.Status.values()) {
            if (status != Booking.Status.COMPLETED) {
                booking(worker, mappedSkill, status, now);
            }
        }

        assertEquals(List.of(), listedIds(worker));
    }

    @Test
    void aBookingWithSubmittedEvidenceIsNotListed() throws Exception {
        long booking = completed(worker, mappedSkill, now);
        UUID id = UUID.randomUUID();
        assertEquals(201, attach(worker, id, booking).status());
        submitPhoto(worker.token(), id);

        assertEquals(List.of(), listedIds(worker));
    }

    // A draft that never got submitted must not hold the job for ever: it is
    // offered again, and attaching replaces the draft.
    @Test
    void aBookingHeldByADraftIsStillListed() throws Exception {
        long booking = completed(worker, mappedSkill, now);
        assertEquals(201, attach(worker, UUID.randomUUID(), booking).status());

        assertEquals(List.of(booking), listedIds(worker));
    }

    @Test
    void anotherWorkersBookingIsNotListed() throws Exception {
        completed(fixtures.worker(null), mappedSkill, now);

        assertEquals(List.of(), listedIds(worker));
    }

    @Test
    void onlyAWorkerHasAnAttachableList() throws Exception {
        assertEquals(403, attachable(admin.token()).status());
        assertEquals(403, attachable(fixtures.mentor(trade.tradeId()).token()).status());
        assertEquals(401, call(HttpMethod.GET, ATTACHABLE, null, null).status());
    }

    // ── attaching ────────────────────────────────────────────────

    @Test
    void attachingStoresTheBookingAndThePermissionButAuditsNeither() throws Exception {
        long booking = withDistinctiveId(completed(worker, mappedSkill, now.minus(Duration.ofDays(2))));
        UUID id = UUID.randomUUID();

        Answer answer = attach(worker, id, booking);

        assertEquals(201, answer.status(), answer.body().toString());
        assertEquals(booking, evidence.findById(id).orElseThrow().getBookingId());
        assertEquals(now, jdbc.queryForObject(
                "SELECT customer_photo_permission_at FROM evidence WHERE id = ?",
                (row, n) -> row.getTimestamp(1).toInstant(), id.toString()));
        var audit = events.findByEntityTypeAndEntityIdOrderByIdAsc("evidence", id.toString());
        assertEquals(1, audit.size());
        assertEquals(Map.of("taskId", task.taskId().intValue(), "captureMode", "SELF", "fromBooking", true),
                json.readValue(audit.get(0).getDetailsJson(), Map.class));
        assertNoAuditRowNames(booking);
    }

    @Test
    void assistedCaptureWithABookingIs400() throws Exception {
        long booking = completed(worker, mappedSkill, now);
        Map<String, Object> body = body(booking, task.taskId(), true);
        body.put("workerProfileId", worker.workerProfileId());

        assertEquals(400, put(fixtures.mentor(trade.tradeId()).token(), UUID.randomUUID(), body).status());
    }

    @Test
    void anUnknownBookingIs404AndAnotherWorkersIs403() throws Exception {
        long theirs = completed(fixtures.worker(null), mappedSkill, now);
        UUID id = UUID.randomUUID();

        assertEquals(404, attach(worker, id, 999_999_999L).status());
        assertEquals(403, attach(worker, id, theirs).status());
        assertEquals(403, attach(worker, id, contractorBooking()).status());
        assertTrue(evidence.findById(id).isEmpty());
    }

    @Test
    void aBookingThatIsNotCompletedOrNotTimedOrTooOldIs409() throws Exception {
        List<Long> refused = List.of(
                booking(worker, mappedSkill, Booking.Status.IN_PROGRESS, now),
                booking(worker, mappedSkill, Booking.Status.COMPLETED, null),
                completed(worker, mappedSkill, now.minus(Duration.ofDays(30)).minusSeconds(1)));
        UUID id = UUID.randomUUID();

        for (Long booking : refused) {
            Answer answer = attach(worker, id, booking);
            assertEquals(409, answer.status());
            assertEquals("bookingTooOld", answer.message());
        }
        assertTrue(evidence.findById(id).isEmpty());
    }

    @Test
    void aBookingOfAnUnmappedSkillIs409() throws Exception {
        long booking = completed(worker, skill(), now);

        Answer answer = attach(worker, UUID.randomUUID(), booking);

        assertEquals(409, answer.status());
        assertEquals("bookingNotAttachable", answer.message());
    }

    @Test
    void aTaskOfAnotherTradeIs400() throws Exception {
        long booking = completed(worker, mappedSkill, now);
        TaskRef other = fixtures.task(fixtures.trade().tradeId(), 2, false);

        Answer answer = put(worker.token(), UUID.randomUUID(), body(booking, other.taskId(), true));

        assertEquals(400, answer.status());
    }

    @Test
    void withoutTheCustomersPermissionItIs400() throws Exception {
        long booking = completed(worker, mappedSkill, now);

        for (Boolean agreed : new Boolean[] {null, false}) {
            assertEquals(400, put(worker.token(), UUID.randomUUID(), body(booking, task.taskId(), agreed)).status());
        }
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM evidence WHERE booking_id = ?",
                Integer.class, booking));
    }

    // ── once per booking ─────────────────────────────────────────

    @Test
    void aSecondItemForABookingWithSubmittedEvidenceIs409() throws Exception {
        long booking = completed(worker, mappedSkill, now);
        UUID first = UUID.randomUUID();
        assertEquals(201, attach(worker, first, booking).status());
        submitPhoto(worker.token(), first);

        Answer second = attach(worker, UUID.randomUUID(), booking);

        assertEquals(409, second.status());
        assertEquals("bookingAlreadyHasEvidence", second.message());
        assertEquals(booking, evidence.findById(first).orElseThrow().getBookingId());
    }

    // ── a draft is replaced ──────────────────────────────────────

    @Test
    void aDraftHoldingTheBookingIsSuperseded() throws Exception {
        long booking = withDistinctiveId(completed(worker, mappedSkill, now));
        UUID first = UUID.randomUUID();
        assertEquals(201, attach(worker, first, booking).status());
        UUID second = UUID.randomUUID();

        assertEquals(201, attach(worker, second, booking).status());

        var old = evidence.findById(first).orElseThrow();
        assertEquals(EvidenceStatus.WITHDRAWN, old.getStatus());
        assertNull(old.getBookingId());
        assertNull(old.getCustomerPhotoPermissionAt());
        assertEquals(booking, evidence.findById(second).orElseThrow().getBookingId());
        var superseded = events.findByEntityTypeAndEntityIdOrderByIdAsc("evidence", first.toString()).stream()
                .filter(e -> e.getAction().equals("EVIDENCE_SUPERSEDED")).toList();
        assertEquals(1, superseded.size());
        assertEquals(Map.of("fromBooking", true), json.readValue(superseded.get(0).getDetailsJson(), Map.class));
        assertNoAuditRowNames(booking);
    }

    @Test
    void theSupersededItemCanNeitherBeReplayedNorSubmitted() throws Exception {
        long booking = completed(worker, mappedSkill, now);
        UUID first = UUID.randomUUID();
        assertEquals(201, attach(worker, first, booking).status());
        uploadPhoto(worker.token(), first);
        assertEquals(201, attach(worker, UUID.randomUUID(), booking).status());

        Answer replay = attach(worker, first, booking);
        assertEquals(409, replay.status());
        assertEquals("Evidence was withdrawn", replay.message());
        assertEquals(409, call(HttpMethod.POST, "/api/v1/evidence/" + first + "/submit", worker.token(), null)
                .status());
    }

    @Test
    void theSupersededItemsPhotosAreDeleted() throws Exception {
        long booking = completed(worker, mappedSkill, now);
        UUID first = UUID.randomUUID();
        assertEquals(201, attach(worker, first, booking).status());
        String key = uploadPhoto(worker.token(), first);
        assertNotNull(store.fetch(key));

        assertEquals(201, attach(worker, UUID.randomUUID(), booking).status());

        assertThrows(ResourceNotFoundException.class, () -> store.fetch(key));
    }

    // The new request is refused: the draft and its photos are left alone.
    @Test
    void aRefusedAttachSupersedesNothing() throws Exception {
        long booking = completed(worker, mappedSkill, now);
        UUID first = UUID.randomUUID();
        assertEquals(201, attach(worker, first, booking).status());
        String key = uploadPhoto(worker.token(), first);

        assertEquals(400, put(worker.token(), UUID.randomUUID(), body(booking, task.taskId(), false)).status());

        assertEquals(EvidenceStatus.DRAFT, evidence.findById(first).orElseThrow().getStatus());
        assertEquals(booking, evidence.findById(first).orElseThrow().getBookingId());
        assertNotNull(store.fetch(key));
    }

    // ── replays and races ────────────────────────────────────────

    @Test
    void aReplayThatChangesTheBookingOrThePermissionIs409() throws Exception {
        long booking = completed(worker, mappedSkill, now);
        long another = completed(worker, mappedSkill, now);
        UUID id = UUID.randomUUID();
        assertEquals(201, attach(worker, id, booking).status());

        for (Map<String, Object> changed : List.of(
                body(another, task.taskId(), true),
                body(null, task.taskId(), null),
                body(booking, task.taskId(), false))) {
            assertEquals(409, put(worker.token(), id, changed).status(), changed.toString());
        }
        assertEquals(booking, evidence.findById(id).orElseThrow().getBookingId());
    }

    @Test
    void aBookingAddedInAReplayIs409() throws Exception {
        long booking = completed(worker, mappedSkill, now);
        UUID id = UUID.randomUUID();
        assertEquals(201, put(worker.token(), id, body(null, task.taskId(), null)).status());

        assertEquals(409, attach(worker, id, booking).status());
    }

    @Test
    void aTrueReplayAfterTheWindowStillSucceeds() throws Exception {
        long booking = completed(worker, mappedSkill, now);
        UUID id = UUID.randomUUID();
        assertEquals(201, attach(worker, id, booking).status());
        clock.advance(Duration.ofDays(31));

        assertEquals(200, attach(worker, id, booking).status());
    }

    // Two phones, or one phone and a retry under another id, at the same moment:
    // they take turns, and the later draft replaces the earlier.
    @Test
    void twoAttachesToOneBookingAtOnceLeaveOneHoldingIt() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 10; round++) {
                long booking = completed(worker, mappedSkill, now);
                List<UUID> ids = List.of(UUID.randomUUID(), UUID.randomUUID());

                List<Answer> answers = race(pool, ids, booking);

                assertEquals(List.of(201, 201), answers.stream().map(Answer::status).toList(),
                        "round " + round + ": " + answers);
                assertEquals(1, jdbc.queryForObject(
                        "SELECT COUNT(*) FROM evidence WHERE booking_id = ? AND status <> 'WITHDRAWN'",
                        Integer.class, booking), "round " + round);
                assertEquals(1, ids.stream().filter(id -> evidence.findById(id).orElseThrow().getStatus()
                        == EvidenceStatus.WITHDRAWN).count(), "round " + round);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    // The same request twice at once (two tabs) is a repeat, not a second item.
    @Test
    void twoIdenticalAttachesAtOnceGiveOne201AndOne200() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 10; round++) {
                long booking = completed(worker, mappedSkill, now);
                UUID id = UUID.randomUUID();

                List<Answer> answers = race(pool, List.of(id, id), booking);

                assertEquals(List.of(200, 201), answers.stream().map(Answer::status).sorted().toList(),
                        "round " + round + ": " + answers);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    // The unique index is the last guard. A withdrawn row that still names a
    // booking passes the check but not the index: that must be a 409, because
    // the phone retries a 500 for ever.
    @Test
    void theUniqueIndexNeverSurfacesAsA500() throws Exception {
        long booking = completed(worker, mappedSkill, now);
        UUID first = UUID.randomUUID();
        assertEquals(201, attach(worker, first, booking).status());
        jdbc.update("UPDATE evidence SET status = 'WITHDRAWN' WHERE id = ?", first.toString());

        Answer answer = attach(worker, UUID.randomUUID(), booking);

        assertEquals(409, answer.status(), answer.body().toString());
        assertEquals("bookingAlreadyHasEvidence", answer.message());
    }

    // ── lifecycle and privacy ────────────────────────────────────

    @Test
    void withdrawalClearsTheBookingAndThePermissionTime() throws Exception {
        long booking = withDistinctiveId(completed(worker, mappedSkill, now));
        UUID id = UUID.randomUUID();
        assertEquals(201, attach(worker, id, booking).status());

        withdrawals.withdraw(users.findById(admin.userId()).orElseThrow(), worker.workerProfileId());

        assertNull(evidence.findById(id).orElseThrow().getBookingId());
        assertNull(evidence.findById(id).orElseThrow().getCustomerPhotoPermissionAt());
        assertNoAuditRowNames(booking);
    }

    @Test
    void theBookingNeverAppearsInDtosMentorViewsOrExports() throws Exception {
        TestStaff mentor = fixtures.mentor(trade.tradeId());
        TestWorker supervised = fixtures.worker(mentor.mentorProfileId());
        long booking = completed(supervised, mappedSkill, now);
        UUID id = UUID.randomUUID();
        Answer created = attach(supervised, id, booking);
        assertEquals(201, created.status());
        assertNoBooking(created.body().toString());
        submitPhoto(supervised.token(), id);

        for (String path : List.of("/api/v1/evidence/" + id, "/api/v1/me/evidence")) {
            Answer answer = call(HttpMethod.GET, path, supervised.token(), null);
            assertEquals(200, answer.status(), path);
            assertNoBooking(answer.body().toString());
        }
        Answer queue = call(HttpMethod.GET, "/api/v1/assessments/queue", mentor.token(), null);
        assertEquals(200, queue.status());
        assertTrue(queue.body().toString().contains(id.toString()), "the mentor sees the item");
        assertNoBooking(queue.body().toString());
        new EvidenceFlows(mvc, json, store).assess(mentor.token(), id,
                Map.of("decision", "APPROVED", "rating", 4, "confidence", 4));
        for (String export : List.of("competency", "ratings", "bias_model")) {
            MvcResult csv = mvc.perform(MockMvcRequestBuilders.get("/api/v1/pilot/export/" + export + ".csv")
                    .header("Authorization", "Bearer " + admin.token())).andReturn();
            assertEquals(200, csv.getResponse().getStatus(), export);
            assertNoBooking(csv.getResponse().getContentAsString());
        }
    }

    // ── the consent version ──────────────────────────────────────

    // A replay creates nothing, so it answers as before even once the worker's
    // version is no longer listed; anything new is refused.
    @Test
    void aReplayStillAnswers200AfterTheVersionStopsBeingListed() throws Exception {
        long booking = completed(worker, mappedSkill, now);
        UUID id = UUID.randomUUID();
        assertEquals(201, attach(worker, id, booking).status());
        assertEquals(1, jdbc.update("UPDATE consents SET version = 'consent-v0' WHERE worker_user_id = ?",
                worker.userId()));

        assertEquals(200, attach(worker, id, booking).status());
        Answer another = attach(worker, UUID.randomUUID(), booking);
        assertEquals(409, another.status());
        assertEquals("consentDoesNotCoverBookingPhotos", another.message());
        // The draft that holds the booking was not superseded.
        assertTrue(evidence.existsById(id));
    }

    // ── helpers ──────────────────────────────────────────────────

    private static void assertNoBooking(String body) {
        assertFalse(body.toLowerCase().contains("booking"), body);
    }

    private List<Answer> race(ExecutorService pool, List<UUID> ids, long booking) throws Exception {
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Answer>> results = new ArrayList<>();
        for (UUID id : ids) {
            results.add(pool.submit(() -> {
                go.await();
                return attach(worker, id, booking);
            }));
        }
        go.countDown();
        List<Answer> answers = new ArrayList<>();
        for (Future<Answer> result : results) {
            answers.add(result.get(30, TimeUnit.SECONDS));
        }
        return answers;
    }

    // Large and random, so that finding it in a text is no coincidence.
    private long withDistinctiveId(long booking) {
        long id = ThreadLocalRandom.current().nextLong(7_000_000_000L, 8_000_000_000L);
        assertEquals(1, jdbc.update("UPDATE bookings SET id = ? WHERE id = ?", id, booking));
        return id;
    }

    // The audit log outlives a withdrawal, so it must not lead back to the job.
    private void assertNoAuditRowNames(long booking) {
        for (String details : jdbc.queryForList(
                "SELECT details_json FROM audit_events WHERE details_json IS NOT NULL", String.class)) {
            assertFalse(details.contains("bookingId") || details.contains(Long.toString(booking)), details);
        }
    }

    private void submitPhoto(String token, UUID id) throws Exception {
        uploadPhoto(token, id);
        assertEquals(200, call(HttpMethod.POST, "/api/v1/evidence/" + id + "/submit", token, null).status());
    }

    /** The key the photo is stored under. */
    private String uploadPhoto(String token, UUID id) throws Exception {
        UUID mediaId = UUID.randomUUID();
        byte[] bytes = TestPhotos.jpeg(8, 8);
        assertEquals(201, call(HttpMethod.POST, "/api/v1/evidence/" + id + "/media-uploads", token,
                Map.of("mediaId", mediaId, "contentType", "image/jpeg", "bytes", bytes.length)).status());
        String key = "evidence/" + id + "/" + mediaId;
        store.put(key, bytes, "image/jpeg");
        return key;
    }

    private Long skill() {
        Skill skill = new Skill();
        skill.setName("Booking-evidence skill " + UUID.randomUUID());
        skill.setCategory("Test");
        return skills.save(skill).getId();
    }

    private Answer mapSkill(String token, Long skillId, Long tradeId) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("tradeId", tradeId);
        return call(HttpMethod.PATCH, "/api/v1/skills/" + skillId, token, body);
    }

    private long completed(TestWorker who, Long skillId, Instant at) {
        return booking(who, skillId, Booking.Status.COMPLETED, at);
    }

    private long booking(TestWorker who, Long skillId, Booking.Status status, Instant completedAt) {
        Booking booking = newBooking(skillId, status, completedAt);
        booking.setWorker(workers.findById(who.workerListingId()).orElseThrow());
        return bookings.save(booking).getId();
    }

    private long contractorBooking() {
        Booking booking = newBooking(mappedSkill, Booking.Status.COMPLETED, now);
        booking.setContractor(contractors.save(Contractor.builder()
                .name("Crew").phone("6" + String.format("%09d", ThreadLocalRandom.current().nextInt(1_000_000_000)))
                .verified(true).build()));
        return bookings.save(booking).getId();
    }

    private Booking newBooking(Long skillId, Booking.Status status, Instant completedAt) {
        Booking booking = Booking.builder()
                .customer(customers.findById(fixtures.customer().customerId()).orElseThrow())
                .skill(skills.findById(skillId).orElseThrow())
                .scheduledDate(LocalDate.now().minusDays(3))
                .status(status)
                .build();
        booking.setCompletedAt(completedAt);
        return booking;
    }

    private Answer attachable(String token) throws Exception {
        return call(HttpMethod.GET, ATTACHABLE, token, null);
    }

    private List<Long> listedIds(TestWorker who) throws Exception {
        Answer answer = attachable(who.token());
        assertEquals(200, answer.status(), answer.body().toString());
        List<Long> ids = new ArrayList<>();
        answer.body().forEach(item -> ids.add(item.get("id").asLong()));
        return ids;
    }

    private Map<String, Object> body(Long bookingId, Long taskId, Boolean agreed) {
        Map<String, Object> body = new HashMap<>();
        body.put("taskId", taskId);
        body.put("bookingId", bookingId);
        body.put("customerAgreedToPhotos", agreed);
        return body;
    }

    private Answer attach(TestWorker who, UUID id, long booking) throws Exception {
        return put(who.token(), id, body(booking, task.taskId(), true));
    }

    private Answer put(String token, UUID id, Map<String, Object> body) throws Exception {
        return call(HttpMethod.PUT, "/api/v1/evidence/" + id, token, body);
    }

    private Answer call(HttpMethod method, String path, String token, Object body) throws Exception {
        var request = MockMvcRequestBuilders.request(method, path);
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        var response = mvc.perform(request).andReturn().getResponse();
        String text = response.getContentAsString();
        return new Answer(response.getStatus(), text.isEmpty() ? json.nullNode() : json.readTree(text));
    }
}
