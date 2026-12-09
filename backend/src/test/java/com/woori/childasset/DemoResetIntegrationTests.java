package com.woori.childasset;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Builds the presentation baseline exactly as production was seeded (Flyway migration + migration-local,
 * then db/demo 07-11) and runs infra/aws/demo/DemoReset.java as a separate JVM, the way the operator
 * script runs it. Regenerate the committed baseline with {@code DEMO_BASELINE_UPDATE=true} in the environment.
 */
@Tag("integration")
@Testcontainers
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class DemoResetIntegrationTests {
    @Container
    static final MySQLContainer MYSQL = new MySQLContainer(DockerImageName.parse("mysql:8.4"));

    static final Path DEMO = Path.of("..", "infra", "aws", "demo");
    static final Path BASELINE = DEMO.resolve("demo-baseline.tsv");
    static final String MOM = "d2be2612-0000-4000-8000-000000000011";
    static final String MOM2 = "d2be2612-0000-4000-8000-000000000211";
    static final String FAMILY2 = "d2be2612-0000-4000-8000-000000000201";

    static DataSource dataSource;
    static JdbcTemplate jdbc;

    @TempDir
    Path work;

    @BeforeAll
    static void seedLikeProduction() {
        dataSource = new DriverManagerDataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        jdbc = new JdbcTemplate(dataSource);
        Flyway.configure().dataSource(dataSource)
                .locations("classpath:db/migration", "classpath:db/migration-local").load().migrate();
        new TransactionTemplate(new DataSourceTransactionManager(dataSource)).executeWithoutResult(status -> {
            for (String script : List.of("07-product-catalog.sql", "08-product-catalog-local-id-optional.sql",
                    "09-insurance-refund-demo.sql", "10-demo-recommendation-setup.sql")) run(script);
            assertThat(jdbc.queryForObject("SELECT @demo_setup_ready", Boolean.class)).isTrue();
            run("11-insurance-daily-demo.sql");
        });
    }

    static void run(String script) {
        var resource = new EncodedResource(new ClassPathResource("db/demo/" + script), StandardCharsets.UTF_8);
        jdbc.execute((ConnectionCallback<Void>) connection -> {
            ScriptUtils.executeSqlScript(connection, resource);
            return null;
        });
    }

    @Test
    @Order(1)
    void committedBaselineMatchesTheSeededSchemaAndClassifiesEveryTable() throws Exception {
        Path generated = work.resolve("baseline.tsv");
        assertThat(reset("--write-baseline", generated).output()).contains("DEMO_BASELINE_WRITTEN");
        String expected = Files.readString(generated, StandardCharsets.UTF_8);
        if ("true".equals(System.getenv("DEMO_BASELINE_UPDATE"))) Files.writeString(BASELINE, expected, StandardCharsets.UTF_8);
        assertThat(BASELINE).as("regenerate with DEMO_BASELINE_UPDATE=true").exists();
        assertThat(Files.readString(BASELINE, StandardCharsets.UTF_8).replace("\r\n", "\n")).isEqualTo(expected);
        assertThat(expected).doesNotContain("$2a$").doesNotContain("$2b$");

        var result = reset("--dry-run", BASELINE);
        assertThat(result.exit()).isZero();
        assertThat(result.output()).contains("DEMO_RESET_DRY_RUN no changes");
    }

    @Test
    @Order(2)
    void applyRemovesPresentationActivityAndKeepsPasswordsAndReferenceData() throws Exception {
        String hash = "$2a$10$" + "x".repeat(53);
        jdbc.update("UPDATE users SET password_hash=? WHERE id IN (?, ?)", hash, MOM, MOM2);
        String referenceBefore = referenceSnapshot();
        var originalSeeds = seedSnapshot();

        // Activity a presenter would leave behind: a new user, family, invitation-like membership,
        // edited seed rows and sessions.
        String stranger = UUID.randomUUID().toString();
        String family = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO users (id, email, display_name, status, created_at) "
                + "VALUES (?, 'new-guardian@example.test', '새 보호자', 'ACTIVE', UTC_TIMESTAMP(6))", stranger);
        jdbc.update("INSERT INTO families (id, created_at) VALUES (?, UTC_TIMESTAMP(6))", family);
        jdbc.update("INSERT INTO family_members (family_id, user_id, role, status, joined_at) "
                + "VALUES (?, ?, 'OWNER', 'ACTIVE', UTC_TIMESTAMP(6))", family, stranger);
        jdbc.update("INSERT INTO family_members (family_id, user_id, role, status, joined_at) "
                + "VALUES (?, ?, 'GUARDIAN', 'ACTIVE', UTC_TIMESTAMP(6))", FAMILY2, stranger);
        jdbc.update("UPDATE users SET display_name='바뀐 이름' WHERE id=?", MOM2);
        jdbc.update("UPDATE family_members SET status='LEFT', left_at=UTC_TIMESTAMP(6) WHERE user_id=?", MOM2);
        jdbc.update("UPDATE finance_connections SET status='DISCONNECTED', disconnected_at=UTC_TIMESTAMP(6) "
                + "WHERE user_id=?", MOM);
        for (String user : List.of(MOM, MOM2, stranger))
            jdbc.update("INSERT INTO auth_sessions (id, user_id, created_at, expires_at) "
                    + "VALUES (?, ?, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6) + INTERVAL 1 DAY)",
                    UUID.randomUUID().toString(), user);

        var dryRun = reset("--dry-run", BASELINE);
        assertThat(dryRun.exit()).as(dryRun.output()).isZero();
        assertThat(dryRun.output()).contains("activity auth_sessions delete=3", "DEMO_RESET_DRY_RUN")
                .doesNotContain("no changes").doesNotContain(hash);
        assertThat(count("auth_sessions")).isEqualTo(3);

        var apply = reset("--apply", BASELINE);
        assertThat(apply.exit()).as(apply.output()).isZero();
        assertThat(apply.output()).contains("DEMO_RESET_APPLIED").doesNotContain(hash);
        assertThat(count("auth_sessions")).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE id=?", Integer.class, stranger)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM families WHERE id=?", Integer.class, family)).isZero();
        assertThat(seedSnapshot()).isEqualTo(originalSeeds);
        assertThat(jdbc.queryForList("SELECT password_hash FROM users WHERE id IN (?, ?)", String.class, MOM, MOM2))
                .containsOnly(hash);
        assertThat(referenceSnapshot()).isEqualTo(referenceBefore);

        assertThat(reset("--dry-run", BASELINE).output()).contains("DEMO_RESET_DRY_RUN no changes");
        assertThat(reset("--apply", BASELINE).output()).contains("DEMO_RESET_APPLIED");
    }

    @Test
    @Order(3)
    void refusesWithoutChangesWhenTheSchemaOrReferenceDataDiffers() throws Exception {
        String session = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO auth_sessions (id, user_id, created_at, expires_at) "
                + "VALUES (?, ?, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6) + INTERVAL 1 DAY)", session, MOM);

        jdbc.execute("CREATE TABLE presentation_notes (id CHAR(36) PRIMARY KEY)");
        var unknown = reset("--apply", BASELINE);
        assertThat(unknown.exit()).as(unknown.output()).isEqualTo(2);
        assertThat(unknown.output()).contains("DEMO_RESET_REFUSED unclassified tables [presentation_notes]");
        jdbc.execute("DROP TABLE presentation_notes");

        jdbc.update("UPDATE products SET status = CONCAT(status, '_') ORDER BY id LIMIT 1");
        var reference = reset("--apply", BASELINE);
        assertThat(reference.exit()).isEqualTo(2);
        assertThat(reference.output()).contains("DEMO_RESET_REFUSED reference data differs from baseline: products");
        jdbc.update("UPDATE products SET status = TRIM(TRAILING '_' FROM status)");

        assertThat(count("auth_sessions")).isEqualTo(1);
        assertThat(reset("--apply", BASELINE).output()).contains("DEMO_RESET_APPLIED");
        assertThat(count("auth_sessions")).isZero();
    }

    static long count(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM `" + table + "`", Long.class);
    }

    static Map<String, List<Map<String, Object>>> seedSnapshot() {
        return Map.of(
                "users", jdbc.queryForList("SELECT * FROM users ORDER BY id"),
                "families", jdbc.queryForList("SELECT * FROM families ORDER BY id"),
                "family_members", jdbc.queryForList("SELECT * FROM family_members ORDER BY family_id, user_id"),
                "finance_connections", jdbc.queryForList("SELECT * FROM finance_connections ORDER BY id"));
    }

    static String referenceSnapshot() {
        return jdbc.queryForList("SELECT * FROM products ORDER BY id").toString()
                + jdbc.queryForList("SELECT * FROM product_options ORDER BY id")
                + jdbc.queryForList("SELECT * FROM insurance_refund_quotes ORDER BY id")
                + jdbc.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank");
    }

    record Result(int exit, String output) {}

    /** Runs DemoReset.java as source with the MySQL driver, like the production container does. */
    Result reset(String mode, Path file) throws IOException, InterruptedException {
        String java = ProcessHandle.current().info().command().orElse("java");
        Path driver;
        try {
            driver = Path.of(Class.forName("com.mysql.cj.jdbc.Driver")
                    .getProtectionDomain().getCodeSource().getLocation().toURI());
        } catch (ReflectiveOperationException | java.net.URISyntaxException e) {
            throw new IllegalStateException(e);
        }
        List<String> command = new ArrayList<>(List.of(java, "--class-path", driver.toString(),
                DEMO.resolve("DemoReset.java").toString(), mode, file.toAbsolutePath().toString()));
        var builder = new ProcessBuilder(command).redirectErrorStream(true);
        builder.environment().put("SPRING_DATASOURCE_URL", MYSQL.getJdbcUrl());
        builder.environment().put("DB_USERNAME", MYSQL.getUsername());
        builder.environment().put("DB_PASSWORD", MYSQL.getPassword());
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertThat(process.waitFor(120, TimeUnit.SECONDS)).isTrue();
        return new Result(process.exitValue(), output);
    }
}
