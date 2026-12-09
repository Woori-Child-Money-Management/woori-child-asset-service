package com.woori.childasset.householdfinance.analysis;

import java.security.Principal;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import com.woori.childasset.householdfinance.analysis.AnalysisDraft.ReviewGroup;
import com.woori.childasset.householdfinance.analysis.AnalysisDraft.ScopeSummary;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisConfirmation.ConfirmedAnalysis;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisConfirmation.Intent;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisConfirmation.Selection;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.AnalysisFailure;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.Draft;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.DraftPreview;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.NextAction;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.Unavailable;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.Availability;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.Reason;

@RestController
@ConditionalOnProperty(name = "household-finance.analysis.enabled", havingValue = "true")
public class FinanceAnalysisController {
    public static final String PATH = "/api/v1/families/{familyId}/finance-analyses";
    public static final String DRAFT_PATH = PATH + "/{analysisId}";
    public static final String TRANSACTIONS_PATH = DRAFT_PATH + "/review-groups/{groupId}/transactions";
    public static final String TRANSFER_RELEASE_PATH = DRAFT_PATH + "/internal-transfers/{transferId}/release";
    public static final String CONFIRM_PATH = DRAFT_PATH + "/confirm";
    public static final String LATEST_CONFIRMED_PATH = PATH + "/latest-confirmed";
    private final FinanceAnalysisService service;

    public FinanceAnalysisController(FinanceAnalysisService service) {
        this.service = service;
    }

