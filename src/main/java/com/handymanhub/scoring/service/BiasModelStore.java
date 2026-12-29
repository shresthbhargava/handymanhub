package com.handymanhub.scoring.service;

import com.handymanhub.scoring.BiasModel;
import com.handymanhub.scoring.MentorLeniency;
import com.handymanhub.scoring.model.BiasModelRun;
import com.handymanhub.scoring.model.MentorLeniencyRow;
import com.handymanhub.scoring.repository.BiasModelRunRepository;
import com.handymanhub.scoring.repository.MentorLeniencyRowRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * Bias model runs in the database. A run and its rows are written in one
 * transaction, so a reader sees all of a run or none of it, and two runs
 * written at once are two separate runs. The current model is the run with
 * the highest id.
 */
@Service
public class BiasModelStore {

    private final BiasModelRunRepository runs;
    private final MentorLeniencyRowRepository rows;

    public BiasModelStore(BiasModelRunRepository runs, MentorLeniencyRowRepository rows) {
        this.runs = runs;
        this.rows = rows;
    }

    /** Stores a computed model as a new run, even one with no mentors, and returns it as stored. */
    @Transactional
    public BiasModel save(BiasModel computed, Instant computedAt) {
        BiasModelRun run = runs.save(new BiasModelRun(computed.version(),
                computedAt.truncatedTo(ChronoUnit.MICROS), computed.itemsUsed()));
        rows.saveAll(computed.mentors().stream()
                .map(m -> new MentorLeniencyRow(run.getId(), m.mentorProfileId(), m.leniency(), m.coRatedItems(),
                        m.shrunk()))
                .toList());
        rows.flush();
        return load(run);
    }

    /** The latest run, or {@link BiasModel#EMPTY} when there has been none. */
    @Transactional(readOnly = true)
    public BiasModel current() {
        return runs.findTopByOrderByIdDesc().map(this::load).orElse(BiasModel.EMPTY);
    }

    private BiasModel load(BiasModelRun run) {
        List<MentorLeniency> mentors = rows.findByRunIdOrderByMentorProfileIdAsc(run.getId()).stream()
                .map(r -> new MentorLeniency(r.getMentorProfileId(), r.getLeniency(), r.getCoRatedItems(),
                        r.getShrunk()))
                .toList();
        return new BiasModel(run.getId(), run.getModelVersion(), run.getComputedAt(), run.getItemsUsed(), mentors);
    }
}
