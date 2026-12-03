package com.woori.childasset.portfolio.combination.application;

import static com.woori.childasset.portfolio.allocation.application.AssetClass.BOND_FUND;
import static com.woori.childasset.portfolio.allocation.application.AssetClass.EQUITY_FUND;
import static com.woori.childasset.portfolio.allocation.application.AssetClass.INSURANCE;
import static com.woori.childasset.portfolio.context.application.RecommendationContext.BudgetBasis.BEFORE_SERVICE_PAYMENTS;
import static com.woori.childasset.portfolio.context.application.RecommendationContext.BudgetComparison.EXCEEDS_AVAILABLE;
import static com.woori.childasset.portfolio.context.application.RecommendationContext.BudgetComparison.UNAVAILABLE;
import static com.woori.childasset.portfolio.context.application.RecommendationContext.BudgetComparison.WITHIN_AVAILABLE;

import com.woori.childasset.portfolio.allocation.application.AllocationResult;
import com.woori.childasset.portfolio.allocation.application.AllocationResult.RiskAmounts;
import com.woori.childasset.portfolio.allocation.application.AssetClass;
import com.woori.childasset.portfolio.combination.application.PortfolioCombinationResult.Combination;
import com.woori.childasset.portfolio.combination.application.PortfolioCombinationResult.ExclusionReason;
import com.woori.childasset.portfolio.context.application.RecommendationContext.BudgetComparison;
import com.woori.childasset.portfolio.context.application.RecommendationContext.HouseholdBudget;
import com.woori.childasset.portfolio.evaluation.application.ProductEvaluationResult;
import com.woori.childasset.portfolio.evaluation.application.ProductEvaluationResult.Candidate;
import com.woori.childasset.portfolio.evaluation.application.ProductEvaluationResult.ComparisonGroup;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

@Component
public class PortfolioCombinationEngine {
    private static final int MAX_CANDIDATES_PER_ASSET = 3;

    public enum InsuranceBudgetPolicy {
        REPORT_ONLY,
        EXCLUDE_IF_NOT_VERIFIED
    }

    public PortfolioCombinationResult generate(AllocationResult allocation, ProductEvaluationResult evaluation,
                                               BudgetComparison contextBudgetCheck,
                                               InsuranceBudgetPolicy insuranceBudgetPolicy) {
        Objects.requireNonNull(contextBudgetCheck, "F02 budget comparison is required");
        Objects.requireNonNull(insuranceBudgetPolicy, "Insurance budget policy is required");
        if (!allocation.policy().equals(evaluation.policy())
                || allocation.monthlyBudgetKrw() != evaluation.monthlyBudgetKrw()) {
            throw new IllegalArgumentException("F03 and F04 must use the same policy and monthly budget");
        }

        var candidatesByAsset = evaluation.candidates().stream()
                .collect(Collectors.groupingBy(candidate -> candidate.group().assetClass()));
        var activeCandidates = new ArrayList<List<Candidate>>();
        var missingAssets = EnumSet.noneOf(AssetClass.class);
        for (var asset : AssetClass.values()) {
            var amount = evaluation.allocations().get(asset);
            if (amount == null || amount.evaluationKrw() == 0) {
                continue;
            }
            if (amount.evaluationKrw() < 0) {
                throw new IllegalArgumentException("F04 asset allocations must be nonnegative");
            }
            var candidates = selectCandidates(candidatesByAsset.getOrDefault(asset, List.of()));
            if (candidates.isEmpty()) {
                missingAssets.add(asset);
            } else {
                activeCandidates.add(candidates);
            }
        }
        if (activeCandidates.isEmpty() || !missingAssets.isEmpty()) {
            return new PortfolioCombinationResult(List.of(), 0, Map.of(), missingAssets);
        }

        var generated = cartesianProduct(activeCandidates);
        var combinations = new LinkedHashMap<String, Combination>();
        var exclusions = new EnumMap<ExclusionReason, Integer>(ExclusionReason.class);
        for (var items : generated) {
            var reason = validate(items, allocation.riskCapAmountsKrw(), evaluation);
            if (reason == null) {
                long monthly = items.stream().mapToLong(Candidate::applicableMonthlyKrw).sum();
                var householdCheck = checkHouseholdBudget(evaluation.householdBudget(), contextBudgetCheck, monthly);
                if (insuranceBudgetPolicy == InsuranceBudgetPolicy.EXCLUDE_IF_NOT_VERIFIED
                        && items.stream().anyMatch(item -> item.group().assetClass() == INSURANCE)) {
                    reason = switch (householdCheck) {
                        case WITHIN_AVAILABLE -> null;
                        case EXCEEDS_AVAILABLE -> ExclusionReason.INSURANCE_HOUSEHOLD_BUDGET_EXCEEDED;
                        case UNAVAILABLE -> ExclusionReason.INSURANCE_HOUSEHOLD_BUDGET_UNAVAILABLE;
                    };
                }
                if (reason == null) {
                    String key = candidateKey(items);
                    var combination = new Combination(key, items, monthly,
                            evaluation.monthlyBudgetKrw() - monthly, householdCheck);
                    if (combinations.putIfAbsent(key, combination) != null) {
                        reason = ExclusionReason.DUPLICATE_COMBINATION;
                    }
                }
            }
            if (reason != null) {
                exclusions.merge(reason, 1, Integer::sum);
            }
        }
        return new PortfolioCombinationResult(List.copyOf(combinations.values()), generated.size(),
                exclusions, missingAssets);
    }

