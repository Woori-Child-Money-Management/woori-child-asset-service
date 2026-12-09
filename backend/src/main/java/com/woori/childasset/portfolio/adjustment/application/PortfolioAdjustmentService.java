package com.woori.childasset.portfolio.adjustment.application;

import static com.woori.childasset.portfolio.adjustment.application.PortfolioAdjustmentResult.*;
import static com.woori.childasset.portfolio.allocation.application.AssetClass.*;
import static com.woori.childasset.portfolio.recommendation.application.RecommendationException.Code.*;

import com.woori.childasset.portfolio.adjustment.application.PortfolioAdjustmentRequest.Item;
import com.woori.childasset.portfolio.adjustment.persistence.PortfolioAdjustmentRepository;
import com.woori.childasset.portfolio.allocation.application.AllocationResult.RiskAmounts;
import com.woori.childasset.portfolio.allocation.application.AssetClass;
import com.woori.childasset.portfolio.combination.application.PortfolioCombinationEngine;
import com.woori.childasset.portfolio.context.application.ContextException;
import com.woori.childasset.portfolio.context.application.RecommendationContext;
import com.woori.childasset.portfolio.context.application.RecommendationContextService;
import com.woori.childasset.portfolio.evaluation.application.ProductEvaluationService;
import com.woori.childasset.portfolio.evaluation.application.ProductEvaluationService.AdjustmentInput;
import com.woori.childasset.portfolio.evaluation.application.ProductEvaluationService.VerifiedFacts;
import com.woori.childasset.portfolio.evaluation.application.ProductForecastCalculator.Forecast;
import com.woori.childasset.portfolio.evaluation.application.ProductForecastCalculator.Unavailable;
import com.woori.childasset.portfolio.product.application.EffectiveProductConditions.Mode;
import com.woori.childasset.portfolio.recommendation.application.RecommendationException;
import com.woori.childasset.portfolio.recommendation.application.RecommendationResult;
import com.woori.childasset.portfolio.recommendation.application.RecommendationResult.ForecastItem;
import com.woori.childasset.portfolio.recommendation.application.RecommendationResult.ScenarioAmounts;
import com.woori.childasset.portfolio.recommendation.application.RecommendationService;
import com.woori.childasset.portfolio.recommendation.application.RecommendationSource;
import com.woori.childasset.portfolio.recommendation.persistence.RecommendationRunRepository;
import com.woori.childasset.portfolio.recommendation.persistence.RecommendationRunRepository.AdjustmentCandidate;
import com.woori.childasset.portfolio.recommendation.persistence.RecommendationRunRepository.AdjustmentItem;
import com.woori.childasset.portfolio.recommendation.persistence.RecommendationRunRepository.OptionSnapshot;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

@Service
public class PortfolioAdjustmentService {
    private final ObjectProvider<RecommendationSource> sources;
    private final RecommendationService recommendations;
    private final RecommendationRunRepository runs;
    private final RecommendationContextService contexts;
    private final ProductEvaluationService products;
    private final PortfolioAdjustmentRepository simulations;
    private final Clock clock;

    public PortfolioAdjustmentService(ObjectProvider<RecommendationSource> sources, RecommendationService recommendations,
                                      RecommendationRunRepository runs, RecommendationContextService contexts,
                                      ProductEvaluationService products, PortfolioAdjustmentRepository simulations,
                                      ObjectProvider<Clock> clocks) {
        this.sources = sources;
        this.recommendations = recommendations;
        this.runs = runs;
        this.contexts = contexts;
        this.products = products;
        this.simulations = simulations;
        this.clock = clocks.getIfAvailable(Clock::systemUTC);
    }

