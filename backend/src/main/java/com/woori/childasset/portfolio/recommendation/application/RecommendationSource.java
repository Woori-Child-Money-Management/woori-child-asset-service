package com.woori.childasset.portfolio.recommendation.application;

import com.woori.childasset.portfolio.context.application.RecommendationContextService.Inputs;
import com.woori.childasset.portfolio.evaluation.application.ProductEvaluationService.VerifiedFacts;
import java.util.UUID;

/** Server-side BE1/BE2 access and trusted target, policy and eligibility input for F08. */
public interface RecommendationSource {
    RequestContext load(UUID actorId, UUID goalId, long monthlyBudgetKrw);

    /** Checks current membership, consent, sharing and access to the specified goal and analysis. */
    boolean canRead(UUID actorId, UUID familyId, UUID goalId, UUID confirmedAnalysisId);

    /** A05 additionally requires authority to edit the family's portfolio. */
    default boolean canEdit(UUID actorId, UUID familyId, UUID goalId, UUID confirmedAnalysisId) {
        return false;
    }

    record RequestContext(Inputs context, VerifiedFacts verifiedFacts) {}
}
