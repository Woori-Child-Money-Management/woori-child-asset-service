package com.woori.childasset.portfolio.recommendation.application;

import static com.woori.childasset.portfolio.recommendation.application.RecommendationException.Code.*;

import com.woori.childasset.portfolio.allocation.application.AssetAllocationService;
import com.woori.childasset.portfolio.combination.application.PortfolioCombinationEngine;
import com.woori.childasset.portfolio.combination.application.PortfolioCombinationEngine.InsuranceBudgetPolicy;
import com.woori.childasset.portfolio.combination.application.PortfolioCombinationResult;
import com.woori.childasset.portfolio.combination.application.PortfolioCombinationResult.ExclusionReason;
import com.woori.childasset.portfolio.context.application.ContextException;
import com.woori.childasset.portfolio.context.application.RecommendationContext;
import com.woori.childasset.portfolio.context.application.RecommendationContextService;
import com.woori.childasset.portfolio.evaluation.application.PortfolioEvaluationEngine;
import com.woori.childasset.portfolio.evaluation.application.ProductEvaluationService;
import com.woori.childasset.portfolio.evaluation.application.ProductEvaluationService.SavingsPreference;
import com.woori.childasset.portfolio.product.application.EffectiveProductConditions.Mode;
import com.woori.childasset.portfolio.recommendation.persistence.RecommendationRunRepository;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.EnumMap;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

@Service
public class RecommendationService {
    private static final Duration VALIDITY = Duration.ofHours(24);

    private final ObjectProvider<RecommendationSource> sources;
    private final RecommendationContextService contexts;
    private final AssetAllocationService allocations;
    private final ProductEvaluationService products;
    private final PortfolioCombinationEngine combinations;
    private final PortfolioEvaluationEngine portfolios;
    private final RecommendationRunRepository runs;
    private final Clock clock;

    public RecommendationService(ObjectProvider<RecommendationSource> sources, RecommendationContextService contexts,
                                 AssetAllocationService allocations, ProductEvaluationService products,
                                 PortfolioCombinationEngine combinations, PortfolioEvaluationEngine portfolios,
                                 RecommendationRunRepository runs, ObjectProvider<Clock> clocks) {
        this.sources = sources;
        this.contexts = contexts;
        this.allocations = allocations;
        this.products = products;
        this.combinations = combinations;
        this.portfolios = portfolios;
        this.runs = runs;
        clock = clocks.getIfAvailable(Clock::systemUTC);
    }

    public RecommendationResult run(UUID actorId, UUID goalId, long monthlyBudgetKrw, SavingsPreference savings,
                                    Mode mode) {
        requireActor(actorId);
        if (goalId == null) {
            throw ContextException.invalid("goalId");
        }
        if (monthlyBudgetKrw <= 0) {
            throw ContextException.invalid("monthlyBudgetKrw");
        }
        if (savings == null || savings.mode() == null || savings.termMonths() <= 0) {
            throw ContextException.invalid("savingsPreference");
        }
        if (mode == null) {
            throw ContextException.invalid("mode");
        }
        var source = source();
        var supplied = source.load(actorId, goalId);
        if (supplied == null || supplied.context() == null || supplied.verifiedFacts() == null) {
            throw new RecommendationException(UPSTREAM_UNAVAILABLE);
        }
        var context = contexts.create(actorId, supplied.context());
        if (!goalId.equals(context.target().goalId())) {
            throw new RecommendationException(DATA_CONFLICT);
        }
        if (monthlyBudgetKrw != context.target().monthlyBudgetKrw()) {
            throw new RecommendationException(STALE_CONTEXT);
        }
        var draftKey = UUID.nameUUIDFromBytes(("recommendation:existing-goal:" + goalId).getBytes(StandardCharsets.UTF_8));
        return generate(context, supplied.verifiedFacts(), draftKey, null, savings, mode,
                () -> requireAccess(source, actorId, context.familyId(), goalId, context.confirmedAnalysisId()));
    }

    public RecommendationResult runDraft(RecommendationSource.RequestContext supplied, UUID actorId,
                                         int draftVersion, SavingsPreference savings) {
        requireActor(actorId);
        if (savings == null || savings.mode() == null || savings.termMonths() <= 0 || draftVersion < 1) {
            throw ContextException.invalid("draftRecommendation");
        }
        var context = contexts.create(actorId, supplied.context());
        return generate(context, supplied.verifiedFacts(), context.target().draftKey(), draftVersion,
                savings, Mode.DEMO, () -> {});
    }

