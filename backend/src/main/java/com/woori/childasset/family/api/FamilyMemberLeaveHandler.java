package com.woori.childasset.family.api;

import java.time.Instant;
import java.util.UUID;

/**
 * Called inside the F07 transaction after the family row is locked, so dependent BE1 state
 * (consents, connections, share grants) is revoked atomically with the departure.
 */
public interface FamilyMemberLeaveHandler {
    void onMemberLeft(UUID familyId, UUID guardianId, Instant at);
}
