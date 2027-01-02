package com.handymanhub.scoring.service;

import com.handymanhub.identity.ConsentRegistry;
import com.handymanhub.identity.ProfileDirectory;
import com.handymanhub.identity.WorkerRef;
import com.handymanhub.marketplace.MentorCheckedWork;
import com.handymanhub.scoring.Competency;
import com.handymanhub.scoring.TradeEvidenceCount;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * {@link MentorCheckedWork} from competency: see its definition there. Counts
 * only, as the skill passport shows: no score, no level, no mentor.
 */
@Service
@Transactional(readOnly = true)
public class MentorCheckedWorkService implements MentorCheckedWork {

    private final ProfileDirectory profiles;
    private final ConsentRegistry consents;
    private final Competency competency;

    public MentorCheckedWorkService(ProfileDirectory profiles, ConsentRegistry consents, Competency competency) {
        this.profiles = profiles;
        this.consents = consents;
        this.competency = competency;
    }

    @Override
    public Map<Long, Map<Long, Integer>> byTrade(Collection<Long> listingIds) {
        // Most listings are no onboarded worker's: one query leaves them out.
        Set<Long> linked = profiles.linkedListingIds();
        Map<Long, Map<Long, Integer>> out = new HashMap<>();
        for (Long listingId : listingIds) {
            if (!linked.contains(listingId)) continue;
            Optional<WorkerRef> worker = profiles.workerByListingId(listingId);
            if (worker.isEmpty() || !consents.hasActiveConsent(worker.get().userId())) continue;
            Map<Long, Integer> trades = new HashMap<>();
            for (TradeEvidenceCount count : competency.evidenceCounts(worker.get().workerProfileId())) {
                if (count.items() > 0 && !count.safetyCapped()) {
                    trades.put(count.tradeId(), count.items());
                }
            }
            if (!trades.isEmpty()) out.put(listingId, trades);
        }
        return out;
    }
}
