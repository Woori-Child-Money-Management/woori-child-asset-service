package com.woori.childasset.portfolio.recommendation.api;

import com.woori.childasset.portfolio.allocation.application.AllocationException;
import com.woori.childasset.portfolio.adjustment.api.PortfolioAdjustmentController;
import com.woori.childasset.portfolio.context.application.ContextException;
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

@RestControllerAdvice(assignableTypes = {RecommendationController.class, PortfolioAdjustmentController.class})
class RecommendationApiErrors {
    @ExceptionHandler(ContextException.class)
    ResponseEntity<Failure> context(ContextException error) {
        return failure(switch (error.code()) {
            case INVALID_INPUT -> HttpStatus.BAD_REQUEST;
            case UNAUTHENTICATED -> HttpStatus.UNAUTHORIZED;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case PROFILE_INCOMPLETE, DATA_CONFLICT -> HttpStatus.UNPROCESSABLE_CONTENT;
            case UPSTREAM_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
        }, error.code().name(), error.field());
    }

    @ExceptionHandler(RecommendationException.class)
    ResponseEntity<Failure> recommendation(RecommendationException error) {
        return failure(switch (error.code()) {
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case DATA_CONFLICT -> HttpStatus.UNPROCESSABLE_CONTENT;
            case STALE_CONTEXT -> HttpStatus.CONFLICT;
            case UPSTREAM_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
        }, error.code().name(), null);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<Failure> invalidBody() {
        return failure(HttpStatus.BAD_REQUEST, "INVALID_INPUT", null);
    }

    @ExceptionHandler({DataAccessException.class, TransactionException.class, AllocationException.class,
            ProductDataException.class})
    ResponseEntity<Failure> unavailable() {
        return failure(HttpStatus.SERVICE_UNAVAILABLE, "UPSTREAM_UNAVAILABLE", null);
    }

    private ResponseEntity<Failure> failure(HttpStatus status, String code, String field) {
        String message = switch (code) {
            case "INVALID_INPUT" -> "추천 요청값을 확인해 주세요.";
            case "UNAUTHENTICATED" -> "보호자 인증이 필요합니다.";
            case "FORBIDDEN" -> "추천 결과에 접근할 수 없습니다.";
            case "NOT_FOUND" -> "추천 실행 대상을 찾을 수 없습니다.";
            case "PROFILE_INCOMPLETE" -> "투자성향 진단이 완료되지 않았습니다.";
            case "DATA_CONFLICT" -> "추천에 필요한 데이터의 상태를 확인해 주세요.";
            case "STALE_CONTEXT" -> "추천 정보가 변경됐거나 만료됐습니다. 다시 추천해 주세요.";
            default -> "추천을 처리할 수 없습니다. 잠시 후 다시 시도해 주세요.";
        };
        var details = field == null ? Map.<String, String>of() : Map.of("field", field);
        return ResponseEntity.status(status).body(new Failure(code, message, details, UUID.randomUUID().toString()));
    }

    record Failure(String code, String message, Map<String, String> details, String traceId) {}
}
