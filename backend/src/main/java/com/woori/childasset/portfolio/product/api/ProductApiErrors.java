package com.woori.childasset.portfolio.product.api;

import com.woori.childasset.portfolio.product.application.ProductDataException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;
import java.util.UUID;

@RestControllerAdvice(assignableTypes = ProductController.class)
class ProductApiErrors {

    private static final Logger LOG = LoggerFactory.getLogger(ProductApiErrors.class);

    @ExceptionHandler(InvalidInput.class)
    ResponseEntity<ErrorResponse> invalid(InvalidInput exception) {
        return error(HttpStatus.BAD_REQUEST, "INVALID_INPUT", "요청 값을 확인해 주세요.",
                Map.of("field", exception.field), null);
    }

    @ExceptionHandler(NotFound.class)
    ResponseEntity<ErrorResponse> notFound() {
        return error(HttpStatus.NOT_FOUND, "NOT_FOUND", "금융상품을 찾을 수 없습니다.", Map.of(), null);
    }

    @ExceptionHandler({DataAccessResourceFailureException.class, TransientDataAccessResourceException.class,
            QueryTimeoutException.class, CannotCreateTransactionException.class})
    ResponseEntity<ErrorResponse> unavailable(RuntimeException exception) {
        return error(HttpStatus.SERVICE_UNAVAILABLE, "UPSTREAM_UNAVAILABLE",
                "금융상품을 조회할 수 없습니다. 잠시 후 다시 시도해 주세요.", Map.of(), exception);
    }

    @ExceptionHandler(ProductDataException.class)
    ResponseEntity<ErrorResponse> inconsistent(ProductDataException exception) {
        return error(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_SERVER_ERROR",
                "금융상품 정보를 조회하는 중 오류가 발생했습니다.", Map.of(), exception);
    }

    private ResponseEntity<ErrorResponse> error(HttpStatus status, String code, String message,
                                               Map<String, String> details, RuntimeException exception) {
        String traceId = UUID.randomUUID().toString();
        if (exception != null) {
            LOG.warn("F01 request failed: traceId={}, code={}, cause={}",
                    traceId, code, exception.getClass().getSimpleName());
        }
        return ResponseEntity.status(status).body(new ErrorResponse(code, message, details, traceId));
    }

    record ErrorResponse(String code, String message, Map<String, String> details, String traceId) {
    }

    static final class InvalidInput extends RuntimeException {
        private final String field;

        InvalidInput(String field) {
            this.field = field;
        }
    }

    static final class NotFound extends RuntimeException {
    }
}
