package com.woori.childasset.planreview;

import com.woori.childasset.planreview.adjustment.AdditionalProductLookupTool.Candidate;
import java.security.Principal;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

@RestController
@Profile("local")
@ConditionalOnProperty(name = {"household-finance.analysis.enabled", "household-finance.dashboard.jdbc-enabled"},
        havingValue = "true")
@RequestMapping("/api/v1/review-events")
class IncreaseRecommendationController {
    private final IncreaseRecommendationService recommendations;

    IncreaseRecommendationController(IncreaseRecommendationService recommendations) {
        this.recommendations = recommendations;
    }

    record Request(UUID childId, JsonNode additionalMonthlyKrw) {}

    @PostMapping("/{eventId}/additional-product-recommendations")
    ReviewResponses.Data<List<Candidate>> recommend(Principal principal, @PathVariable UUID eventId,
                                                       @RequestBody Request body) {
        var amount = body.additionalMonthlyKrw();
        if (body.childId() == null || amount == null || !amount.isIntegralNumber()
                || !amount.canConvertToLong() || amount.longValue() <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "자녀와 1원 이상의 추가 월 납입액을 입력해 주세요.");
        }
        UUID actor;
        try {
            actor = UUID.fromString(principal.getName());
        } catch (IllegalArgumentException | NullPointerException invalid) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        return new ReviewResponses.Data<>(recommendations.find(actor, eventId, body.childId(), amount.longValue()));
    }
}
