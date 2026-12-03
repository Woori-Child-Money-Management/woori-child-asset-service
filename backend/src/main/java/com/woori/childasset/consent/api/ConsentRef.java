package com.woori.childasset.consent.api;

import java.time.Instant;
import java.util.UUID;

public record ConsentRef(UUID consentId, String policyVersion, Instant grantedAt, Instant expiresAt) {}
