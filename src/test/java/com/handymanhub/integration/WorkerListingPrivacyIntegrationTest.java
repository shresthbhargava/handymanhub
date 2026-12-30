package com.handymanhub.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.marketplace.model.Skill;
import com.handymanhub.marketplace.repository.SkillRepository;
import com.handymanhub.marketplace.service.ContractorService;
import com.handymanhub.marketplace.service.WorkerService;
import com.handymanhub.marketplace.service.WorkerSkillService;
import com.handymanhub.support.PilotFixtures;
import com.handymanhub.support.PilotFixtures.TestWorker;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.junit.jupiter.api.Assertions.*;

/**
 * What the public worker endpoints give away: no phone numbers, no sign of who
 * withdrew, and nothing of a pilot participant's listing (one a worker profile
 * links to), which answers a non-admin exactly like an unknown id.
 */
class WorkerListingPrivacyIntegrationTest extends AbstractIntegrationTest {

    @Autowired PilotFixtures fixtures;
    @Autowired WorkerService workerService;
    @Autowired ContractorService contractorService;
    @Autowired TestRestTemplate http;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired WorkerSkillService workerSkillService;
    @Autowired SkillRepository skillRepository;

    @Test
    void onlyAnAdminSeesAListingsPhone() throws Exception {
        String phone = "8" + digits(9);
        String pincode = digits(6);
        Long contractorId = contractorService.create("Contractor", "7" + digits(9), null, "110001", "Co").getId();
        Long id = workerService.create("Listed Worker", phone, pincode, new BigDecimal("500"), contractorId).getId();
        List<String> urls = List.of("/api/v1/workers?pincode=" + pincode,
                "/api/v1/workers/" + id,
                "/api/v1/workers/available?pincode=" + pincode,
                "/api/v1/workers/contractor/" + contractorId);

        List<String> others = new ArrayList<>();
        others.add(null);
        others.add(fixtures.customer().token());
        others.add(fixtures.worker(null).token());
        others.add(fixtures.mentor(fixtures.trade().tradeId()).token());
        others.add(fixtures.assessor().token());
        String admin = fixtures.admin().token();

        for (String url : urls) {
            for (String token : others) {
                ResponseEntity<String> response = read(url, token);
                assertEquals(HttpStatus.OK, response.getStatusCode(), url);
                JsonNode listing = listing(response);
                assertEquals(id, listing.get("id").asLong(), url);
                assertTrue(listing.get("phone").isNull(), url);
                assertFalse(response.getBody().contains(phone), url);
            }
            assertEquals(phone, listing(read(url, admin)).get("phone").asText(), url);
        }
    }

    @Test
    void anUnknownListingAnswersLikeAWithdrawnOne() {
        Long withdrawn = workerService.create("Gone Worker", "8" + digits(9), null, new BigDecimal("500"), null)
                .getId();
        jdbc.update("UPDATE workers SET withdrawn_at = CURRENT_TIMESTAMP WHERE id = ?", withdrawn);
        long unknown = 999_999_999L;

        for (String url : List.of("/api/v1/workers/%d", "/api/v1/workers/%d/skills",
                "/api/v1/workers/%d/rating", "/api/v1/reviews/worker/%d")) {
            ResponseEntity<String> gone = read(url.formatted(withdrawn), null);
            ResponseEntity<String> never = read(url.formatted(unknown), null);

            assertEquals(HttpStatus.NOT_FOUND, gone.getStatusCode(), url);
            assertEquals(HttpStatus.NOT_FOUND, never.getStatusCode(), url);
            // Identical but for the time and the id the caller itself sent.
            assertEquals(comparable(gone, withdrawn), comparable(never, unknown), url);
        }
    }

    // ── pilot participants' listings ─────────────────────────────

    /** A public listing and a pilot participant's, alike in everything a list filters on. */
    private record Market(String pincode, Long contractorId, Long skillId, Long publicId, TestWorker pilot) {
        Long pilotId() {
            return pilot.workerListingId();
        }

        List<String> lists() {
            return List.of("/api/v1/workers?size=2000&pincode=" + pincode,
                    "/api/v1/workers/available?size=2000&pincode=" + pincode,
                    "/api/v1/workers/contractor/" + contractorId + "?size=2000",
                    "/api/v1/workers/search?skillId=" + skillId + "&pincode=" + pincode);
        }
    }

