package com.handymanhub.scoring;

import com.handymanhub.assessment.AssessmentQueries;
import com.handymanhub.audit.AuditActor;
import com.handymanhub.audit.AuditService;
import com.handymanhub.evidence.EvidenceQueries;
import com.handymanhub.scoring.service.BiasModelStore;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;

/**
 * The mentor bias model (spec 4.6): recomputed nightly and on an admin's
 * request, and read by scoring. Callers load {@link #current()} once per
 * worker or export and pass it down, never once per task.
 */
@Service
public class BiasModelService {

    private final EvidenceQueries evidence;
    private final AssessmentQueries assessments;
    private final BiasModelStore store;
    private final AuditService audit;
    private final Clock clock;

    public BiasModelService(EvidenceQueries evidence, AssessmentQueries assessments, BiasModelStore store,
                            AuditService audit, Clock clock) {
        this.evidence = evidence;
        this.assessments = assessments;
        this.store = store;
        this.audit = audit;
        this.clock = clock;
    }

    /** The latest run, or {@link BiasModel#EMPTY} before the first. */
    @Transactional(readOnly = true)
    public BiasModel current() {
        return store.current();
    }

    /**
     * Computes the model from the ratings scoring uses (live assessments by
     * raters still assigned, of evidence still submitted) and stores it as a
     * new run, which becomes the current model even if it has no mentors.
     * The run and its audit event commit together.
     * <p>
     * computedAt is the time before the ratings are read, so it says how fresh
     * the data is. Overlapping runs are not locked out: each is whole, and the
     * current model is the highest id, which is the run that inserted last, not
     * necessarily the one that read last. Either way, the next run supersedes it.
     */
    @Transactional
    public BiasModel recompute(AuditActor actor) {
        Instant computedAt = clock.instant();
        BiasModel computed = BiasCorrection.compute(
                assessments.ratingsFor(evidence.submittedEvidenceIds()).values());
        BiasModel stored = store.save(computed, computedAt);
        audit.record(actor, "BIAS_MODEL_RECOMPUTED", "bias_model_run", String.valueOf(stored.runId()),
                Map.of("modelVersion", stored.version(), "itemsUsed", stored.itemsUsed(),
                        "mentors", stored.mentors().size()));
        return stored;
    }
}
