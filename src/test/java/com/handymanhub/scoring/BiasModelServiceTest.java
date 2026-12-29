package com.handymanhub.scoring;

import com.handymanhub.assessment.AssessmentQueries;
import com.handymanhub.audit.AuditActor;
import com.handymanhub.audit.AuditService;
import com.handymanhub.evidence.EvidenceQueries;
import com.handymanhub.scoring.service.BiasModelStore;
import com.handymanhub.support.MutableClock;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class BiasModelServiceTest {

    private static final Instant T0 = Instant.parse("2026-12-29T19:30:00Z");

    // computed_at says how fresh the data is: the time before the ratings were read,
    // not after a slow read finished.
    @Test
    void computedAtIsTakenBeforeTheRatingsAreRead() {
        MutableClock clock = new MutableClock(T0);
        EvidenceQueries evidence = mock(EvidenceQueries.class);
        AssessmentQueries assessments = mock(AssessmentQueries.class);
        BiasModelStore store = mock(BiasModelStore.class);
        when(evidence.submittedEvidenceIds()).thenAnswer(call -> {
            clock.advance(Duration.ofMinutes(5));
            return List.of();
        });
        when(assessments.ratingsFor(anyCollection())).thenReturn(Map.of());
        when(store.save(any(), any())).thenAnswer(call ->
                new BiasModel(1L, BiasModel.METHOD, call.getArgument(1), 0, List.of()));
        BiasModelService service = new BiasModelService(evidence, assessments, store, mock(AuditService.class), clock);

        BiasModel stored = service.recompute(AuditActor.system());

        verify(store).save(any(), eq(T0));
        assertEquals(T0, stored.computedAt());
    }
}
