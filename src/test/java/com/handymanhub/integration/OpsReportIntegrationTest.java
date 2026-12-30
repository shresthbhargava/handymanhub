package com.handymanhub.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.evidence.media.MediaStore;
import com.handymanhub.identity.ConsentRegistry;
import com.handymanhub.scoring.BiasModelService;
import com.handymanhub.support.ControllableSampler;
import com.handymanhub.support.EvidenceFlows;
import com.handymanhub.support.MutableClock;
import com.handymanhub.support.PilotFixtures;
import com.handymanhub.support.PilotFixtures.TaskRef;
import com.handymanhub.support.PilotFixtures.TestStaff;
import com.handymanhub.support.PilotFixtures.TestWorker;
import com.handymanhub.support.UnusedTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The weekly operations report. Windowed counts are exact, because each test
 * works in a stretch of time no other test uses. Counts of the current state
 * (open, overdue, single-rater, stale drafts) cover the whole shared database,
 * so they are compared before and after the test adds its rows.
 */
@AutoConfigureMockMvc
class OpsReportIntegrationTest extends AbstractIntegrationTest {

    private static final String URL = "/api/v1/admin/ops-report";
    private static final String DEVICE_TIME = "2001-02-03T04:05:06Z";

    @Autowired PilotFixtures fixtures;
    @Autowired MediaStore store;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired MutableClock clock;
    @Autowired ControllableSampler sampler;
    @Autowired ConsentRegistry consents;
    @Autowired BiasModelService biasModels;

    private Instant now;
    private Instant from;
    private String adminToken;

    @BeforeEach
    void setUp() {
        Instant start = UnusedTime.start();
        now = start.plus(Duration.ofDays(10));
        from = now.minus(Duration.ofDays(7));
        clock.set(start);
        sampler.set(false);
        adminToken = fixtures.admin().token();
    }

    @Test
    void opsReportCountsTheWindow() throws Exception {
        Long tradeId = fixtures.trade().tradeId();
        TaskRef task = fixtures.task(tradeId, 3, false);
        TestStaff mentor = fixtures.mentor(tradeId);
        TestStaff assessor = fixtures.assessor();
        TestWorker worker = fixtures.worker(null);
        Long withdrawsBefore = fixtures.worker(null).userId();
        Long withdrawsInside = fixtures.worker(null).userId();
        TestWorker supervised = fixtures.worker(mentor.mentorProfileId());
        clock.set(now);
        JsonNode before = report(7);

        clock.set(from.minus(1, ChronoUnit.MICROS));
        approve(mentor, submit(worker, task));                  // submitted and assessed before the window
        recordPracticalTest(assessor, worker, task);
        consents.withdraw(withdrawsBefore);
        clock.set(from);
        UUID assessed = submit(worker, task);
        submit(worker, task);                                   // never assessed: overdue by now
        clock.set(from.plus(Duration.ofHours(1)));
        approve(mentor, assessed);
        clock.set(from.plus(Duration.ofDays(1)));
        recordPracticalTest(assessor, worker, task);
        consents.withdraw(withdrawsInside);
        clock.set(now.minus(Duration.ofHours(25)));
        draft(worker, task);                                    // a stale draft
        clock.set(now.minus(Duration.ofHours(1)));
        submit(worker, task);                                   // open, not yet due
        submit(supervised, task);                               // wants a second rater; there is none
        draft(worker, task);
        clock.set(now.plusNanos(999));                          // the report reads the clock to the µs

        JsonNode report = report(7);
        assertEquals(7, report.get("days").asInt());
        assertEquals(from, Instant.parse(report.get("from").asText()));
        assertEquals(now, Instant.parse(report.get("to").asText()));
        assertEquals(4, report.get("evidenceSubmitted").asLong());
        assertEquals(1, report.get("assessmentsRecorded").asLong());
        assertEquals(1, report.get("practicalTestsRecorded").asLong());
        assertEquals(1, report.get("consentWithdrawals").asLong());
        assertEquals(3, delta(before, report, "openAssignments"));
        assertEquals(1, delta(before, report, "overdueAssignments"));
        assertEquals(1, delta(before, report, "needsSecondRater"));
        assertFalse(report.has("singleRaterItems"));
        assertEquals(1, delta(before, report, "staleDrafts"));
        assertEquals(biasModels.current().label(), report.get("biasModel").asText());
        assertEquals(1, report.get("turnaround").get("assessments").asInt());
        assertEquals(1.0, report.get("turnaround").get("medianHours").asDouble(), 1e-9);

        assertEquals(report, read(mvc.perform(admin(get(URL))).andExpect(status().isOk())),
                "days defaults to 7");
    }

