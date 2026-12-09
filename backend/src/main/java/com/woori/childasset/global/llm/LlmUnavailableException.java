package com.woori.childasset.global.llm;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * AI 추론을 진행하지 않거나 실패한 경우. reason에는 코드만 담고 프롬프트·응답 본문은 담지 않는다.
 * 비동기 검토는 기존 ReviewWorker가 FAILED로 마무리하고, 동기 API는 503으로 응답한다.
 */
public class LlmUnavailableException extends ResponseStatusException {
    public enum Code {
        AI_BUDGET_EXCEEDED,
        AI_BUSY,
        AI_RATE_LIMITED,
        AI_TIMEOUT,
        AI_AUTH_FAILED,
        AI_CALL_FAILED,
        AI_OUTBOUND_DATA_BLOCKED
    }

    private final Code code;

    public LlmUnavailableException(Code code, String detail) {
        this(code, detail, null);
    }

    public LlmUnavailableException(Code code, String detail, Throwable cause) {
        super(HttpStatus.SERVICE_UNAVAILABLE, code.name() + (detail == null ? "" : ":" + detail), cause);
        this.code = code;
    }

    public Code code() {
        return code;
    }
}
