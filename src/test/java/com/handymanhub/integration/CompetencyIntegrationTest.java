package com.handymanhub.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.evidence.EvidenceQueries;
import com.handymanhub.evidence.SubmittedEvidence;
import com.handymanhub.evidence.media.MediaStore;
import com.handymanhub.identity.ProfileDirectory;
import com.handymanhub.scoring.Competency;
import com.handymanhub.scoring.Level;
import com.handymanhub.scoring.TradeCompetency;
import com.handymanhub.support.ControllableSampler;
import com.handymanhub.support.EvidenceFlows;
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
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class CompetencyIntegrationTest extends AbstractIntegrationTest {

    private static final String CARD = "/api/v1/me/skill-card";
    private static final String DEVICE_TIME = "2001-02-03T04:05:06Z";

    @Autowired PilotFixtures fixtures;
    @Autowired MediaStore store;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired TestRestTemplate http;
    @Autowired ObjectMapper json;
    @Autowired MutableClock clock;
    @Autowired ControllableSampler sampler;
    @Autowired Competency competency;
    @Autowired EvidenceQueries evidenceQueries;
    @Autowired ProfileDirectory profiles;

    private Instant now;
    private TradeRef trade;
    private TaskRef task;
    private TestStaff mentor;
    private EvidenceFlows flows;

    @BeforeEach
    void setUp() {
        now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        clock.set(now);
        sampler.set(false);
        flows = new EvidenceFlows(mvc, json, store);
        trade = fixtures.trade();
        task = fixtures.task(trade.tradeId(), 3, false);
        mentor = fixtures.mentor(trade.tradeId());
    }

    @Test
    void workerSeesOwnSkillCard() throws Exception {
        TestWorker worker = fixtures.worker(null);
        assertEquals(0, card(worker).get("trades").size());
        for (int i = 0; i < 3; i++) {
            approved(worker, task, 5, 5);
        }
        TaskRef waiting = fixtures.task(trade.tradeId(), 2, true);
        submit(worker, waiting);
        TaskRef draftOnly = fixtures.task(trade.tradeId(), 1, false);
        flows.draft(worker.token(), null, draftOnly.taskId(), DEVICE_TIME);
        UUID withdrawn = approved(worker, task, 1, 5);
        jdbc.update("UPDATE evidence SET status = 'WITHDRAWN' WHERE id = ?", withdrawn.toString());

        JsonNode card = card(worker);

        assertEquals(List.of("formulaVersion", "biasModel", "experimental", "trades"), fieldNames(card));
        assertEquals("vci-2", card.get("formulaVersion").asText());
        assertEquals(1, card.get("trades").size());
        JsonNode t = card.get("trades").get(0);
        assertEquals(List.of("tradeCode", "nameEn", "nameHi", "level", "tradeScore", "safetyCapped",
                "evidenceCount", "tasks"), fieldNames(t));
        assertEquals(trade.code(), t.get("tradeCode").asText());
        assertEquals("Test trade", t.get("nameEn").asText());
        assertEquals("परीक्षण व्यवसाय", t.get("nameHi").asText());
        assertEquals("LEVEL_4", t.get("level").asText());
        assertEquals(10.0 / 11, t.get("tradeScore").asDouble(), 1e-9);
        assertFalse(t.get("safetyCapped").asBoolean());
        assertEquals(3, t.get("evidenceCount").asInt());
        Map<String, JsonNode> tasks = new HashMap<>();
        t.get("tasks").forEach(k -> tasks.put(k.get("code").asText(), k));
        assertEquals(2, tasks.size());
        JsonNode scored = tasks.get(task.code());
        assertEquals(List.of("code", "nameEn", "nameHi", "score", "nEff", "levelShown"), fieldNames(scored));
        assertEquals("Test task", scored.get("nameEn").asText());
        assertEquals("परीक्षण कार्य", scored.get("nameHi").asText());
        assertEquals(3.0, scored.get("nEff").asDouble(), 1e-9);
        assertTrue(scored.get("levelShown").asBoolean());
        JsonNode unrated = tasks.get(waiting.code());
        assertEquals(0.5, unrated.get("score").asDouble(), 1e-9);
        assertEquals(0.0, unrated.get("nEff").asDouble(), 1e-9);
        assertFalse(unrated.get("levelShown").asBoolean());

        ResponseEntity<JsonNode> real = exchange(worker.token(), CARD);
        assertEquals(HttpStatus.OK, real.getStatusCode());
        assertEquals("LEVEL_4", real.getBody().get("trades").get(0).get("level").asText());

        List<TradeCompetency> api = competency.forWorker(worker.workerProfileId());
        assertEquals(1, api.size());
        assertEquals(trade.tradeId(), api.get(0).tradeId());
        assertEquals(Level.LEVEL_4, api.get(0).level().level());
        assertEquals(3, api.get(0).evidenceCount());
    }

    @Test
    void skillCardIsMarkedExperimental() throws Exception {
        TestWorker worker = fixtures.worker(null);
        // Also with nothing scored yet.
        mvc.perform(get(CARD).header("Authorization", "Bearer " + worker.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.experimental").value(true));
        approved(worker, task, 5, 5);

        mvc.perform(get(CARD).header("Authorization", "Bearer " + worker.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.experimental").value(true));
        assertTrue(exchange(worker.token(), CARD).getBody().get("experimental").asBoolean());
    }

    @Test
    void competencyIsMarkedExperimental() throws Exception {
        TestWorker worker = fixtures.worker(null);
        approved(worker, task, 5, 5);

        for (String token : List.of(worker.token(), fixtures.admin().token())) {
            mvc.perform(get(competencyUrl(worker.workerListingId())).header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.experimental").value(true));
        }
    }

    @Test
    void explanationTermsReproduceTheScore() throws Exception {
        TestWorker worker = fixtures.worker(null);
        TestStaff second = fixtures.mentor(trade.tradeId());
        clock.set(now.minus(Duration.ofDays(400)));
        sampler.set(true);
        UUID old = submit(worker, task);
        assess(mentor, old, 5, 5);
        assess(second, old, 4, 3);
        sampler.set(false);
        clock.set(now.minus(Duration.ofDays(10)));
        UUID recent = approved(worker, task, 3, 4);
        clock.set(now);
        UUID fresh = approved(worker, task, 2, 2);

        JsonNode explained = explanation(worker.token(), worker).get("trades").get(0).get("tasks").get(0);

        JsonNode terms = explained.get("terms");
        assertEquals(List.of(old.toString(), recent.toString(), fresh.toString()),
                terms.findValuesAsText("evidenceId"));
        assertEquals(List.of("evidenceId", "ageDays", "recency", "confidence", "weight", "rating"),
                fieldNames(terms.get(0)));
        assertEquals(400.0, terms.get(0).get("ageDays").asDouble(), 1e-6);
        assertEquals(0.875, terms.get(0).get("rating").asDouble(), 1e-9);
        double sum = 0;
        double weighted = 0;
        double squares = 0;
        for (JsonNode term : terms) {
            double weight = term.get("weight").asDouble();
            assertEquals(3 * term.get("recency").asDouble() * term.get("confidence").asDouble(), weight, 1e-9);
            sum += weight;
            weighted += weight * term.get("rating").asDouble();
            squares += weight * weight;
        }
        assertEquals((weighted + 1) / (sum + 2), explained.get("score").asDouble(), 1e-9);
        assertEquals(sum * sum / squares, explained.get("nEff").asDouble(), 1e-9);
    }

    // On a single-rater item, corrected and raw ratings side by side would tell the
    // worker the mentor's leniency (spec 4.6), so only an admin gets the raw one.
    @Test
    void workerExplanationHasNoRawRating() throws Exception {
        TestWorker worker = fixtures.worker(null);
        approved(worker, task, 4, 5);

        String own = mvc.perform(get(competencyUrl(worker.workerListingId()))
                        .header("Authorization", "Bearer " + worker.token()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        String card = mvc.perform(get(CARD).header("Authorization", "Bearer " + worker.token()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        JsonNode adminTerm = explanation(fixtures.admin().token(), worker)
                .get("trades").get(0).get("tasks").get(0).get("terms").get(0);

        assertFalse(own.contains("rawRating"), own);
        assertFalse(card.contains("rawRating"), card);
        assertFalse(exchange(worker.token(), competencyUrl(worker.workerListingId())).getBody().toString()
                .contains("rawRating"));
        JsonNode ownTerm = json.readTree(own).get("trades").get(0).get("tasks").get(0).get("terms").get(0);
        assertEquals(List.of("evidenceId", "ageDays", "recency", "confidence", "weight", "rating"),
                fieldNames(ownTerm));
        assertEquals(List.of("evidenceId", "ageDays", "recency", "confidence", "weight", "rating", "rawRating"),
                fieldNames(adminTerm));
        assertEquals(0.75, adminTerm.get("rawRating").asDouble(), 1e-9);
        assertEquals(ownTerm.get("rating"), adminTerm.get("rating"));
    }

    @Test
    void deviceTimeDoesNotChangeTheScore() throws Exception {
        TestWorker worker = fixtures.worker(null);
        UUID past = flows.submit(worker.token(), null, task.taskId(), "2025-12-24T00:00:00Z");
        UUID future = flows.submit(worker.token(), null, task.taskId(), "2027-12-24T00:00:00Z");
        assess(mentor, past, 4, 4);
        assess(mentor, future, 4, 4);
        clock.set(now.plus(Duration.ofDays(30)));

        JsonNode terms = explanation(worker.token(), worker).get("trades").get(0)
                .get("tasks").get(0).get("terms");

        assertEquals(2, terms.size());
        for (String field : List.of("ageDays", "recency", "confidence", "weight", "rating")) {
            assertEquals(terms.get(0).get(field), terms.get(1).get(field), field);
        }
        assertEquals(30.0, terms.get(0).get("ageDays").asDouble(), 1e-9);
    }

    @Test
    void anonymousCompetencyIs401NotPublic() throws Exception {
        TestWorker worker = fixtures.worker(null);
        approved(worker, task, 5, 5);

        for (String url : List.of(competencyUrl(worker.workerListingId()), competencyUrl(Long.MAX_VALUE), CARD)) {
            mvc.perform(get(url)).andExpect(status().isUnauthorized());
            mvc.perform(head(url)).andExpect(status().isUnauthorized());
            ResponseEntity<String> real = http.getForEntity(url, String.class);
            assertEquals(HttpStatus.UNAUTHORIZED, real.getStatusCode());
            assertFalse(real.getBody().contains("formulaVersion"));
        }
    }

    @Test
    void assessorAndCustomerAre403() throws Exception {
        TestWorker worker = fixtures.worker(null);
        approved(worker, task, 5, 5);

        // Mentors too: the terms carry other raters' mean rating (spec 5.2 blindness).
        for (String token : List.of(fixtures.assessor().token(), fixtures.customer().token(), mentor.token())) {
            // An unknown listing too: the role is refused before anything is looked up.
            for (String url : List.of(competencyUrl(worker.workerListingId()), competencyUrl(Long.MAX_VALUE), CARD)) {
                mvc.perform(get(url).header("Authorization", "Bearer " + token)).andExpect(status().isForbidden());
                mvc.perform(head(url).header("Authorization", "Bearer " + token)).andExpect(status().isForbidden());
                assertEquals(HttpStatus.FORBIDDEN, exchange(token, url).getStatusCode());
            }
        }
        for (String token : List.of(mentor.token(), fixtures.admin().token())) {
            mvc.perform(get(CARD).header("Authorization", "Bearer " + token)).andExpect(status().isForbidden());
        }
    }

    // To a worker, another participant's listing answers exactly like an unknown
    // or unlinked one, so a worker cannot find out which listings are pilot ones.
    @Test
    void anotherWorkersListingAnswersAWorkerLikeAnUnknownId() throws Exception {
        TestWorker worker = fixtures.worker(null);
        approved(worker, task, 5, 5);
        TestWorker other = fixtures.worker(null);

        ResponseEntity<String> theirs = text(other.token(), competencyUrl(worker.workerListingId()));
        ResponseEntity<String> unknown = text(other.token(), competencyUrl(Long.MAX_VALUE));

        assertEquals(HttpStatus.NOT_FOUND, theirs.getStatusCode());
        assertEquals(sameShape(unknown, Long.MAX_VALUE), sameShape(theirs, worker.workerListingId()));
        mvc.perform(head(competencyUrl(worker.workerListingId())).header("Authorization", "Bearer " + other.token()))
                .andExpect(status().isNotFound());
    }

    private ResponseEntity<String> text(String token, String url) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return http.exchange(url, HttpMethod.GET, new HttpEntity<>(headers), String.class);
    }

    private static String sameShape(ResponseEntity<String> response, long id) {
        return response.getBody()
                .replaceAll("\"timestamp\":\"[^\"]*\"", "\"timestamp\":\"\"")
                .replace("id:" + id, "id:ID");
    }

    @Test
    void mentorsOfAnyTradeAre403() throws Exception {
        TestWorker worker = fixtures.worker(null);
        approved(worker, task, 5, 5);
        String url = competencyUrl(worker.workerListingId());
        TradeRef otherTrade = fixtures.trade();
        TestStaff otherMentor = fixtures.mentor(otherTrade.tradeId());
        // A draft in the mentor's trade is not submitted evidence.
        TaskRef otherTask = fixtures.task(otherTrade.tradeId(), 3, false);
        flows.draft(worker.token(), null, otherTask.taskId(), DEVICE_TIME);

        // Same trade, never assigned: still refused.
        TestStaff colleague = fixtures.mentor(trade.tradeId());

        for (String token : List.of(otherMentor.token(), colleague.token())) {
            mvc.perform(get(url).header("Authorization", "Bearer " + token)).andExpect(status().isForbidden());
            assertEquals(HttpStatus.FORBIDDEN, exchange(token, url).getStatusCode());
        }
    }

    @Test
    void ownWorkerAndAdminCanRead() throws Exception {
        TestWorker worker = fixtures.worker(null);
        approved(worker, task, 5, 5);
        String url = competencyUrl(worker.workerListingId());
        TestStaff admin = fixtures.admin();

        for (String token : List.of(worker.token(), admin.token())) {
            assertEquals(1, explanation(token, worker).get("trades").get(0).get("tasks").get(0).get("terms").size());
            assertEquals(HttpStatus.OK, exchange(token, url).getStatusCode());
            mvc.perform(get(competencyUrl(Long.MAX_VALUE)).header("Authorization", "Bearer " + token))
                    .andExpect(status().isNotFound());
        }
        assertEquals(HttpStatus.NOT_FOUND, exchange(admin.token(), competencyUrl(Long.MAX_VALUE)).getStatusCode());
    }

    @Test
    void submittedEvidenceAndListingLookupsForOtherModules() throws Exception {
        TestWorker worker = fixtures.worker(null);
        UUID submitted = submit(worker, task);
        flows.draft(worker.token(), null, task.taskId(), DEVICE_TIME);
        UUID withdrawn = submit(worker, task);
        jdbc.update("UPDATE evidence SET status = 'WITHDRAWN' WHERE id = ?", withdrawn.toString());

        assertEquals(List.of(new SubmittedEvidence(submitted, task.taskId(), now)),
                evidenceQueries.submittedEvidenceOf(worker.workerProfileId()));
        assertEquals(worker.workerProfileId(),
                profiles.workerByListingId(worker.workerListingId()).orElseThrow().workerProfileId());
        assertTrue(profiles.workerByListingId(Long.MAX_VALUE).isEmpty());
    }

    private UUID submit(TestWorker worker, TaskRef of) throws Exception {
        return flows.submit(worker.token(), null, of.taskId(), DEVICE_TIME);
    }

    /** Submitted and approved by this test's mentor. */
    private UUID approved(TestWorker worker, TaskRef of, int rating, int confidence) throws Exception {
        UUID id = submit(worker, of);
        assess(mentor, id, rating, confidence);
        return id;
    }

    private void assess(TestStaff by, UUID evidenceId, int rating, int confidence) throws Exception {
        flows.assess(by.token(), evidenceId,
                        Map.of("decision", "APPROVED", "rating", rating, "confidence", confidence))
                .andExpect(status().isCreated());
    }

    private static String competencyUrl(Long listingId) {
        return "/api/v1/workers/" + listingId + "/competency";
    }

    private JsonNode card(TestWorker worker) throws Exception {
        return fetch(worker.token(), CARD);
    }

    private JsonNode explanation(String token, TestWorker worker) throws Exception {
        return fetch(token, competencyUrl(worker.workerListingId()));
    }

    private JsonNode fetch(String token, String url) throws Exception {
        return json.readTree(mvc.perform(get(url).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private ResponseEntity<JsonNode> exchange(String token, String url) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return http.exchange(url, HttpMethod.GET, new HttpEntity<>(headers), JsonNode.class);
    }

    private static List<String> fieldNames(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }
}