    // "none" before the first run; then always the latest run.
    @Test
    void biasModelNamesTheCurrentRunOrNone() throws Exception {
        clock.set(now);
        jdbc.update("DELETE FROM mentor_leniency");
        jdbc.update("DELETE FROM bias_model_runs");

        assertEquals("none", report(7).get("biasModel").asText());
        assertTrue(report(7).has("biasModelComputedAt"));
        assertTrue(report(7).get("biasModelComputedAt").isNull());
        assertTrue(csv(7).contains("\r\nbias_model,,,none\r\nbias_model_computed_at,,,\r\n"));

        JsonNode run = read(mvc.perform(admin(post("/api/v1/admin/bias-model/recompute")))
                .andExpect(status().isOk()));
        Long runId = run.get("runId").asLong();

        assertEquals("dev-shrink-1 run " + runId, report(7).get("biasModel").asText());
        assertEquals(Instant.parse(run.get("computedAt").asText()),
                Instant.parse(report(7).get("biasModelComputedAt").asText()));
        assertTrue(csv(7).contains("\r\nbias_model,,,dev-shrink-1 run " + runId + "\r\nbias_model_computed_at,,,"
                + Instant.parse(run.get("computedAt").asText()) + "\r\n"));

        // A later run, a day on: the report names it and its time, so a missed night shows.
        clock.set(now.plus(Duration.ofDays(1)));
        JsonNode nextRun = read(mvc.perform(admin(post("/api/v1/admin/bias-model/recompute")))
                .andExpect(status().isOk()));
        Long next = nextRun.get("runId").asLong();
        assertTrue(next > runId);
        JsonNode later = report(7);
        assertEquals("dev-shrink-1 run " + next, later.get("biasModel").asText());
        assertEquals(now.plus(Duration.ofDays(1)), Instant.parse(later.get("biasModelComputedAt").asText()));
    }

