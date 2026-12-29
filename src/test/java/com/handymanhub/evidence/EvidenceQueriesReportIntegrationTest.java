package com.handymanhub.evidence;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.evidence.media.MediaStore;
import com.handymanhub.support.ControllableSampler;
import com.handymanhub.support.EvidenceFlows;
import com.handymanhub.support.MutableClock;
import com.handymanhub.support.PilotFixtures;
import com.handymanhub.support.PilotFixtures.TaskRef;
import com.handymanhub.support.PilotFixtures.TestWorker;
import com.handymanhub.support.UnusedTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** The EvidenceQueries methods behind the weekly operations report and the collusion report. */
@AutoConfigureMockMvc
class EvidenceQueriesReportIntegrationTest extends AbstractIntegrationTest {

    private static final String DEVICE_TIME = "2001-02-03T04:05:06Z";

    @Autowired PilotFixtures fixtures;
    @Autowired MediaStore store;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired MutableClock clock;
    @Autowired ControllableSampler sampler;
    @Autowired EvidenceQueries queries;

    private Instant start;
    private TaskRef task;
    private TestWorker worker;

    @BeforeEach
    void setUp() {
        start = UnusedTime.start();
        clock.set(start);
        sampler.set(false);
        Long tradeId = fixtures.trade().tradeId();
        task = fixtures.task(tradeId, 3, false);
        fixtures.mentor(tradeId);
        worker = fixtures.worker(null);
    }

    @Test
    void submittedBetweenCountsSubmissionsInTheWindowWhateverTheirStatusNow() throws Exception {
        Instant from = start.plus(Duration.ofDays(1));
        Instant to = start.plus(Duration.ofDays(8));

        clock.set(from.minus(1, ChronoUnit.MICROS));
        submit();
        clock.set(from);
        submit();
        UUID withdrawnLater = submit();
        clock.set(to.minus(1, ChronoUnit.MICROS));
        submit();
        draft(); // never submitted
        clock.set(to);
        submit();
        jdbc.update("UPDATE evidence SET status = 'WITHDRAWN' WHERE id = ?", withdrawnLater.toString());

        assertEquals(3, queries.submittedBetween(from, to));
    }

    @Test
    void staleDraftsCountsDraftsReceivedBeforeTheCutOff() throws Exception {
        Instant cutOff = start.plus(Duration.ofDays(5));
        long before = queries.staleDrafts(cutOff);

        clock.set(cutOff.minus(1, ChronoUnit.MICROS));
        draft();
        clock.set(cutOff.minus(Duration.ofHours(2)));
        submit(); // received before the cut-off, but submitted
        clock.set(cutOff);
        draft();

        assertEquals(before + 1, queries.staleDrafts(cutOff));
    }

    // For the collusion report: each submitted item's worker, in one read.
    @Test
    void workerOfSubmittedMapsEachSubmittedItemToItsWorker() throws Exception {
        TestWorker other = fixtures.worker(null);
        UUID mine = submit();
        UUID theirs = flows().submit(other.token(), null, task.taskId(), DEVICE_TIME);
        UUID withdrawn = submit();
        UUID draft = draft();
        jdbc.update("UPDATE evidence SET status = 'WITHDRAWN' WHERE id = ?", withdrawn.toString());

        Map<UUID, Long> workers = queries.workerOfSubmitted();

        assertEquals(worker.workerProfileId(), workers.get(mine));
        assertEquals(other.workerProfileId(), workers.get(theirs));
        assertFalse(workers.containsKey(withdrawn));
        assertFalse(workers.containsKey(draft));
        assertEquals(Set.copyOf(queries.submittedEvidenceIds()), workers.keySet());
    }

    private UUID submit() throws Exception {
        return flows().submit(worker.token(), null, task.taskId(), DEVICE_TIME);
    }

    private UUID draft() throws Exception {
        return flows().draft(worker.token(), null, task.taskId(), DEVICE_TIME);
    }

    private EvidenceFlows flows() {
        return new EvidenceFlows(mvc, json, store);
    }
}
