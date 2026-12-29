package com.handymanhub.config;

import com.handymanhub.scoring.BiasModelService;
import com.handymanhub.scoring.service.NightlyBiasModelJob;
import com.handymanhub.shared.config.SchedulingConfig;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;

import static org.junit.jupiter.api.Assertions.*;

class SchedulingConfigTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(SchedulingConfig.class);

    @Test
    void schedulingIsOnUnlessSwitchedOff() {
        runner.run(context -> assertEquals(1,
                context.getBeanNamesForType(ScheduledAnnotationBeanPostProcessor.class).length));
        runner.withPropertyValues("app.scheduling.enabled=true").run(context -> assertEquals(1,
                context.getBeanNamesForType(ScheduledAnnotationBeanPostProcessor.class).length));
        runner.withPropertyValues("app.scheduling.enabled=false").run(context -> assertEquals(0,
                context.getBeanNamesForType(ScheduledAnnotationBeanPostProcessor.class).length));
    }

    // Spring Modulith's moments enable scheduling too, so the job itself obeys the switch.
    @Test
    void theNightlyJobExistsOnlyWithSchedulingOn() {
        ApplicationContextRunner job = new ApplicationContextRunner()
                .withBean(BiasModelService.class, () -> Mockito.mock(BiasModelService.class))
                .withUserConfiguration(NightlyBiasModelJob.class);

        job.run(context -> assertEquals(1, context.getBeanNamesForType(NightlyBiasModelJob.class).length));
        job.withPropertyValues("app.scheduling.enabled=false")
                .run(context -> assertEquals(0, context.getBeanNamesForType(NightlyBiasModelJob.class).length));
    }

    // 01:00 in India every night, whatever the server's zone.
    @Test
    void theBiasModelIsRecomputedAt1amIndiaTime() throws Exception {
        Scheduled scheduled = NightlyBiasModelJob.class.getMethod("recompute").getAnnotation(Scheduled.class);

        assertNotNull(scheduled);
        assertEquals("0 0 1 * * *", scheduled.cron());
        assertEquals("Asia/Kolkata", scheduled.zone());
    }
}