    public PortfolioAdjustmentResult preview(UUID actorId, UUID goalId, PortfolioAdjustmentRequest request) {
        validateRequest(request);
        var run = recommendations.find(actorId, request.runId());
        if (!goalId.equals(run.goalId())) {
            throw new RecommendationException(NOT_FOUND);
        }
        var source = sources.getIfAvailable();
        if (source == null) throw new RecommendationException(UPSTREAM_UNAVAILABLE);
        var candidate = candidate(run, request);
        requireEdit(source, actorId, goalId, candidate);
        var current = source.load(actorId, goalId);
        if (current == null || current.context() == null || current.verifiedFacts() == null) {
            throw new RecommendationException(UPSTREAM_UNAVAILABLE);
        }
        return evaluate(actorId, request, run, candidate, current, null,
                () -> requireEdit(source, actorId, goalId, candidate));
    }

    public PortfolioAdjustmentResult previewDraft(UUID actorId, PortfolioAdjustmentRequest request,
            RecommendationSource.RequestContext current, int draftVersion) {
        validateRequest(request);
        var target = current.context().target();
        var stored = runs.findDraft(request.runId(), target.familyId(), target.draftKey(), draftVersion)
                .orElseThrow(() -> new RecommendationException(STALE_CONTEXT));
        var run = runs.readSnapshot(stored).asOf(clock.instant());
        return evaluate(actorId, request, run, candidate(run, request), current, draftVersion, () -> {});
    }

    private AdjustmentCandidate candidate(RecommendationResult run, PortfolioAdjustmentRequest request) {
        if (run.expired() || !run.mode().equals(request.mode())) {
            throw new RecommendationException(STALE_CONTEXT);
        }
        var choice = run.topPortfolios().stream().filter(item -> request.sourceCandidateId().equals(item.candidateId()))
                .findFirst().orElseThrow(() -> new RecommendationException(NOT_FOUND));
        if (!choice.canApply()) throw new RecommendationException(STALE_CONTEXT);
        return runs.findCandidate(run.runId(), request.sourceCandidateId())
                .orElseThrow(() -> new RecommendationException(DATA_CONFLICT));
    }

    private PortfolioAdjustmentResult evaluate(UUID actorId, PortfolioAdjustmentRequest request,
            RecommendationResult run, AdjustmentCandidate candidate, RecommendationSource.RequestContext current,
            Integer draftVersion, Runnable beforeSave) {
        var choice = run.topPortfolios().stream().filter(item -> request.sourceCandidateId().equals(item.candidateId()))
                .findFirst().orElseThrow(() -> new RecommendationException(NOT_FOUND));
        var context = contexts.create(actorId, current.context());
        validateCurrent(run, candidate, context);
        if (draftVersion != null && !candidate.draftKey().equals(context.target().draftKey())) {
            throw new RecommendationException(STALE_CONTEXT);
        }

        var originals = new HashMap<UUID, ForecastItem>();
        choice.items().forEach(item -> originals.put(item.productId(), item));
        var options = new HashMap<UUID, AdjustmentItem>();
        candidate.items().forEach(item -> options.put(item.option().productId(), item));
        if (originals.size() != choice.items().size() || options.size() != candidate.items().size()
                || !originals.keySet().equals(options.keySet())) {
            throw new RecommendationException(DATA_CONFLICT);
        }
        var counts = new HashMap<UUID, Integer>();
        request.items().stream().filter(Item::selected).forEach(item -> counts.merge(item.productId(), 1, Integer::sum));
        var rows = new ArrayList<DraftRow>();
        var snapshots = new LinkedHashMap<String, ItemSnapshot>();
        for (var item : request.items()) {
            rows.add(evaluateRow(item, options.get(item.productId()), originals.get(item.productId()),
                    counts.getOrDefault(item.productId(), 0) > 1, context, candidate.riskLimits(),
                    Mode.valueOf(run.mode()), current.verifiedFacts(), snapshots, draftVersion != null));
        }

        var result = assemble(request, run, context, candidate.riskLimits(), rows);
        var now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        if (!now.isBefore(run.expiresAt())) {
            throw new RecommendationException(STALE_CONTEXT);
        }
        beforeSave.run();
        simulations.save(request, result, context, candidate, snapshots, now, draftVersion);
        return result;
    }

