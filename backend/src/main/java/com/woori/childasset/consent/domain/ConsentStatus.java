package com.woori.childasset.consent.domain;

import java.time.Instant;

/** consent.md §3: revoked first, then expires_at <= now is expired. */
public enum ConsentStatus {
    ACTIVE, EXPIRED, REVOKED;

    public static ConsentStatus of(Instant revokedAt, Instant expiresAt, Instant now) {
        if (revokedAt != null) {
            return REVOKED;
        }
        if (expiresAt != null && !expiresAt.isAfter(now)) {
            return EXPIRED;
        }
        return ACTIVE;
    }
}
