package com.handymanhub.audit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.audit.model.AuditEvent;
import com.handymanhub.audit.repository.AuditEventRepository;
import com.handymanhub.shared.ConflictException;
import com.handymanhub.shared.NotConfiguredException;
import com.handymanhub.shared.web.GlobalExceptionHandler;
import com.handymanhub.support.MutableClock;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.repository.CrudRepository;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuditServiceIntegrationTest extends AbstractIntegrationTest {

    // Same value as audit.pseudonym-key in application-test.yml.
    private static final String TEST_KEY = "test-only-audit-pseudonym-key";

    @Autowired AuditService audit;
    @Autowired AuditEventRepository events;
    @Autowired ObjectMapper json;
    @Autowired MutableClock clock;

    @Test
    void recordsStaffActorById() throws Exception {
        Instant at = Instant.parse("2027-03-04T05:06:07.123456Z");
        clock.set(at);
        String entityId = UUID.randomUUID().toString();

        audit.record(new AuditActor(7L, "ADMIN"), "WORKER_ONBOARDED", "worker", entityId,
                Map.of("district", "Bhopal", "attempt", 2));

        AuditEvent row = onlyRow("worker", entityId);
        assertEquals(7L, row.getActorUserId());
        assertEquals("ADMIN", row.getActorRole());
        assertNull(row.getActorPseudonym());
        assertEquals("WORKER_ONBOARDED", row.getAction());
        assertEquals("worker", row.getEntityType());
        assertEquals(entityId, row.getEntityId());
        assertEquals(at, row.getAt());
        assertEquals(Map.of("district", "Bhopal", "attempt", 2),
                json.readValue(row.getDetailsJson(), Map.class));
    }

    @Test
    void workerActorIsStoredOnlyAsPseudonym() throws Exception {
        String entityId = UUID.randomUUID().toString();

        audit.record(new AuditActor(9L, "WORKER"), "EVIDENCE_SUBMITTED", "evidence", entityId, Map.of());
        audit.record(new AuditActor(9L, "WORKER"), "CONSENT_GIVEN", "evidence", entityId, Map.of());

        List<AuditEvent> rows = events.findByEntityTypeAndEntityIdOrderByIdAsc("evidence", entityId);
        assertEquals(2, rows.size());
        assertNull(rows.get(0).getActorUserId());
        assertEquals("WORKER", rows.get(0).getActorRole());
        assertTrue(rows.get(0).getActorPseudonym().matches("[0-9a-f]{64}"));
        assertEquals(hmac("user:9"), rows.get(0).getActorPseudonym());
        assertEquals(rows.get(0).getActorPseudonym(), rows.get(1).getActorPseudonym());
    }

    @Test
    void workerPseudonymMatchesTheStoredActorPseudonym() {
        String entityId = UUID.randomUUID().toString();

        audit.record(new AuditActor(11L, "WORKER"), "CONSENT_GIVEN", "evidence", entityId, Map.of());

        assertEquals(onlyRow("evidence", entityId).getActorPseudonym(), audit.workerPseudonym(11L));
        assertThrows(IllegalArgumentException.class, () -> audit.workerPseudonym(null));
    }

    @Test
    void systemActorHasNoUser() {
        String entityId = UUID.randomUUID().toString();

        audit.record(AuditActor.system(), "ASSIGNMENT_EXPIRED", "assignment", entityId, Map.of());

        AuditEvent row = onlyRow("assignment", entityId);
        assertNull(row.getActorUserId());
        assertNull(row.getActorPseudonym());
        assertEquals("SYSTEM", row.getActorRole());
    }

    @Test
    void blankPseudonymKeyFailsAtStartup() {
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> new AuditService(events, json, clock, "  "));
        assertEquals("AUDIT_PSEUDONYM_KEY must be set", e.getMessage());
    }

    @Test
    void repositoryOffersNoUpdateOrDelete() {
        assertFalse(CrudRepository.class.isAssignableFrom(AuditEventRepository.class));
        assertTrue(Arrays.stream(AuditEventRepository.class.getMethods())
                .map(Method::getName)
                .noneMatch(name -> name.startsWith("delete")));
    }

    @Test
    void conflictExceptionIs409AndNotConfiguredIs503() throws Exception {
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new ThrowingController())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();

        mvc.perform(get("/conflict"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.message").value("already assessed"));
        mvc.perform(get("/not-configured"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.message").value("media storage is not configured"));
    }

    @RestController
    static class ThrowingController {
        @GetMapping("/conflict")
        void conflict() {
            throw new ConflictException("already assessed");
        }

        @GetMapping("/not-configured")
        void notConfigured() {
            throw new NotConfiguredException("media storage is not configured");
        }
    }

    private AuditEvent onlyRow(String entityType, String entityId) {
        List<AuditEvent> rows = events.findByEntityTypeAndEntityIdOrderByIdAsc(entityType, entityId);
        assertEquals(1, rows.size());
        return rows.get(0);
    }

    private static String hmac(String message) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(TEST_KEY.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return HexFormat.of().formatHex(mac.doFinal(message.getBytes(StandardCharsets.UTF_8)));
    }
}