    private DraftRow evaluateRow(Item item, AdjustmentItem option, ForecastItem original, boolean duplicate,
                                 RecommendationContext context, RiskAmounts limits, Mode mode, VerifiedFacts facts,
                                 Map<String, ItemSnapshot> snapshots, boolean initialDraft) {
        if (option == null || original == null || !original.optionCode().equals(option.option().optionCode())) {
            return invalid(item, "OPTION_OUTSIDE_CANDIDATE", "optionCode");
        }
        if (!item.optionCode().equals(original.optionCode())) {
            if (!initialDraft || original.assetClass() != SAVINGS) {
                return invalid(item, "OPTION_OUTSIDE_CANDIDATE", "optionCode");
            }
            var replacement = products.savingsPeriodOption(context, mode, item.productId(), item.optionCode()).orElse(null);
            if (replacement == null || replacement.months() != item.paymentMonths()) {
                return invalid(item, "OPTION_OUTSIDE_CANDIDATE", "optionCode");
            }
            option = new AdjustmentItem(replacement.optionId(), replacement.months(),
                    new OptionSnapshot(item.productId(), option.option().productCode(), item.optionCode(), replacement.conditions()));
        }
        if (initialDraft && original.assetClass() == INSURANCE && item.selected()
                && (item.paymentMonths() != original.paymentMonths() || item.monthlyAmountKrw() != original.monthlyAmountKrw())) {
            return invalid(item, "FIXED_INSURANCE_TERMS", null);
        }
        if (!item.selected()) {
            return row(item, RowStatus.NOT_SELECTED, null, List.of());
        }
        if (duplicate) {
            return invalid(item, "DUPLICATE_PRODUCT", "productId");
        }
        if (item.monthlyAmountKrw() <= 0) {
            return invalid(item, "AMOUNT_OUT_OF_RANGE", "monthlyAmountKrw");
        }
        var calculation = products.forecastAdjustment(context, limits, mode, facts,
                new AdjustmentInput(item.productId(), option.optionId(), original.assetClass(),
                        option.option().conditions(), option.contractMonths(), item.monthlyAmountKrw(), item.paymentMonths()));
        if (calculation.outcome() instanceof Unavailable unavailable) {
            return invalid(item, unavailable.reason(), null);
        }
        var forecast = (Forecast) calculation.outcome();
        if (forecast.availableOn() == null || forecast.availableOn().isAfter(context.target().targetDate())) {
            return invalid(item, "PAYOUT_AFTER_TARGET", "paymentMonths");
        }
        var quote = calculation.refundQuote();
        var assumptions = new TreeSet<String>();
        assumptions.add(forecast.calculationVersion());
        var terms = option.option().conditions();
        terms.assumptions().values().forEach(value -> assumptions.add(value.policyVersion()));
        if (terms.fundReturns() != null) {
            assumptions.add(terms.fundReturns().policyVersion());
        }
        if (quote != null) {
            assumptions.add(quote.quoteVersion());
        }
        var edited = new ForecastItem(item.productId(), original.catalogKey(), item.optionCode(), original.assetClass(),
                original.paymentMode(), item.monthlyAmountKrw(), item.paymentMonths(), forecast.availableOn(),
                forecast.principalKrw(), forecast.baseNetKrw(),
                new ScenarioAmounts(forecast.pessimisticNetKrw(), forecast.baseNetKrw(), forecast.optimisticNetKrw()),
                null, null, List.copyOf(assumptions), original.forecastBasis(), original.dataMode());
        snapshots.put(option.optionId().toString(), new ItemSnapshot(item, terms, edited, forecast.calculationVersion(), quote));
        return row(item, RowStatus.VALID, edited, List.of());
    }

