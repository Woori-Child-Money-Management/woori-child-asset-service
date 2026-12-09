package com.woori.childasset.portfolio.recommendation.api;

import com.woori.childasset.portfolio.allocation.application.AllocationException;
import com.woori.childasset.portfolio.adjustment.api.PortfolioAdjustmentController;
import com.woori.childasset.portfolio.context.application.ContextException;
import com.woori.childasset.portfolio.plan.api.PlanController;
import com.woori.childasset.portfolio.product.application.ProductDataException;
import com.woori.childasset.portfolio.recommendation.application.RecommendationException;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = {RecommendationController.class, PortfolioAdjustmentController.class, PlanController.class,
        com.woori.childasset.householdfinance.goal.InitialDraftRecommendationController.class})
class RecommendationApiErrors {
    @ExceptionHandler(ContextException.class)
    ResponseEntity<Failure> context(ContextException error) {
        return failure(switch (error.code()) {
            case INVALID_INPUT -> HttpStatus.BAD_REQUEST;
            case UNAUTHENTICATED -> HttpStatus.UNAUTHORIZED;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case PROFILE_INCOMPLETE, DATA_CONFLICT -> HttpStatus.UNPROCESSABLE_CONTENT;
            case UPSTREAM_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
        }, error.code().name(), error.field() == null ? Map.of() : Map.of("field", error.field()));
    }

    @ExceptionHandler(RecommendationException.class)
    ResponseEntity<Failure> recommendation(RecommendationException error) {
        return failure(switch (error.code()) {
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case DATA_CONFLICT, BUDGET_EXCEEDED, PLAN_NOT_CONFIRMABLE -> HttpStatus.UNPROCESSABLE_CONTENT;
            case STALE_CONTEXT, APPROVAL_EXPIRED, IDEMPOTENCY_CONFLICT, REVISION_CONFLICT -> HttpStatus.CONFLICT;
            case UPSTREAM_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
        }, error.code().name(), error.details());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<Failure> invalidBody() {
        return failure(HttpStatus.BAD_REQUEST, "INVALID_INPUT", Map.of());
    }

    @ExceptionHandler({DataAccessException.class, TransactionException.class, AllocationException.class,
            ProductDataException.class})
    ResponseEntity<Failure> unavailable() {
        return failure(HttpStatus.SERVICE_UNAVAILABLE, "UPSTREAM_UNAVAILABLE", Map.of());
    }

    private ResponseEntity<Failure> failure(HttpStatus status, String code, Map<String, ?> details) {
        String message = switch (code) {
            case "INVALID_INPUT" -> "추천 요청값을 확인해 주세요.";
            case "UNAUTHENTICATED" -> "보호자 인증이 필요합니다.";
            case "FORBIDDEN" -> "추천 결과에 접근할 수 없습니다.";
            case "NOT_FOUND" -> "추천 실행 대상을 찾을 수 없습니다.";
            case "PROFILE_INCOMPLETE" -> "투자성향 진단이 완료되지 않았습니다.";
            case "DATA_CONFLICT" -> "추천에 필요한 데이터의 상태를 확인해 주세요.";
            case "STALE_CONTEXT" -> "추천 정보가 변경됐거나 만료됐습니다. 다시 추천해 주세요.";
            case "BUDGET_EXCEEDED" -> "설정 월 예산이 가구의 남은 월 여유액을 초과했습니다.";
            case "PLAN_NOT_CONFIRMABLE" -> "현재 미리보기 또는 보호자 확인으로 계획을 확정할 수 없습니다.";
            case "APPROVAL_EXPIRED" -> "보호자 확인이 만료되었습니다. 다시 확인해 주세요.";
            case "IDEMPOTENCY_CONFLICT" -> "같은 요청 키가 다른 확정에 사용되었습니다.";
            case "REVISION_CONFLICT" -> "확정 계획의 버전이 변경되었습니다. 다시 조회해 주세요.";
            default -> "추천을 처리할 수 없습니다. 잠시 후 다시 시도해 주세요.";
        };
        return ResponseEntity.status(status).body(new Failure(code, message, details, UUID.randomUUID().toString()));
    }

    record Failure(String code, String message, Map<String, ?> details, String traceId) {}
}
