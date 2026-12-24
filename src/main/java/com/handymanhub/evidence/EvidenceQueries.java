package com.handymanhub.evidence;

import com.handymanhub.evidence.model.EvidenceStatus;
import com.handymanhub.evidence.repository.EvidenceRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/** Read access to evidence for other modules. */
@Service
@Transactional(readOnly = true)
public class EvidenceQueries {

    private final EvidenceRepository evidence;

    public EvidenceQueries(EvidenceRepository evidence) {
        this.evidence = evidence;
    }

    /** Ids of the evidence now SUBMITTED (not drafts, not withdrawn), oldest submission first. */
    public List<UUID> submittedEvidenceIds() {
        return evidence.findIdsByStatus(EvidenceStatus.SUBMITTED);
    }
}
