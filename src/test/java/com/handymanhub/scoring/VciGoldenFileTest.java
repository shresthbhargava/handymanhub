package com.handymanhub.scoring;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.assessment.Decision;
import com.handymanhub.assessment.EvidenceRatings;
import com.handymanhub.assessment.RaterAssessment;
import com.handymanhub.catalogue.TaskInfo;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/*
 * The expected values in scoring/golden-vci2.json were worked out by hand, below,
 * from spec 4.5. They are never to be regenerated from the implementation: if this
 * test fails, the formula has changed.
 *
 * Task: difficulty d = 3. now = 2026-12-24T00:00:00Z. H = 365, k = 2, prior = 0.5.
 *   recency = 0.5^(age/365), rating = (mean r - 1)/4, confidence = mean c / 5,
 *   weight w = d * recency * confidence.
 *
 * item  age  ratings (r, c)    recency  confidence     weight              rating
 *  1      0  (5,5) and (4,3)   1        (5+3)/2/5=0.8  3*1*0.8   = 2.4     (4.5-1)/4 = 0.875
 *  2    365  (5,5)             0.5      5/5 = 1        3*0.5*1   = 1.5     (5-1)/4   = 1
 *  3      0  (4,4)             1        4/5 = 0.8      3*1*0.8   = 2.4     (4-1)/4   = 0.75
 *  4      0  (4,4)             1        0.8            2.4                 0.75
 *
 * sum w   = 2.4 + 1.5 + 2.4 + 2.4 = 8.7
 * sum w^2 = 3 * 5.76 + 2.25       = 19.53
 * sum w*r = 2.4*0.875 + 1.5*1 + 2.4*0.75 + 2.4*0.75 = 2.1 + 1.5 + 1.8 + 1.8 = 7.2
 * score   = (7.2 + 2*0.5) / (8.7 + 2) = 8.2 / 10.7 = 82/107 = 0.766355 (6 dp)
 * nEff    = 8.7^2 / 19.53 = 75.69 / 19.53 = 3.875576 (6 dp), >= 3 so the level is shown
 *
 * Trade: one task shown, so tradeScore = 3*0.766355/3 = 0.766355, in [0.70, 0.85)
 * = LEVEL_3; the task is not safety-critical, so no cap.
 *
 * The brief's example, one fresh item rated 5 with confidence 5 on difficulty 3:
 * w = 3*1*1 = 3, r = 1, score = (3*1 + 1) / (3 + 2) = 4/5 = 0.80.
 */
class VciGoldenFileTest {

    private static final double TOLERANCE = 1e-6;

    @Test
    void matchesTheGoldenFile() throws IOException {
        JsonNode golden;
        try (InputStream in = getClass().getResourceAsStream("/scoring/golden-vci2.json")) {
            golden = new ObjectMapper().readTree(in);
        }
        JsonNode taskNode = golden.get("task");
        TaskInfo task = new TaskInfo(1L, 1L, "GOLDEN", "Golden", "गोल्डन",
                taskNode.get("difficulty").asInt(), taskNode.get("safetyCritical").asBoolean(), null);
        List<EvidenceInput> inputs = new ArrayList<>();
        for (JsonNode item : golden.get("items")) {
            Instant submittedAt = Instant.parse(item.get("submittedAt").asText());
            List<RaterAssessment> raters = new ArrayList<>();
            for (JsonNode r : item.get("ratings")) {
                raters.add(new RaterAssessment((long) raters.size() + 1, Decision.valueOf(r.get("decision").asText()),
                        r.get("rating").asInt(), r.get("confidence").asInt(), submittedAt));
            }
            inputs.add(new EvidenceInput(UUID.fromString(item.get("evidenceId").asText()), submittedAt,
                    new EvidenceRatings(item.get("assignedRaters").asInt(), raters)));
        }

        TaskScore score = VciCalculator.scoreTask(task, inputs, Instant.parse(golden.get("now").asText()));
        TradeLevel trade = VciCalculator.tradeLevel(List.of(score));

        JsonNode expected = golden.get("expected");
        assertEquals(expected.get("score").asDouble(), score.score(), TOLERANCE);
        assertEquals(expected.get("nEff").asDouble(), score.nEff(), TOLERANCE);
        assertEquals(expected.get("countedEvidence").asInt(), score.countedEvidence());
        assertEquals(expected.get("levelShown").asBoolean(), score.levelShown());
        assertEquals(expected.get("terms").size(), score.terms().size());
        for (int i = 0; i < score.terms().size(); i++) {
            JsonNode want = expected.get("terms").get(i);
            EvidenceTerm got = score.terms().get(i);
            assertEquals(inputs.get(i).evidenceId(), got.evidenceId());
            assertEquals(want.get("ageDays").asDouble(), got.ageDays(), TOLERANCE);
            assertEquals(want.get("recency").asDouble(), got.recency(), TOLERANCE);
            assertEquals(want.get("confidence").asDouble(), got.confidence(), TOLERANCE);
            assertEquals(want.get("weight").asDouble(), got.weight(), TOLERANCE);
            assertEquals(want.get("rating").asDouble(), got.rating(), TOLERANCE);
        }
        assertEquals(expected.get("tradeScore").asDouble(), trade.tradeScore(), TOLERANCE);
        assertEquals(Level.valueOf(expected.get("level").asText()), trade.level());
        assertEquals(expected.get("safetyCapped").asBoolean(), trade.safetyCapped());

        // With no bias model the score is the same, to the bit (spec 4.6 changes nothing yet).
        TaskScore uncorrected = VciCalculator.scoreTask(task, inputs, Instant.parse(golden.get("now").asText()),
                BiasModel.EMPTY);
        assertEquals(score.score(), uncorrected.score());
        assertEquals(score.nEff(), uncorrected.nEff());
        assertEquals(score.terms(), uncorrected.terms());
    }
}
