package com.woori.childasset.family.api;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Public BE1 family contract (docs/features/family-and-mydata/finance-access-api.md §1).
 * Failures: FORBIDDEN for non-members or missing permission, UPSTREAM_UNAVAILABLE for storage errors.
 */
public interface FamilyAccessApi {
    FamilyMembership requireActiveMember(UUID actorId, UUID familyId);

    FamilyMembership requirePermission(UUID actorId, UUID familyId, FamilyPermission permission);

    /** Active guardian ids (0~2). Callers check membership first. */
    List<UUID> activeGuardianIds(UUID familyId);

    Optional<FamilyMembership> findActiveMembership(UUID actorId);
}