    @PostMapping(path = PATH, consumes = "application/json")
    ResponseEntity<?> start(Principal principal, @PathVariable("familyId") String familyId,
                            @RequestHeader("Idempotency-Key") String key, @RequestBody Map<String, Object> body) {
        UUID actor = principal == null ? null : parseUuid(principal.getName());
        if (actor == null) {
            return unauthenticated();
        }
        UUID family = parseUuid(familyId);
        UUID idempotencyKey = parseUuid(key);
        if (family == null || idempotencyKey == null) {
            return invalidInput();
        }
        var result = service.start(actor, family, idempotencyKey, body.isEmpty());
        if (result instanceof Draft draft) {
            return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("data", draftResponse(draft)));
        }
        var unavailable = (Unavailable) result;
        var response = new UnavailableResponse(Availability.UNAVAILABLE, unavailable.reasonCode(),
                unavailable.analysisMonths(), unavailable.latestAccessibleAnalysisId(), unavailable.nextAction());
        return ResponseEntity.ok(Map.of("data", response));
    }

    @GetMapping(DRAFT_PATH)
    ResponseEntity<?> readDraft(Principal principal, @PathVariable("familyId") String familyId,
                                @PathVariable("analysisId") String analysisId) {
        UUID actor = principal == null ? null : parseUuid(principal.getName());
        if (actor == null) {
            return unauthenticated();
        }
        UUID family = parseUuid(familyId);
        UUID analysis = parseUuid(analysisId);
        if (family == null || analysis == null) {
            return invalidInput();
        }
        return service.readConfirmed(actor, family, analysis)
                .<ResponseEntity<?>>map(confirmed -> ResponseEntity.ok(Map.of("data", confirmed)))
                .orElseGet(() -> ResponseEntity.ok(Map.of("data", draftResponse(service.readDraft(actor, family, analysis)))));
    }

    @GetMapping(LATEST_CONFIRMED_PATH)
    ResponseEntity<?> latestConfirmed(Principal principal, @PathVariable("familyId") String familyId) {
        UUID actor = principal == null ? null : parseUuid(principal.getName());
        if (actor == null) {
            return unauthenticated();
        }
        UUID family = parseUuid(familyId);
        if (family == null) {
            return invalidInput();
        }
        var latest = service.latestConfirmed(actor, family);
        if (latest.isPresent()) {
            return ResponseEntity.ok(Map.of("data", Map.of("availability", "AVAILABLE", "analysis", latest.get())));
        }
        return ResponseEntity.ok(Map.of("data",
                new NoLatestConfirmedResponse("NO_ACCESSIBLE_CONFIRMED", null, NextAction.START_ANALYSIS)));
    }

    @GetMapping(TRANSACTIONS_PATH)
    ResponseEntity<?> readTransactions(Principal principal, @PathVariable("familyId") String familyId,
                                       @PathVariable("analysisId") String analysisId,
                                       @PathVariable("groupId") String groupId,
                                       @RequestParam(name = "cursor", required = false) String cursor,
                                       @RequestParam(name = "limit", defaultValue = "20") int limit) {
        UUID actor = principal == null ? null : parseUuid(principal.getName());
        if (actor == null) {
            return unauthenticated();
        }
        UUID family = parseUuid(familyId);
        UUID analysis = parseUuid(analysisId);
        UUID group = parseUuid(groupId);
        UUID cursorId = cursor == null ? null : parseUuid(cursor);
        if (family == null || analysis == null || group == null || (cursor != null && cursorId == null)) {
            return invalidInput();
        }
        return ResponseEntity.ok(Map.of("data",
                service.readReviewTransactions(actor, family, analysis, group, cursorId, limit)));
    }

    @PostMapping(path = TRANSFER_RELEASE_PATH, consumes = "application/json")
    ResponseEntity<?> releaseTransfer(Principal principal, @PathVariable("familyId") String familyId,
                                      @PathVariable("analysisId") String analysisId,
                                      @PathVariable("transferId") String transferId,
                                      @RequestBody ReleaseTransferRequest request) {
        UUID actor = principal == null ? null : parseUuid(principal.getName());
        if (actor == null) {
            return unauthenticated();
        }
        UUID family = parseUuid(familyId);
        UUID analysis = parseUuid(analysisId);
        UUID transfer = parseUuid(transferId);
        Integer version = request.expectedDraftVersion();
        if (family == null || analysis == null || transfer == null || version == null || version < 1) {
            return invalidInput();
        }
        var updated = service.releaseTransfer(actor, family, analysis, transfer, version);
        return ResponseEntity.ok(Map.of("data", draftResponse(updated)));
    }

    @PostMapping(path = CONFIRM_PATH, consumes = "application/json")
    ResponseEntity<?> confirm(Principal principal, @PathVariable("familyId") String familyId,
                              @PathVariable("analysisId") String analysisId, @RequestHeader("Idempotency-Key") String key,
                              @RequestBody ConfirmRequest request) {
        UUID actor = principal == null ? null : parseUuid(principal.getName());
        if (actor == null) {
            return unauthenticated();
        }
        UUID family = parseUuid(familyId);
        UUID analysis = parseUuid(analysisId);
        UUID idempotency = parseUuid(key);
        if (family == null || analysis == null || idempotency == null || request.expectedDraftVersion() == null) {
            return invalidInput();
        }
        var intent = Intent.of(analysis, request.expectedDraftVersion(), request.decisions(),
                Boolean.TRUE.equals(request.excludeRemainingReviewRequired()));
        return ResponseEntity.ok(Map.of("data", service.confirm(actor, family, idempotency, intent)));
    }

    private static DraftResponse draftResponse(Draft visible) {
        var draft = visible.analysis();
        return new DraftResponse(draft.analysisId(), draft.familyId(), "DRAFT", draft.availabilityCode(),
                draft.analysisMonths(), draft.scopeSummary(), draft.draftVersion(), draft.reviewGroups(), draft.warnings(),
                visible.preview());
    }

    @ExceptionHandler({MissingRequestHeaderException.class, HttpMessageNotReadableException.class,
            MethodArgumentTypeMismatchException.class})
    ResponseEntity<?> invalidInput() {
        return error(HttpStatus.BAD_REQUEST, "INVALID_INPUT", "요청 식별자와 필수 입력을 확인해 주세요.");
    }

    private static ResponseEntity<?> unauthenticated() {
        return error(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "인증된 보호자 식별자가 필요합니다.");
    }

    @ExceptionHandler(AnalysisFailure.class)
    ResponseEntity<?> failure(AnalysisFailure failure) {
        var status = switch (failure.code()) {
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case UPSTREAM_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
            case STALE_CONTEXT, IDEMPOTENCY_CONFLICT, REVISION_CONFLICT, CONSENTS_PENDING -> HttpStatus.CONFLICT;
            case INVALID_INPUT -> HttpStatus.BAD_REQUEST;
            case NOT_FOUND, DRAFT_EXPIRED -> HttpStatus.NOT_FOUND;
            case REVIEW_INCOMPLETE, DATA_CONFLICT -> HttpStatus.UNPROCESSABLE_CONTENT;
        };
        return switch (failure.code()) {
            case DRAFT_EXPIRED -> ResponseEntity.status(status).body(Map.of("code", "NOT_FOUND",
                    "message", "검토 기간이 만료되었습니다. 새 분석을 시작해 주세요.",
                    "details", Map.of("nextAction", NextAction.RETRY_ANALYSIS), "traceId", UUID.randomUUID().toString()));
            case NOT_FOUND -> error(status, "NOT_FOUND", "요청한 재무 분석을 찾을 수 없습니다.");
            case STALE_CONTEXT -> error(status, "STALE_CONTEXT", "분석에 사용된 범위 또는 권한이 변경되었습니다.");
            case REVISION_CONFLICT -> error(status, "REVISION_CONFLICT", "검토안이 변경되었습니다. 최신 검토안을 조회해 주세요.");
            case CONSENTS_PENDING -> error(status, "CONSENTS_PENDING", "두 보호자의 금융정보 수집·분석 동의가 필요해요.");
            case REVIEW_INCOMPLETE -> error(status, "REVIEW_INCOMPLETE", "검토가 필요한 거래의 포함 여부를 선택해 주세요.");
            case DATA_CONFLICT -> error(status, "DATA_CONFLICT", "거래 데이터 충돌을 해결한 뒤 분석을 다시 시작해 주세요.");
            default -> error(status, failure.code().name(), "현재 요청을 처리할 수 없습니다.");
        };
    }

    @ExceptionHandler(DataAccessException.class)
    ResponseEntity<?> storageUnavailable() {
        return failure(new AnalysisFailure(FinanceAnalysisService.FailureCode.UPSTREAM_UNAVAILABLE));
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
                         List<ReviewGroup> reviewGroups, List<String> warnings, DraftPreview preview) {}
    record ReleaseTransferRequest(Integer expectedDraftVersion) {}
    record ConfirmRequest(Integer expectedDraftVersion, List<Selection> decisions, Boolean excludeRemainingReviewRequired) {}
    record NoLatestConfirmedResponse(String availability, ConfirmedAnalysis analysis, NextAction nextAction) {}
    record UnavailableResponse(Availability availabilityCode, Reason reasonCode, List<YearMonth> analysisMonths,
                               UUID latestAccessibleAnalysisId, NextAction nextAction) {}
}
