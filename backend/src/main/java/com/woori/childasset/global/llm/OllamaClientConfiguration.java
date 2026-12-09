package com.woori.childasset.global.llm;

import org.springframework.ai.model.ollama.autoconfigure.OllamaConnectionDetails;
import org.springframework.ai.ollama.api.OllamaApi;
import org.springframework.ai.retry.RetryUtils;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

/**
 * Ollama 호출용 HTTP 클라이언트에 연결·응답 timeout을 건다. Spring AI 기본 OllamaApi에는 timeout이 없어
 * SSH 터널이나 GPU 서버가 멈추면 작업이 Lease(5분)를 넘겨 붙잡힌다.
 * 주소는 자동 설정과 같은 {@code spring.ai.ollama.base-url}(OLLAMA_BASE_URL)을 쓴다.
 * 온프레미스(SSH 터널)와 AWS GPU는 주소만 다르고 같은 Ollama Provider를 쓴다.
 */
@Configuration(proxyBeanMethods = false)
public class OllamaClientConfiguration {
    static final String CONNECT_TIMEOUT = "llm.ollama.connect-timeout";
    static final String READ_TIMEOUT = "llm.ollama.read-timeout";

    @Bean
    OllamaApi ollamaApi(OllamaConnectionDetails connection, Environment environment) {
        Binder binder = Binder.get(environment);
        Duration connect = positive(binder.bind(CONNECT_TIMEOUT, Duration.class).orElse(Duration.ofSeconds(5)),
                CONNECT_TIMEOUT);
        Duration read = positive(binder.bind(READ_TIMEOUT, Duration.class).orElse(Duration.ofSeconds(25)),
                READ_TIMEOUT);
        var http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(connect)
                .build();
        var factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(read);
        return OllamaApi.builder()
                .baseUrl(connection.getBaseUrl())
                .restClientBuilder(RestClient.builder().requestFactory(factory))
                .responseErrorHandler(RetryUtils.DEFAULT_RESPONSE_ERROR_HANDLER)
                .build();
    }

    private static Duration positive(Duration value, String name) {
        if (value.isZero() || value.isNegative()) throw new IllegalStateException(name + "는 양수여야 합니다.");
        return value;
    }
}
