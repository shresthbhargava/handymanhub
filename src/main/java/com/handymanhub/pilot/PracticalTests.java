package com.handymanhub.pilot;

import com.handymanhub.pilot.model.PracticalTest;
import com.handymanhub.pilot.model.PracticalTestList;
import com.handymanhub.pilot.repository.PracticalTestListRepository;
import com.handymanhub.pilot.repository.PracticalTestRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Practical test results for the pilot's export. The assessors are blind to the
 * VCI and the VCI to them, so no access check here lets a worker, mentor or
 * customer see one: never put these in anything they can read.
 */
@Service
@Transactional(readOnly = true)
public class PracticalTests {

    private final PracticalTestRepository tests;
    private final PracticalTestListRepository lists;

    public PracticalTests(PracticalTestRepository tests, PracticalTestListRepository lists) {
        this.tests = tests;
        this.lists = lists;
    }

    /**
     * Worker profile id → task id → the result with the latest conductedAt (of
     * equal ones, the last recorded), with its own list's version. Workers never
     * tested are absent.
     */
    public Map<Long, Map<Long, PracticalTestResult>> latestFor(Collection<Long> workerProfileIds) {
        List<PracticalTest> found = tests.findByWorkerProfileIdInOrderByConductedAtAscIdAsc(workerProfileIds);
        // Each row's own list: a test recorded under version 1 says 1 after version 2 is frozen.
        Map<Long, Integer> versions = lists.findAllById(found.stream().map(PracticalTest::getListId)
                        .filter(Objects::nonNull).collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(PracticalTestList::getId, PracticalTestList::getVersion));
        Map<Long, Map<Long, PracticalTestResult>> latest = new HashMap<>();
        for (PracticalTest test : found) {
            latest.computeIfAbsent(test.getWorkerProfileId(), id -> new HashMap<>())
                    .put(test.getTaskId(), new PracticalTestResult(test.getScore(), test.getConductedAt(),
                            test.getListId() == null ? null : versions.get(test.getListId())));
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
