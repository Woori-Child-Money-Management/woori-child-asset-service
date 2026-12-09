package com.woori.childasset.portfolio.allocation.application;

import com.woori.childasset.portfolio.context.application.ProfileInput.InvestmentType;
import com.woori.childasset.portfolio.context.application.ProfileInput.PreferenceType;

import java.util.List;
import java.util.Map;

record AllocationPolicy(AllocationResult.PolicyVersion version,
                        Map<InvestmentType, Map<PreferenceType, Map<AssetClass, Integer>>> weights,
                        Map<InvestmentType, AllocationResult.RiskCaps> investorCaps,
                        List<PeriodCap> periodCaps) {

    AllocationResult.RiskCaps effectiveCaps(InvestmentType type, int months) {
        var investor = investorCaps.get(type);
        for (PeriodCap period : periodCaps) {
            if (months <= period.throughMonths()) {
                return investor.minimum(period.caps());
            }
        }
        return investor;
    }

    record PeriodCap(int throughMonths, AllocationResult.RiskCaps caps) {
    }
}
