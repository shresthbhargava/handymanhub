package com.handymanhub.audit;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.audit.model.AuditEvent;
import com.handymanhub.audit.repository.AuditEventRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Map;

@Service
public class AuditService {

    private static final String HMAC = "HmacSHA256";

    private final AuditEventRepository events;
    private final ObjectMapper json;
    private final Clock clock;
    private final SecretKeySpec pseudonymKey;

    public AuditService(AuditEventRepository events,
                        ObjectMapper json,
                        Clock clock,
                        @Value("${audit.pseudonym-key}") String pseudonymKey) {
        if (pseudonymKey == null || pseudonymKey.isBlank()) {
            throw new IllegalStateException("AUDIT_PSEUDONYM_KEY must be set");
        }
        this.events = events;
        this.json = json;
        this.clock = clock;
        this.pseudonymKey = new SecretKeySpec(pseudonymKey.getBytes(StandardCharsets.UTF_8), HMAC);
    }

    // Joins the caller's transaction, so the action and its audit row commit or
    // roll back together.
    @Transactional
    public void record(AuditActor actor, String action, String entityType, String entityId,
                       Map<String, Object> details) {
        boolean worker = "WORKER".equals(actor.role());
        events.save(new AuditEvent(
                clock.instant().truncatedTo(ChronoUnit.MICROS),
                worker ? null : actor.userId(),
                actor.role(),
                worker ? workerPseudonym(actor.userId()) : null,
                action,
                entityType,
                entityId,
                toJson(details)));
    }

    /**
     * What stands in for a worker's id in the audit log. Callers that record a
     * worker as the entity must pass this as entityId, never the raw id: one row
     * holding both would identify all of that worker's rows.
     */
    public String workerPseudonym(Long userId) {
        if (userId == null) {
            throw new IllegalArgumentException("A worker pseudonym needs a user id");
        }
        try {
            Mac mac = Mac.getInstance(HMAC);
            mac.init(pseudonymKey);
            return HexFormat.of().formatHex(mac.doFinal(("user:" + userId).getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private String toJson(Map<String, Object> details) {
        try {
            return json.writeValueAsString(details);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Audit details are not serialisable", e);
        }
    }
}
