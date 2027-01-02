package com.handymanhub.marketplace.service;

import com.handymanhub.identity.ProfileDirectory;
import com.handymanhub.marketplace.MentorCheckedWork;
import com.handymanhub.marketplace.dto.response.WorkerSearchResultDto;
import com.handymanhub.marketplace.model.WorkerSkill;
import com.handymanhub.marketplace.repository.WorkerSkillRepository;
import com.handymanhub.marketplace.service.WorkerSearchCriteria.Sort;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The customer's find-workers search. What a listing row holds (trade, PIN
 * code, district, rate, availability, who may see it) is filtered in the
 * database. The customer rating and mentor-checked work are not on the row
 * (the second is computed from evidence in another module), so those filters,
 * the sorts and the page run here on the rows that matched. At the pilot's
 * size that is a few hundred rows at most.
 */
@Service
public class WorkerSearchService {

    private final WorkerSkillRepository workerSkills;
    private final ListingVisibility visibility;
    private final ProfileDirectory profiles;
    private final MentorCheckedWork mentorChecked;

    public WorkerSearchService(WorkerSkillRepository workerSkills, ListingVisibility visibility,
                               ProfileDirectory profiles, MentorCheckedWork mentorChecked) {
        this.workerSkills = workerSkills;
        this.visibility = visibility;
        this.profiles = profiles;
        this.mentorChecked = mentorChecked;
    }

    private record Rating(double average, long count) {}

    @Transactional(readOnly = true)
    public Page<WorkerSearchResultDto> search(WorkerSearchCriteria criteria) {
        Set<Long> district = criteria.district() == null ? null : profiles.listingIdsInDistrict(criteria.district());
        List<WorkerSkill> rows = workerSkills.findForSearch(criteria.skillId(), criteria.pincode(),
                criteria.pincodePrefix(), district, criteria.minRate(), criteria.maxRate(),
                visibility.hiddenFromCaller());

        List<Long> workerIds = rows.stream().map(row -> row.getWorker().getId()).distinct().toList();
        Map<Long, Rating> ratings = ratings(workerIds);
        Map<Long, Map<Long, Integer>> checked = workerIds.isEmpty() ? Map.of() : mentorChecked.byTrade(workerIds);

        List<WorkerSearchResultDto> cards = new ArrayList<>();
        for (WorkerSkill row : rows) {
            Long workerId = row.getWorker().getId();
            Rating rating = ratings.get(workerId);
            Double average = rating == null ? null : Math.round(rating.average() * 10.0) / 10.0;
            Long tradeId = row.getSkill().getTradeId();
            Integer jobs = tradeId == null ? null : checked.getOrDefault(workerId, Map.of()).get(tradeId);
            if (criteria.minRating() != null && (average == null || average < criteria.minRating())) continue;
            if (criteria.verifiedOnly() && jobs == null) continue;
            cards.add(new WorkerSearchResultDto(workerId, row.getWorker().getName(), row.getSkill().getId(),
                    row.getSkill().getName(), row.getSkill().getCategory(), row.getWorker().getPincode(),
                    row.getExperienceYears(), row.getWorker().getDailyRate(), average,
                    rating == null ? 0 : rating.count(), jobs != null, jobs));
        }
        cards.sort(order(criteria.sort()));

        int size = WorkerSearchCriteria.PAGE_SIZE;
        int from = Math.min(criteria.page() * size, cards.size());
        int to = Math.min(from + size, cards.size());
        return new PageImpl<>(cards.subList(from, to), PageRequest.of(criteria.page(), size), cards.size());
    }

    private Map<Long, Rating> ratings(List<Long> workerIds) {
        Map<Long, Rating> out = new HashMap<>();
        // In chunks: a very long IN list is slow or refused.
        for (int i = 0; i < workerIds.size(); i += 500) {
            for (Object[] row : workerSkills.ratingsOf(workerIds.subList(i, Math.min(i + 500, workerIds.size())))) {
                out.put((Long) row[0], new Rating(((Number) row[1]).doubleValue(), ((Number) row[2]).longValue()));
            }
        }
        return out;
    }

    // Unknowns (no rating, no rate) go last whichever way; ties fall back to the oldest listing first.
    private static Comparator<WorkerSearchResultDto> order(Sort sort) {
        Comparator<WorkerSearchResultDto> bestRated = Comparator
                .comparing(WorkerSearchResultDto::averageRating, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(WorkerSearchResultDto::totalReviews, Comparator.reverseOrder());
        Comparator<WorkerSearchResultDto> first = switch (sort) {
            case BEST_RATED -> bestRated;
            case PRICE_LOW -> Comparator.comparing(WorkerSearchResultDto::dailyRate,
                    Comparator.nullsLast(Comparator.<BigDecimal>naturalOrder()));
            case PRICE_HIGH -> Comparator.comparing(WorkerSearchResultDto::dailyRate,
                    Comparator.nullsLast(Comparator.<BigDecimal>reverseOrder()));
            case MOST_VERIFIED -> Comparator.comparing(
                    (WorkerSearchResultDto card) -> card.mentorCheckedJobs() == null ? 0 : card.mentorCheckedJobs(),
                    Comparator.reverseOrder()).thenComparing(bestRated);
        };
        return first.thenComparing(WorkerSearchResultDto::workerId).thenComparing(WorkerSearchResultDto::skillId);
    }
}