    private static PortfolioAdjustmentResult assemble(PortfolioAdjustmentRequest request, RecommendationResult run,
                                                      RecommendationContext context, RiskAmounts limits,
                                                      List<DraftRow> rows) {
        var violations = new ArrayList<>(rows.stream().flatMap(row -> row.violations().stream()).toList());
        var warnings = new ArrayList<String>();
        var validItems = rows.stream().filter(DraftRow::includedInTotals).map(DraftRow::forecast).toList();
        long budget = run.monthlyBudgetKrw();
        long allocated = selectedAmount(request.items());
        if (request.monthlyBudgetKrw() != budget) {
            violations.add(violation("BUDGET_MISMATCH", null, "monthlyBudgetKrw"));
        }
        if (allocated > budget) {
            violations.add(violation("BUDGET_EXCEEDED", null, "monthlyBudgetKrw"));
        }
        if (validItems.isEmpty()) {
            violations.add(violation("NO_VALID_ITEMS", null, "items"));
        }
        var allocation = new EnumMap<AssetClass, Long>(AssetClass.class);
        for (var asset : AssetClass.values()) {
            allocation.put(asset, 0L);
        }
        validItems.forEach(item -> allocation.merge(item.assetClass(), item.monthlyAmountKrw(), Long::sum));
        long validAllocated = validItems.stream().mapToLong(ForecastItem::monthlyAmountKrw).sum();
        long equity = allocation.get(EQUITY_FUND);
        long investment = equity + allocation.get(BOND_FUND);
        long insurance = allocation.get(INSURANCE);
        if (equity > limits.equityKrw() || investment > limits.investmentKrw()
                || insurance > limits.insuranceKrw() || investment + insurance > limits.combinedKrw()) {
            violations.add(violation("RISK_LIMIT_EXCEEDED", null, "items"));
        }
        var household = PortfolioCombinationEngine.checkHouseholdBudget(context.householdBudget(), context.budgetComparison(),
                validAllocated);
        if (household != RecommendationContext.BudgetComparison.WITHIN_AVAILABLE) {
            String code = household == RecommendationContext.BudgetComparison.UNAVAILABLE
                    ? "HOUSEHOLD_BUDGET_UNAVAILABLE" : "HOUSEHOLD_BUDGET_EXCEEDED";
            warnings.add(code);
            if (insurance > 0) {
                violations.add(violation(code, null, "items"));
            }
        }

        var preview = totals(validItems, violations);
        boolean valid = violations.isEmpty();
        long previewAmount = preview == null ? 0 : preview.base();
        long target = run.targetAmountKrw();
        return new PortfolioAdjustmentResult(UUID.randomUUID(), run.goalId(), valid ? Status.VALID : Status.INVALID, valid,
                budget, allocated, validAllocated, Math.max(0, budget - allocated), Math.max(0, allocated - budget),
                allocation, validItems, rows, valid ? previewAmount : null, previewAmount,
                !valid && preview != null && !validItems.isEmpty(),
                valid ? BigDecimal.valueOf(previewAmount).movePointRight(2)
                        .divide(BigDecimal.valueOf(target), 4, RoundingMode.HALF_UP) : null,
                valid ? Math.max(0, target - previewAmount) : null, valid ? Math.max(0, previewAmount - target) : null,
                valid ? preview : null, violations, warnings, run.expiresAt(), request.clientRevision(), run.policyVersion(),
                run.catalogVersion(), run.profileVersion(), run.forecastBasis(), run.forecastScope(),
                run.registeredAssetsKrw(), 0L);
    }

    private static ScenarioAmounts totals(List<ForecastItem> items, List<Violation> violations) {
        long pessimistic = 0;
        long base = 0;
        long optimistic = 0;
        try {
            for (var item : items) {
                pessimistic = Math.addExact(pessimistic, item.scenarios().pessimistic());
                base = Math.addExact(base, item.scenarios().base());
                optimistic = Math.addExact(optimistic, item.scenarios().optimistic());
            }
            return new ScenarioAmounts(pessimistic, base, optimistic);
        } catch (ArithmeticException overflow) {
            violations.add(violation("AMOUNT_OVERFLOW", null, "items"));
            return null;
        }
    }

    private static long selectedAmount(List<Item> items) {
        long total = 0;
        try {
            for (var item : items) {
                if (item.selected()) {
                    total = Math.addExact(total, item.monthlyAmountKrw());
                }
            }
        } catch (ArithmeticException overflow) {
            throw ContextException.invalid("items");
        }
        return total;
    }

