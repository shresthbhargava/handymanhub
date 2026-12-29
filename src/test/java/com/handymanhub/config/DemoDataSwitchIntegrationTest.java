package com.handymanhub.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import static org.junit.jupiter.api.Assertions.assertEquals;

// With app.seed.demo-data=false (the pilot server) an empty marketplace stays
// empty. Otherwise DataInitializer would bring the demo customer and workers
// back on the start after the clean-up emptied the tables.
// Own empty database, and the whole datasource pinned: CI's MySQL job sets the
// driver, dialect and Flyway through environment variables.
@SpringBootTest
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "app.seed.demo-data=false",
        "spring.datasource.url=jdbc:h2:mem:no_demo_data_test;MODE=MySQL",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect",
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop"})
class DemoDataSwitchIntegrationTest {

    @Autowired JdbcTemplate jdbc;

    @Test
    void withDemoDataOffAnEmptyMarketplaceStaysEmpty() {
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM customers", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM workers", Integer.class));
    }
}
