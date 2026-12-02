package com.woori.childasset.portfolio.allocation.application;

import java.util.Map;
import java.util.UUID;

public record AllocationResult(PolicyVersion policy, long monthlyBudgetKrw,
                               Map<AssetClass, Integer> targetWeightsPercent,
                               Map<AssetClass, Long> allocatedByAssetKrw,
                               long unallocatedKrw, RiskCaps riskCaps,
                               RiskAmounts riskCapAmountsKrw) {

    public record PolicyVersion(UUID id, String versionCode, String configHash) {
    }

    public record RiskCaps(int investmentPercent, int equityPercent, int insurancePercent, int combinedPercent) {

        RiskCaps minimum(RiskCaps other) {
            return new RiskCaps(Math.min(investmentPercent, other.investmentPercent),
                    Math.min(equityPercent, other.equityPercent),
                    Math.min(insurancePercent, other.insurancePercent),
                    Math.min(combinedPercent, other.combinedPercent));
        }
    }

    public record RiskAmounts(long investmentKrw, long equityKrw, long insuranceKrw, long combinedKrw) {
    }
}
