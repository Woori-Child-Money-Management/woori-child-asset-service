package com.woori.childasset.portfolio.allocation.application;

import com.woori.childasset.portfolio.context.application.ProfileInput.InvestmentType;
import com.woori.childasset.portfolio.context.application.ProfileInput.PreferenceType;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

import static com.woori.childasset.portfolio.allocation.application.AllocationException.Code.INVALID_INPUT;
import static com.woori.childasset.portfolio.allocation.application.AllocationException.Code.INVALID_POLICY;
import static com.woori.childasset.portfolio.allocation.application.AssetClass.BOND_FUND;
import static com.woori.childasset.portfolio.allocation.application.AssetClass.CASH;
import static com.woori.childasset.portfolio.allocation.application.AssetClass.EQUITY_FUND;
import static com.woori.childasset.portfolio.allocation.application.AssetClass.INSURANCE;
import static com.woori.childasset.portfolio.allocation.application.AssetClass.SAVINGS;

@Component
class AssetAllocationEngine {

    AllocationResult allocate(AllocationPolicy policy, InvestmentType investmentType, PreferenceType preferenceType,
                              int remainingMonths, long monthlyBudgetKrw) {
        if (investmentType == null || preferenceType == null || remainingMonths <= 0 || monthlyBudgetKrw <= 0) {
            throw new AllocationException(INVALID_INPUT, "Allocation requires a profile, positive period and budget");
        }

        var caps = policy.effectiveCaps(investmentType, remainingMonths);
        var weights = new EnumMap<AssetClass, Integer>(policy.weights().get(investmentType).get(preferenceType));

        trim(weights, weights.get(INSURANCE) - caps.insurancePercent(), INSURANCE);
        trim(weights, weights.get(EQUITY_FUND) - caps.equityPercent(), EQUITY_FUND);
        int investment = weights.get(EQUITY_FUND) + weights.get(BOND_FUND);
        trim(weights, investment - caps.investmentPercent(), EQUITY_FUND, BOND_FUND);
        int combined = weights.get(EQUITY_FUND) + weights.get(BOND_FUND) + weights.get(INSURANCE);
        trim(weights, combined - caps.combinedPercent(), EQUITY_FUND, BOND_FUND, INSURANCE);

        var amounts = new EnumMap<AssetClass, Long>(AssetClass.class);
        long assigned = 0;
        for (var weight : weights.entrySet()) {
            long amount = percentOf(monthlyBudgetKrw, weight.getValue());
            if (amount > 0) {
                amounts.put(weight.getKey(), amount);
                assigned += amount;
            }
        }
        long remainder = monthlyBudgetKrw - assigned;
        if (remainder > 0) {
            if (weights.get(SAVINGS) > 0) {
                amounts.merge(SAVINGS, remainder, Long::sum);
                remainder = 0;
            } else if (weights.get(CASH) > 0) {
                amounts.merge(CASH, remainder, Long::sum);
                remainder = 0;
            }
        }

        long actualAssigned = monthlyBudgetKrw - remainder;
        assertWithinCaps(amounts, actualAssigned, caps);
        return new AllocationResult(policy.version(), monthlyBudgetKrw, Collections.unmodifiableMap(weights),
                Collections.unmodifiableMap(amounts), remainder, caps, riskAmounts(monthlyBudgetKrw, caps));
    }

    private void trim(Map<AssetClass, Integer> weights, int excess, AssetClass... order) {
        for (AssetClass asset : order) {
            if (excess <= 0) {
                break;
            }
            int reduction = Math.min(excess, weights.get(asset));
            weights.put(asset, weights.get(asset) - reduction);
            weights.merge(SAVINGS, reduction, Integer::sum);
            excess -= reduction;
        }
    }

    private void assertWithinCaps(Map<AssetClass, Long> amounts, long total, AllocationResult.RiskCaps caps) {
        long equity = amounts.getOrDefault(EQUITY_FUND, 0L);
        long bonds = amounts.getOrDefault(BOND_FUND, 0L);
        long insurance = amounts.getOrDefault(INSURANCE, 0L);
        var limits = riskAmounts(total, caps);
        if (amounts.values().stream().mapToLong(Long::longValue).sum() != total
                || equity > limits.equityKrw() || insurance > limits.insuranceKrw()
                || equity + bonds > limits.investmentKrw() || equity + bonds + insurance > limits.combinedKrw()) {
            throw new AllocationException(INVALID_POLICY, "The calculated allocation violates the budget or risk limits");
        }
    }

    private AllocationResult.RiskAmounts riskAmounts(long budget, AllocationResult.RiskCaps caps) {
        return new AllocationResult.RiskAmounts(percentOf(budget, caps.investmentPercent()),
                percentOf(budget, caps.equityPercent()), percentOf(budget, caps.insurancePercent()),
                percentOf(budget, caps.combinedPercent()));
    }

    private long percentOf(long amount, int percent) {
        // Decompose before multiplication so a positive BIGINT budget stays in range.
        return (amount / 100) * percent + (amount % 100) * percent / 100;
    }
}
