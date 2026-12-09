package com.woori.childasset.global.web;

import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import com.woori.childasset.global.error.BusinessException;
import com.woori.childasset.global.error.ErrorCode;

/**
 * Error JSON for BE1 controllers only. Other modules keep their own handlers until the team
 * agrees to share one.
 */
@RestControllerAdvice(basePackages = {"com.woori.childasset.family", "com.woori.childasset.consent", "com.woori.childasset.auth"})
public class Be1ExceptionHandler {

    @ExceptionHandler(BusinessException.class)
    ResponseEntity<ErrorResponse> business(BusinessException e, HttpServletRequest request) {
        return respond(e.code(), e.details(), request);
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class,
            MissingRequestHeaderException.class, IllegalArgumentException.class})
    ResponseEntity<ErrorResponse> invalid(Exception e, HttpServletRequest request) {
        return respond(ErrorCode.INVALID_INPUT, Map.of(), request);
    }

    @ExceptionHandler(DataAccessException.class)
    ResponseEntity<ErrorResponse> storage(DataAccessException e, HttpServletRequest request) {
        return respond(ErrorCode.UPSTREAM_UNAVAILABLE, Map.of(), request);
    }

    public static ResponseEntity<ErrorResponse> respond(ErrorCode code, Map<String, Object> details,
                                                        HttpServletRequest request) {
        return ResponseEntity.status(code.status())
                .body(new ErrorResponse(code.name(), code.defaultMessage(), details, TraceIdFilter.current(request)));
    }
}
