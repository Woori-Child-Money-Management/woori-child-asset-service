package com.woori.childasset;

import static com.woori.childasset.portfolio.allocation.application.AssetClass.BOND_FUND;
import static com.woori.childasset.portfolio.allocation.application.AssetClass.CASH;
import static com.woori.childasset.portfolio.allocation.application.AssetClass.EQUITY_FUND;
import static com.woori.childasset.portfolio.allocation.application.AssetClass.INSURANCE;
import static com.woori.childasset.portfolio.allocation.application.AssetClass.SAVINGS;
import static com.woori.childasset.portfolio.combination.application.PortfolioCombinationEngine.InsuranceBudgetPolicy.EXCLUDE_IF_NOT_VERIFIED;
import static com.woori.childasset.portfolio.context.application.ProfileInput.InvestmentType.BALANCED_RISK;
import static com.woori.childasset.portfolio.context.application.ProfileInput.PreferenceAssessment.FINAL;
import static com.woori.childasset.portfolio.context.application.ProfileInput.PreferenceType.BALANCED;
import static com.woori.childasset.portfolio.product.application.EffectiveProductConditions.Mode.DEMO;
import static com.woori.childasset.portfolio.product.application.EffectiveProductConditions.Mode.STRICT;
import static org.assertj.core.api.Assertions.assertThat;

import com.woori.childasset.portfolio.allocation.application.AssetAllocationService;
import com.woori.childasset.portfolio.combination.application.PortfolioCombinationEngine;
import com.woori.childasset.portfolio.context.application.InvestmentProfileService;
import com.woori.childasset.portfolio.context.application.ProfileInput;
import com.woori.childasset.portfolio.context.application.RecommendationContext;
import com.woori.childasset.portfolio.context.application.RecommendationContext.ApplicantFacts;
import com.woori.childasset.portfolio.context.application.RecommendationContext.BudgetBasis;
import com.woori.childasset.portfolio.context.application.RecommendationContext.CatalogReference;
import com.woori.childasset.portfolio.context.application.RecommendationContext.HouseholdBudget;
import com.woori.childasset.portfolio.context.application.RecommendationContext.Target;
import com.woori.childasset.portfolio.context.application.RecommendationContextService;
import com.woori.childasset.portfolio.context.application.RecommendationContextService.ConfirmedAnalysis;
import com.woori.childasset.portfolio.context.application.RecommendationContextService.FamilyAccess;
import com.woori.childasset.portfolio.context.application.RecommendationContextService.Inputs;
import com.woori.childasset.portfolio.evaluation.application.PortfolioEvaluationEngine;
import com.woori.childasset.portfolio.evaluation.application.PortfolioEvaluationResult.RankedPortfolio;
import com.woori.childasset.portfolio.evaluation.application.PortfolioEvaluationResult.ScenarioAmounts;
import com.woori.childasset.portfolio.evaluation.application.ProductEvaluationResult;
import com.woori.childasset.portfolio.evaluation.application.ProductEvaluationResult.Candidate;
import com.woori.childasset.portfolio.evaluation.application.ProductEvaluationService;
import com.woori.childasset.portfolio.product.application.ProductCatalogQuery;
import com.woori.childasset.portfolio.product.application.ProductConditionResolver;
import com.woori.childasset.portfolio.product.application.ProductSnapshot;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import javax.sql.DataSource;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties = "spring.application.name=demo-recommendation-integration")
@Import(TestcontainersConfiguration.class)
@Tag("integration")
@EnabledIfEnvironmentVariable(named = "DEMO_CATALOG_SQL_DIR", matches = ".+")
class DemoRecommendationCatalogIntegrationTests {
    private static final LocalDate DEMO_DATE = LocalDate.of(2026, 12, 2);
    private static final String CATALOG_VERSION = "catalog-20261201";
    private static final String POLICY_VERSION = "f08-demo-v5.2-v1";
    private static final Map<String, String> APPROVED_OPTIONS = Map.of(
            "P010002352", "D01-OPEN", "P010000110", "S02-12", "BB040", "F01-OPEN", "CB334", "F09-OPEN");

    @Autowired
    private DataSource dataSource;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper json;
    @Autowired
    private ProductCatalogQuery catalog;
    @Autowired
    private ProductConditionResolver resolver;
    @Autowired
    private InvestmentProfileService profiles;
    @Autowired
    private RecommendationContextService contexts;
    @Autowired
    private AssetAllocationService allocations;
    @Autowired
    private ProductEvaluationService evaluations;
    @Autowired
    private PortfolioCombinationEngine combinations;
    @Autowired
    private PortfolioEvaluationEngine portfolioEvaluation;

