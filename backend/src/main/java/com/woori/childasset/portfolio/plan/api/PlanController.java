package com.woori.childasset.portfolio.plan.api;

import com.woori.childasset.portfolio.context.application.ContextException;
import com.woori.childasset.portfolio.plan.application.PlanConfirmationService;
import com.woori.childasset.portfolio.plan.application.PlanDetail;
import java.security.Principal;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/v1")
public class PlanController {
    public static final String A06 = "/goals/{goalId}/plans";
    public static final String A07 = A06 + "/current";

    private final PlanConfirmationService plans;

    public PlanController(PlanConfirmationService plans) {
        this.plans = plans;
    }

    @PostMapping(A06)
    public ResponseEntity<Success> confirm(Principal principal, @PathVariable String goalId,
                                           @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                           @RequestBody Request request) {
        var actor = actor(principal);
        var revision = request.expectedRevision();
        if (revision == null || !revision.isIntegralNumber() || !revision.canConvertToInt() || revision.intValue() < 0) {
            throw ContextException.invalid("expectedRevision");
        }
        var result = plans.confirm(actor, uuid(goalId, "goalId"), request.simulationId(), revision.intValue(),
                uuid(key, "Idempotency-Key"));
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(new Success(result.plan()));
    }

    @GetMapping(A07)
    public Success current(Principal principal, @PathVariable String goalId) {
        return new Success(plans.current(actor(principal), uuid(goalId, "goalId")));
    }

    private static UUID actor(Principal principal) {
        if (principal != null && principal.getName() != null) {
            try {
                return UUID.fromString(principal.getName());
            } catch (IllegalArgumentException ignored) {
                // The authenticated subject must be a guardian UUID.
            }
        }
        throw ContextException.unauthenticated();
    }

    private static UUID uuid(String value, String field) {
        if (value == null) {
            throw ContextException.invalid(field);
        }
        try {
            var id = UUID.fromString(value);
            if (id.toString().equalsIgnoreCase(value)) {
                return id;
            }
        } catch (IllegalArgumentException ignored) {
            // Report malformed identifiers through the common error response.
        }
        throw ContextException.invalid(field);
    }

    public record Request(UUID simulationId, JsonNode expectedRevision) {}
    public record Success(PlanDetail data) {}
}
