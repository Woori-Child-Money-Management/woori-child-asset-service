package com.woori.childasset.portfolio.allocation.application;

import com.woori.childasset.portfolio.context.application.RecommendationContext;
import com.woori.childasset.portfolio.context.persistence.RecommendationPolicyRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.woori.childasset.portfolio.allocation.application.AllocationException.Code.INVALID_INPUT;
import static com.woori.childasset.portfolio.allocation.application.AllocationException.Code.POLICY_UNAVAILABLE;

@Service
public class AssetAllocationService {

    private final RecommendationPolicyRepository policies;
    private final AllocationPolicyReader policyReader;
    private final AssetAllocationEngine engine;

    AssetAllocationService(RecommendationPolicyRepository policies, AllocationPolicyReader policyReader,
                           AssetAllocationEngine engine) {
        this.policies = policies;
        this.policyReader = policyReader;
        this.engine = engine;
    }

    @Transactional(readOnly = true)
    public AllocationResult allocate(RecommendationContext context) {
        if (context == null || context.profile() == null || context.target() == null) {
            throw new AllocationException(INVALID_INPUT, "Allocation requires a recommendation context");
        }
        if (context.policyVersionId() == null || context.policyVersionCode() == null
                || context.policyVersionCode().isBlank()) {
            throw new AllocationException(POLICY_UNAVAILABLE, "No selected policy version");
        }
        var row = policies.findVersionConfig(context.policyVersionId())
                .filter(candidate -> context.policyVersionCode().equals(candidate.versionCode()))
                .orElseThrow(() -> new AllocationException(POLICY_UNAVAILABLE, "Selected policy version is unavailable"));
        var policy = policyReader.read(context.policyVersionId(), row);

        return engine.allocate(policy, context.profile().investmentType(), context.profile().preferenceType(),
                context.target().remainingMonths(), context.target().monthlyBudgetKrw());
    }
}
