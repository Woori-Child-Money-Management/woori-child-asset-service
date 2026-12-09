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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.woori.childasset.global.config.LocalDemoDataInitializer;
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
import com.woori.childasset.portfolio.evaluation.application.ProductEvaluationService.SavingsMode;
import com.woori.childasset.portfolio.evaluation.application.ProductEvaluationService.SavingsPreference;
import com.woori.childasset.portfolio.product.application.ProductCatalogQuery;
import com.woori.childasset.portfolio.product.application.ProductConditionResolver;
import com.woori.childasset.portfolio.product.application.ProductSnapshot;
import com.woori.childasset.portfolio.recommendation.application.RecommendationSource;
import com.woori.childasset.portfolio.recommendation.application.RecommendationService;
import com.woori.childasset.portfolio.recommendation.application.RecommendationResult.Status;
import com.woori.childasset.portfolio.recommendation.application.RecommendationResult;
import com.woori.childasset.portfolio.recommendation.application.RecommendationException;
import com.woori.childasset.portfolio.plan.application.PlanAuthorization;
import com.woori.childasset.portfolio.plan.application.PlanAuthorization.Approval;
import com.woori.childasset.portfolio.plan.application.PlanAuthorization.Scope;
import com.woori.childasset.portfolio.plan.application.PlanConfirmationService;
import java.time.Clock;
import java.time.Instant;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties = "spring.application.name=demo-recommendation-integration")
@Import(TestcontainersConfiguration.class)
@Tag("integration")
@ActiveProfiles("local")
@AutoConfigureMockMvc(addFilters = false)
class DemoRecommendationCatalogIntegrationTests {
    private static final LocalDate DEMO_DATE = LocalDate.of(2026, 12, 2);
    private static final String CATALOG_VERSION = "catalog-20261201";
    private static final String POLICY_VERSION = "f08-demo-v5.2-v1";
    private static final String RUN_PATH = "/api/v1/goals/{goalId}/recommendations";
    private static final String READ_PATH = "/api/v1/recommendations/{runId}";
    private static final String SIMULATE_PATH = "/api/v1/goals/{goalId}/simulations";
    private static final String CONFIRM_PATH = "/api/v1/goals/{goalId}/plans";
    private static final UUID DEMO_ACTOR = UUID.fromString("c8130800-0e76-4cc9-8be3-000000000001");
    private static final UUID DEMO_FAMILY = UUID.fromString("c8130800-0e76-4cc9-8be3-000000000002");
    private static final UUID DEMO_GOAL = UUID.fromString("c8130800-0e76-4cc9-8be3-000000000004");
    private static final UUID DEMO_ANALYSIS = UUID.fromString("c8130800-0e76-4cc9-8be3-000000000005");
    private static final Instant NOW = Instant.parse("2026-12-02T00:00:00Z");
    private static final Map<String, String> APPROVED_OPTIONS = Map.of(
            "P010002352", "D01-OPEN", "P010000110", "S02-12", "BB040", "F01-OPEN", "CB334", "F09-OPEN");

    @Autowired
    private LocalDemoDataInitializer demoData;
    @MockitoSpyBean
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
    @Autowired
    private RecommendationService recommendations;
    @Autowired
    private PlanConfirmationService confirmation;
    @Autowired
    private MockMvc mvc;
    @MockitoBean
    private RecommendationSource recommendationSource;
    @MockitoBean
    private PlanAuthorization planAuthorization;
    @MockitoBean
    private Clock recommendationClock;

