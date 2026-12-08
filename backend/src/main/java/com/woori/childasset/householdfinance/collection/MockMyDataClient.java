package com.woori.childasset.householdfinance.collection;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriBuilder;

import com.woori.childasset.global.error.BusinessException;
import com.woori.childasset.global.error.ErrorCode;
import com.woori.childasset.householdfinance.collection.CollectionAccess.Grant;
import com.woori.childasset.householdfinance.collection.MockMyDataApi.*;

@Component
public final class MockMyDataClient {
    private static final Pattern TRAILING_DIGITS = Pattern.compile("[0-9]{4}$");
    private final RestClient http;
    private final int pageSize;

    public MockMyDataClient(RestClient http) {
        this(http, 50);
    }

    @Autowired
    public MockMyDataClient(@Value("${mock.mydata.base-url:http://127.0.0.1:8081}") URI baseUrl) {
        this(RestClient.builder().baseUrl(baseUrl.toString()).requestFactory(requestFactory()).build());
    }

    private static JdkClientHttpRequestFactory requestFactory() {
        var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
        var factory = new JdkClientHttpRequestFactory(client);
        factory.setReadTimeout(Duration.ofSeconds(10));
        return factory;
    }

    MockMyDataClient(RestClient http, int pageSize) {
        this.http = http;
        this.pageSize = pageSize;
    }

    public List<String> listMaskedAssetNumbers(Grant grant) {
        if (grant.allowedKeys().isEmpty()) {
            return List.of();
        }
        var evaluator = new CollectionQualityEvaluator();
        try {
            return switch (grant.sector()) {
                case BANK -> evaluator.read(cursor -> accounts(grant, cursor), BankAccount::accountKey,
                                row -> grant.allowedKeys().contains(row.accountKey()), List.of())
                        .rows().stream().map(account -> maskNumber(account.accountNumber())).toList();
                case CARD -> evaluator.read(cursor -> cards(grant, cursor), Card::cardKey,
                                row -> grant.allowedKeys().contains(row.cardKey()), List.of())
                        .rows().stream().map(card -> maskNumber(card.cardNumber())).toList();
            };
        } catch (CollectionQualityEvaluator.CollectionFailure failure) {
            throw new BusinessException(ErrorCode.UPSTREAM_UNAVAILABLE);
        }
    }

    private static String maskNumber(String number) {
        if (number == null) {
            return "번호 미제공";
        }
        var suffix = TRAILING_DIGITS.matcher(number.strip());
        return suffix.find() ? "•••• " + suffix.group() : "번호 미제공";
    }

    Page<BankAccount> accounts(Grant grant, String cursor) {
        return get(grant, cursor, null, null, null, null, new ParameterizedTypeReference<>() {},
                "bank", "accounts");
    }

    Page<BankTransaction> transactions(Grant grant, String account, LocalDate from, LocalDate to, String cursor) {
        return get(grant, cursor, account, null, from, to, new ParameterizedTypeReference<>() {},
                "bank", "accounts", "{resource}", "transactions");
    }

    Page<Card> cards(Grant grant, String cursor) {
        return get(grant, cursor, null, null, null, null, new ParameterizedTypeReference<>() {}, "cards");
    }

    Page<CardStatement> statements(Grant grant, String card, LocalDate from, LocalDate to, String cursor) {
        return get(grant, cursor, card, null, from, to, new ParameterizedTypeReference<>() {},
                "cards", "{resource}", "statements");
    }

    Page<CardItem> items(Grant grant, String card, String statement, String cursor) {
        return get(grant, cursor, card, statement, null, null, new ParameterizedTypeReference<>() {},
                "cards", "{resource}", "statements", "{statement}", "items");
    }

    private <T> Page<T> get(Grant grant, String cursor, String resource, String statement,
                            LocalDate from, LocalDate to, ParameterizedTypeReference<Page<T>> type,
                            String... path) {
        return http.get().uri(builder -> {
            Map<String, Object> values = new HashMap<>();
            UriBuilder uri = builder.pathSegment("mock", "v1").pathSegment(path);
            param(uri, values, "subjectKey", grant.subjectKey());
            param(uri, values, "institutionCode", grant.institutionCode());
            param(uri, values, "limit", pageSize);
            if (cursor != null) {
                param(uri, values, "cursor", cursor);
            }
            if (from != null) {
                param(uri, values, "from", from);
                param(uri, values, "to", to);
            }
            if (resource != null) {
                values.put("resource", resource);
            }
            if (statement != null) {
                values.put("statement", statement);
            }
            int index = 0;
            for (String key : grant.allowedKeys().stream().sorted().toList()) {
                String variable = "allowed" + index++;
                uri.queryParam("allowedKey", "{" + variable + "}");
                values.put(variable, key);
            }
            return uri.build(values);
        }).retrieve().body(type);
    }

    private static void param(UriBuilder uri, Map<String, Object> values, String name, Object value) {
        uri.queryParam(name, "{" + name + "}");
        values.put(name, value);
    }
}
