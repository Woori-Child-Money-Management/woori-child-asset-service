package com.woori.childasset.global.llm;

import com.openai.errors.PermissionDeniedException;
import com.openai.errors.RateLimitException;
import com.openai.errors.UnauthorizedException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatOptions;

import reactor.core.publisher.Flux;

import java.io.InterruptedIOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * 선택한 ChatModel을 감싸 호출 지표를 남기고 동시 호출을 제한한다. 외부 Provider이면 전송 데이터·비용도 제한한다.
 * 다른 Provider로 넘기지 않는다. 오류는 코드만 담은 {@link LlmUnavailableException}으로 바꾼다.
 * 옵션은 원래 모델의 것을 그대로 노출하므로 BE4 Agent의 Tool Calling 흐름은 바뀌지 않는다.
 * 단, Spring AI 2.0.1의 OpenAiChatOptions는 호출별 timeout 기본값(60초)이 클라이언트 설정
 * (spring.ai.openai.timeout)을 덮어쓰므로, 설정한 callTimeout을 매 호출 옵션에 다시 넣는다.
 */
public final class GuardedChatModel implements ChatModel {
    private static final Logger log = LoggerFactory.getLogger(GuardedChatModel.class);
    private static final BigDecimal MILLION = BigDecimal.valueOf(1_000_000);

    private final ChatModel delegate;
    private final LlmProvider provider;
    private final LlmGuardProperties limits;
    private final OutboundPromptInspector inspector;
    private final LlmUsageBudget budget;
    private final Semaphore slots;
    private final Duration callTimeout;

    public GuardedChatModel(
            ChatModel delegate,
            LlmProvider provider,
            LlmGuardProperties limits,
            OutboundPromptInspector inspector,
            LlmUsageBudget budget) {
        this(delegate, provider, limits, inspector, budget, null);
    }

    /** @param callTimeout OpenAI 호출 1회(재시도 1회분)의 최대 시간. null이면 모델 옵션을 그대로 쓴다. */
    public GuardedChatModel(
            ChatModel delegate,
            LlmProvider provider,
            LlmGuardProperties limits,
            OutboundPromptInspector inspector,
            LlmUsageBudget budget,
            Duration callTimeout) {
        this.callTimeout = callTimeout;
        this.delegate = delegate;
        this.provider = provider;
        this.limits = limits;
        this.inspector = inspector;
        this.budget = budget;
        this.slots = new Semaphore(limits.maxConcurrentCalls(), true);
    }

    public ChatModel delegate() {
        return delegate;
    }

    @Override
    public ChatOptions getOptions() {
        return withCallTimeout(delegate.getOptions());
    }

    private ChatOptions withCallTimeout(ChatOptions options) {
        if (callTimeout != null && options instanceof OpenAiChatOptions openAi
                && !callTimeout.equals(openAi.getTimeout()))
            return openAi.mutate().timeout(callTimeout).build();
        return options;
    }

    private Prompt withCallTimeout(Prompt prompt) {
        ChatOptions options = prompt.getOptions();
        ChatOptions adjusted = withCallTimeout(options);
        return adjusted == options ? prompt : new Prompt(prompt.getInstructions(), adjusted);
    }

    @Override
    public ChatResponse call(Prompt original) {
        Prompt prompt = withCallTimeout(original);
        if (provider.external()) {
            inspector.inspect(prompt);
            budget.ensureAvailable();
        }
        // 동시 호출 상한은 모든 Provider에 건다. 공유 GPU(Ollama)도 동시 요청이 몰리면 전체 응답이 느려진다.
        boolean acquired;
        try {
            acquired = slots.tryAcquire(limits.acquireTimeout().toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new LlmUnavailableException(LlmUnavailableException.Code.AI_BUSY, "interrupted", interrupted);
        }
        if (!acquired) throw new LlmUnavailableException(LlmUnavailableException.Code.AI_BUSY, null);
        try {
            return measured(prompt);
        } finally {
            slots.release();
        }
    }

    @Override
    public Flux<ChatResponse> stream(Prompt prompt) {
        // 스트리밍은 사용하지 않는다. 토큰 집계와 전송 검사를 우회하지 않도록 막는다.
        throw new UnsupportedOperationException("streaming is not supported");
    }

    private ChatResponse measured(Prompt prompt) {
        long started = System.nanoTime();
        ChatResponse response;
        try {
            response = delegate.call(prompt);
        } catch (RuntimeException failure) {
            var code = classify(failure);
            // root는 터널 단절(ConnectException)과 응답 지연(HttpTimeoutException)을 구분하는 데 쓴다.
            log.warn("LLM call failed provider={} latencyMs={} code={} type={} root={}",
                    provider.value(), elapsedMs(started), code, failure.getClass().getSimpleName(),
                    rootCause(failure).getClass().getSimpleName());
            throw new LlmUnavailableException(code, failure.getClass().getSimpleName(), failure);
        }
        record(response, elapsedMs(started));
        return response;
    }

    private void record(ChatResponse response, long latencyMs) {
        var metadata = response.getMetadata();
        Usage usage = metadata == null ? null : metadata.getUsage();
        long input = usage == null || usage.getPromptTokens() == null ? 0 : usage.getPromptTokens();
        long output = usage == null || usage.getCompletionTokens() == null ? 0 : usage.getCompletionTokens();
        long total = usage == null || usage.getTotalTokens() == null ? input + output : usage.getTotalTokens();
        long usedToday = provider.external() ? budget.record(total) : budget.used();
        String model = metadata == null || metadata.getModel() == null ? "" : metadata.getModel();
        log.info("LLM call provider={} model={} latencyMs={} inputTokens={} outputTokens={} totalTokens={}"
                        + " estimatedUsd={} usedTokensToday={} toolCalls={}",
                provider.value(), model, latencyMs, input, output, total,
                provider.external() ? estimatedUsd(input, output) : "local",
                usedToday, response.hasToolCalls());
    }

    String estimatedUsd(long input, long output) {
        if (limits.inputUsdPerMillion() == null || limits.outputUsdPerMillion() == null) return "n/a";
        return limits.inputUsdPerMillion().multiply(BigDecimal.valueOf(input))
                .add(limits.outputUsdPerMillion().multiply(BigDecimal.valueOf(output)))
                .divide(MILLION, 6, RoundingMode.HALF_UP)
                .toPlainString();
    }

    static LlmUnavailableException.Code classify(Throwable failure) {
        boolean rateLimited = false, unauthorized = false, timedOut = false;
        int depth = 0;
        for (Throwable cause = failure; cause != null && depth++ < 16; cause = cause.getCause()) {
            rateLimited |= cause instanceof RateLimitException;
            unauthorized |= cause instanceof UnauthorizedException || cause instanceof PermissionDeniedException;
            timedOut |= cause instanceof InterruptedIOException
                    || cause instanceof TimeoutException
                    || cause instanceof java.net.http.HttpTimeoutException;
        }
        if (rateLimited) return LlmUnavailableException.Code.AI_RATE_LIMITED;
        if (unauthorized) return LlmUnavailableException.Code.AI_AUTH_FAILED;
        if (timedOut) return LlmUnavailableException.Code.AI_TIMEOUT;
        return LlmUnavailableException.Code.AI_CALL_FAILED;
    }

    private static Throwable rootCause(Throwable failure) {
        Throwable root = failure;
        for (int depth = 0; root.getCause() != null && root.getCause() != root && depth < 16; depth++)
            root = root.getCause();
        return root;
    }

    private static long elapsedMs(long started) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
    }
}
