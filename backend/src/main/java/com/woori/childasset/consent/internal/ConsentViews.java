package com.woori.childasset.consent.internal;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.woori.childasset.consent.api.DataType;
import com.woori.childasset.consent.api.Sector;
import com.woori.childasset.consent.domain.ConsentStatus;
import com.woori.childasset.consent.domain.ConsentType;

/** Request and response bodies of F08~F11 (consent.md §2, §4). */
final class ConsentViews {
    private ConsentViews() {
    }

    /** F09. No password: login and re-authentication are out of scope. renew applies to MYDATA_CONNECTION only. */
    record ConsentRequest(String consentType, String policyVersion, Object scope, Boolean renew) {}

    record ConsentSummary(UUID consentId, ConsentType consentType, String policyVersion, Map<String, Object> scope,
                          ConsentStatus status, Instant grantedAt, Instant expiresAt, Instant revokedAt) {}

    record ConsentList(List<ConsentSummary> items) {}

    /** subjectKey and resource keys are never exposed to the client. */
    record FinanceConnectionSummary(UUID connectionId, String institutionCode, String institutionName, Sector sector,
                                    String status, Instant expiresAt, List<DataType> dataTypes, boolean defaultForAnalysis) {}

    record ConnectionList(List<FinanceConnectionSummary> items) {}

    record Registered(ConsentSummary summary, boolean created) {}
}
