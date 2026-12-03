package com.woori.childasset.global.error;

import org.springframework.http.HttpStatus;

/** Error codes of docs/api-spec.md §1 used by BE1 modules. */
public enum ErrorCode {
    INVALID_INPUT(HttpStatus.BAD_REQUEST, "요청 형식이 올바르지 않습니다."),
    UNAUTHENTICATED(HttpStatus.UNAUTHORIZED, "인증이 필요합니다."),
    FORBIDDEN(HttpStatus.FORBIDDEN, "접근 권한이 없습니다."),
    NOT_FOUND(HttpStatus.NOT_FOUND, "대상을 찾을 수 없습니다."),
    ALREADY_IN_FAMILY(HttpStatus.CONFLICT, "이미 활성 가족에 속해 있습니다."),
    FAMILY_FULL(HttpStatus.CONFLICT, "가족 보호자 정원이 찼습니다."),
    STALE_CONTEXT(HttpStatus.CONFLICT, "권한 상태가 변경되었습니다. 다시 확인해 주세요."),
    INVITATION_INVALID(HttpStatus.UNPROCESSABLE_CONTENT, "유효하지 않은 초대입니다."),
    INVITEE_NOT_ELIGIBLE(HttpStatus.UNPROCESSABLE_CONTENT, "초대할 수 없는 대상입니다."),
    UNSUPPORTED_SCOPE(HttpStatus.UNPROCESSABLE_CONTENT, "지원하지 않는 동의 범위입니다."),
    POLICY_VERSION_MISMATCH(HttpStatus.UNPROCESSABLE_CONTENT, "현재 약관 버전과 일치하지 않습니다."),
    SOURCE_NOT_AVAILABLE(HttpStatus.UNPROCESSABLE_CONTENT, "연결할 수 없는 금융기관입니다."),
    UPSTREAM_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "일시적으로 처리할 수 없습니다.");

    private final HttpStatus status;
    private final String defaultMessage;

    ErrorCode(HttpStatus status, String defaultMessage) {
        this.status = status;
        this.defaultMessage = defaultMessage;
    }

    public HttpStatus status() {
        return status;
    }

    public String defaultMessage() {
        return defaultMessage;
    }
}