    private String csv(int days) throws Exception {
        return mvc.perform(admin(get(URL + ".csv").param("days", String.valueOf(days))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
    }

    @Test
    void medianTurnaroundPerMentorEvenAndOdd() throws Exception {
        Long tradeA = fixtures.trade().tradeId();
        Long tradeB = fixtures.trade().tradeId();
        TaskRef taskA = fixtures.task(tradeA, 3, false);
        TaskRef taskB = fixtures.task(tradeB, 3, false);
        TestStaff a = fixtures.mentor(tradeA);
        TestStaff b = fixtures.mentor(tradeB);
        rename(a, "Mentor A " + UUID.randomUUID());
        rename(b, "Mentor B " + UUID.randomUUID());
        TestWorker worker = fixtures.worker(null);
        Instant submitted = from.plus(Duration.ofHours(1));

        // A: 2 h and 5 h, an even count. A revision and an assessment before the
        // window are left out; either would change the median.
        UUID early = submitAt(worker, taskA, from.minus(Duration.ofHours(10)));
        assessAt(a, early, from.minus(Duration.ofHours(1)), null);
        UUID a1 = submitAt(worker, taskA, submitted);
        UUID a2 = submitAt(worker, taskA, submitted);
        long a1Id = assessAt(a, a1, submitted.plus(Duration.ofHours(2)), null);
        assessAt(a, a2, submitted.plus(Duration.ofHours(5)), null);
        assessAt(a, a1, submitted.plus(Duration.ofHours(100)), a1Id);
        // B: 1 h, 4 h and 10 h, an odd count.
        for (long hours : List.of(10L, 1L, 4L)) {
            UUID item = submitAt(worker, taskB, submitted);
            assessAt(b, item, submitted.plus(Duration.ofHours(hours)), null);
        }
        clock.set(now);

        JsonNode turnaround = report(7).get("turnaround");
        assertEquals(5, turnaround.get("assessments").asInt());
        assertEquals(4.0, turnaround.get("medianHours").asDouble(), 1e-9);
        JsonNode perMentor = turnaround.get("perMentor");
        assertEquals(2, perMentor.size());
        assertMentor(perMentor.get(0), a, 2, 3.5);
        assertMentor(perMentor.get(1), b, 3, 4.0);
    }

    // Each rater from their own assignment: not from the submission, nor the item's first assignment.
    @Test
    void turnaroundIsFromEachRatersOwnAssignedAt() throws Exception {
        Long tradeId = fixtures.trade().tradeId();
        TaskRef task = fixtures.task(tradeId, 3, false);
        TestStaff primary = fixtures.mentor(tradeId);
        TestStaff audit = fixtures.mentor(tradeId);
        sampler.set(true);
        Instant submitted = from.plus(Duration.ofHours(1));
        UUID item = submitAt(fixtures.worker(null), task, submitted);
        assertEquals(1, jdbc.update("UPDATE assessment_assignments SET assigned_at = ? "
                        + "WHERE evidence_id = ? AND mentor_profile_id = ? AND reason = 'AUDIT'",
                java.sql.Timestamp.from(submitted.plus(Duration.ofHours(3))), item.toString(),
                audit.mentorProfileId()));

        assessAt(primary, item, submitted.plus(Duration.ofHours(2)), null);
        assessAt(audit, item, submitted.plus(Duration.ofHours(4)), null);
        clock.set(now);

        JsonNode turnaround = report(7).get("turnaround");
        JsonNode perMentor = turnaround.get("perMentor");
        assertEquals(2, perMentor.size());
        assertEquals(primary.mentorProfileId(), perMentor.get(0).get("mentorProfileId").asLong());
        assertEquals(2.0, perMentor.get(0).get("medianHours").asDouble(), 1e-9);
        assertEquals(audit.mentorProfileId(), perMentor.get(1).get("mentorProfileId").asLong());
        assertEquals(1.0, perMentor.get(1).get("medianHours").asDouble(), 1e-9);
        assertEquals(1.5, turnaround.get("medianHours").asDouble(), 1e-9);
    }

    @Test
    void noAssessmentsGivesNullMedian() throws Exception {
        clock.set(now);
        JsonNode empty = report(7).get("turnaround");
        assertTrue(empty.get("medianHours").isNull(), empty.toString());
        assertEquals(0, empty.get("assessments").asInt());
        assertEquals(0, empty.get("perMentor").size());

        // Only a revision in the window: the mentor is listed, with no median.
        Long tradeId = fixtures.trade().tradeId();
        TaskRef task = fixtures.task(tradeId, 3, false);
        TestStaff mentor = fixtures.mentor(tradeId);
        UUID item = submitAt(fixtures.worker(null), task, from.minus(Duration.ofDays(1)));
        long first = assessAt(mentor, item, from.minus(Duration.ofHours(1)), null);
        assessAt(mentor, item, from.plus(Duration.ofHours(1)), first);
        clock.set(now);

        JsonNode revisedOnly = report(7).get("turnaround");
        assertTrue(revisedOnly.get("medianHours").isNull(), revisedOnly.toString());
        assertEquals(0, revisedOnly.get("assessments").asInt());
        assertEquals(1, revisedOnly.get("perMentor").size());
        JsonNode row = revisedOnly.get("perMentor").get(0);
        assertEquals(mentor.mentorProfileId(), row.get("mentorProfileId").asLong());
        assertEquals(0, row.get("assessments").asInt());
        assertTrue(row.get("medianHours").isNull(), row.toString());
    }

    @Test
    void staleDraftsAreCounted() throws Exception {
        Long tradeId = fixtures.trade().tradeId();
        TaskRef task = fixtures.task(tradeId, 3, false);
        fixtures.mentor(tradeId);
        TestWorker worker = fixtures.worker(null);
        clock.set(now);
        JsonNode before = report(7);
        Instant dayAgo = now.minus(Duration.ofHours(24));

        clock.set(dayAgo.minus(1, ChronoUnit.MICROS));
        draft(worker, task);                     // more than 24 h old
        clock.set(dayAgo);
        draft(worker, task);                     // exactly 24 h: not yet
        clock.set(now.minus(Duration.ofHours(1)));
        draft(worker, task);
        clock.set(now.minus(Duration.ofHours(30)));
        submit(worker, task);                    // old, but submitted
        clock.set(now);

        assertEquals(1, delta(before, report(7), "staleDrafts"));
    }

    @Test
    void daysOutOfRangeIs400() throws Exception {
        clock.set(now);
        for (String days : List.of("0", "-1", "91", "100000", "abc")) {
            mvc.perform(admin(get(URL).param("days", days))).andExpect(status().isBadRequest());
        }
        for (int days : List.of(1, 90)) {
            assertEquals(days, report(days).get("days").asInt());
        }
    }

    @Test
    void nonAdminIs403() throws Exception {
        Long tradeId = fixtures.trade().tradeId();
        for (String token : List.of(fixtures.mentor(tradeId).token(), fixtures.assessor().token(),
                fixtures.worker(null).token(), fixtures.customer().token())) {
            mvc.perform(get(URL).header("Authorization", "Bearer " + token)).andExpect(status().isForbidden());
        }
        mvc.perform(get(URL)).andExpect(status().isUnauthorized());
    }

    @Test
    void csvHasTheReportsFiguresOneRowEach() throws Exception {
        Long tradeId = fixtures.trade().tradeId();
        TaskRef task = fixtures.task(tradeId, 3, false);
        TestStaff mentor = fixtures.mentor(tradeId);
        TestStaff idle = fixtures.mentor(fixtures.trade().tradeId());
        rename(mentor, "=Mentor, \"C\"\nline two");
        UUID item = submitAt(fixtures.worker(null), task, from.plus(Duration.ofHours(1)));
        assessAt(mentor, item, from.plus(Duration.ofHours(4)), null);
        clock.set(now);
        JsonNode report = report(14);

        var response = mvc.perform(admin(get(URL + ".csv").param("days", "14")))
                .andExpect(status().isOk())
                .andReturn().getResponse();
        assertEquals("text/csv; charset=UTF-8", response.getContentType());
        assertEquals("attachment; filename=\"ops-report.csv\"", response.getHeader("Content-Disposition"));
        String csv = response.getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        String mentorId = String.valueOf(mentor.mentorProfileId());
        assertEquals(String.join("\r\n",
                "metric,mentor_profile_id,mentor_name,value",
                "days,,,14",
                "from,,," + report.get("from").asText(),
                "to,,," + report.get("to").asText(),
                "evidence_submitted,,,1",
                "assessments_recorded,,,1",
                "open_assignments,,," + report.get("openAssignments").asLong(),
                "overdue_assignments,,," + report.get("overdueAssignments").asLong(),
                "needs_second_rater,,," + report.get("needsSecondRater").asLong(),
                "stale_drafts,,," + report.get("staleDrafts").asLong(),
                "practical_tests_recorded,,,0",
                "consent_withdrawals,,,0",
                "bias_model,,," + report.get("biasModel").asText(),
                "bias_model_computed_at,,," + (report.get("biasModelComputedAt").isNull() ? ""
                        : Instant.parse(report.get("biasModelComputedAt").asText()).toString()),
                "turnaround_assessments,,,1",
                "turnaround_median_hours,,,3.000000",
                "mentor_turnaround_assessments," + mentorId + ",\"'=Mentor, \"\"C\"\"\nline two\",1",
                "mentor_turnaround_median_hours," + mentorId + ",\"'=Mentor, \"\"C\"\"\nline two\",3.000000",
                ""), csv);
        assertFalse(csv.contains("," + idle.mentorProfileId() + ","), "a mentor with nothing in the window");

        mvc.perform(admin(get(URL + ".csv").param("days", "91"))).andExpect(status().isBadRequest());
        mvc.perform(get(URL + ".csv").header("Authorization", "Bearer " + mentor.token()))
                .andExpect(status().isForbidden());
    }

    @Test
    void csvLeavesAMissingMedianEmpty() throws Exception {
        clock.set(now);
        String csv = mvc.perform(admin(get(URL + ".csv"))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(csv.contains("\r\nturnaround_median_hours,,,\r\n"), csv);
        assertTrue(csv.contains("\r\ndays,,,7\r\n"), csv);
    }

    private void rename(TestStaff mentor, String name) {
        jdbc.update("UPDATE users SET name = ? WHERE id = ?", name, mentor.userId());
    }

    private void assertMentor(JsonNode row, TestStaff mentor, int assessments, double median) {
        assertEquals(mentor.mentorProfileId(), row.get("mentorProfileId").asLong());
        assertEquals(jdbc.queryForObject("SELECT name FROM users WHERE id = ?", String.class, mentor.userId()),
                row.get("mentorName").asText());
        assertEquals(assessments, row.get("assessments").asInt());
        assertEquals(median, row.get("medianHours").asDouble(), 1e-9);
    }

    private static long delta(JsonNode before, JsonNode after, String field) {
        return after.get(field).asLong() - before.get(field).asLong();
    }

    private JsonNode report(int days) throws Exception {
        return read(mvc.perform(admin(get(URL).param("days", String.valueOf(days)))).andExpect(status().isOk()));
    }

    private MockHttpServletRequestBuilder admin(MockHttpServletRequestBuilder request) {
        return request.header("Authorization", "Bearer " + adminToken);
    }

    private JsonNode read(org.springframework.test.web.servlet.ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private UUID submitAt(TestWorker worker, TaskRef task, Instant at) throws Exception {
        clock.set(at);
        return submit(worker, task);
    }

    private UUID submit(TestWorker worker, TaskRef task) throws Exception {
        return flows().submit(worker.token(), null, task.taskId(), DEVICE_TIME);
    }

    private void draft(TestWorker worker, TaskRef task) throws Exception {
        flows().draft(worker.token(), null, task.taskId(), DEVICE_TIME);
    }

    private void approve(TestStaff mentor, UUID evidenceId) throws Exception {
        assess(mentor, evidenceId, null);
    }

    private long assessAt(TestStaff mentor, UUID evidenceId, Instant at, Long supersedesId) throws Exception {
        clock.set(at);
        return assess(mentor, evidenceId, supersedesId);
    }

    private long assess(TestStaff mentor, UUID evidenceId, Long supersedesId) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("decision", "APPROVED");
        body.put("rating", 4);
        body.put("confidence", 3);
        body.put("supersedesId", supersedesId);
        return read(flows().assess(mentor.token(), evidenceId, body).andExpect(status().isCreated()))
                .get("id").asLong();
    }

    private void recordPracticalTest(TestStaff assessor, TestWorker worker, TaskRef task) throws Exception {
        mvc.perform(post("/api/v1/pilot/practical-tests")
                        .header("Authorization", "Bearer " + assessor.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("workerProfileId", worker.workerProfileId(),
                                "taskId", task.taskId(), "listId", fixtures.listFor(task.taskId()), "score", 70,
                                "conductedAt", clock.instant().minusSeconds(60).toString()))))
                .andExpect(status().isCreated());
    }

    private EvidenceFlows flows() {
        return new EvidenceFlows(mvc, json, store);
    }
}