    private Market market() {
        String pincode = digits(6);
        Long contractorId = contractorService.create("Contractor", "7" + digits(9), null, pincode, "Co").getId();
        Skill skill = new Skill();
        skill.setName("Pilot skill " + UUID.randomUUID());
        skill.setCategory("Test");
        Long skillId = skillRepository.save(skill).getId();

        Long publicId = workerService.create("Public Worker", "8" + digits(9), pincode, new BigDecimal("500"),
                contractorId).getId();
        TestWorker pilot = fixtures.worker(null);
        workerService.update(pilot.workerListingId(), "Pilot Worker", pilot.phone(), pincode,
                new BigDecimal("900"), contractorId);
        workerSkillService.assign(publicId, skillId, 2);
        workerSkillService.assign(pilot.workerListingId(), skillId, 3);
        return new Market(pincode, contractorId, skillId, publicId, pilot);
    }

    /** Everyone but an admin: anonymous, a customer, a worker (the pilot participant too), a mentor, an assessor. */
    private List<String> nonAdmins(Market m) {
        List<String> tokens = new ArrayList<>();
        tokens.add(null);
        tokens.add(fixtures.customer().token());
        tokens.add(fixtures.worker(null).token());
        tokens.add(m.pilot().token());
        tokens.add(fixtures.mentor(fixtures.trade().tradeId()).token());
        tokens.add(fixtures.assessor().token());
        return tokens;
    }

    @Test
    void aPilotListingIsHiddenFromNonAdminsInListsAndById() throws Exception {
        Market m = market();
        long unknown = 999_999_998L;

        for (String token : nonAdmins(m)) {
            for (String url : m.lists()) {
                ResponseEntity<String> response = read(url, token);
                assertEquals(HttpStatus.OK, response.getStatusCode(), url);
                assertEquals(List.of(m.publicId()), listingIds(response), url);
                assertFalse(response.getBody().contains("Pilot Worker"), url);
            }
            // Counted by the query, not filtered afterwards: a page total gives nothing away.
            JsonNode page = json.readTree(read(m.lists().get(0), token).getBody());
            assertEquals(1, page.get("totalElements").asLong());

            ResponseEntity<String> hidden = read("/api/v1/workers/" + m.pilotId(), token);
            ResponseEntity<String> never = read("/api/v1/workers/" + unknown, token);
            assertEquals(HttpStatus.NOT_FOUND, hidden.getStatusCode());
            assertEquals(comparable(never, unknown), comparable(hidden, m.pilotId()));
        }
    }

    @Test
    void aPilotListingAnswersLikeAnUnknownIdOnSkillsRatingAndReviews() {
        Market m = market();
        long unknown = 999_999_997L;

        for (String token : nonAdmins(m)) {
            for (String url : List.of("/api/v1/workers/%d", "/api/v1/workers/%d/skills",
                    "/api/v1/workers/%d/rating", "/api/v1/reviews/worker/%d")) {
                ResponseEntity<String> hidden = read(url.formatted(m.pilotId()), token);
                ResponseEntity<String> never = read(url.formatted(unknown), token);

                assertEquals(HttpStatus.NOT_FOUND, hidden.getStatusCode(), url);
                assertEquals(comparable(never, unknown), comparable(hidden, m.pilotId()), url);
            }
        }
    }

