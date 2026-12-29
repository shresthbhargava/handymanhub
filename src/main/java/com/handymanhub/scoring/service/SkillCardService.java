package com.handymanhub.scoring.service;

import com.handymanhub.catalogue.TaskInfo;
import com.handymanhub.catalogue.TradeCatalogue;
import com.handymanhub.identity.ProfileDirectory;
import com.handymanhub.identity.User;
import com.handymanhub.identity.WorkerRef;
import com.handymanhub.scoring.Competency;
import com.handymanhub.scoring.TaskScore;
import com.handymanhub.scoring.TradeCompetency;
import com.handymanhub.scoring.VciCalculator;
import com.handymanhub.scoring.dto.SkillCardDto;
import com.handymanhub.shared.ResourceNotFoundException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** Who may see which worker's competency, and its shape on the wire. */
@Service
@Transactional(readOnly = true)
public class SkillCardService {

    private final Competency competency;
    private final ProfileDirectory profiles;
    private final TradeCatalogue catalogue;

    public SkillCardService(Competency competency, ProfileDirectory profiles, TradeCatalogue catalogue) {
        this.competency = competency;
        this.profiles = profiles;
        this.catalogue = catalogue;
    }

    public SkillCardDto ownCard(User actor) {
        WorkerRef worker = profiles.workerByUserId(actor.getId())
                .orElseThrow(() -> new AccessDeniedException("No worker profile"));
        return toDto(competency.forWorker(worker.workerProfileId()), false);
    }

    public SkillCardDto explanation(Long workerListingId, User actor) {
        // The role before any lookup, so a refused caller learns nothing about which listings exist.
        // No mentors: each term carries the raters' mean, which would unblind a later rating.
        User.Role role = actor.getRole();
        if (role != User.Role.WORKER && role != User.Role.ADMIN) {
            throw new AccessDeniedException("Not allowed to read competency");
        }
        // To a worker, another participant's listing answers exactly like an
        // unknown or unlinked one, so no worker learns which listings are pilot ones.
        WorkerRef worker = profiles.workerByListingId(workerListingId)
                .filter(w -> role == User.Role.ADMIN || w.userId().equals(actor.getId()))
                .orElseThrow(() -> new ResourceNotFoundException("Worker", workerListingId));
        return toDto(competency.forWorker(worker.workerProfileId()), true);
    }

    private SkillCardDto toDto(List<TradeCompetency> trades, boolean withTerms) {
        return new SkillCardDto(VciCalculator.FORMULA_VERSION, true, trades.stream()
                .map(t -> new SkillCardDto.Trade(t.tradeCode(), t.nameEn(), t.nameHi(), t.level().level(),
                        t.level().tradeScore(), t.level().safetyCapped(), t.evidenceCount(),
                        t.tasks().stream().map(score -> toDto(score, withTerms)).toList()))
                .toList());
    }

    private SkillCardDto.Task toDto(TaskScore score, boolean withTerms) {
        TaskInfo task = catalogue.findTask(score.taskId()).orElseThrow();
        return new SkillCardDto.Task(score.code(), task.nameEn(), task.nameHi(), score.score(), score.nEff(),
                score.levelShown(), withTerms ? score.terms() : null);
    }
}
