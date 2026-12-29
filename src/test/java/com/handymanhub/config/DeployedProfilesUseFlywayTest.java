package com.handymanhub.config;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;

import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

// Guard: with ddl-auto: update, Hibernate guesses schema changes on the deployed
// databases and Flyway never runs there, so the schema the tests check is not the
// schema users get. Every runtime profile must build it with Flyway.
class DeployedProfilesUseFlywayTest {

    @ParameterizedTest
    @ValueSource(strings = {"application.yml", "application-prod.yml", "application-railway.yml", "application-vm.yml"})
    void profileUsesFlywayAndValidatesTheSchema(String file) {
        Properties p = load(file);
        assertEquals("true", p.getProperty("spring.flyway.enabled"), file);
        assertEquals("validate", p.getProperty("spring.jpa.hibernate.ddl-auto"), file);
    }

    private Properties load(String file) {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource(file));
        Properties props = yaml.getObject();
        assertNotNull(props, file);
        return props;
    }
}
