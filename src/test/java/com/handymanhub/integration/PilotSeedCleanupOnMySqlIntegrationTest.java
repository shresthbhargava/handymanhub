package com.handymanhub.integration;

import com.handymanhub.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

// PilotSeedCleanupTest proves what db/pilot/afterMigrate.sql deletes, on H2.
// This proves MySQL 8.4 accepts every statement (no error 1093, no multi-table
// DELETE). Only CI's MySQL job sets a MySQL datasource; on H2 it is skipped.
// The database is shared with the other test classes, and they read the V7
// seed rows, so the statements run in one transaction that is rolled back.
@EnabledIfEnvironmentVariable(named = "SPRING_DATASOURCE_URL", matches = "jdbc:mysql:.*")
class PilotSeedCleanupOnMySqlIntegrationTest extends AbstractIntegrationTest {

    private static final List<String> TABLES =
            List.of("reviews", "bookings", "worker_skills", "workers", "customers", "contractors", "skills");

    @Autowired DataSource dataSource;

    @Test
    void mySqlAcceptsTheCleanUpAndTheRollbackKeepsTheSharedSeed() throws Exception {
        try (Connection c = dataSource.getConnection()) {
            List<Integer> before = counts(c);
            c.setAutoCommit(false);
            try {
                ScriptUtils.executeSqlScript(c, new ClassPathResource("db/pilot/afterMigrate.sql"));

                // Step 1 has no conditions beyond the seed customer, so this holds
                // whatever the other test classes added.
                assertEquals(0, count(c, "SELECT COUNT(*) FROM bookings b JOIN customers c ON c.id = b.customer_id "
                        + "WHERE c.name = 'Priya Sharma' AND c.phone = '9811223344'"));
            } finally {
                c.rollback();
                c.setAutoCommit(true);
            }
            assertEquals(before, counts(c));
        }
    }

    private static List<Integer> counts(Connection c) throws Exception {
        List<Integer> counts = new ArrayList<>();
        for (String table : TABLES) {
            counts.add(count(c, "SELECT COUNT(*) FROM " + table));
        }
        return counts;
    }

    private static int count(Connection c, String sql) throws Exception {
        try (Statement s = c.createStatement(); ResultSet r = s.executeQuery(sql)) {
            r.next();
            return r.getInt(1);
        }
    }
}
