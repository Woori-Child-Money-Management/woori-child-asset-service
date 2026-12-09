package com.woori.childasset.planreview;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

final class ReviewResponses {
    private ReviewResponses() {}

    record Data<T>(T data) {}
    record Calculated(UUID reviewId, UUID childId, UUID planId, int baseRevisionNo, String proposalStatus) {}
    record EventDetail(UUID eventId, UUID familyId, String direction, String status, YearMonth streakStartMonth,
                       YearMonth detectedMonth, String summary, ChildReview review,
                       ReviewStore.AvailabilityTrend availabilityTrend) {}
    record ChildReview(UUID reviewId, UUID childId, UUID planId, int baseRevisionNo, String proposalStatus, Long revisedMonthlyBudgetKrw,
                       List<Option> options, String approvalStatus, OffsetDateTime expiresAt) {}
    record Option(UUID optionId, boolean canConfirm, Comparison comparison) {}
    record Change(String planItemId, String productName, long beforeMonthlyKrw, long afterMonthlyKrw) {}
    record Comparison(LocalDate targetDate, long beforeMonthlyKrw, long afterMonthlyKrw, long remainingCutKrw,
                      Long beforeExpectedAmountKrw, Long afterExpectedAmountKrw, Long beforeShortfallKrw,
                      Long afterShortfallKrw, List<Change> changes, List<String> violations, String explanation) {}

    static Calculated calculated(ReviewStore.Review r) {
        return new Calculated(r.reviewId(), r.childId(), r.planId(), r.baseRevisionNo(), r.proposalStatus());
    }

    static EventDetail detail(ReviewStore.Detail detail) {
        var event = detail.event();
        var review = detail.review();
        ChildReview child = null;
        // Stale and cancelled records are no longer the child's current review.
        if (review != null && !List.of("STALE", "CANCELLED").contains(review.proposalStatus())) {
            var approval = detail.approval();
            var options = detail.options().stream().map(o -> option(o, review.snapshot().goalDate(), detail.productNames())).toList();
            child = new ChildReview(review.reviewId(), review.childId(), review.planId(), review.baseRevisionNo(),
                    review.proposalStatus(), review.revisedMonthlyBudgetKrw(), options, approval == null ? null : approval.approvalStatus(),
                    approval == null ? null : approval.expiresAt().atOffset(ZoneOffset.UTC));
        }
        return new EventDetail(event.eventId(), event.familyId(), event.direction(), event.status(),
                event.streakStartMonth(), event.detectedMonth(), event.getTitle(), child, detail.availabilityTrend());
    }

    private static Option option(ReviewStore.Option option, LocalDate goalDate, Map<String, String> names) {
        var c = option.comparison();
        var changes = c.after().keySet().stream().sorted()
                .filter(id -> !Objects.equals(c.before().get(id), c.after().get(id)))
                .map(id -> new Change(id, names.get(id), c.before().get(id), c.after().get(id))).toList();
        var before = c.current();
        var after = c.proposed();
        var comparison = new Comparison(goalDate, before.monthlyKrw(), after.monthlyKrw(), c.remainingCutKrw(),
                before.expectedKrw(), after.expectedKrw(), before.shortfallKrw(), after.shortfallKrw(),
                changes, List.of(), option.explanation());
        return new Option(option.optionId(), c.remainingCutKrw() == 0, comparison);
    }
}
