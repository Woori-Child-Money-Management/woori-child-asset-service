package com.woori.childasset.consent.api;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.woori.childasset.family.api.FamilyRole;

/**
 * @param guardians     every active guardian of the family, the actor included
 * @param accessVersion SHA-256 hex of the family-wide permission state; identical for every actor
 */
public record FinanceAccess(UUID familyId, UUID actorId, FamilyRole actorRole, List<GuardianAccess> guardians,
                            String accessVersion, Instant evaluatedAt) {
    public FinanceAccess {
        guardians = List.copyOf(guardians);
    }

    public Optional<GuardianAccess> guardian(UUID guardianId) {
        return guardians.stream().filter(g -> g.guardianId().equals(guardianId)).findFirst();
    }
}
