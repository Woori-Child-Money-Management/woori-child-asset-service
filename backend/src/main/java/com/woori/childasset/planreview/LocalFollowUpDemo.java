package com.woori.childasset.planreview;

import com.woori.childasset.family.api.FamilyAccessApi;
import com.woori.childasset.family.api.FamilyPermission;
import com.woori.childasset.householdfinance.analysis.AnalysisDraft;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisConfirmation;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService;
import com.woori.childasset.householdfinance.analysis.LocalAnalysisPeriod;
import com.woori.childasset.householdfinance.dashboard.Dashboard;
import com.woori.childasset.householdfinance.dashboard.DashboardQueryService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.woori.childasset.householdfinance.analysis.AnalysisDraft.Category.FIXED_EXPENSE;
import static com.woori.childasset.householdfinance.analysis.AnalysisDraft.Category.INCOME;
import static com.woori.childasset.householdfinance.analysis.AnalysisDraft.Classification.EXCLUDED;
import static com.woori.childasset.householdfinance.analysis.AnalysisDraft.Classification.INCLUDED;
import static com.woori.childasset.householdfinance.analysis.AnalysisDraft.Classification.REVIEW_REQUIRED;
import static com.woori.childasset.householdfinance.analysis.AnalysisDraft.DecisionMode.INCLUDE_OR_EXCLUDE;
import static com.woori.childasset.householdfinance.analysis.AnalysisDraft.DecisionMode.LOCKED;
import static com.woori.childasset.householdfinance.analysis.FinanceAnalysisConfirmation.Action.EXCLUDE;
import static com.woori.childasset.householdfinance.analysis.FinanceAnalysisConfirmation.Action.INCLUDE;
import static java.util.stream.Collectors.counting;
import static java.util.stream.Collectors.groupingBy;

@Service
@Profile("local")
@ConditionalOnProperty(name = {"household-finance.analysis.enabled", "household-finance.dashboard.jdbc-enabled"},
        havingValue = "true")
class LocalFollowUpDemo {
    private static final Instant FOLLOW_UP_DATE = Instant.parse("2026-04-01T01:00:00Z");
    private static final List<YearMonth> BASELINE_MONTHS = List.of(
            YearMonth.of(2025, 10), YearMonth.of(2025, 11), YearMonth.of(2025, 12));
    private static final List<YearMonth> FOLLOW_UP_MONTHS = List.of(
            YearMonth.of(2026, 1), YearMonth.of(2026, 2), YearMonth.of(2026, 3));

    private record GroupShape(String label, AnalysisDraft.Category category,
                              AnalysisDraft.Classification classification, AnalysisDraft.DecisionMode decisionMode,
                              Long totalKrw, int itemCount, List<String> reasons) {
        static GroupShape from(AnalysisDraft.ReviewGroup group) {
            return new GroupShape(group.label(), group.category(), group.classification(), group.decisionMode(),
                    group.totalKrw(), group.itemCount(), group.reasonCodes());
        }
    }

    // Signatures of the team-supplied Jan–Mar fixture. These amounts are only used for matching.
    private static final Map<GroupShape, Long> TEAM_DEMO_GROUPS = Map.of(
            new GroupShape("육아휴직", INCOME, INCLUDED, INCLUDE_OR_EXCLUDE, 7_500_000L, 3,
                    List.of("RECURRING_KEYWORD")), 1L,
            new GroupShape("주거비", FIXED_EXPENSE, REVIEW_REQUIRED, INCLUDE_OR_EXCLUDE, 1_800_000L, 1,
                    List.of("UNKNOWN_ORIGIN")), 3L,
            new GroupShape("카드대금", FIXED_EXPENSE, EXCLUDED, LOCKED, 2_630_000L, 3,
                    List.of("CARD_DUPLICATE")), 1L,
            new GroupShape("정기 생활서비스", FIXED_EXPENSE, REVIEW_REQUIRED, INCLUDE_OR_EXCLUDE, 1_800_000L, 3,
                    List.of("PARTIAL_MATCH")), 1L,
            new GroupShape("육아용품 정기배송", FIXED_EXPENSE, REVIEW_REQUIRED, INCLUDE_OR_EXCLUDE, 830_000L, 3,
                    List.of("PARTIAL_MATCH")), 1L);

    enum Status { COMPLETED, REVIEW_REQUIRED, UNAVAILABLE }
    record Result(Status status, UUID analysisId, List<YearMonth> analysisMonths,
                  UUID eventId, String reasonCode) {}

