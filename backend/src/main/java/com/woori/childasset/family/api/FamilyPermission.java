package com.woori.childasset.family.api;

/** Role permissions of docs/features/family-and-mydata/family.md §2. */
public enum FamilyPermission {
    VIEW_FAMILY(true),
    INVITE_GUARDIAN(false),
    START_ANALYSIS(true),
    CONFIRM_ANALYSIS(false),
    MANAGE_CHILD_GOAL(false),
    CONFIGURE_INITIAL_PLAN(false),
    APPROVE_PLAN(false),
    REQUEST_REVIEW(true);

    private final boolean invitedGuardianAllowed;

    FamilyPermission(boolean invitedGuardianAllowed) {
        this.invitedGuardianAllowed = invitedGuardianAllowed;
    }

    public boolean allows(FamilyRole role) {
        return role == FamilyRole.OWNER || invitedGuardianAllowed;
    }
}
