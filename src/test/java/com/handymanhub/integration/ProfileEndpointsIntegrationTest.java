package com.handymanhub.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.identity.User;
import com.handymanhub.identity.repository.UserRepository;
import com.handymanhub.support.PilotFixtures;
import com.handymanhub.support.PilotFixtures.TestStaff;
import com.handymanhub.support.PilotFixtures.TestWorker;
import com.handymanhub.support.PilotFixtures.TradeRef;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@AutoConfigureMockMvc
class ProfileEndpointsIntegrationTest extends AbstractIntegrationTest {

    private static final String PROFILE = "/api/v1/me/profile";
    private static final String WORKERS = "/api/v1/pilot/workers";
    private static final String MENTORS = "/api/v1/admin/mentors";

    @Autowired PilotFixtures fixtures;
    @Autowired MockMvc mvc;
    @Autowired TestRestTemplate http;
    @Autowired ObjectMapper json;
    @Autowired UserRepository users;

    @Test
    void workerProfileHasLanguageAndDistrict() throws Exception {
        TestWorker worker = fixtures.worker(null);

        JsonNode me = getJson(PROFILE, worker.token());

        assertEquals(List.of("userId", "role", "name", "workerProfileId", "preferredLanguage",
                "district", "mentorProfileId", "tradeId"), fieldNames(me));
        assertEquals(worker.userId(), me.get("userId").asLong());
        assertEquals("WORKER", me.get("role").asText());
        assertEquals("Test Worker", me.get("name").asText());
        assertEquals(worker.workerProfileId(), me.get("workerProfileId").asLong());
        assertEquals("hi", me.get("preferredLanguage").asText());
        assertEquals("Test District", me.get("district").asText());
        assertNulls(me, "mentorProfileId", "tradeId");
    }

    @Test
    void mentorProfileHasTrade() throws Exception {
        TradeRef trade = fixtures.trade();
        TestStaff mentor = fixtures.mentor(trade.tradeId());

        JsonNode me = getJson(PROFILE, mentor.token());

        assertEquals(mentor.userId(), me.get("userId").asLong());
        assertEquals("MENTOR", me.get("role").asText());
        assertEquals("Test Mentor", me.get("name").asText());
        assertEquals(mentor.mentorProfileId(), me.get("mentorProfileId").asLong());
        assertEquals(trade.tradeId(), me.get("tradeId").asLong());
        assertNulls(me, "workerProfileId", "preferredLanguage", "district");
    }

    @Test
    void adminProfileHasOnlyIdentity() throws Exception {
        TestStaff admin = fixtures.admin();

        JsonNode me = getJson(PROFILE, admin.token());

        assertEquals(admin.userId(), me.get("userId").asLong());
        assertEquals("ADMIN", me.get("role").asText());
        assertEquals("Test Admin", me.get("name").asText());
        assertNulls(me, "workerProfileId", "preferredLanguage", "district", "mentorProfileId", "tradeId");
    }

    @Test
    void pilotWorkersExcludesWithdrawnAndHasNoPhone() throws Exception {
        TestStaff admin = fixtures.admin();
        TestStaff mentor = fixtures.mentor(fixtures.trade().tradeId());
        TestStaff assessor = fixtures.assessor();
        String prefix = "Listed " + UUID.randomUUID() + " ";
        TestWorker second = fixtures.worker(null);
        rename(second.userId(), prefix + "B");
        TestWorker gone = fixtures.worker(null);
        rename(gone.userId(), prefix + "C");
        TestWorker first = fixtures.worker(mentor.mentorProfileId());
        rename(first.userId(), prefix + "A");
        mvc.perform(post("/api/v1/admin/workers/" + gone.workerProfileId() + "/consent-withdrawal")
                        .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isNoContent());

        for (TestStaff staff : List.of(admin, assessor, mentor)) {
            JsonNode all = getJson(WORKERS, staff.token());

            List<JsonNode> mine = only(all, row -> List.of(first.workerProfileId(), second.workerProfileId(),
                    gone.workerProfileId()).contains(row.get("workerProfileId").asLong()));
            assertEquals(List.of(first.workerProfileId(), second.workerProfileId()),
                    mine.stream().map(row -> row.get("workerProfileId").asLong()).toList());
            JsonNode row = mine.get(0);
            List<String> fields = new java.util.ArrayList<>(List.of(
                    "workerProfileId", "userId", "workerListingId", "name", "district", "supervisingMentorProfileId"));
            // The consent version is the admin's business only.
            if (staff == admin) fields.add("activeVersion");
            assertEquals(fields, fieldNames(row));
            assertEquals(first.userId(), row.get("userId").asLong());
            assertEquals(first.workerListingId(), row.get("workerListingId").asLong());
            assertEquals(prefix + "A", row.get("name").asText());
            assertEquals("Test District", row.get("district").asText());
            assertEquals(mentor.mentorProfileId(), row.get("supervisingMentorProfileId").asLong());
            assertTrue(mine.get(1).get("supervisingMentorProfileId").isNull());
            assertNull(all.findValue("phone"));
            assertTrue(!all.toString().contains(first.phone()));
        }
    }

