package com.handymanhub.integration;

import com.handymanhub.AbstractIntegrationTest;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.TestPropertySource;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

// The demo profile runs on H2 in MySQL mode, so the migrations must run there too,
// and Hibernate must accept the schema they produce.
// Own database: the other integration tests share handymanhub_test, and their
// cached contexts keep it open with Hibernate-built tables, which Flyway would
// then trip over depending on which test class ran first.
// The whole datasource is pinned, not just the URL: CI's MySQL job sets the
// driver and dialect through environment variables, and this test is about H2.
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:flyway_migrations_test;MODE=MySQL",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect",
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate"})
class FlywayOnH2IntegrationTest extends AbstractIntegrationTest {

    @Autowired Flyway flyway;
    @Autowired JdbcTemplate jdbc;

    @Test
    void allMigrationsApplyOnH2AndMatchTheEntities() {
        // Starting the context ran migrate + Hibernate validate; reaching here means both passed.
        assertEquals("45", flyway.info().current().getVersion().getVersion());
    }

    // The other tests' schema comes from the entities, which carry no checks.
    @Test
    void onlyAWithdrawnAccountMayHaveNeitherEmailNorPhone() {
        String insert = "INSERT INTO users (name, password, role, withdrawn_at) VALUES ('x', 'x', 'WORKER', ";

        DataIntegrityViolationException refused = assertThrows(DataIntegrityViolationException.class,
                () -> jdbc.update(insert + "NULL)"));
        assertTrue(refused.getMessage().toUpperCase().contains("CHK_USERS_EMAIL_PHONE_OR_WITHDRAWN"),
                refused.getMessage());
        assertEquals(1, jdbc.update(insert + "CURRENT_TIMESTAMP)"));
    }

    // V31: a booking has at most one evidence item. The index is the last guard
    // behind the service's check.
    @Test
    void twoEvidenceRowsCannotNameOneBooking() {
        jdbc.update("INSERT INTO users (name, email, password, role) "
                + "VALUES ('x', 'v31@test.invalid', 'x', 'WORKER')");
        Long user = jdbc.queryForObject("SELECT id FROM users WHERE email = 'v31@test.invalid'", Long.class);
        jdbc.update("INSERT INTO worker_profiles (user_id, worker_id, district) "
                + "VALUES (?, (SELECT MIN(id) FROM workers), 'x')", user);
        String insert = "INSERT INTO evidence (id, worker_profile_id, task_id, booking_id, capture_mode, "
                + "captured_by_user_id, server_received_at, status, version) VALUES (?, "
                + "(SELECT id FROM worker_profiles WHERE user_id = " + user + "), (SELECT MIN(id) FROM tasks), "
                + "(SELECT MIN(id) FROM bookings), 'SELF', " + user + ", CURRENT_TIMESTAMP, 'DRAFT', 0)";
        assertEquals(1, jdbc.update(insert, UUID.randomUUID().toString()));

        DataIntegrityViolationException refused = assertThrows(DataIntegrityViolationException.class,
                () -> jdbc.update(insert, UUID.randomUUID().toString()));
        assertTrue(refused.getMessage().toUpperCase().contains("UQ_EVIDENCE_BOOKING"), refused.getMessage());
    }

    // V13 and V45: one review per booking, and each part of a detailed rating 1-5
    // or left out. The constraints are the last guard behind ReviewService's checks.
    @Test
    void aBookingHasOneReviewAndEachPartIsOneToFive() {
        Long booking = jdbc.queryForObject("SELECT MAX(id) FROM bookings", Long.class);
        String insert = "INSERT INTO reviews (booking_id, customer_id, worker_id, rating, punctuality) "
                + "SELECT id, customer_id, worker_id, 4, ? FROM bookings WHERE id = " + booking;

        DataIntegrityViolationException outOfRange = assertThrows(DataIntegrityViolationException.class,
                () -> jdbc.update(insert, 6));
        assertTrue(outOfRange.getMessage().toUpperCase().contains("CHK_REVIEW_PUNCTUALITY"), outOfRange.getMessage());
        assertEquals(1, jdbc.update(insert, (Object) null));

        DataIntegrityViolationException second = assertThrows(DataIntegrityViolationException.class,
                () -> jdbc.update(insert, 5));
        assertTrue(second.getMessage().toUpperCase().contains("UK_REVIEW_BOOKING"), second.getMessage());
        jdbc.update("DELETE FROM reviews WHERE booking_id = ?", booking);
    }

    // A database that Hibernate built (the old ddl-auto: update deployments) has
    // tables but no Flyway history. Startup must fail loudly there, not baseline
    // over a schema that is not the one the migrations describe.
    @Test
    void flywayRefusesANonEmptySchemaWithoutHistory() throws Exception {
        // DB_CLOSE_DELAY=-1 keeps the in-memory database alive after the setup
        // connection closes; without it Flyway would connect to a fresh, empty one.
        DataSource ds = new DriverManagerDataSource(
                "jdbc:h2:mem:legacy_" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
        try (Connection c = ds.getConnection()) {
            c.createStatement().execute("CREATE TABLE workers (id BIGINT)");
        }
        Flyway legacy = Flyway.configure().dataSource(ds).locations("classpath:db/migration").load();

        FlywayException e = assertThrows(FlywayException.class, legacy::migrate);
        assertTrue(e.getMessage().contains("non-empty schema"), e.getMessage());
    }
}
