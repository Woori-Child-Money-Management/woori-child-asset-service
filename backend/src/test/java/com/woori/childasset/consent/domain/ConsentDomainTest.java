package com.woori.childasset.consent.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.woori.childasset.global.error.BusinessException;
import com.woori.childasset.global.error.ErrorCode;

class ConsentDomainTest {
    private static final Instant NOW = Instant.parse("2026-12-03T00:00:00Z");

    @Test
    void statusTreatsExpiryBoundaryAsExpiredAndRevocationFirst() {
        assertThat(ConsentStatus.of(null, null, NOW)).isEqualTo(ConsentStatus.ACTIVE);
        assertThat(ConsentStatus.of(null, NOW.plusNanos(1000), NOW)).isEqualTo(ConsentStatus.ACTIVE);
        assertThat(ConsentStatus.of(null, NOW, NOW)).isEqualTo(ConsentStatus.EXPIRED);
        assertThat(ConsentStatus.of(NOW, NOW.minusSeconds(1), NOW)).isEqualTo(ConsentStatus.REVOKED);
    }

    @Test
    void collectionScopeIsNormalizedRegardlessOfOrder() {
        var first = ConsentScope.parse(ConsentType.MYDATA_CONNECTION, Map.of("sources", List.of(
                Map.of("institutionCode", "MOCK_CARD", "sector", "CARD", "dataTypes", List.of("CARD_STATEMENT")),
                Map.of("institutionCode", "MOCK_BANK", "sector", "BANK", "dataTypes", List.of("BANK_TRANSACTION")))));
        var second = ConsentScope.parse(ConsentType.MYDATA_CONNECTION, Map.of("sources", List.of(
                Map.of("institutionCode", "MOCK_BANK", "sector", "BANK", "dataTypes", List.of("BANK_TRANSACTION")),
                Map.of("institutionCode", "MOCK_CARD", "sector", "CARD", "dataTypes", List.of("CARD_STATEMENT")))));
        assertThat(first).isEqualTo(second);
        assertThat(first.toJson().toString()).startsWith("{sources=[{institutionCode=MOCK_BANK");
        assertThat(ConsentScope.parse(ConsentType.MYDATA_CONNECTION, first.toJson())).isEqualTo(first);
    }

    @Test
    void rejectsMalformedAndUnsupportedScopes() {
        assertCode(ErrorCode.UNSUPPORTED_SCOPE, ConsentType.MYDATA_CONNECTION, Map.of("sources", List.of(Map.of(
                "institutionCode", "MOCK_BANK", "sector", "BANK", "dataTypes", List.of("BANK_TRANSACTION"),
                "accountKeys", List.of("DEMO-BANK-0")))));
        assertCode(ErrorCode.INVALID_INPUT, ConsentType.MYDATA_CONNECTION, Map.of("sources", List.of()));
        assertCode(ErrorCode.INVALID_INPUT, ConsentType.MYDATA_CONNECTION, Map.of("sources", List.of(Map.of(
                "institutionCode", "MOCK_BANK", "sector", "BANK", "dataTypes", List.of("CARD_STATEMENT")))));
        var bank = Map.of("institutionCode", "MOCK_BANK", "sector", "BANK", "dataTypes", List.of("BANK_TRANSACTION"));
        assertCode(ErrorCode.INVALID_INPUT, ConsentType.MYDATA_CONNECTION, Map.of("sources", List.of(bank, bank)));
        assertCode(ErrorCode.INVALID_INPUT, ConsentType.MYDATA_CONNECTION, Map.of("sources", List.of(bank), "x", 1));
        assertCode(ErrorCode.INVALID_INPUT, ConsentType.ANALYSIS, Map.of("x", 1));
        assertCode(ErrorCode.INVALID_INPUT, ConsentType.FAMILY_SHARE,
                Map.of("level", "SELF", "recipientGuardianId", UUID.randomUUID().toString()));
        assertCode(ErrorCode.INVALID_INPUT, ConsentType.FAMILY_SHARE, Map.of("level", "SUMMARY"));
        assertThat(ConsentScope.parse(ConsentType.ANALYSIS, null)).isEqualTo(new ConsentScope.Analysis());
    }

    private static void assertCode(ErrorCode code, ConsentType type, Object scope) {
        assertThatThrownBy(() -> ConsentScope.parse(type, scope))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(code));
    }
}
