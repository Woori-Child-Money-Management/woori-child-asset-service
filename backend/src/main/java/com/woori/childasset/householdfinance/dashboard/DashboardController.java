package com.woori.childasset.householdfinance.dashboard;

import java.security.Principal;
import java.util.Map;
import java.util.UUID;

import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.AnalysisFailure;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.NextAction;
import com.woori.childasset.householdfinance.dashboard.DashboardFailure.Code;

@RestController
@ConditionalOnExpression("${household-finance.dashboard.enabled:false} || ${household-finance.dashboard.jdbc-enabled:false}")
public class DashboardController {
    public static final String PATH = "/api/v1/families/{familyId}/dashboard";
    public static final String DETAIL_PATH = PATH + "/children/{childId}";
    private final DashboardQueryService service;

    public DashboardController(DashboardQueryService service) {
        this.service = service;
    }

    @GetMapping(PATH)
    ResponseEntity<?> household(Principal principal, @PathVariable String familyId) {
        return ResponseEntity.ok(Map.of("data", service.household(actor(principal), uuid(familyId, Code.INVALID_INPUT))));
    }

    @GetMapping(DETAIL_PATH)
    ResponseEntity<?> child(Principal principal, @PathVariable String familyId, @PathVariable String childId) {
        return ResponseEntity.ok(Map.of("data", service.child(actor(principal), uuid(familyId, Code.INVALID_INPUT),
                uuid(childId, Code.INVALID_INPUT))));
    }

    private static UUID actor(Principal principal) {
        if (principal == null) {
            throw new DashboardFailure(Code.UNAUTHENTICATED);
        }
        return uuid(principal.getName(), Code.UNAUTHENTICATED);
    }

    private static UUID uuid(String value, Code failure) {
        try {
            if (value != null) {
                UUID parsed = UUID.fromString(value);
                if (parsed.toString().equalsIgnoreCase(value)) {
                    return parsed;
                }
            }
        } catch (IllegalArgumentException ignored) {
            // Use the API's error envelope for invalid IDs.
        }
        throw new DashboardFailure(failure);
    }

    @ExceptionHandler(DashboardFailure.class)
    ResponseEntity<?> failure(DashboardFailure failure) {
        return switch (failure.code()) {
            case INVALID_INPUT -> error(HttpStatus.BAD_REQUEST, "INVALID_INPUT", "요청 식별자를 확인해 주세요.", Map.of());
            case UNAUTHENTICATED -> error(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "보호자 인증이 필요합니다.", Map.of());
            case FORBIDDEN -> forbidden();
            case NOT_FOUND -> error(HttpStatus.NOT_FOUND, "NOT_FOUND", "이 가족의 등록 자녀를 찾을 수 없습니다.", Map.of());
            case NO_ACCESSIBLE_CONFIRMED -> error(HttpStatus.CONFLICT, "NO_ACCESSIBLE_CONFIRMED",
                    "접근 가능한 확정 재무 분석이 필요합니다.", Map.of("nextAction", NextAction.START_ANALYSIS));
            case STALE_CONTEXT -> staleContext();
            case DATA_CONFLICT -> inconsistentData();
        };
    }

    @ExceptionHandler(AnalysisFailure.class)
    ResponseEntity<?> analysisFailure(AnalysisFailure failure) {
        return switch (failure.code()) {
            case FORBIDDEN -> forbidden();
            case STALE_CONTEXT -> staleContext();
            default -> unavailable();
        };
    }

    @ExceptionHandler({DataAccessException.class, org.springframework.web.client.RestClientException.class})
    ResponseEntity<?> unavailable() {
        return error(HttpStatus.SERVICE_UNAVAILABLE, "UPSTREAM_UNAVAILABLE",
                "대시보드 조회에 필요한 데이터를 불러올 수 없습니다.", Map.of());
    }

    @ExceptionHandler(ArithmeticException.class)
    ResponseEntity<?> inconsistentData() {
        return error(HttpStatus.UNPROCESSABLE_CONTENT, "DATA_CONFLICT",
                "확정 계획과 조회 데이터가 일치하지 않습니다.", Map.of());
    }

    private static ResponseEntity<?> forbidden() {
        return error(HttpStatus.FORBIDDEN, "FORBIDDEN", "이 가족의 대시보드를 조회할 권한이 없습니다.", Map.of());
    }

    private static ResponseEntity<?> staleContext() {
        return error(HttpStatus.CONFLICT, "STALE_CONTEXT", "재무 분석 또는 권한이 변경되었습니다. 다시 조회해 주세요.", Map.of());
    }

    private static ResponseEntity<?> error(HttpStatus status, String code, String message, Map<String, ?> details) {
        return ResponseEntity.status(status).body(Map.of("code", code, "message", message,
                "details", details, "traceId", UUID.randomUUID().toString()));
    }
}