    private RecommendationResult generate(RecommendationContext context, ProductEvaluationService.VerifiedFacts facts,
                                          UUID draftKey, Integer draftVersion, SavingsPreference savings,
                                          Mode mode, Runnable beforeSave) {
        validateMonthlyBudget(context);
        var allocation = allocations.allocate(context);
        var evaluated = products.evaluateForRecommendation(context, allocation, mode, facts, savings, true);
        var generated = combinations.generate(allocation, evaluated, context.budgetComparison(),
                InsuranceBudgetPolicy.EXCLUDE_IF_NOT_VERIFIED);
        if (requiresInsuranceFallback(generated)) {
            evaluated = products.evaluateForRecommendation(context, allocation, mode, facts, savings, false);
            var fallback = combinations.generate(allocation, evaluated, context.budgetComparison(),
                    InsuranceBudgetPolicy.EXCLUDE_IF_NOT_VERIFIED);
            var exclusions = new EnumMap<ExclusionReason, Integer>(ExclusionReason.class);
            exclusions.putAll(generated.exclusions());
            fallback.exclusions().forEach((reason, count) -> exclusions.merge(reason, count, Integer::sum));
            generated = new PortfolioCombinationResult(fallback.combinations(),
                    generated.generatedCount() + fallback.generatedCount(), exclusions, fallback.missingCandidateAssets());
        }
        var ranked = portfolios.evaluate(generated, context.target(), context.profile().preferenceType());

        var now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        var result = RecommendationResults.from(UUID.randomUUID(), context, mode, evaluated, generated, ranked,
                now.plus(VALIDITY));
        beforeSave.run();
        if (draftVersion == null) {
            runs.save(result, context, draftKey, savings, now, allocation, evaluated, ranked);
        } else {
            runs.saveDraft(result, context, draftKey, draftVersion, savings, now, allocation, evaluated, ranked);
        }
        return result;
    }

    public RecommendationResult find(UUID actorId, UUID runId) {
        requireActor(actorId);
        if (runId == null) {
            throw ContextException.invalid("runId");
        }
        var source = source();
        var run = runs.find(runId).orElseThrow(() -> new RecommendationException(NOT_FOUND));
        if (run.goalId() == null) {
            throw new RecommendationException(DATA_CONFLICT);
        }
        UUID goalId;
        try {
            goalId = UUID.fromString(run.goalId());
        } catch (IllegalArgumentException ignored) {
            throw new RecommendationException(DATA_CONFLICT);
        }
        requireAccess(source, actorId, run.familyId(), goalId, run.confirmedAnalysisId());
        var result = runs.readSnapshot(run);
        if (!runId.equals(result.runId()) || !goalId.equals(result.goalId())) {
            throw new RecommendationException(DATA_CONFLICT);
        }
        return result.asOf(clock.instant());
    }

    private RecommendationSource source() {
        var source = sources.getIfAvailable();
        if (source == null) {
            throw new RecommendationException(UPSTREAM_UNAVAILABLE);
        }
        return source;
    }

    private static void validateMonthlyBudget(RecommendationContext context) {
        var budget = context.householdBudget();
        if (context.budgetComparison() == RecommendationContext.BudgetComparison.UNAVAILABLE
                || budget == null || budget.otherConfirmedPaymentsKrw() == null || budget.otherConfirmedPaymentsKrw() < 0) {
            throw new RecommendationException(UPSTREAM_UNAVAILABLE);
        }
        long remaining;
        try {
            remaining = Math.subtractExact(budget.availableKrw(), budget.otherConfirmedPaymentsKrw());
        } catch (ArithmeticException overflow) {
            throw new RecommendationException(DATA_CONFLICT);
        }
        if (context.target().monthlyBudgetKrw() > remaining) {
            throw RecommendationException.budgetExceeded(remaining);
        }
    }

    private static boolean requiresInsuranceFallback(PortfolioCombinationResult result) {
        return result.combinations().isEmpty()
                && (result.exclusions().containsKey(ExclusionReason.INSURANCE_HOUSEHOLD_BUDGET_EXCEEDED)
                || result.exclusions().containsKey(ExclusionReason.INSURANCE_HOUSEHOLD_BUDGET_UNAVAILABLE));
    }

    private static void requireActor(UUID actorId) {
        if (actorId == null) {
            throw ContextException.unauthenticated();
        }
    }

    private static void requireAccess(RecommendationSource source, UUID actorId, UUID familyId, UUID goalId,
                                      UUID confirmedAnalysisId) {
        if (!source.canRead(actorId, familyId, goalId, confirmedAnalysisId)) {
            throw new RecommendationException(FORBIDDEN);
        }
    }
}
