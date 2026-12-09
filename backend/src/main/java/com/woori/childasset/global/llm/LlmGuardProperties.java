package com.woori.childasset.global.llm;

import java.math.BigDecimal;
import java.time.Duration;

/**
 * LLM 호출 제한. 값은 APP 서버(프로세스)마다 따로 적용되므로 서버 2대의 합계 상한은 두 배다.
 * 동시 호출 수는 모든 Provider에, 나머지는 외부 Provider에만 적용한다.
 * 외부 계정 전체 상한은 Provider 콘솔의 프로젝트 예산 한도로 함께 건다.
 *
 * @param dailyTokenLimit UTC 하루 기준 프로세스별 총 토큰 상한. 초과 후 호출은 보내지 않는다.
 * @param maxConcurrentCalls 프로세스별 동시 호출 수(공유 GPU 포함)
 * @param acquireTimeout 동시 호출 슬롯을 기다리는 최대 시간
 * @param maxPromptChars 한 번에 외부로 보내는 메시지 본문 최대 글자 수. 불필요한 원본 데이터 전송을 막는다.
 * @param inputUsdPerMillion 비용 추정용 입력 단가(USD/1M tokens). 비우면 비용을 추정하지 않는다.
 * @param outputUsdPerMillion 비용 추정용 출력 단가(USD/1M tokens)
 */
public record LlmGuardProperties(
        long dailyTokenLimit,
        int maxConcurrentCalls,
        Duration acquireTimeout,
        int maxPromptChars,
        BigDecimal inputUsdPerMillion,
        BigDecimal outputUsdPerMillion) {

    public LlmGuardProperties {
        if (dailyTokenLimit <= 0) throw new IllegalStateException("llm.guard.daily-token-limit는 양수여야 합니다.");
        if (maxConcurrentCalls <= 0) throw new IllegalStateException("llm.guard.max-concurrent-calls는 양수여야 합니다.");
        if (acquireTimeout == null || acquireTimeout.isNegative())
            throw new IllegalStateException("llm.guard.acquire-timeout을 확인하세요.");
    }
}
