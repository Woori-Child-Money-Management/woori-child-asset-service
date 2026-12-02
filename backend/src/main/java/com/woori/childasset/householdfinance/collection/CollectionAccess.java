package com.woori.childasset.householdfinance.collection;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Collector input supplied by a future BE1 adapter. Return explicit keys authorized for the full
 * requested interval. An empty list represents no valid grants. Raise authorization and lookup failures.
 */
@FunctionalInterface
public interface CollectionAccess {
    List<Grant> authorizedGrants(UUID actorId, UUID familyId, LocalDate from, LocalDate to);

    enum Sector { BANK, CARD }

    record Grant(String subjectKey, String institutionCode, Sector sector, Set<String> allowedKeys) {
        public Grant {
            if (subjectKey.isBlank() || institutionCode.isBlank()) {
                throw new IllegalArgumentException("Mock subject and institution are required");
            }
            Objects.requireNonNull(sector);
            allowedKeys = Set.copyOf(allowedKeys);
            if (allowedKeys.stream().anyMatch(String::isBlank)) {
                throw new IllegalArgumentException("Blank resource key");
            }
        }
    }
}