    @Test
    void aCustomerCannotBookAPilotListing() {
        Market m = market();
        long unknown = 999_999_996L;
        PilotFixtures.TestCustomer customer = fixtures.customer();
        // Unavailable as well: the hidden check must come before the availability
        // check, whose message ("is not available") would show that it exists.
        workerService.toggleAvailability(m.pilotId());

        ResponseEntity<String> hidden = book(customer, m.pilotId(), m.skillId());
        ResponseEntity<String> never = book(customer, unknown, m.skillId());

        assertEquals(HttpStatus.NOT_FOUND, hidden.getStatusCode(), hidden.getBody());
        assertEquals(comparable(never, unknown), comparable(hidden, m.pilotId()));
        assertFalse(hidden.getBody().contains("Pilot Worker"));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM bookings WHERE worker_id = ?",
                Integer.class, m.pilotId()));
        // The public listing next to it books as before.
        assertEquals(HttpStatus.CREATED, book(customer, m.publicId(), m.skillId()).getStatusCode());
    }

    @Test
    void adminStillSeesPilotListings() throws Exception {
        Market m = market();
        String admin = fixtures.admin().token();

        for (String url : m.lists()) {
            ResponseEntity<String> response = read(url, admin);
            assertEquals(HttpStatus.OK, response.getStatusCode(), url);
            assertEquals(List.of(m.publicId(), m.pilotId()), listingIds(response).stream().sorted().toList(), url);
        }
        for (String url : List.of("/api/v1/workers/%d", "/api/v1/workers/%d/skills",
                "/api/v1/workers/%d/rating", "/api/v1/reviews/worker/%d")) {
            assertEquals(HttpStatus.OK, read(url.formatted(m.pilotId()), admin).getStatusCode(), url);
        }
        assertEquals(m.pilot().phone(),
                json.readTree(read("/api/v1/workers/" + m.pilotId(), admin).getBody()).get("phone").asText());
    }

    // The list queries stay in JPQL: Spring Data would pass sort properties into
    // native SQL as written, and there is no daily_rate property called dailyRate.
    @Test
    void sortByDailyRateStillWorksForAnonymousCallers() throws Exception {
        Market m = market();
        Long dearer = workerService.create("Dearer Worker", "8" + digits(9), m.pincode(), new BigDecimal("1200"),
                m.contractorId()).getId();
        Long cheaper = workerService.create("Cheaper Worker", "8" + digits(9), m.pincode(), new BigDecimal("300"),
                m.contractorId()).getId();

        for (String url : List.of("/api/v1/workers?pincode=" + m.pincode(),
                "/api/v1/workers/available?pincode=" + m.pincode(),
                "/api/v1/workers/contractor/" + m.contractorId() + "?size=10")) {
            ResponseEntity<String> desc = read(url + "&sort=dailyRate,desc", null);
            ResponseEntity<String> asc = read(url + "&sort=dailyRate,asc", null);

            assertEquals(HttpStatus.OK, desc.getStatusCode(), url);
            assertEquals(List.of(dearer, m.publicId(), cheaper), listingIds(desc), url);
            assertEquals(List.of(cheaper, m.publicId(), dearer), listingIds(asc), url);
        }
    }

    /** A second application context, as on the pilot server: the marketplace reads are admin-only. */
    @Nested
    @TestPropertySource(properties = "app.marketplace.public=false")
    class WithTheMarketplaceClosed {

        @Autowired PilotFixtures ownFixtures;
        @Autowired WorkerService ownWorkerService;
        @Autowired TestRestTemplate ownHttp;

        // A listing whose link is still pending is not yet private, so the
        // customer routes that would name its worker are closed outright.
        @Test
        void withMarketplaceClosedCustomersCannotBookOrReview() {
            Long pending = ownWorkerService.create("Pending Worker", "8" + digits(9), digits(6),
                    new BigDecimal("500"), null).getId();
            PilotFixtures.TestCustomer customer = ownFixtures.customer();
            Map<String, Object> booking = new LinkedHashMap<>();
            booking.put("customerId", customer.customerId());
            booking.put("workerId", pending);
            booking.put("skillId", 1);
            booking.put("scheduledDate", LocalDate.now().plusDays(30).toString());
            Map<String, Object> review = Map.of("bookingId", 1, "rating", 5);

            for (String token : List.of(customer.token(), ownFixtures.worker(null).token())) {
                assertEquals(HttpStatus.FORBIDDEN, send(HttpMethod.POST, "/api/v1/bookings", token, booking)
                        .getStatusCode());
                assertEquals(HttpStatus.FORBIDDEN, send(HttpMethod.POST, "/api/v1/reviews", token, review)
                        .getStatusCode());
                for (String url : List.of("/api/v1/bookings", "/api/v1/bookings/1",
                        "/api/v1/bookings/customer/" + customer.customerId())) {
                    assertEquals(HttpStatus.FORBIDDEN, send(HttpMethod.GET, url, token).getStatusCode(), url);
                }
                assertEquals(HttpStatus.FORBIDDEN, send(HttpMethod.PATCH, "/api/v1/bookings/1/cancel", token)
                        .getStatusCode());
                assertEquals(HttpStatus.FORBIDDEN, send(HttpMethod.PATCH, "/api/v1/bookings/1/status?status=CANCELLED",
                        token).getStatusCode());
            }
            assertEquals(HttpStatus.UNAUTHORIZED, send(HttpMethod.POST, "/api/v1/bookings", null, booking)
                    .getStatusCode());
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM bookings WHERE worker_id = ?",
                    Integer.class, pending));
            // A worker's own bookings stay theirs to see; the marketplace routes do not.
            TestWorker worker = ownFixtures.worker(null);
            assertEquals(HttpStatus.FORBIDDEN, send(HttpMethod.GET,
                    "/api/v1/bookings/worker/" + worker.workerListingId(), worker.token()).getStatusCode());
            assertEquals(HttpStatus.OK, send(HttpMethod.GET, "/api/v1/me/bookings", worker.token())
                    .getStatusCode());
            assertEquals(HttpStatus.OK, send(HttpMethod.GET, "/api/v1/bookings", ownFixtures.admin().token())
                    .getStatusCode());
        }

        @Test
        void withMarketplaceClosedAnonymousWorkerListIs401() {
            // Not yet linked, as during an onboarding that failed halfway.
            Long pending = ownWorkerService.create("Pending Worker", "8" + digits(9), digits(6),
                    new BigDecimal("500"), null).getId();
            List<String> urls = List.of("/api/v1/workers", "/api/v1/workers/" + pending,
                    "/api/v1/workers/" + pending + "/skills", "/api/v1/workers/" + pending + "/rating",
                    "/api/v1/workers/available?pincode=110001", "/api/v1/workers/search?skillId=1&pincode=110001",
                    "/api/v1/reviews/worker/" + pending, "/api/v1/contractors/verified", "/api/v1/skills");
            String admin = ownFixtures.admin().token();
            TestWorker worker = ownFixtures.worker(null);

            for (String url : urls) {
                for (HttpMethod method : List.of(HttpMethod.GET, HttpMethod.HEAD)) {
                    assertEquals(HttpStatus.UNAUTHORIZED, send(method, url, null).getStatusCode(), method + " " + url);
                    assertEquals(HttpStatus.FORBIDDEN, send(method, url, ownFixtures.customer().token())
                            .getStatusCode(), method + " " + url);
                    assertEquals(HttpStatus.FORBIDDEN, send(method, url, worker.token()).getStatusCode(),
                            method + " " + url);
                }
                assertEquals(HttpStatus.OK, send(HttpMethod.GET, url, admin).getStatusCode(), url);
            }
            // A worker's own scores are not a marketplace read.
            assertEquals(HttpStatus.OK, send(HttpMethod.GET,
                    "/api/v1/workers/" + worker.workerListingId() + "/competency", worker.token()).getStatusCode());
        }

        private ResponseEntity<String> send(HttpMethod method, String url, String token) {
            return send(method, url, token, null);
        }

        private ResponseEntity<String> send(HttpMethod method, String url, String token, Object body) {
            HttpHeaders headers = new HttpHeaders();
            if (token != null) {
                headers.setBearerAuth(token);
            }
            return ownHttp.exchange(url, method, new HttpEntity<>(body, headers), String.class);
        }
    }

    private ResponseEntity<String> book(PilotFixtures.TestCustomer customer, long workerId, Long skillId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("customerId", customer.customerId());
        body.put("workerId", workerId);
        body.put("skillId", skillId);
        body.put("scheduledDate", LocalDate.now().plusDays(30).toString());
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(customer.token());
        return http.exchange("/api/v1/bookings", HttpMethod.POST, new HttpEntity<>(body, headers), String.class);
    }

    /** The listing ids in a paged list, or the worker ids in a skill search, in order. */
    private List<Long> listingIds(ResponseEntity<String> response) throws Exception {
        JsonNode body = json.readTree(response.getBody());
        String field = body.isArray() ? "workerId" : "id";
        List<Long> ids = new ArrayList<>();
        (body.isArray() ? body : body.get("content")).forEach(row -> ids.add(row.get(field).asLong()));
        return ids;
    }

    private static String comparable(ResponseEntity<String> response, long id) {
        return response.getBody()
                .replaceAll("\"timestamp\":\"[^\"]*\"", "\"timestamp\":\"\"")
                .replace("id:" + id, "id:ID");
    }

    private ResponseEntity<String> read(String url, String token) {
        HttpHeaders headers = new HttpHeaders();
        if (token != null) {
            headers.setBearerAuth(token);
        }
        return http.exchange(url, HttpMethod.GET, new HttpEntity<>(headers), String.class);
    }

    /** The one listing in a single or paged response. */
    private JsonNode listing(ResponseEntity<String> response) throws Exception {
        JsonNode body = json.readTree(response.getBody());
        if (!body.has("content")) {
            return body;
        }
        assertEquals(1, body.get("content").size(), response.getBody());
        return body.get("content").get(0);
    }

    private static String digits(int count) {
        StringBuilder digits = new StringBuilder();
        for (int i = 0; i < count; i++) {
            digits.append(ThreadLocalRandom.current().nextInt(10));
        }
        return digits.toString();
    }
}
