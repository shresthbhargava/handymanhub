package com.handymanhub.pilot;

import com.handymanhub.pilot.model.PracticalTest;
import com.handymanhub.pilot.repository.PracticalTestRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

/**
 * Practical test results for the pilot's export. The assessors are blind to the
 * VCI and the VCI to them, so no access check here lets a worker, mentor or
 * customer see one: never put these in anything they can read.
 */
@Service
@Transactional(readOnly = true)
public class PracticalTests {

    private final PracticalTestRepository tests;

    public PracticalTests(PracticalTestRepository tests) {
        this.tests = tests;
    }

    /**
     * Worker profile id → task id → the result with the latest conductedAt (of
     * equal ones, the last recorded). Workers never tested are absent.
     */
    public Map<Long, Map<Long, PracticalTestResult>> latestFor(Collection<Long> workerProfileIds) {
        Map<Long, Map<Long, PracticalTestResult>> latest = new HashMap<>();
        for (PracticalTest test : tests.findByWorkerProfileIdInOrderByConductedAtAscIdAsc(workerProfileIds)) {
            latest.computeIfAbsent(test.getWorkerProfileId(), id -> new HashMap<>())
                    .put(test.getTaskId(), new PracticalTestResult(test.getScore(), test.getConductedAt()));
        }
        return latest;
    }

    /**
     * How many results were recorded (created_at, not conducted_at) from
     * {@code from} (inclusive) to {@code to} (exclusive).
     */
    public long recordedBetween(Instant from, Instant to) {
        return tests.countByCreatedAtGreaterThanEqualAndCreatedAtLessThan(from, to);
    }
}
