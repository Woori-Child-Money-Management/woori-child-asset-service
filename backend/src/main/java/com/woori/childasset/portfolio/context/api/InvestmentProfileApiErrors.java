package com.woori.childasset.portfolio.context.api;

import com.woori.childasset.portfolio.context.application.ContextException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;
import java.util.UUID;

@RestControllerAdvice(assignableTypes = InvestmentProfileController.class)
class InvestmentProfileApiErrors {

    @ExceptionHandler(ContextException.class)
    ResponseEntity<Failure> context(ContextException exception) {
        var status = switch (exception.code()) {
            case INVALID_INPUT -> HttpStatus.BAD_REQUEST;
            case UNAUTHENTICATED -> HttpStatus.UNAUTHORIZED;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case PROFILE_INCOMPLETE, DATA_CONFLICT -> HttpStatus.UNPROCESSABLE_CONTENT;
            case UPSTREAM_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
        };
        String message = switch (exception.code()) {
            case INVALID_INPUT -> "투자성향 입력값을 확인해 주세요.";
            case UNAUTHENTICATED -> "보호자 인증이 필요합니다.";
            case FORBIDDEN -> "투자성향에 접근할 수 없습니다.";
            case PROFILE_INCOMPLETE -> "투자성향 진단이 완료되지 않았습니다.";
            case DATA_CONFLICT -> "투자성향 데이터의 상태를 확인해 주세요.";
            case UPSTREAM_UNAVAILABLE -> "투자성향을 처리할 수 없습니다. 잠시 후 다시 시도해 주세요.";
        };
        return failure(status, exception.code().name(), message, exception.field());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<Failure> malformed() {
        return failure(HttpStatus.BAD_REQUEST, "INVALID_INPUT", "요청 본문을 확인해 주세요.", null);
    }

    @ExceptionHandler({DataAccessResourceFailureException.class, TransientDataAccessResourceException.class,
            QueryTimeoutException.class, CannotCreateTransactionException.class})
    ResponseEntity<Failure> unavailable() {
        return failure(HttpStatus.SERVICE_UNAVAILABLE, "UPSTREAM_UNAVAILABLE",
                "투자성향을 처리할 수 없습니다. 잠시 후 다시 시도해 주세요.", null);
    }

    private ResponseEntity<Failure> failure(HttpStatus status, String code, String message, String field) {
        Map<String, String> details = field == null ? Map.of() : Map.of("field", field);
        return ResponseEntity.status(status).body(new Failure(code, message, details, UUID.randomUUID().toString()));
    }

    record Failure(String code, String message, Map<String, String> details, String traceId) {
    }
}