    private final FinanceAnalysisService finance;
    private final LocalAnalysisPeriod period;
    private final FamilyAccessApi families;
    private final DashboardQueryService dashboards;
    private final boolean useTeamDemoReview;

    LocalFollowUpDemo(FinanceAnalysisService finance, LocalAnalysisPeriod period, FamilyAccessApi families,
                      DashboardQueryService dashboards,
                      @Value("${be4.follow-up.team-demo-review-enabled:false}") boolean useTeamDemoReview) {
        this.finance = finance;
        this.period = period;
        this.families = families;
        this.dashboards = dashboards;
        this.useTeamDemoReview = useTeamDemoReview;
    }

    Result run(UUID actor, UUID family, UUID requestId) {
        families.requirePermission(actor, family, FamilyPermission.APPROVE_PLAN);

        if (finance.latestConfirmed(actor, family).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "최초 재무 분석을 먼저 확정해 주세요.");
        }
        var home = dashboards.household(actor, family);
        if (home.children().stream().noneMatch(child -> child.planId() != null)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "먼저 첫 계획을 확정해 주세요.");
        }
        var latest = home.financeSummary();
        if (FOLLOW_UP_MONTHS.equals(latest.analysisMonths())) {
            return completed(latest.analysisId(), home);
        }
        if (!BASELINE_MONTHS.equals(latest.analysisMonths())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "2025년 10~12월 기준 분석을 먼저 확정해 주세요.");
        }

        var outcome = period.at(FOLLOW_UP_DATE,
                () -> finance.start(actor, family, requestKey(requestId, "start"), true));
        if (outcome instanceof FinanceAnalysisService.Unavailable unavailable) {
            return new Result(Status.UNAVAILABLE, null, unavailable.analysisMonths(), null,
                    unavailable.reasonCode().name());
        }

        var draft = ((FinanceAnalysisService.Draft) outcome).analysis();
        if (!FOLLOW_UP_MONTHS.equals(draft.analysisMonths())) {
            return new Result(Status.UNAVAILABLE, null, draft.analysisMonths(), null, "INCOMPLETE_PERIOD");
        }
        var pendingReview = draft.reviewGroups().stream()
                .filter(group -> group.classification() == REVIEW_REQUIRED).toList();
        List<FinanceAnalysisConfirmation.Selection> decisions = List.of();
        if (!pendingReview.isEmpty()) {
            if (!useTeamDemoReview || !matchesTeamDemo(draft)) {
                return new Result(Status.REVIEW_REQUIRED, draft.analysisId(), draft.analysisMonths(), null, null);
            }
            // The presentation counts housing and baby supplies as fixed expenses.
            // The optional living-services group is left out of the demo budget.
            decisions = pendingReview.stream().map(group -> new FinanceAnalysisConfirmation.Selection(
                    group.groupId(), "정기 생활서비스".equals(group.label()) ? EXCLUDE : INCLUDE)).toList();
        }

        var intent = FinanceAnalysisConfirmation.Intent.of(draft.analysisId(), draft.draftVersion(), decisions, false);
        var confirmed = finance.confirm(actor, family, requestKey(requestId, "confirm"), intent);
        // The existing BE4 monthly batch consumes the confirmation and deduplicates events.
        return new Result(Status.COMPLETED, confirmed.analysisId(), confirmed.analysisMonths(), null, null);
    }

    private static boolean matchesTeamDemo(AnalysisDraft draft) {
        return draft.scopeSummary().participatingGuardianCount() == 1 && !draft.scopeSummary().partialScope()
                && draft.warnings().isEmpty()
                && draft.reviewGroups().stream().collect(groupingBy(GroupShape::from, counting()))
                        .equals(TEAM_DEMO_GROUPS);
    }

    private static Result completed(UUID analysisId, Dashboard.Household home) {
        var event = home.activeReviewEvent();
        UUID eventId = event != null && analysisId.equals(home.financeSummary().analysisId())
                && FOLLOW_UP_MONTHS.getLast().equals(event.detectedMonth()) ? event.eventId() : null;
        return new Result(Status.COMPLETED, analysisId, FOLLOW_UP_MONTHS, eventId, null);
    }

    private static UUID requestKey(UUID requestId, String operation) {
        return UUID.nameUUIDFromBytes(("local-follow-up:" + operation + ":" + requestId)
                .getBytes(StandardCharsets.UTF_8));
    }
}
