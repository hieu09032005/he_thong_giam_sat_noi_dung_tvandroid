package com.tvmonitoring.backend.security;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.time.Instant;
import java.util.Base64;
import java.util.Comparator;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;

@EnabledIfEnvironmentVariable(named = "BE04_PRESERVE_DB_URL",
        matches = "jdbc:mysql://127\\.0\\.0\\.1:(?!3306/)[0-9]{1,5}/tvmonitoring_be04_preserve_test")
@SpringBootTest
class MigrationPreservationMysqlTest {
    private static final String PASSWORD = "FixturePassword123!";
    private static Path v1Location;

    @Autowired JdbcTemplate jdbc;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        prepareV1Database();
        registry.add("spring.datasource.url", () -> System.getenv("BE04_PRESERVE_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv("BE04_PRESERVE_DB_USERNAME"));
        registry.add("spring.datasource.password", () -> System.getenv("BE04_PRESERVE_DB_PASSWORD"));
        registry.add("tvmonitoring.security.jwt-secret", MigrationPreservationMysqlTest::secret);
        registry.add("tvmonitoring.security.pairing-secret", MigrationPreservationMysqlTest::secret);
    }

    @Test
    void v3PreservesRowsCreatedByV1AndAddsMonitoringAndPolicyTables() {
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE email = 'v1-preserved@example.test'", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM devices WHERE agent_id = '11111111-1111-4111-8111-111111111111'", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM device_pairing_codes WHERE user_id = 1", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM device_tokens WHERE device_id = 1", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE version = '1' AND success = 1", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE version = '2' AND success = 1", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE version = '3' AND success = 1", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'devices' AND column_name = 'policy_revision'", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name = 'device_applications'", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name = 'daily_app_usage'", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name = 'app_policies'", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name = 'policy_violations'", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT policy_revision FROM devices WHERE id = 1", Integer.class));
    }

    @AfterAll
    static void cleanupV1Location() throws Exception {
        if (v1Location != null && Files.exists(v1Location)) {
            try (var paths = Files.walk(v1Location)) {
                paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                    try { Files.deleteIfExists(path); } catch (Exception ignored) { }
                });
            }
        }
    }

    private static void prepareV1Database() {
        if (v1Location != null) return;
        try {
            String url = System.getenv("BE04_PRESERVE_DB_URL");
            String username = System.getenv("BE04_PRESERVE_DB_USERNAME");
            String password = System.getenv("BE04_PRESERVE_DB_PASSWORD");
            v1Location = Files.createTempDirectory("tvmonitoring-v1-migration");
            Path migration = Files.createDirectories(v1Location.resolve("db/migration"))
                    .resolve("V1__parent_accounts_and_devices.sql");
            Files.copy(Path.of("src/main/resources/db/migration/V1__parent_accounts_and_devices.sql"), migration);
            Flyway.configure().dataSource(url, username, password)
                    .locations("filesystem:" + v1Location.resolve("db/migration"))
                    .load().migrate();
            try (var connection = DriverManager.getConnection(url, username, password);
                 var statement = connection.createStatement()) {
                statement.executeUpdate("INSERT INTO users (id, email, password_hash, display_name, created_at, updated_at) VALUES (1, 'v1-preserved@example.test', REPEAT('x', 60), 'V1 Parent', UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))");
                statement.executeUpdate("INSERT INTO devices (id, owner_id, agent_id, device_name, paired_at, created_at, updated_at) VALUES (1, 1, '11111111-1111-4111-8111-111111111111', 'V1 TV', UTC_TIMESTAMP(6), UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))");
                statement.executeUpdate("INSERT INTO device_pairing_codes (user_id, code_hash, created_at, expires_at) VALUES (1, REPEAT('a', 64), UTC_TIMESTAMP(6), DATE_ADD(UTC_TIMESTAMP(6), INTERVAL 5 MINUTE))");
                statement.executeUpdate("INSERT INTO device_tokens (device_id, token_hash, created_at) VALUES (1, REPEAT('b', 64), UTC_TIMESTAMP(6))");
            }
        } catch (Exception failure) {
            throw new IllegalStateException("Could not prepare V1 preservation database", failure);
        }
    }

    private static String secret() {
        byte[] bytes = new byte[32];
        new java.security.SecureRandom().nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }
}