    @Test
    void loadsSqlAndYamlAndBuildsInsuranceCombinationsOnlyForMatchingQuotes() throws Exception {
        String testDatabase = jdbc.queryForObject("SELECT DATABASE()", String.class);
        assertThat(testDatabase).isIn("woori_child_asset_test", "woori_child_asset_demo_it");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM products", Integer.class)).isZero();
        Path catalogScripts = Path.of(System.getenv("DEMO_CATALOG_SQL_DIR"));
        Path setup = Path.of("../infra/database/demo/10-demo-recommendation-setup.sql");

        try (Connection connection = dataSource.getConnection()) {
            for (String script : List.of("07-product-catalog.sql", "08-product-catalog-local-id-optional.sql",
                    "09-insurance-refund-demo.sql")) {
                runScript(connection, catalogScripts.resolve(script), testDatabase);
            }
            runScript(connection, setup, testDatabase);
            assertThat(setupReady(connection)).isTrue();
            runScript(connection, setup, testDatabase);
            assertThat(setupReady(connection)).isTrue();
        }
        assertPolicyConflictIsPreserved(setup, testDatabase);

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM recommendation_policy_versions", Integer.class)).isOne();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM insurance_refund_quotes", Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM insurance_refund_values", Integer.class)).isEqualTo(24);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM products
                WHERE product_code IN ('LOCAL-I01','LOCAL-I02') AND sale_available IS NULL AND source_verified = false
                """, Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM product_options WHERE option_code = 'DEMO-TEST-M100000-P60-T120'
                AND status = 'INACTIVE'
                """, Integer.class)).isEqualTo(2);
        String policyJson = jdbc.queryForObject("""
                SELECT CAST(config_json AS CHAR) FROM recommendation_policy_versions WHERE version_code = ?
                """, String.class, POLICY_VERSION);
        try (var fixture = getClass().getResourceAsStream("/policy/f03-v5.2-test.json")) {
            assertThat(json.readTree(policyJson)).isEqualTo(json.readTree(fixture));
        }
        UUID policy = UUID.fromString(jdbc.queryForObject(
                "SELECT id FROM recommendation_policy_versions WHERE version_code = ?", String.class, POLICY_VERSION));
        UUID user = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO users(id, email, display_name, status, created_at)
                VALUES (?, ?, 'Demo Integration Guardian', 'ACTIVE', CURRENT_TIMESTAMP(6))
                """, user.toString(), user + "@example.invalid");
        profiles.save(user, new ProfileInput(BALANCED_RISK, BALANCED, 3, FINAL));
        var products = catalog.findActualRecommendationPage(0, 100).stream()
                .collect(Collectors.toMap(ProductSnapshot::productCode, product -> product));
        var eligible = APPROVED_OPTIONS.entrySet().stream()
                .map(entry -> option(products.get(entry.getKey()), entry.getValue()).optionId())
                .collect(Collectors.toSet());
        var cash = products.get("P010002352");
        var cashConditions = resolver.resolve(cash, option(cash, "D01-OPEN"), STRICT, DEMO_DATE);
        JsonNode actualTiers = json.valueToTree(cashConditions.value("balance_rate_tiers"));
        assertThat(actualTiers.isArray()).isTrue();
        assertThat(actualTiers.size()).isOne();
        assertThat(new BigDecimal(actualTiers.get(0).path("annualRate").asText())).isEqualByComparingTo("0.001");
        assertThat(actualTiers.get(0).has("upToKrw")).isFalse();
        var savings = products.get("P010000110");
        assertThat(resolver.resolve(savings, option(savings, "S02-12"), STRICT, DEMO_DATE).value("payment_cycle"))
                .isEqualTo("수시");
        assertThat(products.get("BB040").terms()).containsEntry("riskGrade", 6L);
        assertThat(products.get("CB334").terms()).containsEntry("riskGrade", 1L);

        UUID family = UUID.randomUUID();
        var context = context(user, family, policy, DEMO_DATE);
        var allocation = allocations.allocate(context);
        assertThat(allocation.allocatedByAssetKrw()).containsExactlyInAnyOrderEntriesOf(Map.of(
                CASH, 200_000L, SAVINGS, 350_000L, BOND_FUND, 200_000L, EQUITY_FUND, 150_000L, INSURANCE, 100_000L));
        var facts = new ProductEvaluationService.VerifiedFacts(eligible, Set.of(),
                ProductEvaluationResult.FutureCashflow.UNAVAILABLE);
        var evaluation = evaluations.evaluate(context, allocation, DEMO, facts);
        var result = combinations.generate(allocation, evaluation, context.budgetComparison(), EXCLUDE_IF_NOT_VERIFIED);

        assertThat(result.combinations()).hasSize(2).allSatisfy(combination -> {
            assertThat(combination.monthlyPaymentKrw()).isEqualTo(1_000_000L);
            assertThat(combination.unallocatedKrw()).isZero();
            assertThat(combination.items().stream().map(item -> item.group().assetClass()))
                    .containsExactlyInAnyOrder(CASH, SAVINGS, BOND_FUND, EQUITY_FUND, INSURANCE);
        });
        assertThat(evaluation.candidates().stream().filter(item -> item.group().assetClass() == INSURANCE))
                .extracting(item -> item.forecast().baseNetKrw()).containsExactlyInAnyOrder(7_200_000L, 7_100_000L);

        var ranked = portfolioEvaluation.evaluate(result, context.target(), context.profile().preferenceType());
        assertThat(ranked.exclusions()).isEmpty();
        assertThat(ranked.recommendations()).extracting(RankedPortfolio::rank).containsExactly(1, 2);
        assertThat(ranked.recommendations()).extracting(entry -> entry.portfolio().combination().items().stream()
                        .filter(item -> item.group().assetClass() == INSURANCE).findFirst().orElseThrow().productCode())
                .containsExactly("LOCAL-I01", "LOCAL-I02");
        assertThat(ranked.recommendations().getFirst().portfolio().amounts())
                .isEqualTo(new ScenarioAmounts(65_698_537L, 87_865_038L, 106_128_393L));

        var wrongDate = context(user, family, policy, DEMO_DATE.plusDays(1));
        var withoutInsurance = evaluations.evaluate(wrongDate, allocations.allocate(wrongDate), DEMO, facts);
        assertThat(withoutInsurance.allocations().get(INSURANCE).evaluationKrw()).isZero();
        assertThat(withoutInsurance.exclusions().stream().filter(exclusion -> exclusion.reason().equals("INS_REFUND"))
                .map(ProductEvaluationResult.Exclusion::productId))
                .containsExactlyInAnyOrder(products.get("LOCAL-I01").productId(), products.get("LOCAL-I02").productId());
        assertThat(withoutInsurance.candidates()).noneMatch(item -> item.group().assetClass() == INSURANCE);
        assertThat(withoutInsurance.candidates()).filteredOn(item -> item.group().assetClass() == SAVINGS)
                .extracting(Candidate::applicableMonthlyKrw).containsExactly(450_000L);
    }

    private static void runScript(Connection connection, Path path, String testDatabase) throws IOException {
        String script = Files.readString(path).replace("USE `woori_child_asset`;", "USE `" + testDatabase + "`;");
        var resource = new ByteArrayResource(script.getBytes(StandardCharsets.UTF_8), path.toString());
        ScriptUtils.executeSqlScript(connection, new EncodedResource(resource, StandardCharsets.UTF_8));
    }

    private static boolean setupReady(Connection connection) throws SQLException {
        try (var statement = connection.createStatement();
             var result = statement.executeQuery("SELECT @demo_setup_ready")) {
            return result.next() && result.getBoolean(1);
        }
    }

    private void assertPolicyConflictIsPreserved(Path setup, String testDatabase) throws Exception {
        String originalHash = jdbc.queryForObject("""
                SELECT config_hash FROM recommendation_policy_versions WHERE version_code = ?
                """, String.class, POLICY_VERSION);
        String conflictingHash = "0".repeat(64);
        assertThat(originalHash).isNotEqualTo(conflictingHash);
        jdbc.update("UPDATE recommendation_policy_versions SET config_hash = ? WHERE version_code = ?",
                conflictingHash, POLICY_VERSION);
        try (Connection connection = dataSource.getConnection()) {
            runScript(connection, setup, testDatabase);
            assertThat(setupReady(connection)).isFalse();
            assertThat(jdbc.queryForObject("""
                    SELECT config_hash FROM recommendation_policy_versions WHERE version_code = ?
                    """, String.class, POLICY_VERSION)).isEqualTo(conflictingHash);
        } finally {
            jdbc.update("UPDATE recommendation_policy_versions SET config_hash = ? WHERE version_code = ?",
                    originalHash, POLICY_VERSION);
        }
    }

    private static ProductSnapshot.Option option(ProductSnapshot product, String code) {
        return product.options().stream().filter(item -> item.optionCode().equals(code)).findFirst().orElseThrow();
    }

    private RecommendationContext context(UUID user, UUID family, UUID policy, LocalDate date) {
        var month = YearMonth.from(date);
        return contexts.create(user, new Inputs(
                new FamilyAccess(user, family, true, true, true, new ApplicantFacts(DEMO_DATE.minusYears(30), List.of())),
                new ConfirmedAnalysis(UUID.randomUUID(), family, true, true, month),
                new Target(family, UUID.randomUUID(), null, date.plusYears(10), 120, 10_000_000L, 1_000_000L),
                date, policy, new CatalogReference(CATALOG_VERSION, date),
                new HouseholdBudget(1_100_000L, month, BudgetBasis.BEFORE_SERVICE_PAYMENTS, "demo-test", 0L, 0L), null));
    }
}
