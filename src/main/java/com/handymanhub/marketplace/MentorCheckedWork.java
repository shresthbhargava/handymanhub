package com.handymanhub.marketplace;

import java.util.Collection;
import java.util.Map;

/**
 * Mentor-checked work behind marketplace listings, for the find-workers search.
 * Implemented by the scoring module, which computes competency from evidence;
 * the marketplace only asks, so it depends on nothing of scoring's.
 *
 * <p>What "mentor-verified" means, exactly: the listing is the marketplace
 * listing of an onboarded worker (a worker profile links to it) who has an
 * active consent, and in the trade, mentors approved at least one evidence item
 * of theirs that counts towards competency (settled, approved, nobody rejected
 * it or asked for more: Competency.evidenceCounts), and that trade is not under
 * the "Supervised only" safety cap. The count is the number of those items:
 * the same rule as the skill passport. Nothing an admin ticks, and nothing a
 * customer said: customer ratings are separate and never mixed in.
 */
public interface MentorCheckedWork {

    /**
     * For each of these listing ids that has verified work: trade id to the
     * number of mentor-checked items in it. A listing or trade without any is
     * left out.
     */
    Map<Long, Map<Long, Integer>> byTrade(Collection<Long> listingIds);
}
