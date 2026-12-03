package com.woori.childasset.householdfinance.goal;

import java.util.Map;
import org.springframework.http.HttpStatus;

final class GoalFailure extends RuntimeException {
    private final Code code;
    private final Map<String, Long> details;

    GoalFailure(Code code) {
        this(code, Map.of());
    }

    private GoalFailure(Code code, Map<String, Long> details) {
        super(code.name());
        this.code = code;
        this.details = details;
    }

    Code code() {
        return code;
    }

    Map<String, Long> details() {
        return details;
    }

    static GoalFailure budgetExceeded(long remainingKrw) {
        return new GoalFailure(Code.BUDGET_EXCEEDED, Map.of("remainingKrw", remainingKrw));
    }

    enum Code {
        INVALID_INPUT(HttpStatus.BAD_REQUEST, "요청 입력값을 확인해 주세요."),
        UNAUTHENTICATED(HttpStatus.UNAUTHORIZED, "보호자 인증이 필요합니다."),
        FORBIDDEN(HttpStatus.FORBIDDEN, "이 기능을 사용할 권한이 없습니다."),
        NOT_FOUND(HttpStatus.NOT_FOUND, "요청한 대상을 찾을 수 없습니다."),
        NO_ACCESSIBLE_CONFIRMED(HttpStatus.CONFLICT, "접근 가능한 확정 재무 분석이 필요합니다."),
        IDEMPOTENCY_CONFLICT(HttpStatus.CONFLICT, "같은 요청 키에 다른 입력값이 사용되었습니다."),
        ACTIVE_GOAL_EXISTS(HttpStatus.CONFLICT, "이 자녀의 활성 목표가 이미 있습니다."),
        REVISION_CONFLICT(HttpStatus.CONFLICT, "작성안 버전이 변경되었습니다."),
        APPROVAL_EXPIRED(HttpStatus.CONFLICT, "보호자 확인이 만료되었습니다. 모임장이 다시 확인해 주세요."),
        PLAN_NOT_CONFIRMABLE(HttpStatus.UNPROCESSABLE_CONTENT, "현재 선택된 미리보기의 확인 조건을 점검해 주세요."),
        BUDGET_EXCEEDED(HttpStatus.UNPROCESSABLE_CONTENT, "설정 월 예산이 가구의 남은 월 여유액을 초과했습니다."),
        DATA_CONFLICT(HttpStatus.UNPROCESSABLE_CONTENT, "활성 목표의 현재 확정 계획이 누락되었거나 일치하지 않습니다."),
        STALE_CONTEXT(HttpStatus.CONFLICT, "현재 권한이나 분석이 변경되었습니다. 다시 조회해 주세요."),
        UPSTREAM_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "필요한 데이터를 처리할 수 없습니다.");

        final HttpStatus status;
        final String message;

        Code(HttpStatus status, String message) {
            this.status = status;
            this.message = message;
        }
    }
}
