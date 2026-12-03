package com.woori.childasset;

import static com.woori.childasset.portfolio.allocation.application.AssetClass.CASH;
import static com.woori.childasset.portfolio.allocation.application.AssetClass.INSURANCE;
import static com.woori.childasset.portfolio.allocation.application.AssetClass.SAVINGS;
import static com.woori.childasset.portfolio.combination.application.PortfolioCombinationEngine.InsuranceBudgetPolicy.EXCLUDE_IF_NOT_VERIFIED;
import static com.woori.childasset.portfolio.context.application.ProfileInput.InvestmentType.BALANCED_RISK;
import static com.woori.childasset.portfolio.context.application.ProfileInput.PreferenceAssessment.FINAL;
import static com.woori.childasset.portfolio.context.application.ProfileInput.PreferenceType.BALANCED;
import static com.woori.childasset.portfolio.context.application.RecommendationContext.BudgetComparison.EXCEEDS_AVAILABLE;
import static com.woori.childasset.portfolio.context.application.RecommendationContext.BudgetComparison.WITHIN_AVAILABLE;
import static org.assertj.core.api.Assertions.assertThat;

import com.woori.childasset.portfolio.allocation.application.AssetAllocationService;
import com.woori.childasset.portfolio.combination.application.PortfolioCombinationEngine;
import com.woori.childasset.portfolio.combination.application.PortfolioCombinationResult.Combination;
import com.woori.childasset.portfolio.context.application.InvestmentProfileService;
import com.woori.childasset.portfolio.context.application.ProfileInput;
import com.woori.childasset.portfolio.context.application.RecommendationContext.*;
import com.woori.childasset.portfolio.context.application.RecommendationContextService;
import com.woori.childasset.portfolio.context.application.RecommendationContextService.*;
import com.woori.childasset.portfolio.evaluation.application.ProductEvaluationResult;
import com.woori.childasset.portfolio.evaluation.application.ProductEvaluationService;
import com.woori.childasset.portfolio.product.application.EffectiveProductConditions.Mode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Tag("integration")
@Transactional
class PortfolioPipelineIntegrationTests {
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);
    private static final String CATALOG = "f01-f05-integration";
    private static final long TARGET_BUDGET = 1_000_000L;

    @Autowired
    private JdbcTemplate jdbc;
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

    @Test
    void readsMysqlCatalogAndPolicyAndPreservesFallbackAndBudgetChecksThroughF05() throws Exception {
        UUID user = UUID.randomUUID();
        UUID family = UUID.randomUUID();
        UUID policy = UUID.randomUUID();
        jdbc.update("""
                insert into users(id, email, display_name, status, created_at)
                values (?, ?, 'Pipeline Test Guardian', 'ACTIVE', current_timestamp(6))
                """, user.toString(), user + "@example.invalid");
        try (var config = getClass().getResourceAsStream("/policy/f03-v5.2-test.json")) {
            jdbc.update("""
                    insert into recommendation_policy_versions(id, version_code, config_json, config_hash, created_at)
                    values (?, 'f01-f05-test', ?, ?, current_timestamp(6))
                    """, policy.toString(), new String(config.readAllBytes(), StandardCharsets.UTF_8), "a".repeat(64));
        }
        var profile = profiles.save(user, new ProfileInput(BALANCED_RISK, BALANCED, 3, FINAL));
        UUID cash = insertProduct("PIPELINE-CASH", "CASH");
        UUID savings = insertProduct("PIPELINE-SAVINGS", "SAVINGS");
        jdbc.update("""
                insert into cash_terms(product_id, principal_guaranteed, deposit_protected,
                  partial_withdrawal_allowed, full_withdrawal_allowed, base_rate, settlement_days)
                values (?, true, true, false, false, 0.02, 0)
                """, cash.toString());
        jdbc.update("""
                insert into deposit_savings_terms(product_id, principal_guaranteed, deposit_protected,
                  partial_withdrawal_allowed, early_termination_allowed, settlement_days)
                values (?, true, true, false, false, 0)
                """, savings.toString());
        UUID cashOption = insertOption(cash, "CASH", "FLEXIBLE", 12, 200_000L);
        UUID fullSavings = insertOption(savings, "FULL", "FIXED", 12, 800_000L);
        UUID cappedSavings = insertOption(savings, "CAPPED", "FIXED", 12, 750_000L);

        var month = YearMonth.from(TODAY);
        var context = contexts.create(user, new Inputs(
                new FamilyAccess(user, family, true, true, true, null),
                new ConfirmedAnalysis(UUID.randomUUID(), family, true, true, month),
                new Target(family, UUID.randomUUID(), null, TODAY.plusYears(10), 120, 10_000_000L, TARGET_BUDGET),
                TODAY, policy, new CatalogReference(CATALOG, TODAY),
                new HouseholdBudget(1_050_000L, month, BudgetBasis.BEFORE_SERVICE_PAYMENTS, "test", 100_000L, 0L),
                null));
        assertThat(context.profile()).isEqualTo(profile);
        assertThat(context.budgetComparison()).isEqualTo(WITHIN_AVAILABLE);

        var allocation = allocations.allocate(context);
        assertThat(allocation.allocatedByAssetKrw()).containsEntry(CASH, 200_000L)
                .containsEntry(SAVINGS, 350_000L).containsEntry(INSURANCE, 100_000L);

        var evaluation = evaluations.evaluate(context, allocation, Mode.STRICT,
                new ProductEvaluationService.VerifiedFacts(Set.of(cashOption, fullSavings, cappedSavings),
                        Set.of(), ProductEvaluationResult.FutureCashflow.UNAVAILABLE));
        assertThat(evaluation.allocations().get(INSURANCE).evaluationKrw()).isZero();
        assertThat(evaluation.allocations().get(SAVINGS).evaluationKrw()).isEqualTo(800_000L);
        assertThat(evaluation.candidates()).extracting(ProductEvaluationResult.Candidate::optionId)
                .containsExactlyInAnyOrder(cashOption, fullSavings, cappedSavings);
        assertThat(evaluation.candidates()).allSatisfy(candidate -> {
            long expected = candidate.optionId().equals(cashOption) ? 2_426_000L
                    : candidate.optionId().equals(fullSavings) ? 9_756_000L : 9_146_250L;
            assertThat(candidate.forecast().baseNetKrw()).isEqualTo(expected);
            assertThat(candidate.forecast().calculationVersion()).isEqualTo("F06_V1");
        });

        var result = combinations.generate(allocation, evaluation, context.budgetComparison(), EXCLUDE_IF_NOT_VERIFIED);
        assertThat(result.generatedCount()).isEqualTo(2);
        assertThat(result.excludedCount()).isZero();
        assertThat(result.combinations()).extracting(Combination::householdBudgetCheck)
                .containsExactlyInAnyOrder(WITHIN_AVAILABLE, EXCEEDS_AVAILABLE);
        assertThat(result.combinations()).allSatisfy(combination -> {
            assertThat(combination.items()).hasSize(2);
            assertThat(combination.monthlyPaymentKrw() + combination.unallocatedKrw()).isEqualTo(TARGET_BUDGET);
            if (combination.householdBudgetCheck() == WITHIN_AVAILABLE) {
                assertThat(combination.monthlyPaymentKrw()).isEqualTo(950_000L);
                assertThat(combination.unallocatedKrw()).isEqualTo(50_000L);
            } else {
                assertThat(combination.monthlyPaymentKrw()).isEqualTo(TARGET_BUDGET);
                assertThat(combination.unallocatedKrw()).isZero();
            }
        });
    }

    private UUID insertProduct(String code, String asset) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into products(id, product_code, name, provider_name, category, status, asset_class,
                  sale_available, source_verified, catalog_version)
                values (?, ?, ?, 'Pipeline Test Bank', ?, 'ACTIVE', ?, true, true, ?)
                """, id.toString(), code, code, asset, asset, CATALOG);
        return id;
    }

    private UUID insertOption(UUID product, String code, String paymentType, int term, long maximum) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into product_options(id, product_id, option_code, eligibility_rules, return_scenario_rules,
                  status, payment_type, term_months, min_monthly_krw, max_monthly_krw, max_total_krw,
                  payment_cycle, payment_changeable, payment_suspendable, additional_payment_allowed, base_annual_rate)
                values (?, ?, ?, '{}', '{}', 'ACTIVE', ?, ?, 1000, ?, ?, 'MONTHLY', false, false, false, ?)
                """, id.toString(), product.toString(), code, paymentType, term, maximum, maximum * term,
                new java.math.BigDecimal("CASH".equals(code) ? "0.02" : "0.03"));
        return id;
    }
}
