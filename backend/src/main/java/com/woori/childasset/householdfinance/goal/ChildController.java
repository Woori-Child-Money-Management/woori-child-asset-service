package com.woori.childasset.householdfinance.goal;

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
import com.woori.childasset.householdfinance.goal.ChildService.ChildListFailure;

@RestController
@ConditionalOnExpression("${household-finance.goal.enabled:false} || ${household-finance.children.jdbc-enabled:false}")
public class ChildController {
    public static final String PATH = "/api/v1/families/{familyId}/children";
    private final ChildService service;

    public ChildController(ChildService service) {
        this.service = service;
    }

    @GetMapping(PATH)
    ResponseEntity<?> list(Principal principal, @PathVariable("familyId") String familyId) {
        UUID actor = principal == null ? null : parseUuid(principal.getName());
        if (actor == null) {
            return error(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "인증된 보호자 식별자가 필요합니다.", Map.of());
        }
        UUID family = parseUuid(familyId);
        if (family == null) {
            return error(HttpStatus.BAD_REQUEST, "INVALID_INPUT", "가족 식별자를 확인해 주세요.", Map.of());
        }
        return ResponseEntity.ok(Map.of("data", Map.of("items", service.listRegistered(actor, family))));
    }

    @ExceptionHandler(ChildListFailure.class)
    ResponseEntity<?> childListFailure(ChildListFailure failure) {
        return switch (failure.code()) {
            case FORBIDDEN -> forbidden();
            case NO_ACCESSIBLE_CONFIRMED -> error(HttpStatus.CONFLICT, failure.code().name(),
                    "접근 가능한 확정 재무 분석이 필요합니다.", Map.of("nextAction", NextAction.START_ANALYSIS));
        };
    }

    @ExceptionHandler(AnalysisFailure.class)
    ResponseEntity<?> financeAnalysisFailure(AnalysisFailure failure) {
        return switch (failure.code()) {
            case FORBIDDEN -> forbidden();
            case STALE_CONTEXT -> error(HttpStatus.CONFLICT, failure.code().name(),
                    "권한 상태가 변경되었습니다. 다시 조회해 주세요.", Map.of());
            default -> storageUnavailable();
        };
    }

    @ExceptionHandler(DataAccessException.class)
    ResponseEntity<?> storageUnavailable() {
        return error(HttpStatus.SERVICE_UNAVAILABLE, "UPSTREAM_UNAVAILABLE", "자녀 목록을 조회할 수 없습니다.", Map.of());
    }

    private static ResponseEntity<?> forbidden() {
        return error(HttpStatus.FORBIDDEN, "FORBIDDEN", "이 가족의 자녀를 조회할 권한이 없습니다.", Map.of());
    }

    private static ResponseEntity<?> error(HttpStatus status, String code, String message, Map<String, ?> details) {
        return ResponseEntity.status(status).body(Map.of("code", code, "message", message,
                "details", details, "traceId", UUID.randomUUID().toString()));
    }

    private static UUID parseUuid(String value) {
        try {
            UUID uuid = UUID.fromString(value);
            return uuid.toString().equalsIgnoreCase(value) ? uuid : null;
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }
}
