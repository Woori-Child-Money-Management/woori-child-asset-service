package com.woori.childasset.consent.internal;

import java.time.Instant;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.woori.childasset.family.api.FamilyMemberLeaveHandler;

/**
 * F07: inside the leave transaction (family row already locked) revoke the leaver's active consents,
 * shares addressed to the leaver, and disconnect the leaver's connections (BE1-D7, family.md §3).
 */
@Component
class ConsentLeaveHandler implements FamilyMemberLeaveHandler {
    private final ConsentRepository consents;

    ConsentLeaveHandler(ConsentRepository consents) {
        this.consents = consents;
    }

    @Override
    public void onMemberLeft(UUID familyId, UUID guardianId, Instant at) {
        consents.revokeOnLeave(familyId, guardianId, at);
        consents.disconnectAll(guardianId, at);
    }
}
