package com.handymanhub.config;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import javax.sql.DataSource;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

// db/pilot/afterMigrate.sql runs after every migrate on the pilot server and
// removes the V7/V9/V10 demo rows, whose phone numbers would block real workers.
// It must keep every real row, and every demo listing an onboarding has linked.
// Each test has its own H2 database, migrated by Flyway (not built by Hibernate).
class PilotSeedCleanupTest {

    private static final String MIGRATIONS = "classpath:db/migration";
    private static final String PILOT = "classpath:db/pilot";

    private DataSource dataSource;
    private JdbcTemplate jdbc;

    @BeforeEach
    void freshDatabase() {
        // DB_CLOSE_DELAY=-1 keeps the in-memory database between connections.
        dataSource = new DriverManagerDataSource(
                "jdbc:h2:mem:pilot_cleanup_" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
        jdbc = new JdbcTemplate(dataSource);
    }

    @AfterEach
    void dropDatabase() {
        jdbc.execute("SHUTDOWN");
    }

    @Test
    void aFreshPilotDatabaseEndsWithNoDemoRowsAndASecondMigrateIsANoOp() {
        flyway(MIGRATIONS, PILOT).migrate();

        assertEquals(0, count("workers"));
        assertEquals(0, count("customers"));
        assertEquals(0, count("contractors"));
        assertEquals(0, count("bookings"));
        assertEquals(0, count("worker_skills"));
        assertEquals(10, count("skills"));

        jdbc.update("INSERT INTO workers (name, phone, pincode, daily_rate, available) "
                + "VALUES ('Real Worker', '9000000001', '462001', 600.00, 1)");
        int history = count("\"flyway_schema_history\"");

        MigrateResult again = flyway(MIGRATIONS, PILOT).migrate();

        assertEquals(0, again.migrationsExecuted);
        assertEquals(history, count("\"flyway_schema_history\""));
        assertEquals(List.of("Real Worker"), jdbc.queryForList("SELECT name FROM workers", String.class));
        assertEquals(10, count("skills"));
    }

    // The pilot server's database was migrated before the clean-up existed, so
    // it holds the demo rows, and an onboarding may have linked one of them.
    // V31 makes evidence.booking_id a foreign key. A database that ran without
    // the pilot profile can hold evidence of a demo booking: the clean-up must
    // still delete the booking, and keep the evidence.
    @Test
    void evidenceOfADemoBookingIsUnlinkedSoTheCleanUpStillRuns() {
        flyway(MIGRATIONS).migrate();
        Long suresh = id("SELECT id FROM workers WHERE name = 'Suresh Chauhan' AND phone = '9611001122'");
        jdbc.update("INSERT INTO users (name, email, password, role) "
                + "VALUES ('Suresh Chauhan', 'suresh@pilot.test', 'x', 'WORKER')");
        Long user = id("SELECT id FROM users WHERE email = 'suresh@pilot.test'");
        jdbc.update("INSERT INTO worker_profiles (user_id, worker_id, district) VALUES (?, ?, 'Bhopal')", user, suresh);
        Long profile = id("SELECT id FROM worker_profiles");
        Long task = id("SELECT MIN(id) FROM tasks");
        Long demoBooking = id("SELECT MIN(id) FROM bookings");
        jdbc.update("INSERT INTO customers (name, phone, email) VALUES ('Real', '9000000003', 'real@real.test')");
        Long real = id("SELECT id FROM customers WHERE phone = '9000000003'");
        jdbc.update("INSERT INTO bookings (customer_id, worker_id, skill_id, scheduled_date, status) "
                + "VALUES (?, ?, 1, CURRENT_DATE, 'COMPLETED')", real, suresh);
        Long realBooking = id("SELECT id FROM bookings WHERE customer_id = " + real);
        for (Long booking : List.of(demoBooking, realBooking)) {
            jdbc.update("INSERT INTO evidence (id, worker_profile_id, task_id, booking_id, capture_mode, "
                    + "captured_by_user_id, server_received_at, status, version) "
                    + "VALUES (?, ?, ?, ?, 'SELF', ?, CURRENT_TIMESTAMP, 'DRAFT', 0)",
                    UUID.randomUUID().toString(), profile, task, booking, user);
        }

        flyway(MIGRATIONS, PILOT).migrate();

        assertEquals(1, count("bookings"));
        assertEquals(2, count("evidence"));
        assertEquals(List.of(realBooking),
                jdbc.queryForList("SELECT booking_id FROM evidence WHERE booking_id IS NOT NULL", Long.class));
    }

    @Test
    void anExistingDatabaseKeepsItsRealRowsAndLinkedListings() {
        flyway(MIGRATIONS).migrate();
        assertEquals(7, count("workers"));

        Long suresh = id("SELECT id FROM workers WHERE name = 'Suresh Chauhan' AND phone = '9611001122'");
        Long ramesh = id("SELECT id FROM contractors WHERE name = 'Ramesh Kumar' AND phone = '9711001122'");
        jdbc.update("INSERT INTO users (name, email, password, role) "
                + "VALUES ('Suresh Chauhan', 'suresh@pilot.test', 'x', 'WORKER')");
        Long user = id("SELECT id FROM users WHERE email = 'suresh@pilot.test'");
        jdbc.update("INSERT INTO worker_profiles (user_id, worker_id, district) VALUES (?, ?, 'Bhopal')", user, suresh);

        // A seed name with another phone is someone else, for workers and customers alike.
        jdbc.update("INSERT INTO workers (name, phone, pincode, daily_rate, available) "
                + "VALUES ('Geeta Bai', '9000000002', '462001', 500.00, 1)");
        jdbc.update("INSERT INTO customers (name, phone, email) "
                + "VALUES ('Priya Sharma', '9000000003', 'priya@real.test')");
        // A real customer's booking of an unlinked seed worker: the worker and his
        // contractor (Santosh, named by nothing else once the demo bookings go)
        // stay, as the booking points at them; his skills go.
        Long raju = id("SELECT id FROM workers WHERE name = 'Raju Prasad' AND phone = '9633003344'");
        Long santosh = id("SELECT id FROM contractors WHERE name = 'Santosh Yadav' AND phone = '9722002233'");
        jdbc.update("INSERT INTO bookings (customer_id, worker_id, skill_id, scheduled_date, status) "
                + "SELECT c.id, ?, 1, '2027-02-01', 'PENDING' FROM customers c WHERE c.email = 'priya@real.test'",
                raju);
        // A review on a demo booking: reviews must go before bookings.
        Long booking = id("SELECT id FROM bookings WHERE status = 'COMPLETED' AND worker_id IS NOT NULL "
                + "ORDER BY id LIMIT 1");
        jdbc.update("INSERT INTO reviews (booking_id, customer_id, worker_id, rating) "
                + "SELECT id, customer_id, worker_id, 5 FROM bookings WHERE id = ?", booking);

        flyway(MIGRATIONS, PILOT).migrate();

        assertEquals(0, count("reviews"));
        assertEquals(List.of(raju), jdbc.queryForList("SELECT worker_id FROM bookings", Long.class));
        assertEquals(List.of(Map.of("NAME", "Suresh Chauhan", "PHONE", "9611001122"),
                        Map.of("NAME", "Raju Prasad", "PHONE", "9633003344"),
                        Map.of("NAME", "Geeta Bai", "PHONE", "9000000002")),
                jdbc.queryForList("SELECT name, phone FROM workers ORDER BY id"));
        // The linked listing keeps its contractor and its skills; the booked one its contractor.
        assertEquals(ramesh, id("SELECT contractor_id FROM workers WHERE id = " + suresh));
        assertEquals(santosh, id("SELECT contractor_id FROM workers WHERE id = " + raju));
        assertEquals(List.of(ramesh, santosh), jdbc.queryForList("SELECT id FROM contractors ORDER BY id", Long.class));
        assertEquals(count("worker_skills"),
                jdbc.queryForObject("SELECT COUNT(*) FROM worker_skills WHERE worker_id = ?", Integer.class, suresh));
        assertEquals(2, count("worker_skills"));
        assertEquals(List.of("priya@real.test"), jdbc.queryForList("SELECT email FROM customers", String.class));
        assertEquals(1, count("worker_profiles"));
        assertEquals(10, count("skills"));
    }

    private Flyway flyway(String... locations) {
        return Flyway.configure().dataSource(dataSource).locations(locations).load();
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    private Long id(String sql) {
        return jdbc.queryForObject(sql, Long.class);
    }
}
