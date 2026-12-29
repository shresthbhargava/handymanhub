package com.handymanhub.scoring.service;

import com.handymanhub.audit.AuditActor;
import com.handymanhub.scoring.BiasModelService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Recomputes the bias model every night at 01:00 India time (spec 4.6). Off,
 * with the rest of scheduling, when app.scheduling.enabled is false. The bean
 * itself is conditional because Spring Modulith's moments also enable
 * scheduling, so SchedulingConfig alone would not keep the job from running.
 */
@Component
@ConditionalOnProperty(name = "app.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class NightlyBiasModelJob {

    private static final Logger log = LoggerFactory.getLogger(NightlyBiasModelJob.class);

    private final BiasModelService biasModels;

    public NightlyBiasModelJob(BiasModelService biasModels) {
        this.biasModels = biasModels;
    }

    @Scheduled(cron = "0 0 1 * * *", zone = "Asia/Kolkata")
    public void recompute() {
        var model = biasModels.recompute(AuditActor.system());
        log.info("Bias model recomputed: {}, {} mentors from {} co-rated items",
                model.label(), model.mentors().size(), model.itemsUsed());
    }
}
