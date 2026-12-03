package com.woori.childasset.consent.domain;

import java.time.Duration;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Current policy version per consent type and project-defined validity periods
 * (docs/features/family-and-mydata/consent.md §1).
 */
@ConfigurationProperties("be1.consent")
public record ConsentPolicyProperties(Map<ConsentType, String> policyVersions, Duration collectionValidity) {
    public ConsentPolicyProperties {
        Objects.requireNonNull(collectionValidity, "be1.consent.collection-validity");
        policyVersions = new EnumMap<>(Objects.requireNonNull(policyVersions, "be1.consent.policy-versions"));
        for (ConsentType type : ConsentType.values()) {
            if (policyVersions.getOrDefault(type, "").isBlank()) {
                throw new IllegalStateException("Missing be1.consent.policy-versions." + type);
            }
        }
        policyVersions = Map.copyOf(policyVersions);
    }

    public String currentVersion(ConsentType type) {
        return policyVersions.get(type);
    }
}
