package com.woori.childasset.planreview;

import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.AnalysisFailure;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.util.Map;
import java.util.UUID;

@RestController
@Profile("local")
@ConditionalOnProperty(name = {"household-finance.analysis.enabled", "household-finance.dashboard.jdbc-enabled"},
        havingValue = "true")
class LocalFollowUpDemoController {
    private final LocalFollowUpDemo followUp;

    LocalFollowUpDemoController(LocalFollowUpDemo followUp) {
        this.followUp = followUp;
    }

    // A parameter-specific mapping reuses the existing authenticated demo path.
    @PostMapping(path = "/api/v1/families/{familyId}/demo-finance-analyses", params = "mode=be4-follow-up")
    ResponseEntity<?> followUp(Principal principal, @PathVariable UUID familyId,
                               @RequestHeader("Idempotency-Key") UUID requestId) {
        UUID actor;
        try {
            actor = UUID.fromString(principal.getName());
        } catch (IllegalArgumentException | NullPointerException invalidPrincipal) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        return ResponseEntity.ok(Map.of("data", followUp.run(actor, familyId, requestId)));
    }

    @ExceptionHandler(AnalysisFailure.class)
    ResponseEntity<?> analysisFailure(AnalysisFailure failure) {
        var status = switch (failure.code()) {
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case UPSTREAM_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
            case STALE_CONTEXT, IDEMPOTENCY_CONFLICT, REVISION_CONFLICT, CONSENTS_PENDING -> HttpStatus.CONFLICT;
            case INVALID_INPUT -> HttpStatus.BAD_REQUEST;
            case NOT_FOUND, DRAFT_EXPIRED -> HttpStatus.NOT_FOUND;
            case REVIEW_INCOMPLETE, DATA_CONFLICT -> HttpStatus.UNPROCESSABLE_CONTENT;
        };
        return ResponseEntity.status(status).body(Map.of("code", failure.code().name(),
                "message", "후속 재무 분석을 처리할 수 없어요."));
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<?> unavailable(ResponseStatusException failure) {
        return ResponseEntity.status(failure.getStatusCode()).body(Map.of(
                "code", failure.getStatusCode().isSameCodeAs(HttpStatus.FORBIDDEN) ? "FORBIDDEN" : "DEMO_UNAVAILABLE",
                "message", failure.getReason() == null ? "시연 요청을 처리할 수 없어요." : failure.getReason()));
    }

    @ExceptionHandler({MissingRequestHeaderException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<?> invalid() {
        return ResponseEntity.badRequest().body(Map.of("code", "INVALID_INPUT",
                "message", "가족 ID와 Idempotency-Key를 확인해 주세요."));
    }

    @ExceptionHandler(DataAccessException.class)
    ResponseEntity<?> storageUnavailable() {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of(
                "code", "UPSTREAM_UNAVAILABLE", "message", "후속 분석 저장소에 연결할 수 없어요."));
    }
}
