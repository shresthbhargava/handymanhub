package com.handymanhub.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.marketplace.model.Skill;
import com.handymanhub.marketplace.repository.SkillRepository;
import com.handymanhub.support.PilotFixtures;
import com.handymanhub.support.PilotFixtures.TestCustomer;
import com.handymanhub.support.PilotFixtures.TestStaff;
import com.handymanhub.support.PilotFixtures.TestWorker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A customer's saved addresses: at most five, each theirs alone, and a booking
 * keeps its own copy of the text.
 */
@ExtendWith(OutputCaptureExtension.class)
class SavedAddressesIntegrationTest extends AbstractIntegrationTest {

    private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");
    private static final String PATH = "/api/v1/me/addresses";

    @Autowired PilotFixtures fixtures;
    @Autowired TestRestTemplate http;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired SkillRepository skills;

    private TestCustomer customer;

    @BeforeEach
    void setUp() {
        http.getRestTemplate().setRequestFactory(new JdkClientHttpRequestFactory());
        customer = fixtures.customer();
    }

    @Test
    void aCustomerSavesChangesListsAndDeletesTheirAddresses() throws Exception {
        JsonNode home = created(save(customer.token(), "  Home ", " 12 Arera Colony, Bhopal ", "462016"));
        assertEquals("Home", home.get("label").asText());
        assertEquals("12 Arera Colony, Bhopal", home.get("addressText").asText());
        assertEquals("462016", home.get("pincode").asText());
        created(save(customer.token(), "मेरी दुकान", "दुकान 4, न्यू मार्केट, भोपाल", "462003"));

        ResponseEntity<String> changed = send(HttpMethod.PUT, PATH + "/" + home.get("id").asLong(), customer.token(),
                body("Home", "14 Arera Colony, Bhopal", "462016"));
        assertEquals(HttpStatus.OK, changed.getStatusCode(), changed.getBody());

        JsonNode list = json.readTree(send(HttpMethod.GET, PATH, customer.token(), null).getBody());
        assertEquals(2, list.size());
        assertEquals("14 Arera Colony, Bhopal", list.get(0).get("addressText").asText());
        assertEquals("मेरी दुकान", list.get(1).get("label").asText());
        Set<String> fields = new HashSet<>();
        list.get(0).fieldNames().forEachRemaining(fields::add);
        assertEquals(Set.of("id", "label", "addressText", "pincode", "createdAt", "updatedAt"), fields);

        assertEquals(HttpStatus.NO_CONTENT,
                send(HttpMethod.DELETE, PATH + "/" + home.get("id").asLong(), customer.token(), null).getStatusCode());
        assertEquals(1, json.readTree(send(HttpMethod.GET, PATH, customer.token(), null).getBody()).size());
    }

    @Test
    void atMostFive() throws Exception {
        for (int i = 1; i <= 5; i++) {
            created(save(customer.token(), "Place " + i, i + " Station Road, Indore", "452001"));
        }
        ResponseEntity<String> sixth = save(customer.token(), "Place 6", "6 Station Road, Indore", "452001");
        assertEquals(HttpStatus.CONFLICT, sixth.getStatusCode());
        assertEquals(5L, count(customer));
        // Another customer still may.
        created(save(fixtures.customer().token(), "Home", "1 MG Road, Indore", "452001"));
        // Deleting one makes room.
        long first = json.readTree(send(HttpMethod.GET, PATH, customer.token(), null).getBody()).get(0).get("id").asLong();
        send(HttpMethod.DELETE, PATH + "/" + first, customer.token(), null);
        created(save(customer.token(), "Place 6", "6 Station Road, Indore", "452001"));
    }

    @Test
    void eachFieldIsChecked() {
        List<Map<String, Object>> refused = List.of(
                body("", "12 Arera Colony, Bhopal", "462016"),
                body("x".repeat(41), "12 Arera Colony, Bhopal", "462016"),
                body("Home", "    ", "462016"),
                body("Home", "abc", "462016"),
                body("Home", "x".repeat(301), "462016"),
                body("Home", "12 Arera Colony, Bhopal", "46201"),
                body("Home", "12 Arera Colony, Bhopal", "4620166"),
                body("Home", "12 Arera Colony, Bhopal", "46201a"),
                body("Home", "12 Arera Colony, Bhopal", "062016"),
                Map.of("label", "Home", "addressText", "12 Arera Colony, Bhopal"));
        for (Map<String, Object> each : refused) {
            assertEquals(HttpStatus.BAD_REQUEST, send(HttpMethod.POST, PATH, customer.token(), each).getStatusCode(),
                    each.toString());
        }
        assertEquals(0L, count(customer));
        assertEquals(HttpStatus.CREATED,
                save(customer.token(), "x".repeat(40), "y".repeat(300), "462016").getStatusCode());
    }

