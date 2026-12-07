package com.woori.childasset.planreview;

import static com.woori.childasset.planreview.ReviewStore.conflict;
import static com.woori.childasset.planreview.ReviewStore.requireOpen;
import static com.woori.childasset.planreview.integration.ReviewPartners.connected;

import com.woori.childasset.householdfinance.dashboard.DashboardQueryService;
import com.woori.childasset.planreview.adjustment.AdditionalProductLookupTool.Candidate;
import com.woori.childasset.planreview.adjustment.SavingsReviewAgent;
import com.woori.childasset.portfolio.allocation.application.AllocationResult;
import com.woori.childasset.portfolio.allocation.application.AllocationResult.RiskAmounts;
import com.woori.childasset.portfolio.allocation.application.AssetAllocationService;
import com.woori.childasset.portfolio.allocation.application.AssetClass;
import com.woori.childasset.portfolio.context.application.ContextException;
import com.woori.childasset.portfolio.context.application.RecommendationContext.*;
import com.woori.childasset.portfolio.context.application.RecommendationContextService;
import com.woori.childasset.portfolio.context.application.RecommendationContextService.*;
import com.woori.childasset.portfolio.evaluation.application.ProductEvaluationService;
import com.woori.childasset.portfolio.evaluation.application.ProductEvaluationService.VerifiedFacts;
import com.woori.childasset.portfolio.plan.persistence.PlanRepository;
import com.woori.childasset.portfolio.product.application.EffectiveProductConditions.Mode;
import com.woori.childasset.portfolio.product.application.ProductCatalogQuery;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
@Profile("local")
@ConditionalOnProperty(name = {"household-finance.analysis.enabled", "household-finance.dashboard.jdbc-enabled"},
        havingValue = "true")
class IncreaseRecommendationService {
    private final ReviewStore store;
    private final ReviewWorkflow workflow;
    private final DashboardQueryService dashboards;
    private final JdbcClient jdbc;
    private final PlanRepository plans;
    private final RecommendationContextService contexts;
    private final AssetAllocationService allocations;
    private final ProductEvaluationService products;
    private final ProductCatalogQuery catalog;
    private final SavingsReviewAgent agent;
    private final Clock clock;

    IncreaseRecommendationService(ReviewStore store, ReviewWorkflow workflow, DashboardQueryService dashboards,
                                  JdbcClient jdbc, PlanRepository plans, RecommendationContextService contexts,
                                  AssetAllocationService allocations, ProductEvaluationService products,
                                  ProductCatalogQuery catalog, SavingsReviewAgent agent, Clock clock) {
        this.store = store;
        this.workflow = workflow;
        this.dashboards = dashboards;
        this.jdbc = jdbc;
        this.plans = plans;
        this.contexts = contexts;
        this.allocations = allocations;
        this.products = products;
        this.catalog = catalog;
        this.agent = agent;
        this.clock = clock.withZone(ZoneId.of("Asia/Seoul"));
    }