    private static List<Candidate> selectCandidates(List<Candidate> candidates) {
        if (candidates.size() <= MAX_CANDIDATES_PER_ASSET) {
            return candidates;
        }
        // F04 provides the ranking within each comparison group.
        var byGroup = new HashMap<ComparisonGroup, List<Candidate>>();
        for (var candidate : candidates) {
            byGroup.computeIfAbsent(candidate.group(), ignored -> new ArrayList<>()).add(candidate);
        }
        Comparator<Candidate> groupOrder = Comparator
                .comparing((Candidate candidate) -> candidate.group().riskGrade(),
                        Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(candidate -> candidate.group().paymentType())
                .thenComparingInt(candidate -> candidate.group().calculationMonths())
                .thenComparing(Candidate::optionId);
        var groups = byGroup.values().stream()
                .sorted(Comparator.comparing(List::getFirst, groupOrder))
                .toList();

        var selected = new ArrayList<Candidate>(MAX_CANDIDATES_PER_ASSET);
        for (int rank = 0; rank < MAX_CANDIDATES_PER_ASSET; rank++) {
            for (var group : groups) {
                if (rank < group.size()) {
                    selected.add(group.get(rank));
                    if (selected.size() == MAX_CANDIDATES_PER_ASSET) {
                        return selected;
                    }
                }
            }
        }
        return selected;
    }

    private static List<List<Candidate>> cartesianProduct(List<List<Candidate>> activeCandidates) {
        List<List<Candidate>> combinations = List.of(List.of());
        for (var candidates : activeCandidates) {
            var expanded = new ArrayList<List<Candidate>>();
            for (var combination : combinations) {
                for (var candidate : candidates) {
                    var items = new ArrayList<>(combination);
                    items.add(candidate);
                    expanded.add(items);
                }
            }
            combinations = expanded;
        }
        return combinations;
    }

    private static @Nullable ExclusionReason validate(List<Candidate> items, RiskAmounts limits,
                                                       ProductEvaluationResult evaluation) {
        var products = new HashSet<UUID>();
        var options = new HashSet<UUID>();
        var monthlyByAsset = new EnumMap<AssetClass, Long>(AssetClass.class);
        long remaining = evaluation.monthlyBudgetKrw();
        for (var item : items) {
            var asset = item.group().assetClass();
            if (!products.add(item.productId()) || !options.add(item.optionId())) {
                return ExclusionReason.DUPLICATE_PRODUCT;
            }
            long amount = item.applicableMonthlyKrw();
            long assigned = evaluation.allocations().get(asset).evaluationKrw();
            if (item.allocationKrw() != assigned || amount <= 0 || amount > assigned
                    || item.remainderKrw() != assigned - amount) {
                return ExclusionReason.ALLOCATION_MISMATCH;
            }
            if (assigned > remaining) {
                return ExclusionReason.GOAL_BUDGET_MISMATCH;
            }
            remaining -= assigned;
            monthlyByAsset.put(asset, amount);
        }
        if (remaining != evaluation.unallocatedKrw()) {
            return ExclusionReason.GOAL_BUDGET_MISMATCH;
        }

        long equity = monthlyByAsset.getOrDefault(EQUITY_FUND, 0L);
        long investment = equity + monthlyByAsset.getOrDefault(BOND_FUND, 0L);
        long insurance = monthlyByAsset.getOrDefault(INSURANCE, 0L);
        return equity > limits.equityKrw() || investment > limits.investmentKrw()
                || insurance > limits.insuranceKrw() || investment + insurance > limits.combinedKrw()
                ? ExclusionReason.RISK_LIMIT_EXCEEDED : null;
    }

    private static BudgetComparison checkHouseholdBudget(@Nullable HouseholdBudget budget,
                                                         BudgetComparison contextBudgetCheck, long monthly) {
        if (contextBudgetCheck == UNAVAILABLE || budget == null || budget.basis() != BEFORE_SERVICE_PAYMENTS
                || budget.availableKrw() == null || budget.otherConfirmedPaymentsKrw() == null
                || budget.unrepresentedObligationsKrw() == null || budget.otherConfirmedPaymentsKrw() < 0
                || budget.unrepresentedObligationsKrw() < 0) {
            return UNAVAILABLE;
        }
        long available = budget.availableKrw();
        long confirmed = budget.otherConfirmedPaymentsKrw();
        long other = budget.unrepresentedObligationsKrw();
        // Subtraction after each bound check avoids overflowing a sum of BIGINT amounts.
        return available >= confirmed && available - confirmed >= other && available - confirmed - other >= monthly
                ? WITHIN_AVAILABLE : EXCEEDS_AVAILABLE;
    }

    private static String candidateKey(List<Candidate> items) {
        String options = items.stream().map(candidate -> candidate.optionId().toString())
                .sorted().collect(Collectors.joining(","));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(options.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