    @Test
    void workerAndCustomerCannotListPilotWorkers() throws Exception {
        String worker = fixtures.worker(null).token();
        String customer = fixtures.customer().token();

        for (String token : List.of(worker, customer)) {
            mvc.perform(get(WORKERS).header("Authorization", "Bearer " + token))
                    .andExpect(status().isForbidden());
            // Spring serves HEAD from the GET handler, so it needs the same rule.
            mvc.perform(head(WORKERS).header("Authorization", "Bearer " + token))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void anonymousGets401() throws Exception {
        for (String path : List.of(PROFILE, WORKERS, MENTORS)) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
        }
    }

    @Test
    void onlyAdminListsMentors() throws Exception {
        TradeRef trade = fixtures.trade();
        String prefix = "Listed " + UUID.randomUUID() + " ";
        TestStaff second = fixtures.mentor(trade.tradeId());
        rename(second.userId(), prefix + "B");
        TestStaff first = fixtures.mentor(trade.tradeId());
        rename(first.userId(), prefix + "A");

        JsonNode all = getJson(MENTORS, fixtures.admin().token());

        List<JsonNode> mine = only(all, row -> row.get("name").asText().startsWith(prefix));
        assertEquals(List.of(first.mentorProfileId(), second.mentorProfileId()),
                mine.stream().map(row -> row.get("mentorProfileId").asLong()).toList());
        assertEquals(List.of("mentorProfileId", "userId", "name", "tradeId"), fieldNames(mine.get(0)));
        assertEquals(first.userId(), mine.get(0).get("userId").asLong());
        assertEquals(trade.tradeId(), mine.get(0).get("tradeId").asLong());

        for (String token : List.of(first.token(), fixtures.assessor().token(),
                fixtures.worker(null).token(), fixtures.customer().token())) {
            mvc.perform(get(MENTORS).header("Authorization", "Bearer " + token))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void profileOverRealHttp() throws Exception {
        TestWorker worker = fixtures.worker(null);
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(worker.token());

        ResponseEntity<String> response = http.exchange(PROFILE, HttpMethod.GET,
                new HttpEntity<>(headers), String.class);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(worker.workerProfileId(),
                json.readTree(response.getBody()).get("workerProfileId").asLong());
    }

    @Test
    void pilotWorkersOverRealHttp() throws Exception {
        TestWorker worker = fixtures.worker(null);

        JsonNode all = getOverHttp(WORKERS, fixtures.assessor().token());

        List<JsonNode> mine = only(all,
                row -> row.get("workerProfileId").asLong() == worker.workerProfileId());
        assertEquals(1, mine.size());
        JsonNode row = mine.get(0);
        assertEquals(List.of("workerProfileId", "userId", "workerListingId", "name", "district",
                "supervisingMentorProfileId"), fieldNames(row));
        assertEquals(worker.userId(), row.get("userId").asLong());
        assertEquals(worker.workerListingId(), row.get("workerListingId").asLong());
        assertEquals("Test Worker", row.get("name").asText());
        assertEquals("Test District", row.get("district").asText());
        assertTrue(row.get("supervisingMentorProfileId").isNull());
    }

    @Test
    void mentorsOverRealHttp() throws Exception {
        TradeRef trade = fixtures.trade();
        TestStaff mentor = fixtures.mentor(trade.tradeId());

        JsonNode all = getOverHttp(MENTORS, fixtures.admin().token());

        List<JsonNode> mine = only(all,
                row -> row.get("mentorProfileId").asLong() == mentor.mentorProfileId());
        assertEquals(1, mine.size());
        JsonNode row = mine.get(0);
        assertEquals(List.of("mentorProfileId", "userId", "name", "tradeId"), fieldNames(row));
        assertEquals(mentor.userId(), row.get("userId").asLong());
        assertEquals("Test Mentor", row.get("name").asText());
        assertEquals(trade.tradeId(), row.get("tradeId").asLong());
    }

    private JsonNode getOverHttp(String path, String token) throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        ResponseEntity<String> response = http.exchange(path, HttpMethod.GET,
                new HttpEntity<>(headers), String.class);
        assertEquals(HttpStatus.OK, response.getStatusCode());
        return json.readTree(response.getBody());
    }

    private void rename(Long userId, String name) {
        User user = users.findById(userId).orElseThrow();
        user.setName(name);
        users.save(user);
    }

    private JsonNode getJson(String path, String token) throws Exception {
        return json.readTree(mvc.perform(get(path).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    private static List<String> fieldNames(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

    private static List<JsonNode> only(JsonNode array, Predicate<JsonNode> wanted) {
        List<JsonNode> rows = new ArrayList<>();
        array.forEach(row -> {
            if (wanted.test(row)) {
                rows.add(row);
            }
        });
        return rows;
    }

    private static void assertNulls(JsonNode node, String... fields) {
        for (String field : fields) {
            assertTrue(node.get(field).isNull(), field + " should be null");
        }
    }
}
