package com.woori.childasset.family.internal;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;

import com.woori.childasset.family.api.FamilyRole;

/** Request and response bodies of F03~F07 (docs/features/family-and-mydata/family.md §3). */
final class FamilyViews {
    private FamilyViews() {
    }

    record FamilyDetail(UUID familyId, FamilyRole myRole, List<Member> members,
                        @JsonInclude(JsonInclude.Include.ALWAYS) PendingInvitation pendingInvitation) {}

    record Member(UUID guardianId, String displayName, FamilyRole role, String membershipStatus,
                  @JsonInclude(JsonInclude.Include.ALWAYS) GuardianRelationship relationship) {}

    record RelationshipRequest(String relationship) {}

    /** status is PENDING or EXPIRED (computed from expiresAt). Never carries the token. */
    record PendingInvitation(UUID invitationId, String status, Instant expiresAt) {}

    record InviteRequest(String inviteeEmail) {}

    record InviteResponse(UUID invitationId, String status, Instant expiresAt, String inviteToken,
                          @JsonInclude(JsonInclude.Include.NON_NULL) UUID demoInviteeGuardianId) {}

    record AcceptRequest(String token) {}

    record AcceptResponse(UUID invitationId, UUID familyId, String membershipStatus) {}
}
