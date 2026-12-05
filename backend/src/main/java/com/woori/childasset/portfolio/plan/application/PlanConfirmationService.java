package com.woori.childasset.portfolio.plan.application;

import static com.woori.childasset.portfolio.recommendation.application.RecommendationException.Code.*;

import com.woori.childasset.family.api.FamilyAccessApi;
import com.woori.childasset.family.api.FamilyPermission;
import com.woori.childasset.portfolio.context.application.ContextException;
import com.woori.childasset.portfolio.context.application.RecommendationContext;
import com.woori.childasset.portfolio.context.application.RecommendationContext.BudgetBasis;
import com.woori.childasset.portfolio.context.application.RecommendationContext.HouseholdBudget;
import com.woori.childasset.portfolio.context.application.RecommendationContextService;
import com.woori.childasset.portfolio.context.application.RecommendationContextService.Inputs;
import com.woori.childasset.portfolio.context.persistence.RecommendationPolicyRepository;
import com.woori.childasset.portfolio.evaluation.application.ProductEvaluationService;
import com.woori.childasset.portfolio.evaluation.application.ProductEvaluationService.AdjustmentInput;
import com.woori.childasset.portfolio.evaluation.application.ProductForecastCalculator.Forecast;
import com.woori.childasset.portfolio.plan.application.PlanAuthorization.Scope;
import com.woori.childasset.portfolio.plan.persistence.PlanRepository;
import com.woori.childasset.portfolio.plan.persistence.PlanRepository.Goal;
import com.woori.childasset.portfolio.plan.persistence.PlanRepository.PlanWrite;
import com.woori.childasset.portfolio.plan.persistence.PlanRepository.Simulation;
import com.woori.childasset.portfolio.product.application.EffectiveProductConditions.Mode;
import com.woori.childasset.portfolio.recommendation.application.RecommendationException;
import com.woori.childasset.portfolio.recommendation.application.RecommendationSource;
import com.woori.childasset.portfolio.recommendation.persistence.RecommendationRunRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PlanConfirmationService {
    private final PlanRepository plans;
    private final FamilyAccessApi families;
    private final ObjectProvider<PlanAuthorization> authorizations;
    private final ObjectProvider<RecommendationSource> sources;
    private final RecommendationContextService contexts;
    private final RecommendationPolicyRepository policies;
    private final RecommendationRunRepository runs;
    private final ProductEvaluationService products;
    private final Clock clock;

    public PlanConfirmationService(PlanRepository plans, FamilyAccessApi families, ObjectProvider<PlanAuthorization> authorizations,
                                   ObjectProvider<RecommendationSource> sources, RecommendationContextService contexts,
                                   RecommendationPolicyRepository policies, RecommendationRunRepository runs,
                                   ProductEvaluationService products, ObjectProvider<Clock> clocks) {
        this.plans = plans;
        this.families = families;
        this.authorizations = authorizations;
        this.sources = sources;
        this.contexts = contexts;
        this.policies = policies;
        this.runs = runs;
        this.products = products;
        clock = clocks.getIfAvailable(Clock::systemUTC);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Confirmation confirm(UUID actorId, UUID goalId, UUID simulationId, int expectedRevision, UUID key) {
        if (simulationId == null || key == null || expectedRevision < 0) {
            throw ContextException.invalid("planSaveRequest");
        }
        var authorization = authorization();
        var goal = authorizedGoal(authorization, actorId, goalId);
        plans.lockFamily(goal.familyId());
        families.requirePermission(actorId, goal.familyId(), FamilyPermission.APPROVE_PLAN);
        var lockedGoal = authorizedGoal(authorization, actorId, goalId);
        if (!goal.equals(lockedGoal)) {
            throw new RecommendationException(STALE_CONTEXT);
        }
        var existingPlan = plans.findPlanId(goalId);
        var scope = new Scope(actorId, goal.familyId(), goalId, simulationId, expectedRevision);
        String hash = requestHash(scope);
        if (existingPlan.isPresent()) {
            var replay = plans.findReplay(existingPlan.get(), key);
            if (replay.isPresent()) {
                if (!hash.equals(replay.get().hash())) {
                    throw new RecommendationException(IDEMPOTENCY_CONFLICT);
                }
                return new Confirmation(plans.readPlan(goalId, existingPlan.get(), replay.get().revision()), false);
            }
        }
        int current = existingPlan.map(plan -> plans.currentRevision(plan)
                .orElseThrow(() -> new RecommendationException(DATA_CONFLICT))).orElse(0);
        if (current != expectedRevision || current == Integer.MAX_VALUE) {
            throw new RecommendationException(REVISION_CONFLICT);
        }
        var simulation = plans.findSimulation(simulationId).orElseThrow(() -> new RecommendationException(NOT_FOUND));
        validateSimulation(goal, simulation, existingPlan.orElse(null), expectedRevision, goal.id());
        requireCurrentApproval(authorization, scope, simulation);

        var source = sources.getIfAvailable();
        if (source == null) {
            throw new RecommendationException(UPSTREAM_UNAVAILABLE);
        }
        var supplied = source.load(actorId, goalId);
        if (supplied == null || supplied.context() == null || supplied.verifiedFacts() == null) {
            throw new RecommendationException(UPSTREAM_UNAVAILABLE);
        }
        var otherPayments = plans.otherMonthlyPayments(goal);
        var context = currentContext(actorId, supplied.context(), otherPayments);
        validateContext(goal, simulation, context, goal.id());
        var available = validateBudget(context, simulation, otherPayments);
        validateProducts(simulation, context, supplied.verifiedFacts());

        requireCurrentApproval(authorization, scope, simulation);
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        if (!now.isBefore(simulation.validUntil())) {
            throw new RecommendationException(STALE_CONTEXT);
        }
        var planId = existingPlan.orElseGet(UUID::randomUUID);
        var write = new PlanWrite(planId, expectedRevision, actorId, key, hash, now);
        plans.save(goal, write, simulation, Map.of("householdBudget", context.householdBudget(),
                "remainingBeforeThisGoalKrw", available, "remainingAfterThisGoalKrw", available - simulation.allocatedKrw()));
        return new Confirmation(plans.readPlan(goalId, planId, expectedRevision + 1), expectedRevision == 0);
    }

    /** Internal G05 entry. BE2 has already authorized the current owner under the family lock. */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public PlanDetail confirmInitialDraft(UUID actorId, UUID goalId, UUID simulationId, int draftVersion, UUID key,
                                         RecommendationSource.RequestContext supplied) {
        var contextTarget = supplied.context().target();
        var goal = plans.findGoal(goalId).filter(Goal::active)
                .orElseThrow(() -> new RecommendationException(NOT_FOUND));
        if (!goal.familyId().equals(contextTarget.familyId()) || plans.findPlanId(goalId).isPresent()) {
            throw new RecommendationException(STALE_CONTEXT);
        }
        var simulation = plans.findSimulation(simulationId)
                .orElseThrow(() -> new RecommendationException(PLAN_NOT_CONFIRMABLE));
        validateSimulation(goal, simulation, null, 0, null);
        var input = simulation.input();
        if (contextTarget.draftKey() == null || !contextTarget.draftKey().equals(input.draftKey())
                || !contextTarget.draftKey().equals(input.target().draftKey())
                || !Objects.equals(draftVersion, input.draftVersion())
                || runs.findDraft(simulation.runId(), goal.familyId(), contextTarget.draftKey(), draftVersion).isEmpty()) {
            throw new RecommendationException(STALE_CONTEXT);
        }
        long otherPayments = plans.otherMonthlyPayments(goal);
        var context = currentContext(actorId, supplied.context(), otherPayments);
        validateContext(goal, simulation, context, null);
        long available = validateBudget(context, simulation, otherPayments);
        validateProducts(simulation, context, supplied.verifiedFacts());
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        if (!now.isBefore(simulation.validUntil())) throw new RecommendationException(STALE_CONTEXT);
        var scope = new Scope(actorId, goal.familyId(), goalId, simulationId, 0);
        UUID planId = UUID.randomUUID();
        plans.save(goal, new PlanWrite(planId, 0, actorId, key, requestHash(scope), now), simulation,
                Map.of("householdBudget", context.householdBudget(), "remainingBeforeThisGoalKrw", available,
                        "remainingAfterThisGoalKrw", available - simulation.allocatedKrw()));
        return plans.readPlan(goalId, planId, 1);
    }

    @Transactional(readOnly = true)
    public PlanDetail current(UUID actorId, UUID goalId) {
        var goal = authorizedGoal(authorization(), actorId, goalId);
        var plan = plans.findPlanId(goal.id()).orElseThrow(() -> new RecommendationException(NOT_FOUND));
        var revision = plans.currentRevision(plan).orElseThrow(() -> new RecommendationException(DATA_CONFLICT));
        return plans.readPlan(goal.id(), plan, revision);
    }

    private PlanAuthorization authorization() {
        var authorization = authorizations.getIfAvailable();
        if (authorization == null) {
            throw new RecommendationException(UPSTREAM_UNAVAILABLE);
        }
        return authorization;
    }

    private Goal authorizedGoal(PlanAuthorization authorization, UUID actor, UUID goalId) {
        if (actor == null) {
            throw ContextException.unauthenticated();
        }
        if (goalId == null) {
            throw ContextException.invalid("goalId");
        }
        var goal = plans.findGoal(goalId).orElseThrow(() -> new RecommendationException(NOT_FOUND));
        if (!authorization.canRead(actor, goal.familyId(), goal.id())) {
            throw new RecommendationException(FORBIDDEN);
        }
        if (!goal.active()) {
            throw new RecommendationException(NOT_FOUND);
        }
        return goal;
    }

    private void requireCurrentApproval(PlanAuthorization authorization, Scope scope, Simulation simulation) {
        if (!authorization.canRead(scope.actorId(), scope.familyId(), scope.goalId())) {
            throw new RecommendationException(FORBIDDEN);
        }
        var approval = authorization.findFinalApproval(scope).orElseThrow(() -> new RecommendationException(PLAN_NOT_CONFIRMABLE));
        Instant now = clock.instant();
        if (!now.isBefore(simulation.validUntil())) {
            throw new RecommendationException(STALE_CONTEXT);
        }
        if (approval.expiresAt() == null || !now.isBefore(approval.expiresAt())) {
            throw new RecommendationException(APPROVAL_EXPIRED);
        }
    }

    private static void validateSimulation(Goal goal, Simulation simulation, UUID planId, int revision, UUID expectedTargetGoalId) {
        var input = simulation.input();
        if (!goal.familyId().equals(simulation.familyId())
                || (input != null && input.target() != null && !Objects.equals(expectedTargetGoalId, input.target().goalId()))) {
            throw new RecommendationException(NOT_FOUND);
        }
        if (!simulation.confirmable() || input == null || input.target() == null
                || input.request() == null || input.policy() == null || simulation.validUntil() == null
                || simulation.allocation() == null || simulation.allocation().items() == null
                || simulation.allocation().items().isEmpty() || simulation.allocation().items().size() > 5
                || simulation.scenarios() == null || simulation.expectedAmountKrw() == null
                || simulation.expectedAmountKrw() != simulation.scenarios().base()
                || !Objects.equals(simulation.runId(), input.request().runId())
                || !Objects.equals(simulation.candidateId(), input.request().sourceCandidateId())
                || simulation.candidateId() == null || simulation.riskPreferenceId() == null
                || simulation.policyId() == null || simulation.analysisId() == null
                || (!"DEMO".equals(input.request().mode()) && !"STRICT".equals(input.request().mode()))
                || !Objects.equals(simulation.policyId(), input.policy().id())
                || !Objects.equals(simulation.analysisId(), input.analysisId())) {
            throw new RecommendationException(PLAN_NOT_CONFIRMABLE);
        }
        var target = input.target();
        if (!goal.familyId().equals(target.familyId())) {
            throw new RecommendationException(NOT_FOUND);
        }
        if (goal.targetAmountKrw() != target.targetAmountKrw() || !goal.targetDate().equals(target.targetDate())
                || goal.budgetKrw() != simulation.budgetKrw() || goal.budgetKrw() != target.monthlyBudgetKrw()
                || !Objects.equals(planId, simulation.basePlanId())
                || !Objects.equals(revision == 0 ? null : revision, simulation.baseRevision())) {
            throw new RecommendationException(STALE_CONTEXT);
        }
        if (!"PRODUCT_SCENARIOS".equals(simulation.forecastBasis()) || simulation.expectedAmountKrw() < 0
                || goal.targetAmountKrw() <= 0
                || simulation.allocatedKrw() <= 0 || simulation.allocatedKrw() > simulation.budgetKrw()
                || simulation.budgetKrw() - simulation.allocatedKrw() != simulation.unallocatedKrw()) {
            throw new RecommendationException(PLAN_NOT_CONFIRMABLE);
        }
    }

    private RecommendationContext currentContext(UUID actor, Inputs current, long otherPayments) {
        var budget = current.householdBudget();
        if (budget == null || budget.basis() != BudgetBasis.BEFORE_SERVICE_PAYMENTS || budget.availableKrw() == null
                || budget.unrepresentedObligationsKrw() == null || budget.unrepresentedObligationsKrw() < 0) {
            throw new RecommendationException(UPSTREAM_UNAVAILABLE);
        }
        var normalized = new HouseholdBudget(budget.availableKrw(), budget.month(), budget.basis(), budget.sourceVersion(),
                otherPayments, budget.unrepresentedObligationsKrw());
        return contexts.create(actor, new Inputs(current.access(), current.analysis(), current.target(), current.businessDate(),
                current.policyVersionId(), current.catalog(), normalized, current.insurance()));
    }

    private void validateContext(Goal goal, Simulation simulation, RecommendationContext context, UUID expectedTargetGoalId) {
        if (!goal.familyId().equals(context.familyId()) || !Objects.equals(expectedTargetGoalId, context.target().goalId())
                || goal.targetAmountKrw() != context.target().targetAmountKrw()
                || goal.budgetKrw() != context.target().monthlyBudgetKrw() || !goal.targetDate().equals(context.target().targetDate())
                || !simulation.analysisId().equals(context.confirmedAnalysisId())
                || !simulation.policyId().equals(context.policyVersionId())
                || !simulation.riskPreferenceId().equals(context.profile().riskPreferenceId())
                || !Objects.equals(simulation.catalogVersion(), context.catalog().version())
                || !Objects.equals(simulation.input().policy().configHash(),
                policies.findVersionConfig(context.policyVersionId()).orElseThrow(() -> new RecommendationException(STALE_CONTEXT)).configHash())) {
            throw new RecommendationException(STALE_CONTEXT);
        }
    }

    private static long validateBudget(RecommendationContext context, Simulation simulation, long otherPayments) {
        var budget = context.householdBudget();
        if (context.budgetComparison() == RecommendationContext.BudgetComparison.UNAVAILABLE) {
            throw new RecommendationException(UPSTREAM_UNAVAILABLE);
        }
        long remaining;
        try {
            remaining = Math.subtractExact(Math.subtractExact(budget.availableKrw(), otherPayments),
                    budget.unrepresentedObligationsKrw());
        } catch (ArithmeticException overflow) {
            throw new RecommendationException(DATA_CONFLICT);
        }
        if (simulation.allocatedKrw() > remaining) {
            throw RecommendationException.budgetExceeded(remaining);
        }
        return remaining;
    }

    private void validateProducts(Simulation simulation, RecommendationContext context,
                                  ProductEvaluationService.VerifiedFacts facts) {
        var candidate = runs.findCandidate(simulation.runId(), simulation.candidateId())
                .orElseThrow(() -> new RecommendationException(PLAN_NOT_CONFIRMABLE));
        var mode = Mode.valueOf(simulation.input().request().mode());
        long allocated = 0;
        long expected = 0;
        for (var entry : simulation.allocation().items().entrySet()) {
            var saved = entry.getValue();
            var item = saved.input();
            var forecast = saved.forecast();
            var original = candidate.items().stream().filter(value -> value.option().productId().equals(item.productId()))
                    .findFirst().orElseThrow(() -> new RecommendationException(PLAN_NOT_CONFIRMABLE));
            var conditions = original.option().conditions();
            int contractMonths = original.contractMonths();
            if (!original.optionId().equals(entry.getKey()) || !original.option().optionCode().equals(item.optionCode())) {
                if (simulation.input().draftVersion() == null
                        || forecast.assetClass() != com.woori.childasset.portfolio.allocation.application.AssetClass.SAVINGS) {
                    throw new RecommendationException(PLAN_NOT_CONFIRMABLE);
                }
                var replacement = products.savingsPeriodOption(context, mode, item.productId(), item.optionCode())
                        .filter(option -> option.optionId().equals(entry.getKey()) && option.months() == item.paymentMonths())
                        .orElseThrow(() -> new RecommendationException(STALE_CONTEXT));
                conditions = replacement.conditions();
                contractMonths = replacement.months();
            }
            if (!item.selected() || item.monthlyAmountKrw() <= 0 || item.monthlyAmountKrw() != forecast.monthlyAmountKrw()
                    || item.paymentMonths() != forecast.paymentMonths() || !item.productId().equals(forecast.productId())
                    || !item.optionCode().equals(forecast.optionCode())) {
                throw new RecommendationException(PLAN_NOT_CONFIRMABLE);
            }
            var current = products.forecastAdjustment(context, candidate.riskLimits(), mode, facts,
                    new AdjustmentInput(item.productId(), entry.getKey(), forecast.assetClass(), conditions,
                            contractMonths, item.monthlyAmountKrw(), item.paymentMonths()));
            var originalQuote = saved.refundQuote();
            if (!(current.outcome() instanceof Forecast latest) || !forecast.receiptDate().equals(latest.availableOn())
                    || forecast.principalKrw() != latest.principalKrw() || forecast.expectedReceiptKrw() != latest.baseNetKrw()
                    || forecast.scenarios().pessimistic() != latest.pessimisticNetKrw()
                    || forecast.scenarios().optimistic() != latest.optimisticNetKrw()
                    || !Objects.equals(saved.calculationVersion(), latest.calculationVersion())
                    || !Objects.equals(originalQuote == null ? null : originalQuote.conditionHash(),
                            current.refundQuote() == null ? null : current.refundQuote().conditionHash())) {
                throw new RecommendationException(STALE_CONTEXT);
            }
            try {
                allocated = Math.addExact(allocated, forecast.monthlyAmountKrw());
                expected = Math.addExact(expected, forecast.expectedReceiptKrw());
            } catch (ArithmeticException overflow) {
                throw new RecommendationException(DATA_CONFLICT);
            }
        }
        if (allocated != simulation.allocatedKrw() || expected != simulation.expectedAmountKrw()) {
            throw new RecommendationException(DATA_CONFLICT);
        }
    }

    private static String requestHash(Scope scope) {
        String value = scope.actorId() + ":" + scope.goalId() + ":" + scope.simulationId() + ":" + scope.expectedRevision();
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    public record Confirmation(PlanDetail plan, boolean created) {}
}
