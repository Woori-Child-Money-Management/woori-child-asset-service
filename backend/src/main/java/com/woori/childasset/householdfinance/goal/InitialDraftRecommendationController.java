package com.woori.childasset.householdfinance.goal;

import com.woori.childasset.portfolio.adjustment.api.PortfolioAdjustmentController;
import com.woori.childasset.portfolio.adjustment.application.PortfolioAdjustmentService;
import com.woori.childasset.portfolio.context.application.ContextException;
import com.woori.childasset.portfolio.evaluation.application.ProductEvaluationService.SavingsMode;
import com.woori.childasset.portfolio.evaluation.application.ProductEvaluationService.SavingsPreference;
import com.woori.childasset.portfolio.recommendation.application.RecommendationService;
import java.security.Principal;
import java.util.Map;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@Profile("local")
@ConditionalOnProperty(name = "household-finance.goal.jdbc-enabled", havingValue = "true")
@RestController
public class InitialDraftRecommendationController {
    public static final String RECOMMENDATIONS = InitialPlanController.DRAFT_PATH + "/recommendations";
    public static final String SIMULATIONS = InitialPlanController.DRAFT_PATH + "/simulations";

    private final InitialPlanService drafts;
    private final InitialDraftRecommendationContext contexts;
    private final RecommendationService recommendations;
    private final PortfolioAdjustmentService adjustments;

    public InitialDraftRecommendationController(InitialPlanService drafts, InitialDraftRecommendationContext contexts,
            RecommendationService recommendations, PortfolioAdjustmentService adjustments) {
        this.drafts = drafts;
        this.contexts = contexts;
        this.recommendations = recommendations;
        this.adjustments = adjustments;
    }

    @PostMapping(RECOMMENDATIONS)
    Map<String, ?> recommend(Principal principal, @PathVariable UUID familyId, @PathVariable UUID compositionRef,
                             @RequestBody Recommend request) {
        UUID actor = actor(principal);
        return drafts.withRecommendationDraft(actor, familyId, compositionRef, request.expectedDraftVersion(),
                draft -> Map.of("data", recommendations.runDraft(contexts.load(actor, familyId, draft), actor,
                        draft.draftVersion(), new SavingsPreference(SavingsMode.FLEXIBLE, 12))));
    }

    @PostMapping(SIMULATIONS)
    Map<String, ?> preview(Principal principal, @PathVariable UUID familyId, @PathVariable UUID compositionRef,
                           @RequestBody Preview request) {
        UUID actor = actor(principal);
        var input = PortfolioAdjustmentController.toInput(request.preview());
        return drafts.withRecommendationDraft(actor, familyId, compositionRef, request.expectedDraftVersion(),
                draft -> Map.of("data", adjustments.previewDraft(actor, input,
                        contexts.load(actor, familyId, draft), draft.draftVersion())));
    }

    @ExceptionHandler(GoalFailure.class)
    ResponseEntity<?> goalFailure(GoalFailure failure) {
        return InitialPlanController.failure(failure);
    }

    private static UUID actor(Principal principal) {
        if (principal != null) {
            try {
                return UUID.fromString(principal.getName());
            } catch (IllegalArgumentException ignored) {
                throw ContextException.unauthenticated();
            }
        }
        throw ContextException.unauthenticated();
    }

    record Recommend(Integer expectedDraftVersion) {}
    record Preview(Integer expectedDraftVersion, PortfolioAdjustmentController.Request preview) {}
}
