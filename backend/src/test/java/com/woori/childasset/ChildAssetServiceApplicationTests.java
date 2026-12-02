package com.woori.childasset;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = "spring.jpa.hibernate.ddl-auto=none")
@Tag("integration")
class ChildAssetServiceApplicationTests {

	@Autowired
	Flyway flyway;

	@Autowired
	JdbcTemplate jdbcTemplate;


	@Test
	void appliesInitialMigrationsAndValidatesHistory() {
		assertThat(flyway.info().applied())
				.extracting(info -> info.getVersion().getVersion())
				.contains("1", "2");

		assertThat(flyway.info().pending()).isEmpty();

		flyway.validate();
	}

	@Test
	void createsInitialDomainTables() {
		var tables = jdbcTemplate.queryForList("""
        SELECT TABLE_NAME
        FROM information_schema.TABLES
        WHERE TABLE_SCHEMA = DATABASE()
          AND TABLE_TYPE = 'BASE TABLE'
          AND TABLE_NAME <> 'flyway_schema_history'
        """, String.class);

		assertThat(tables)
				.hasSizeGreaterThanOrEqualTo(51)
				.contains(
						"users",
						"families",
						"family_members",
						"children",
						"finance_consents",
						"bank_accounts",
						"bank_transactions",
						"goals",
						"products",
						"plans",
						"plan_holdings",
						"banking_operations",
						"goal_maturity_receipts"
				);
	}


	@Test
	void usesMySql84WithInnoDbAndUtf8mb4() {
		assertThat(jdbcTemplate.queryForObject("SELECT VERSION()", String.class)).startsWith("8.4.");
		assertThat(jdbcTemplate.queryForObject("SELECT @@default_storage_engine", String.class))
				.isEqualToIgnoringCase("InnoDB");
		assertThat(jdbcTemplate.queryForObject("SELECT @@character_set_database", String.class))
				.isEqualTo("utf8mb4");
	}

}
