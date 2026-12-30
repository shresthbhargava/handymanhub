package com.handymanhub.pilot;

import com.handymanhub.assessment.AssessmentQueries;
import com.handymanhub.audit.AuditActor;
import com.handymanhub.audit.AuditService;
import com.handymanhub.catalogue.TradeCatalogue;
import com.handymanhub.evidence.EvidenceQueries;
import com.handymanhub.identity.ConsentRegistry;
import com.handymanhub.identity.ProfileDirectory;
import com.handymanhub.identity.User;
import com.handymanhub.pilot.service.PilotExportService;
import com.handymanhub.pilot.service.Pseudonymiser;
import com.handymanhub.scoring.BiasModel;
import com.handymanhub.scoring.BiasModelService;
import com.handymanhub.scoring.Competency;
import com.handymanhub.scoring.MentorLeniency;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** bias_model.csv for the model states the shared test database cannot be put in. */
class PilotExportBiasModelTest {

    private static final String HEADER = "run_id,method,computed_at,items_used,mentor_pid,n,leniency,shrunk\r\n";
    private static final Instant COMPUTED_AT = Instant.parse("2026-12-29T19:30:00.123456Z");

    private final Pseudonymiser pseudonymiser = new Pseudonymiser("key-one");
    private final BiasModelService biasModels = mock(BiasModelService.class);
    private final AuditService audit = mock(AuditService.class);
    private final PilotExportService export = new PilotExportService(pseudonymiser, mock(ProfileDirectory.class),
            mock(ConsentRegistry.class), mock(Competency.class), mock(PracticalTests.class),
            mock(AssessmentQueries.class), mock(EvidenceQueries.class), mock(TradeCatalogue.class), biasModels,
            audit, Clock.fixed(COMPUTED_AT, ZoneOffset.UTC));

    @Test
    void withNoModelTheFileIsTheHeaderOnly() {
        when(biasModels.current()).thenReturn(BiasModel.EMPTY);

        assertEquals(HEADER, export.biasModelCsv(admin()));
        verify(audit).record(any(AuditActor.class), eq("EXPORT_DOWNLOADED"), eq("pilot_export"),
                eq("bias_model.csv"), any(Map.class));
    }

    @Test
    void aRunWithNoMentorsIsOneRowWithTheMentorCellsEmpty() {
        when(biasModels.current()).thenReturn(new BiasModel(9L, BiasModel.METHOD, COMPUTED_AT, 0, List.of()));

        assertEquals(HEADER + "9,dev-shrink-1,2026-12-29T19:30:00.123456Z,0,,,,\r\n", export.biasModelCsv(admin()));
    }

    @Test
    void oneRowPerMentorByPseudonymWithPlainNumbers() {
        when(biasModels.current()).thenReturn(new BiasModel(12L, BiasModel.METHOD, COMPUTED_AT, 40, List.of(
                new MentorLeniency(1L, new BigDecimal("2.0000"), 1, new BigDecimal("0.3333")),
                new MentorLeniency(2L, new BigDecimal("-0.7500"), 4, new BigDecimal("-0.3333")),
                new MentorLeniency(3L, new BigDecimal("0.0000"), 7, new BigDecimal("0.0000")))));

        String body = export.biasModelCsv(admin());

        List<String> expected = Stream.of(
                        pseudonymiser.of("mentor", 1L) + ",1,2.0000,0.3333",
                        pseudonymiser.of("mentor", 2L) + ",4,-0.7500,-0.3333",
                        pseudonymiser.of("mentor", 3L) + ",7,0.0000,0.0000")
                .sorted()
                .map(mentor -> "12,dev-shrink-1,2026-12-29T19:30:00.123456Z,40," + mentor + "\r\n")
                .toList();
        assertEquals(HEADER + String.join("", expected), body);
    }

    private static User admin() {
        User admin = new User();
        admin.setId(1L);
        admin.setRole(User.Role.ADMIN);
        return admin;
    }
}
