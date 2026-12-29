package com.handymanhub.config;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;

import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

// The pilot server runs the vm profile. Real participants are onboarded there,
// so it must never hold or bring back the demo data.
class VmProfileConfigTest {

    private static Properties vm;

    @BeforeAll
    static void load() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application-vm.yml"));
        vm = yaml.getObject();
        assertNotNull(vm);
    }

    // db/pilot holds afterMigrate.sql, which removes the V7 demo rows.
    @Test
    void flywayAlsoRunsThePilotCleanUp() {
        assertEquals("classpath:db/migration,classpath:db/pilot", vm.getProperty("spring.flyway.locations"));
    }

    @Test
    void demoDataIsNeverSeeded() {
        assertEquals("false", vm.getProperty("app.seed.demo-data"));
    }

    // Participants are onboarded by an admin; nobody signs themselves up.
    @Test
    void selfRegistrationIsClosed() {
        assertEquals("false", vm.getProperty("app.registration.enabled"));
    }

    // The pilot has no marketplace: worker, review, skill and contractor reads are admin-only.
    @Test
    void theMarketplaceIsClosed() {
        assertEquals("false", vm.getProperty("app.marketplace.public"));
    }
}
