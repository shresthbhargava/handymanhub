package com.handymanhub.pilot;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.support.MutableClock;
import com.handymanhub.support.PilotFixtures;
import com.handymanhub.support.PilotFixtures.TestStaff;
import com.handymanhub.support.PilotFixtures.TestWorker;
import com.handymanhub.support.UnusedTime;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** PracticalTests.recordedBetween, for the weekly operations report. */
@AutoConfigureMockMvc
class PracticalTestsRecordedBetweenIntegrationTest extends AbstractIntegrationTest {

    @Autowired PilotFixtures fixtures;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired MutableClock clock;
    @Autowired PracticalTests practicalTests;

    @Test
    void recordedBetweenCountsByWhenTheResultWasRecordedNotWhenTheTestWasHeld() throws Exception {
        Instant start = UnusedTime.start();
        clock.set(start);
        Instant from = start.plus(Duration.ofDays(1));
        Instant to = start.plus(Duration.ofDays(8));
        Long taskId = fixtures.task(fixtures.trade().tradeId(), 3, false).taskId();
        TestStaff assessor = fixtures.assessor();
        TestWorker worker = fixtures.worker(null);

        recordAt(assessor, worker, taskId, from.minus(1, ChronoUnit.MICROS), start);
        recordAt(assessor, worker, taskId, from, start); // held before the window, recorded in it
        recordAt(assessor, worker, taskId, to.minus(1, ChronoUnit.MICROS), from.plus(Duration.ofDays(2)));
        recordAt(assessor, worker, taskId, to, from.plus(Duration.ofDays(3))); // held in it, recorded after

        assertEquals(2, practicalTests.recordedBetween(from, to));
    }

    private void recordAt(TestStaff assessor, TestWorker worker, Long taskId, Instant recordedAt,
                          Instant conductedAt) throws Exception {
        clock.set(recordedAt);
        mvc.perform(post("/api/v1/pilot/practical-tests")
                        .header("Authorization", "Bearer " + assessor.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("workerProfileId", worker.workerProfileId(),
                                "taskId", taskId, "listId", fixtures.listFor(taskId), "score", 70,
                                "conductedAt", conductedAt.toString()))))
                .andExpect(status().isCreated());
    }
}
