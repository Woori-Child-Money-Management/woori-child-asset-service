package com.woori.childasset.family.internal;

import java.security.Principal;
import java.util.List;
import java.util.UUID;

import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.woori.childasset.family.internal.FamilyViews.AcceptRequest;
import com.woori.childasset.family.internal.FamilyViews.AcceptResponse;
import com.woori.childasset.family.internal.FamilyViews.FamilyDetail;
import com.woori.childasset.family.internal.FamilyViews.InviteRequest;
import com.woori.childasset.family.internal.FamilyViews.InviteResponse;
import com.woori.childasset.family.internal.FamilyViews.RelationshipRequest;
import com.woori.childasset.global.error.BusinessException;
import com.woori.childasset.global.error.ErrorCode;
import com.woori.childasset.global.security.CurrentGuardian;
import com.woori.childasset.global.web.ApiResponse;

/** F03~F07. The actor always comes from the authenticated principal. */
@RestController
class FamilyController {
    private final FamilyService families;
    private final InvitationService invitations;

    private final boolean localDemo;

    FamilyController(FamilyService families, InvitationService invitations, Environment environment) {
        this.families = families;
        this.invitations = invitations;
        this.localDemo = environment.acceptsProfiles(Profiles.of("local"));
    }

    @PostMapping("/api/v1/families")
    ResponseEntity<ApiResponse<FamilyDetail>> create(Principal principal) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.of(families.create(CurrentGuardian.require(principal))));
    }

    @GetMapping("/api/v1/families/{familyId}")
    ApiResponse<FamilyDetail> get(Principal principal, @PathVariable UUID familyId) {
        return ApiResponse.of(families.get(CurrentGuardian.require(principal), familyId));
    }

    @PostMapping("/api/v1/families/{familyId}/invitations")
    ResponseEntity<ApiResponse<InviteResponse>> invite(Principal principal, @PathVariable UUID familyId,
                                                       @RequestBody InviteRequest request) {
        var body = invitations.invite(CurrentGuardian.require(principal), familyId, request.inviteeEmail(), localDemo);
        return ResponseEntity.status(HttpStatus.CREATED).header("Cache-Control", "no-store").body(ApiResponse.of(body));
    }

    @PostMapping("/api/v1/family-invitations/accept")
    ApiResponse<AcceptResponse> accept(Principal principal, @RequestBody AcceptRequest request) {
        return ApiResponse.of(invitations.accept(CurrentGuardian.require(principal), request.token()));
    }

    @GetMapping("/api/v1/family-invitations/received")
    ResponseEntity<ApiResponse<List<FamilyViews.PendingInvitation>>> received(Principal principal) {
        return ResponseEntity.ok().header("Cache-Control", "no-store")
                .body(ApiResponse.of(invitations.received(CurrentGuardian.require(principal))));
    }

    @PostMapping("/api/v1/family-invitations/{invitationId}/accept")
    ApiResponse<AcceptResponse> acceptById(Principal principal, @PathVariable UUID invitationId) {
        return ApiResponse.of(invitations.acceptById(CurrentGuardian.require(principal), invitationId));
    }

    @PutMapping("/api/v1/families/{familyId}/members/me/relationship")
    ApiResponse<FamilyDetail> updateRelationship(Principal principal, @PathVariable UUID familyId,
                                                 @RequestBody RelationshipRequest request) {
        GuardianRelationship relationship = switch (request.relationship()) {
            case "MOTHER" -> GuardianRelationship.MOTHER;
            case "FATHER" -> GuardianRelationship.FATHER;
            case "GUARDIAN" -> GuardianRelationship.GUARDIAN;
            case null, default -> throw new BusinessException(ErrorCode.INVALID_INPUT);
        };
        return ApiResponse.of(families.updateRelationship(CurrentGuardian.require(principal), familyId, relationship));
    }

    @DeleteMapping("/api/v1/families/{familyId}/members/me")
    ResponseEntity<Void> leave(Principal principal, @PathVariable UUID familyId) {
        families.leave(CurrentGuardian.require(principal), familyId);
        return ResponseEntity.noContent().build();
    }
}
