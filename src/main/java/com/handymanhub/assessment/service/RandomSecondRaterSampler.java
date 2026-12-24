package com.handymanhub.assessment.service;

import org.springframework.stereotype.Component;

import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

@Component
public class RandomSecondRaterSampler implements SecondRaterSampler {

    private static final double AUDIT_RATE = 0.20;

    @Override
    public boolean sampleForAudit(UUID evidenceId) {
        return ThreadLocalRandom.current().nextDouble() < AUDIT_RATE;
    }
}