    private static void validateRequest(PortfolioAdjustmentRequest request) {
        if (request == null || request.runId() == null || request.sourceCandidateId() == null
                || request.monthlyBudgetKrw() <= 0 || request.mode() == null
                || (request.clientRevision() != null && request.clientRevision() < 0)) {
            throw ContextException.invalid("simulationRequest");
        }
        if (request.items() == null || request.items().isEmpty() || request.items().size() > PortfolioAdjustmentRequest.MAX_ITEMS
                || request.items().stream().anyMatch(item -> item == null || item.productId() == null
                || item.optionCode() == null || item.optionCode().isBlank() || item.monthlyAmountKrw() < 0
                || item.paymentMonths() <= 0)) {
            throw ContextException.invalid("items");
        }
        selectedAmount(request.items());
    }

    private static void validateCurrent(RecommendationResult run, AdjustmentCandidate candidate, RecommendationContext context) {
        if (!candidate.familyId().equals(context.familyId()) || !candidate.analysisId().equals(context.confirmedAnalysisId())
                || !candidate.policyId().equals(context.policyVersionId())
                || !candidate.riskPreferenceId().equals(context.profile().riskPreferenceId())
                || !run.catalogVersion().equals(context.catalog().version())
                || !run.policyVersion().equals(context.policyVersionCode())
                || !java.util.Objects.equals(run.goalId(), context.target().goalId())
                || run.targetAmountKrw() != context.target().targetAmountKrw()
                || run.monthlyBudgetKrw() != context.target().monthlyBudgetKrw()
                || !run.targetDate().equals(context.target().targetDate())) {
            throw new RecommendationException(STALE_CONTEXT);
        }
    }

    private static void requireEdit(RecommendationSource source, UUID actor, UUID goal, AdjustmentCandidate candidate) {
        if (!source.canRead(actor, candidate.familyId(), goal, candidate.analysisId())
                || !source.canEdit(actor, candidate.familyId(), goal, candidate.analysisId())) {
            throw new RecommendationException(FORBIDDEN);
        }
    }

    private static DraftRow invalid(Item item, String error, String field) {
        return row(item, RowStatus.INVALID, null, List.of(violation(error, item.productId(), field)));
    }

    private static DraftRow row(Item item, RowStatus status, ForecastItem forecast, List<Violation> violations) {
        return new DraftRow(item.productId(), item.optionCode(), item.monthlyAmountKrw(), item.paymentMonths(),
                item.selected(), status, status == RowStatus.VALID, forecast, violations);
    }

    private static Violation violation(String code, UUID productId, String field) {
        String detail = switch (code) {
            case "OPTION_OUTSIDE_CANDIDATE" -> "추천 후보에 포함된 상품과 옵션을 선택해 주세요.";
            case "BUDGET_MISMATCH", "BUDGET_EXCEEDED" -> "추천 실행의 설정 월예산을 확인해 주세요.";
            case "AMOUNT_OUT_OF_RANGE" -> "상품 납입액 한도를 확인해 주세요.";
            case "RISK_LIMIT_EXCEEDED" -> "자산군별 위험 한도를 초과했습니다.";
            case "INS_REFUND" -> "변경한 보험료와 납입 기간에 맞는 환급표가 없습니다.";
            case "HOUSEHOLD_BUDGET_EXCEEDED", "HOUSEHOLD_BUDGET_UNAVAILABLE" -> "가구 납입 여력을 다시 확인해 주세요.";
            default -> "상품의 납입 조건과 목표일까지의 수령 가능 여부를 확인해 주세요.";
        };
        return new Violation(code, detail, productId, field);
    }

    private record ItemSnapshot(Item input,
                                com.woori.childasset.portfolio.product.application.EffectiveProductConditions conditions,
                                ForecastItem forecast, String calculationVersion,
                                com.woori.childasset.portfolio.product.application.ProductSnapshot.RefundQuote refundQuote) {}
}
