package com.woori.childasset.planreview;

import static com.woori.childasset.planreview.ReviewStore.*;

import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.util.*;

@RestController
@RequestMapping({"", "/api/v1"})
public class ReviewController {
    public record Calculate(UUID childId, tools.jackson.databind.JsonNode revisedMonthlyBudgetKrw) {
        long monthlyBudget() {
            if (revisedMonthlyBudgetKrw == null || !revisedMonthlyBudgetKrw.isIntegralNumber()
                    || !revisedMonthlyBudgetKrw.canConvertToLong())
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "변경 후 월 납입액을 원 단위 정수로 입력해 주세요.");
            return revisedMonthlyBudgetKrw.longValue();
        }
    }

    public record Apply(UUID optionId) {}

    public record Edit(UUID reviewId, Map<String, Long> allocations) {}

    private final ReviewWorkflow flow;
    private final ApprovalService approvals;

    public ReviewController(ReviewWorkflow flow, ApprovalService approvals) {
        this.flow = flow;
        this.approvals = approvals;
    }

    private UUID user(Principal principal) {
        try {
            return UUID.fromString(principal.getName());
        } catch (IllegalArgumentException | NullPointerException failure) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
    }

    private static UUID required(UUID id) {
        if (id == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "식별자가 필요합니다.");
        return id;
    }

    @GetMapping("/review-events/{eventId}")
    public ReviewResponses.Data<ReviewResponses.EventDetail> detail(
            Principal p, @PathVariable UUID eventId, @RequestParam(required = false) UUID childId) {
        return new ReviewResponses.Data<>(ReviewResponses.detail(flow.detail(user(p), eventId, childId)));
    }

    @PostMapping("/review-events/{eventId}/calculate")
    public ResponseEntity<ReviewResponses.Data<ReviewResponses.Calculated>> calculate(
            Principal p, @PathVariable UUID eventId, @RequestBody Calculate body) {
        var result = flow.calculate(user(p), eventId, required(body.childId()), body.monthlyBudget());
        return ResponseEntity.status(result.proposalStatus().equals("PREPARING") ? 202 : 200)
                .body(new ReviewResponses.Data<>(ReviewResponses.calculated(result)));
    }

    @PostMapping("/review-events/{eventId}/options/preview")
    public Option compare(Principal p, @PathVariable UUID eventId, @RequestBody Edit body) {
        return approvals.edit(user(p), eventId, required(body.reviewId()), body.allocations());
    }

    @PostMapping("/review-events/{eventId}/apply")
    public ResponseEntity<ApprovalService.Decision> apply(
            Principal p,
            @PathVariable UUID eventId,
            @RequestBody Apply body,
            @RequestHeader("Idempotency-Key") String key) {
        var result = approvals.apply(user(p), eventId, required(body.optionId()), key);
        return ResponseEntity.status(result.approvalStatus().equals("EXPIRED") ? 409 : 200)
                .body(result);
    }

    @PostMapping("/review-events/{eventId}/keep")
    public Event keep(Principal p, @PathVariable UUID eventId) {
        return flow.keep(user(p), eventId);
    }

    @GetMapping("/goals/{goalId}/plan-changes")
    public ApprovalService.History history(
            Principal p,
            @PathVariable UUID goalId,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(required = false) UUID cursor) {
        return approvals.history(user(p), goalId, limit, cursor);
    }
}
