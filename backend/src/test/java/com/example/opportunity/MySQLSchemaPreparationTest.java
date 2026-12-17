package com.example.opportunity;

import java.sql.DriverManager;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/** Explicitly invoked to prepare a completely empty MySQL database for migration. */
@EnabledIfEnvironmentVariable(named = "MYSQL_PREPARE_CONFIRM", matches = "EMPTY_DATABASE_ONLY")
class MySQLSchemaPreparationTest {
    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Missing " + name);
        return value;
    }

    @Test
    void prepareEmptyDatabase() throws Exception {
        String url = required("MYSQL_JDBC_URL");
        if (!url.startsWith("jdbc:mysql:")) throw new IllegalArgumentException("A MySQL JDBC URL is required");
        String user = required("MYSQL_USER");
        String password = required("MYSQL_PASSWORD");
        try (var connection = DriverManager.getConnection(url, user, password);
             var statement = connection.createStatement();
             var result = statement.executeQuery("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE()")) {
            if (!result.next() || result.getInt(1) != 0) {
                throw new IllegalStateException("Target database must be completely empty");
            }
        }
        Flyway.configure().dataSource(url, user, password)
                .locations("classpath:db/mysql-migration").load().migrate();
    }
}
