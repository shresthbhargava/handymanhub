package com.handymanhub;

import com.handymanhub.support.ClockTestConfig;
import com.handymanhub.support.ControllableSampler;
import com.handymanhub.support.FailableMediaStore;
import com.handymanhub.support.PilotFixtures;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

// Uses H2 in-memory DB configured in application-test.yml
// No Docker needed — schema created by Hibernate from JPA entities
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import({ClockTestConfig.class, PilotFixtures.class, ControllableSampler.class,
        FailableMediaStore.class})
public abstract class AbstractIntegrationTest {
}