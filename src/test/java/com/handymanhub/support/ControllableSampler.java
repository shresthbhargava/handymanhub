package com.handymanhub.support;

import com.handymanhub.assessment.service.SecondRaterSampler;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.context.annotation.Primary;

import java.util.UUID;

/**
 * Stands in for the random 20% audit draw. One instance is shared by every test
 * using the cached context, so a test that depends on the answer sets it first.
 */
@TestComponent
@Primary
public class ControllableSampler implements SecondRaterSampler {

    private volatile boolean sampled;

    public void set(boolean sampled) {
        this.sampled = sampled;
    }

    @Override
    public boolean sampleForAudit(UUID evidenceId) {
        return sampled;
    }
}
