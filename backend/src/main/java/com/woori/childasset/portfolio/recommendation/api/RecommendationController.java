package com.woori.childasset.portfolio.recommendation.api;

import com.woori.childasset.portfolio.context.application.ContextException;
import com.woori.childasset.portfolio.evaluation.application.ProductEvaluationService.SavingsMode;
import com.woori.childasset.portfolio.evaluation.application.ProductEvaluationService.SavingsPreference;
import com.woori.childasset.portfolio.product.application.EffectiveProductConditions.Mode;
import com.woori.childasset.portfolio.recommendation.application.RecommendationResult;
import com.woori.childasset.portfolio.recommendation.application.RecommendationService;
import java.security.Principal;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/v1")
public class RecommendationController {
    private final RecommendationService recommendations;

    public RecommendationController(RecommendationService recommendations) {
        this.recommendations = recommendations;
    }

    @PostMapping("/goals/{goalId}/recommendations")
    public Success run(Principal principal, @PathVariable String goalId, @RequestBody Request request) {
        var actor = actor(principal);
        var budget = positiveLong(request.monthlyBudgetKrw(), "monthlyBudgetKrw");
        var term = request.savingsTermMonths();
        if (term != null && !term.isNull() && !term.canConvertToInt()) {
            throw ContextException.invalid("savingsTermMonths");
        }
        int months = term == null || term.isNull() ? 12 : (int) positiveLong(term, "savingsTermMonths");
        SavingsMode savingsMode;
        try {
            savingsMode = request.savingsMode() == null ? SavingsMode.FLEXIBLE : SavingsMode.valueOf(request.savingsMode());
        } catch (IllegalArgumentException ignored) {
            throw ContextException.invalid("savingsMode");
        }
        if (request.mode() != null && !"DEMO".equals(request.mode())) {
            throw ContextException.invalid("mode");
        }
        return new Success(recommendations.run(actor, uuid(goalId, "goalId"), budget,
                new SavingsPreference(savingsMode, months), Mode.DEMO));
    }

    @GetMapping("/recommendations/{runId}")
    public Success get(Principal principal, @PathVariable String runId) {
        return new Success(recommendations.find(actor(principal), uuid(runId, "runId")));
    }

    private static long positiveLong(JsonNode value, String field) {
        if (value == null || !value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() <= 0) {
            throw ContextException.invalid(field);
        }
        return value.longValue();
    }

    private static UUID actor(Principal principal) {
        if (principal != null) {
            try {
                return UUID.fromString(principal.getName());
            } catch (IllegalArgumentException ignored) {
                // Authentication must supply the guardian UUID.
            }
        }
        throw ContextException.unauthenticated();
    }

    private static UUID uuid(String value, String field) {
        try {
            UUID id = UUID.fromString(value);
            if (id.toString().equalsIgnoreCase(value)) {
                return id;
            }
        } catch (IllegalArgumentException ignored) {
            // Return the shared validation error for malformed identifiers.
        }
        throw ContextException.invalid(field);
    }

    public record Request(JsonNode monthlyBudgetKrw, String savingsMode, JsonNode savingsTermMonths, String mode) {}

    public record Success(RecommendationResult data) {}
}