    @Test
    void storesRecommendationAndReturnsItsSnapshotAfterPermissionAndExpiryChecks() throws Exception {
        allowDemoRecommendation();
        var response = mvc.perform(post(RUN_PATH, DEMO_GOAL).principal(DEMO_ACTOR::toString)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"monthlyBudgetKrw\":1000000}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.goalId").value(DEMO_GOAL.toString()))
                .andExpect(jsonPath("$.data.status").value("COMPLETE"))
                .andExpect(jsonPath("$.data.topPortfolios[0].candidateId").exists())
                .andReturn();
        var data = json.readTree(response.getResponse().getContentAsByteArray()).path("data");
        String runId = data.path("runId").asText();
        String candidate = data.path("topPortfolios").get(0).path("candidateId").asText();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM recommendation_candidates WHERE run_id = ?",
                Integer.class, runId)).isEqualTo(data.path("topPortfolios").size());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM recommendation_candidate_items WHERE candidate_id = ?",
                Integer.class, candidate)).isPositive();

        mvc.perform(get(READ_PATH, runId).principal(DEMO_ACTOR::toString))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.topPortfolios[0].candidateId").value(candidate))
                .andExpect(jsonPath("$.data.expired").value(false));
        mvc.perform(get(READ_PATH, runId).principal(UUID.randomUUID()::toString))
                .andExpect(status().isForbidden());
        when(recommendationClock.instant()).thenReturn(NOW.plusSeconds(86_400));
        mvc.perform(get(READ_PATH, runId).principal(DEMO_ACTOR::toString))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.topPortfolios[0].candidateId").value(candidate))
                .andExpect(jsonPath("$.data.topPortfolios[0].canApply").value(false))
                .andExpect(jsonPath("$.data.expired").value(true));
        when(recommendationSource.canRead(DEMO_ACTOR, DEMO_FAMILY, DEMO_GOAL, DEMO_ANALYSIS)).thenReturn(false);
        mvc.perform(get(READ_PATH, runId).principal(DEMO_ACTOR::toString))
                .andExpect(status().isForbidden());
    }

    @Test
    void rollsBackRunAndCandidatesWhenItemStorageFails() throws Exception {
        allowDemoRecommendation();
        var rowsBefore = jdbc.queryForObject("SELECT COUNT(*) FROM recommendation_runs", Long.class);
        var candidatesBefore = jdbc.queryForObject("SELECT COUNT(*) FROM recommendation_candidates", Long.class);
        doAnswer(invocation -> {
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM recommendation_runs", Long.class))
                    .isEqualTo(rowsBefore + 1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM recommendation_candidates", Long.class))
                    .isEqualTo(candidatesBefore + 1);
            throw new DataIntegrityViolationException("Test item storage failure");
        }).when(jdbc).update(argThat(sql -> sql.startsWith("INSERT INTO recommendation_candidate_items")),
                any(Object[].class));

        mvc.perform(post(RUN_PATH, DEMO_GOAL).principal(DEMO_ACTOR::toString)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"monthlyBudgetKrw\":1000000}"))
                .andExpect(status().isServiceUnavailable());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM recommendation_runs", Long.class)).isEqualTo(rowsBefore);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM recommendation_candidates", Long.class))
                .isEqualTo(candidatesBefore);
    }

    private void allowDemoRecommendation() {
        allowDemoRecommendation(1_500_000L, 0L, 0L);
    }

    @Test
    void warnsAboutAdditionalObligationsAndKeepsNonInsuranceRecommendation() throws Exception {
        allowDemoRecommendation(1_500_000L, 0L, 600_000L);
        mvc.perform(post(RUN_PATH, DEMO_GOAL).principal(DEMO_ACTOR::toString)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"monthlyBudgetKrw\":1000000}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.topPortfolios[0].warnings[0]").value("HOUSEHOLD_BUDGET_EXCEEDED"))
                .andExpect(jsonPath("$.data.excludedCounts.INSURANCE_HOUSEHOLD_BUDGET_EXCEEDED").exists())
                .andExpect(jsonPath("$.data.allocation.INSURANCE").value(0))
                .andExpect(jsonPath("$.data.topPortfolios[0]").exists());
    }

    @Test
    void rejectsChangedBudgetAndBlocksRecommendationWhenTheStoredBudgetNoLongerFits() throws Exception {
        long runsBefore = jdbc.queryForObject("SELECT COUNT(*) FROM recommendation_runs", Long.class);
        allowDemoRecommendation(1_500_000L, 600_000L, 0L);
        mvc.perform(post(RUN_PATH, DEMO_GOAL).principal(DEMO_ACTOR::toString)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"monthlyBudgetKrw\":900000}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STALE_CONTEXT"));
        mvc.perform(post(RUN_PATH, DEMO_GOAL).principal(DEMO_ACTOR::toString)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"monthlyBudgetKrw\":1000000}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("BUDGET_EXCEEDED"))
                .andExpect(jsonPath("$.details.remainingKrw").value(900000));

        allowDemoRecommendation(1_500_000L, null, 0L);
        mvc.perform(post(RUN_PATH, DEMO_GOAL).principal(DEMO_ACTOR::toString)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"monthlyBudgetKrw\":1000000}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("UPSTREAM_UNAVAILABLE"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM recommendation_runs", Long.class)).isEqualTo(runsBefore);
    }

    @Test
    void reportsNoCandidatesAndRejectsNonIntegralBudget() throws Exception {
        allowDemoRecommendation();
        var result = recommendations.run(DEMO_ACTOR, DEMO_GOAL, 1_000_000,
                new SavingsPreference(SavingsMode.FLEXIBLE, 12), STRICT);
        assertThat(result.status()).isEqualTo(Status.NO_ELIGIBLE_PRODUCTS);
        assertThat(result.topPortfolios()).isEmpty();
        mvc.perform(post(RUN_PATH, DEMO_GOAL).principal(DEMO_ACTOR::toString)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"monthlyBudgetKrw\":1.5}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details.field").value("monthlyBudgetKrw"));
    }

    @Test
    void previewsAndStoresAllFiveItemsFromOneOfTheTopThreeRecommendations() throws Exception {
        allowDemoRecommendation();
        var run = recommendations.run(DEMO_ACTOR, DEMO_GOAL, 1_000_000, new SavingsPreference(SavingsMode.FLEXIBLE, 12), DEMO);
        assertThat(run.topPortfolios()).hasSizeLessThanOrEqualTo(3);
        var candidate = run.topPortfolios().getFirst();
        assertThat(candidate.items()).hasSize(5);
        var body = json.createObjectNode().put("runId", run.runId().toString())
                .put("sourceCandidateId", candidate.candidateId().toString()).put("monthlyBudgetKrw", 1_000_000)
                .put("clientRevision", 7);
        var rows = body.putArray("items");
        for (var item : candidate.items()) {
            var row = draftRow(item, item.monthlyAmountKrw());
            if (item.assetClass() == CASH) {
                row.put("monthlyAmountKrw", item.monthlyAmountKrw() - 10_000);
                row.put("paymentMonths", item.paymentMonths() - 1);
            }
            rows.add(row);
        }
        var result = mvc.perform(post(SIMULATE_PATH, DEMO_GOAL).principal(DEMO_ACTOR::toString)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("VALID"))
                .andExpect(jsonPath("$.data.canConfirm").value(true))
                .andExpect(jsonPath("$.data.items.length()").value(5))
                .andExpect(jsonPath("$.data.validAllocatedKrw").value(990000))
                .andExpect(jsonPath("$.data.unallocatedKrw").value(10000))
                .andExpect(jsonPath("$.data.clientRevision").value(7))
                .andReturn();
        var simulationId = json.readTree(result.getResponse().getContentAsByteArray())
                .path("data").path("simulationId").asText();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM plan_simulations WHERE id = ? AND candidate_id = ? AND run_id = ?
                AND status = 'VALID' AND can_confirm = 1 AND allocated_krw = 990000
                """, Integer.class, simulationId, candidate.candidateId().toString(), run.runId().toString())).isOne();

        rows.add(draftRow(candidate.items().getFirst(), 1));
        mvc.perform(post(SIMULATE_PATH, DEMO_GOAL).principal(DEMO_ACTOR::toString)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details.field").value("items"));
    }

    @Test
    void enforcesFinalApprovalBudgetAndExpiryAndPersistsOneCurrentRevision() throws Exception {
        allowDemoRecommendation();
        when(planAuthorization.canRead(DEMO_ACTOR, DEMO_FAMILY, DEMO_GOAL)).thenReturn(true);
        UUID simulation = createConfirmableSimulation();
        var scope = new Scope(DEMO_ACTOR, DEMO_FAMILY, DEMO_GOAL, simulation, 0);
        mvc.perform(get(CONFIRM_PATH + "/current", DEMO_GOAL).principal(DEMO_ACTOR::toString))
                .andExpect(status().isNotFound());
        confirmRequest(simulation, 0, UUID.randomUUID()).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("PLAN_NOT_CONFIRMABLE"));

        when(planAuthorization.findFinalApproval(scope)).thenReturn(Optional.of(new Approval(NOW.plusSeconds(172800))));
        when(recommendationClock.instant()).thenReturn(NOW.plusSeconds(86400));
        confirmRequest(simulation, 0, UUID.randomUUID()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STALE_CONTEXT"));

        allowDemoRecommendation(900_000L, 0L, 0L);
        confirmRequest(simulation, 0, UUID.randomUUID()).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("BUDGET_EXCEEDED"))
                .andExpect(jsonPath("$.details.remainingKrw").value(900000));
        allowDemoRecommendation();
        var revisionItemsInsert = "INSERT INTO plan_revision_items";
        doAnswer(invocation -> {
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM plans WHERE goal_id = ?", Integer.class,
                    DEMO_GOAL.toString())).isOne();
            throw new DataIntegrityViolationException("Test F10 item write failure");
        }).when(jdbc).update(argThat(sql -> sql.startsWith(revisionItemsInsert)), any(Object[].class));
        UUID firstKey = UUID.randomUUID();
        confirmRequest(simulation, 0, firstKey).andExpect(status().isServiceUnavailable());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM plans WHERE goal_id = ?", Integer.class,
                DEMO_GOAL.toString())).isZero();
        doCallRealMethod().when(jdbc).update(argThat(sql -> sql.startsWith(revisionItemsInsert)), any(Object[].class));

        var start = new CountDownLatch(1);
        var secondKey = UUID.randomUUID();
        try (var tasks = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = tasks.submit(() -> competeToConfirm(start, simulation, firstKey));
            var second = tasks.submit(() -> competeToConfirm(start, simulation, secondKey));
            start.countDown();
            assertThat(List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder("CREATED", "REVISION_CONFLICT");
        }
        var result = mvc.perform(get(CONFIRM_PATH + "/current", DEMO_GOAL).principal(DEMO_ACTOR::toString))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.revision").value(1))
                .andExpect(jsonPath("$.data.allocatedKrw").value(990000))
                .andExpect(jsonPath("$.data.items.length()").value(5))
                .andReturn();
        String planId = json.readTree(result.getResponse().getContentAsByteArray()).path("data").path("planId").asText();
        String winningKey = jdbc.queryForObject("SELECT save_request_key FROM plan_revisions WHERE plan_id = ?",
                String.class, planId);
        confirmRequest(simulation, 0, UUID.fromString(winningKey)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.planId").value(planId));
        confirmRequest(UUID.randomUUID(), 0, UUID.fromString(winningKey)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));

        UUID update = createConfirmableSimulation();
        jdbc.update("UPDATE plan_simulations SET base_plan_id = ?, base_revision_no = 1 WHERE id = ?",
                planId, update.toString());
        when(planAuthorization.findFinalApproval(new Scope(DEMO_ACTOR, DEMO_FAMILY, DEMO_GOAL, update, 1)))
                .thenReturn(Optional.of(new Approval(NOW.plusSeconds(172800))));
        var updateKey = UUID.randomUUID();
        doThrow(new DataIntegrityViolationException("Test F10 revision item write failure"))
                .when(jdbc).update(argThat(sql -> sql.startsWith(revisionItemsInsert)), any(Object[].class));
        confirmRequest(update, 1, updateKey).andExpect(status().isServiceUnavailable());
        assertThat(jdbc.queryForList("SELECT revision_no FROM plan_revisions WHERE plan_id = ? AND is_current",
                Integer.class, planId)).containsExactly(1);
        doCallRealMethod().when(jdbc).update(argThat(sql -> sql.startsWith(revisionItemsInsert)), any(Object[].class));

        confirmRequest(update, 1, updateKey).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.planId").value(planId))
                .andExpect(jsonPath("$.data.revision").value(2));
        assertThat(jdbc.queryForList("SELECT revision_no FROM plan_revisions WHERE plan_id = ? AND is_current",
                Integer.class, planId)).containsExactly(2);
        confirmRequest(simulation, 0, UUID.fromString(winningKey)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.revision").value(1));
        mvc.perform(get(CONFIRM_PATH + "/current", DEMO_GOAL).principal(UUID.randomUUID()::toString))
                .andExpect(status().isForbidden());
    }

    private String competeToConfirm(CountDownLatch start, UUID simulation, UUID key) throws InterruptedException {
        start.await();
        try {
            return confirmation.confirm(DEMO_ACTOR, DEMO_GOAL, simulation, 0, key).created() ? "CREATED" : "REPLAY";
        } catch (RecommendationException rejected) {
            return rejected.code().name();
        }
    }

    private org.springframework.test.web.servlet.ResultActions confirmRequest(UUID simulation, int revision, UUID key)
            throws Exception {
        return mvc.perform(post(CONFIRM_PATH, DEMO_GOAL).principal(DEMO_ACTOR::toString).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(
                        Map.of("simulationId", simulation, "expectedRevision", revision))));
    }

    private UUID createConfirmableSimulation() throws Exception {
        var run = recommendations.run(DEMO_ACTOR, DEMO_GOAL, 1_000_000, new SavingsPreference(SavingsMode.FLEXIBLE, 12), DEMO);
        var candidate = run.topPortfolios().getFirst();
        var body = json.createObjectNode().put("runId", run.runId().toString())
                .put("sourceCandidateId", candidate.candidateId().toString()).put("monthlyBudgetKrw", 1_000_000);
        var rows = body.putArray("items");
        candidate.items().forEach(item -> rows.add(draftRow(item,
                item.assetClass() == CASH ? item.monthlyAmountKrw() - 10_000 : item.monthlyAmountKrw())));
        var response = mvc.perform(post(SIMULATE_PATH, DEMO_GOAL).principal(DEMO_ACTOR::toString)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.canConfirm").value(true)).andReturn();
        return UUID.fromString(json.readTree(response.getResponse().getContentAsByteArray()).path("data").path("simulationId").asText());
    }

    @Test
    void storesInvalidPreviewWithoutAnExpectedAmountAndBlocksCallersWithoutEditPermission() throws Exception {
        allowDemoRecommendation();
        var run = recommendations.run(DEMO_ACTOR, DEMO_GOAL, 1_000_000, new SavingsPreference(SavingsMode.FLEXIBLE, 12), DEMO);
        var candidate = run.topPortfolios().getFirst();
        var body = json.createObjectNode().put("runId", run.runId().toString())
                .put("sourceCandidateId", candidate.candidateId().toString()).put("monthlyBudgetKrw", 1_000_000);
        var rows = body.putArray("items");
        for (var item : candidate.items()) {
            long edited = item.assetClass() == CASH ? item.monthlyAmountKrw() + 20_000 : item.monthlyAmountKrw();
            var row = draftRow(item, edited);
            if (item.assetClass() == INSURANCE) {
                row.put("paymentMonths", item.paymentMonths() - 1);
            }
            rows.add(row);
        }
        var response = mvc.perform(post(SIMULATE_PATH, DEMO_GOAL).principal(DEMO_ACTOR::toString)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("INVALID"))
                .andExpect(jsonPath("$.data.canConfirm").value(false))
                .andExpect(jsonPath("$.data.isPartialPreview").value(true))
                .andExpect(jsonPath("$.data.overBudgetKrw").value(20000))
                .andReturn();
        var payload = json.readTree(response.getResponse().getContentAsByteArray()).path("data");
        assertThat(payload.path("expectedAmountKrw").isNull()).isTrue();
        assertThat(payload.path("previewExpectedAmountKrw").asLong()).isPositive();
        assertThat(payload.path("violations").toString()).contains("BUDGET_EXCEEDED", "INS_REFUND");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM plan_simulations WHERE id = ? AND expected_amount_krw IS NULL",
                Integer.class, payload.path("simulationId").asText())).isOne();

        when(recommendationSource.canEdit(DEMO_ACTOR, DEMO_FAMILY, DEMO_GOAL, DEMO_ANALYSIS)).thenReturn(false);
        mvc.perform(post(SIMULATE_PATH, DEMO_GOAL).principal(DEMO_ACTOR::toString)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)))
                .andExpect(status().isForbidden());

        when(recommendationSource.canEdit(DEMO_ACTOR, DEMO_FAMILY, DEMO_GOAL, DEMO_ANALYSIS)).thenReturn(true);
        rows.removeAll();
        rows.add(draftRow(candidate.items().getFirst(), 10_000).put("optionCode", "OPTION-OUTSIDE-CANDIDATE"));
        mvc.perform(post(SIMULATE_PATH, DEMO_GOAL).principal(DEMO_ACTOR::toString)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("INVALID"))
                .andExpect(jsonPath("$.data.violations[0].code").value("OPTION_OUTSIDE_CANDIDATE"));

        when(recommendationClock.instant()).thenReturn(NOW.plusSeconds(86_400));
        mvc.perform(post(SIMULATE_PATH, DEMO_GOAL).principal(DEMO_ACTOR::toString)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STALE_CONTEXT"));
    }

    private tools.jackson.databind.node.ObjectNode draftRow(RecommendationResult.ForecastItem item, long amount) {
        return json.createObjectNode().put("productId", item.productId().toString()).put("optionCode", item.optionCode())
                .put("monthlyAmountKrw", amount).put("paymentMonths", item.paymentMonths());
    }

    private void allowDemoRecommendation(long householdAvailableKrw, Long confirmedPaymentsKrw, long obligationsKrw) {
        var month = YearMonth.from(DEMO_DATE).minusMonths(1);
        var policy = UUID.fromString(jdbc.queryForObject(
                "SELECT id FROM recommendation_policy_versions WHERE version_code = ?", String.class, POLICY_VERSION));
        var eligible = catalog.findActualRecommendationPage(0, 100).stream()
                .filter(product -> APPROVED_OPTIONS.containsKey(product.productCode()))
                .map(product -> option(product, APPROVED_OPTIONS.get(product.productCode())).optionId())
                .collect(Collectors.toSet());
        when(recommendationClock.instant()).thenReturn(NOW);
        when(recommendationSource.load(DEMO_ACTOR, DEMO_GOAL)).thenReturn(new RecommendationSource.RequestContext(new Inputs(
                    new FamilyAccess(DEMO_ACTOR, DEMO_FAMILY, true, true, true,
                            new ApplicantFacts(DEMO_DATE.minusYears(30), List.of())),
                    new ConfirmedAnalysis(DEMO_ANALYSIS, DEMO_FAMILY, true, true, month),
                    new Target(DEMO_FAMILY, null, DEMO_GOAL, DEMO_DATE.plusYears(15).plusDays(1),
                            180, 180_000_000L, 1_000_000L),
                    DEMO_DATE, policy, new CatalogReference(CATALOG_VERSION, DEMO_DATE),
                    new HouseholdBudget(householdAvailableKrw, month, BudgetBasis.BEFORE_SERVICE_PAYMENTS,
                            "local-demo", confirmedPaymentsKrw, obligationsKrw), null),
                    new ProductEvaluationService.VerifiedFacts(eligible, Set.of(),
                            ProductEvaluationResult.FutureCashflow.UNAVAILABLE)));
        when(recommendationSource.canRead(DEMO_ACTOR, DEMO_FAMILY, DEMO_GOAL, DEMO_ANALYSIS)).thenReturn(true);
        when(recommendationSource.canEdit(DEMO_ACTOR, DEMO_FAMILY, DEMO_GOAL, DEMO_ANALYSIS)).thenReturn(true);
    }

    @Test
    void loadsSqlAndYamlAndBuildsInsuranceCombinationsOnlyForMatchingQuotes() throws Exception {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM products", Integer.class)).isEqualTo(14);
        assertThat(localGoalCount()).isOne();
        demoData.run(new DefaultApplicationArguments());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM products", Integer.class)).isEqualTo(14);
        assertThat(localGoalCount()).isOne();
        assertPolicyConflictIsPreserved();

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM recommendation_policy_versions", Integer.class)).isOne();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM insurance_refund_quotes WHERE quote_version='DEMO_TEST_V1'", Integer.class))
                .isEqualTo(2);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM insurance_refund_values v JOIN insurance_refund_quotes q ON q.id=v.quote_id
                WHERE q.quote_version='DEMO_TEST_V1'
                """, Integer.class)).isEqualTo(24);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM insurance_refund_values v JOIN insurance_refund_quotes q ON q.id=v.quote_id
                WHERE q.quote_version='DEMO_DAILY_V1' AND q.as_of = DATE(CONVERT_TZ(UTC_TIMESTAMP(), '+00:00', '+09:00'))
                """, Integer.class)).isEqualTo(48);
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
                .map(ProductEvaluationResult.Exclusion::productId).distinct())
                .containsExactlyInAnyOrder(products.get("LOCAL-I01").productId(), products.get("LOCAL-I02").productId());
        assertThat(withoutInsurance.candidates()).noneMatch(item -> item.group().assetClass() == INSURANCE);
        assertThat(withoutInsurance.candidates()).filteredOn(item -> item.group().assetClass() == SAVINGS)
                .extracting(Candidate::applicableMonthlyKrw).containsExactly(450_000L);
    }

    private Integer localGoalCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM goals WHERE id = ?", Integer.class,
                "c8130800-0e76-4cc9-8be3-000000000004");
    }

    private void assertPolicyConflictIsPreserved() {
        String originalHash = jdbc.queryForObject("""
                SELECT config_hash FROM recommendation_policy_versions WHERE version_code = ?
                """, String.class, POLICY_VERSION);
        String conflictingHash = "0".repeat(64);
        assertThat(originalHash).isNotEqualTo(conflictingHash);
        jdbc.update("UPDATE recommendation_policy_versions SET config_hash = ? WHERE version_code = ?",
                conflictingHash, POLICY_VERSION);
        try {
            assertThatThrownBy(() -> demoData.run(new DefaultApplicationArguments()))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("recommendation policy conflict");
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