    List<Candidate> find(UUID actor, UUID eventId, UUID child, long additionalKrw) {
        var event = store.event(eventId, false);
        connected(workflow.accessProvider()).requireChild(actor, event.familyId(), child, true);
        workflow.checkScope(actor, event);
        requireOpen(event);
        if (!"INCREASE".equals(event.direction())) {
            throw conflict("상승 안내에서만 새 상품을 조회할 수 있어요.");
        }

        var planning = connected(workflow.planningProvider());
        var plan = planning.current(event.familyId(), child);
        var home = dashboards.household(actor, event.familyId());
        var analysis = home.financeSummary();
        if (!analysis.analysisId().toString().equals(plan.financeVersion())) {
            throw conflict("계획과 현재 재무 분석의 범위를 다시 확인해 주세요.");
        }
        if (additionalKrw > home.remainingKrw()) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT,
                    "기존 납입 계획을 제외한 월 가용금액 안에서 입력해 주세요.");
        }

        var simulationId = jdbc.sql("""
                SELECT simulation_id FROM plan_revisions
                WHERE plan_id = :plan AND revision_no = :revision AND is_current = TRUE
                """).param("plan", plan.planId().toString()).param("revision", plan.revisionNo())
                .query(String.class).optional().map(UUID::fromString)
                .orElseThrow(() -> conflict("현재 확정 계획을 다시 확인해 주세요."));
        var simulation = plans.findSimulation(simulationId)
                .orElseThrow(() -> conflict("현재 계획의 상품 조건을 확인할 수 없어요."));
        var currentItems = simulation.allocation().items().values();
        var existingProducts = currentItems.stream()
                .map(item -> item.forecast().productId()).collect(Collectors.toSet());
        var currentAmounts = currentItems.stream().collect(Collectors.toMap(
                item -> item.forecast().assetClass(), item -> item.forecast().monthlyAmountKrw(), Math::addExact));
        var initialWeights = planning.conditions(plan).initialProfile().targetWeightsPercent();
        var today = LocalDate.now(clock);
        int months = Math.toIntExact(ChronoUnit.MONTHS.between(today, plan.goalDate()));
        if (months <= 0) {
            throw conflict("목표일까지 남은 납입 기간을 확인해 주세요.");
        }

        var family = event.familyId();
        var month = analysis.analysisMonths().getLast();
        var budget = new HouseholdBudget(analysis.monthlyAvailableKrw(), month, BudgetBasis.BEFORE_SERVICE_PAYMENTS,
                analysis.analysisId().toString(), home.householdMonthlyContributionKrw(), 0L);
        var result = agent.lookupForIncrease(plan, true, additionalKrw, 0, months, request -> {
            var target = new Target(family, null, plan.goalId(), plan.goalDate(), request.remainingMonths(),
                    plan.targetKrw(), request.remainingMonthlyKrw());
            // Use the same synthetic adult applicant as the local first-plan recommendation.
            var applicant = new ApplicantFacts(today.minusYears(30), List.of());
            var inputs = new Inputs(new FamilyAccess(actor, family, true, true, true, applicant),
                    new ConfirmedAnalysis(analysis.analysisId(), family, true, true, month), target, today,
                    simulation.policyId(), new CatalogReference(simulation.catalogVersion(), today), budget, null);
            try {
                var context = contexts.create(actor, inputs);
                var policy = allocations.allocate(context);
                long fullBudget = request.remainingMonthlyKrw();
                return additionalAllocations(policy, initialWeights, currentAmounts, fullBudget).stream()
                        .flatMap(allocation -> products.evaluateForRecommendation(
                                context, allocation, Mode.DEMO, VerifiedFacts.forLocalDraft(), null, false)
                                .candidates().stream()
                                .filter(candidate -> allocation.allocatedByAssetKrw().containsKey(candidate.group().assetClass())))
                        .filter(candidate -> candidate.applicableMonthlyKrw() == fullBudget
                                && !existingProducts.contains(candidate.productId()))
                        .flatMap(candidate -> catalog.findForDemoReview(candidate.productId()).stream()
                                .map(product -> new Candidate(candidate.productId().toString(), product.productName(),
                                        "BE3 상품 평가 점수 " + candidate.scores().wsm().toPlainString(),
                                        candidate.optionCode(), candidate.applicableMonthlyKrw())))
                        .toList();
            } catch (ContextException e) {
                if (e.code() == ContextException.Code.PROFILE_INCOMPLETE) {
                    throw conflict("투자성향 설문을 먼저 완료해 주세요.");
                }
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                        "상품 평가에 필요한 정보를 불러오지 못했어요.", e);
            }
        });
        workflow.checkScope(actor, event);
        requireOpen(store.event(eventId, false));
        if (!plan.equals(planning.current(family, child))) {
            throw conflict("계획 또는 재무 기준이 변경됐어요.");
        }
        return result;
    }

    static List<AllocationResult> additionalAllocations(AllocationResult policy, Map<String, Integer> initialWeights,
                                                         Map<AssetClass, Long> current, long fullBudget) {
        int depositWeight = initialWeights.getOrDefault("CASH", 0) + initialWeights.getOrDefault("SAVINGS", 0);
        int fundWeight = initialWeights.getOrDefault("BOND_FUND", 0) + initialWeights.getOrDefault("EQUITY_FUND", 0);
        if (depositWeight <= 0 && fundWeight <= 0) {
            throw conflict("최초 예적금·펀드 비율을 확인할 수 없어요.");
        }

        // Ties favor deposits. Each allocation evaluates a separate option for the full amount.
        var selected = fundWeight > depositWeight
                ? List.of(AssetClass.BOND_FUND, AssetClass.EQUITY_FUND)
                : List.of(AssetClass.CASH, AssetClass.SAVINGS);

        var caps = policy.riskCaps();
        long total = fullBudget;
        for (long amount : current.values()) total = Math.addExact(total, amount);
        long currentEquity = current.getOrDefault(AssetClass.EQUITY_FUND, 0L);
        long currentFunds = Math.addExact(currentEquity, current.getOrDefault(AssetClass.BOND_FUND, 0L));
        long currentInsurance = current.getOrDefault(AssetClass.INSURANCE, 0L);
        var room = new RiskAmounts(
                percentOf(total, caps.investmentPercent()) - currentFunds,
                percentOf(total, caps.equityPercent()) - currentEquity,
                percentOf(total, caps.insurancePercent()) - currentInsurance,
                percentOf(total, caps.combinedPercent()) - Math.addExact(currentFunds, currentInsurance));
        return selected.stream().filter(asset -> switch (asset) {
                    case BOND_FUND -> room.equityKrw() >= 0 && room.insuranceKrw() >= 0
                            && fullBudget <= Math.min(room.investmentKrw(), room.combinedKrw());
                    case EQUITY_FUND -> room.insuranceKrw() >= 0 && fullBudget <= Math.min(room.equityKrw(),
                            Math.min(room.investmentKrw(), room.combinedKrw()));
                    default -> true;
                })
                .map(asset -> new AllocationResult(policy.policy(), fullBudget, Map.of(asset, 100),
                        Map.of(asset, fullBudget), 0L, caps,
                        asset == AssetClass.CASH || asset == AssetClass.SAVINGS ? policy.riskCapAmountsKrw() : room))
                .toList();
    }

    private static long percentOf(long amount, int percent) {
        return (amount / 100) * percent + (amount % 100) * percent / 100;
    }
}
