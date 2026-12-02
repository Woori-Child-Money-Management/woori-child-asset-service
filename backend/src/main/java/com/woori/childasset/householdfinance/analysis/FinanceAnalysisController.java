package com.woori.childasset.householdfinance.analysis;

import java.security.Principal;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import com.woori.childasset.householdfinance.analysis.AnalysisDraft.ReviewGroup;
import com.woori.childasset.householdfinance.analysis.AnalysisDraft.ScopeSummary;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.AnalysisFailure;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.Draft;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.NextAction;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.Unavailable;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.Availability;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.Reason;

@RestController
@ConditionalOnProperty(name = "household-finance.analysis.enabled", havingValue = "true")
public class FinanceAnalysisController {
    public static final String PATH = "/api/v1/families/{familyId}/finance-analyses";
    private final FinanceAnalysisService service;

    public FinanceAnalysisController(FinanceAnalysisService service) {
        this.service = service;
    }

    @PostMapping(path = PATH, consumes = "application/json")
    ResponseEntity<?> start(Principal principal, @PathVariable("familyId") String familyId,
                            @RequestHeader("Idempotency-Key") String key, @RequestBody Map<String, Object> body) {
        UUID actor = principal == null ? null : parseUuid(principal.getName());
        if (actor == null) {
            return error(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "인증된 보호자 식별자가 필요합니다.");
        }
        UUID family = parseUuid(familyId);
        UUID idempotencyKey = parseUuid(key);
        if (family == null || idempotencyKey == null) {
            return invalidInput();
        }
        var result = service.start(actor, family, idempotencyKey, body.isEmpty());
        if (result instanceof Draft draft) {
            var analysis = draft.analysis();
            var response = new DraftResponse(analysis.analysisId(), analysis.familyId(), "DRAFT",
                    analysis.availabilityCode(), analysis.analysisMonths(), analysis.scopeSummary(), 1,
                    analysis.reviewGroups(), analysis.warnings());
            return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("data", response));
        }
        var unavailable = (Unavailable) result;
        var response = new UnavailableResponse(Availability.UNAVAILABLE, unavailable.reasonCode(),
                unavailable.analysisMonths(), unavailable.latestAccessibleAnalysisId(), unavailable.nextAction());
        return ResponseEntity.ok(Map.of("data", response));
    }

    @ExceptionHandler({MissingRequestHeaderException.class, HttpMessageNotReadableException.class,
            MethodArgumentTypeMismatchException.class})
    ResponseEntity<?> invalidInput() {
        return error(HttpStatus.BAD_REQUEST, "INVALID_INPUT", "가족 ID, 멱등 키와 JSON 요청 본문을 확인해 주세요.");
    }

    @ExceptionHandler(AnalysisFailure.class)
    ResponseEntity<?> failure(AnalysisFailure failure) {
        var status = switch (failure.code()) {
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case UPSTREAM_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
            case STALE_CONTEXT, IDEMPOTENCY_CONFLICT -> HttpStatus.CONFLICT;
            case INVALID_INPUT -> HttpStatus.BAD_REQUEST;
        };
        return error(status, failure.code().name(), "현재 요청으로 분석을 시작할 수 없습니다.");
    }

    private static ResponseEntity<?> error(HttpStatus status, String code, String message) {
        return ResponseEntity.status(status).body(Map.of("code", code, "message", message,
                "traceId", UUID.randomUUID().toString()));
    }

    private static UUID parseUuid(String value) {
        try {
            UUID parsed = UUID.fromString(value);
            return parsed.toString().equalsIgnoreCase(value) ? parsed : null;
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    record DraftResponse(UUID analysisId, UUID familyId, String status, Availability availabilityCode,
                         List<YearMonth> analysisMonths, ScopeSummary scopeSummary, int draftVersion,
                         List<ReviewGroup> reviewGroups, List<String> warnings) {}
    record UnavailableResponse(Availability availabilityCode, Reason reasonCode, List<YearMonth> analysisMonths,
                               UUID latestAccessibleAnalysisId, NextAction nextAction) {}
}