    @Test
    void onlyTheOwnerReadsOrChangesThem() throws Exception {
        long id = created(save(customer.token(), "Home", "12 Arera Colony, Bhopal", "462016")).get("id").asLong();
        TestCustomer other = fixtures.customer();

        assertEquals("[]", send(HttpMethod.GET, PATH, other.token(), null).getBody());
        assertEquals(HttpStatus.NOT_FOUND, send(HttpMethod.PUT, PATH + "/" + id, other.token(),
                body("Mine", "1 Other Street, Bhopal", "462001")).getStatusCode());
        assertEquals(HttpStatus.NOT_FOUND, send(HttpMethod.DELETE, PATH + "/" + id, other.token(), null).getStatusCode());
        assertEquals("12 Arera Colony, Bhopal",
                jdbc.queryForObject("SELECT address_text FROM customer_addresses WHERE id = ?", String.class, id));

        TestStaff admin = fixtures.admin();
        List<String> notCustomers = List.of(admin.token(), fixtures.worker(null).token(),
                fixtures.mentor(fixtures.trade().tradeId()).token(), fixtures.assessor().token());
        for (String token : notCustomers) {
            assertEquals(HttpStatus.FORBIDDEN, send(HttpMethod.GET, PATH, token, null).getStatusCode());
            assertEquals(HttpStatus.FORBIDDEN, send(HttpMethod.POST, PATH, token,
                    body("Home", "1 Other Street, Bhopal", "462001")).getStatusCode());
            assertEquals(HttpStatus.FORBIDDEN, send(HttpMethod.PUT, PATH + "/" + id, token,
                    body("Home", "1 Other Street, Bhopal", "462001")).getStatusCode());
            assertEquals(HttpStatus.FORBIDDEN, send(HttpMethod.DELETE, PATH + "/" + id, token, null).getStatusCode());
        }
        assertEquals(HttpStatus.UNAUTHORIZED, send(HttpMethod.GET, PATH, null, null).getStatusCode());
        assertEquals(1L, count(customer));
    }

    @Test
    void aBookingKeepsTheAddressItWasMadeWith() throws Exception {
        JsonNode saved = created(save(customer.token(), "Home", "12 Arera Colony, Bhopal", "462016"));
        long bookingId = book(saved.get("addressText").asText());

        send(HttpMethod.PUT, PATH + "/" + saved.get("id").asLong(), customer.token(),
                body("Home", "99 New Address, Bhopal", "462016"));
        assertEquals("12 Arera Colony, Bhopal", bookingAddress(bookingId));

        send(HttpMethod.DELETE, PATH + "/" + saved.get("id").asLong(), customer.token(), null);
        assertEquals("12 Arera Colony, Bhopal", bookingAddress(bookingId));
    }

    @Test
    void anAddressIsNeverLogged(CapturedOutput output) {
        String secret = "Flat " + UUID.randomUUID();
        save(customer.token(), "Home", secret, "462016");
        save(customer.token(), secret, secret, "bad");
        assertFalse(output.getAll().contains(secret), "an address reached the log");
        assertTrue(output.getAll().contains("Address saved"));
    }

    // ── helpers ──────────────────────────────────────────────────

    private long count(TestCustomer who) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM customer_addresses WHERE customer_id = ?", Long.class,
                who.customerId());
    }

    private String bookingAddress(long bookingId) throws Exception {
        ResponseEntity<String> read = send(HttpMethod.GET, "/api/v1/bookings/" + bookingId, customer.token(), null);
        assertEquals(HttpStatus.OK, read.getStatusCode(), read.getBody());
        return json.readTree(read.getBody()).get("address").asText();
    }

    // A pilot listing: only an admin may book it (ListingVisibility), for this customer.
    private long book(String address) throws Exception {
        TestWorker worker = fixtures.worker(null);
        Skill skill = new Skill();
        skill.setName("Address skill " + UUID.randomUUID());
        skill.setCategory("Test");
        Long skillId = skills.save(skill).getId();
        Map<String, Object> booking = new LinkedHashMap<>();
        booking.put("customerId", customer.customerId());
        booking.put("workerId", worker.workerListingId());
        booking.put("skillId", skillId);
        booking.put("scheduledDate", LocalDate.now(INDIA).plusDays(2).toString());
        booking.put("address", address);
        ResponseEntity<String> created = send(HttpMethod.POST, "/api/v1/bookings", fixtures.admin().token(), booking);
        assertEquals(HttpStatus.CREATED, created.getStatusCode(), created.getBody());
        return json.readTree(created.getBody()).get("id").asLong();
    }

    private ResponseEntity<String> save(String token, String label, String text, String pincode) {
        return send(HttpMethod.POST, PATH, token, body(label, text, pincode));
    }

    private JsonNode created(ResponseEntity<String> response) throws Exception {
        assertEquals(HttpStatus.CREATED, response.getStatusCode(), response.getBody());
        return json.readTree(response.getBody());
    }

    private static Map<String, Object> body(String label, String text, String pincode) {
        Map<String, Object> body = new HashMap<>();
        body.put("label", label);
        body.put("addressText", text);
        body.put("pincode", pincode);
        return body;
    }

    private ResponseEntity<String> send(HttpMethod method, String url, String token, Object body) {
        HttpHeaders headers = new HttpHeaders();
        if (token != null) headers.setBearerAuth(token);
        if (body != null) headers.setContentType(MediaType.APPLICATION_JSON);
        return http.exchange(url, method, new HttpEntity<>(body, headers), String.class);
    }
}
