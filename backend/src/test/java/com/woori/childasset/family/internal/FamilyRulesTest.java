package com.woori.childasset.family.internal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.woori.childasset.family.api.FamilyPermission;
import com.woori.childasset.family.api.FamilyRole;

class FamilyRulesTest {

    @Test
    void permissionTableMatchesFamilyMd() {
        for (FamilyPermission permission : FamilyPermission.values()) {
            assertThat(permission.allows(FamilyRole.OWNER)).as(permission.name()).isTrue();
        }
        assertThat(FamilyPermission.INVITE_GUARDIAN.allows(FamilyRole.INVITED_GUARDIAN)).isFalse();
        assertThat(FamilyPermission.MANAGE_CHILD_GOAL.allows(FamilyRole.INVITED_GUARDIAN)).isFalse();
        assertThat(FamilyPermission.CONFIGURE_INITIAL_PLAN.allows(FamilyRole.INVITED_GUARDIAN)).isFalse();
        assertThat(FamilyPermission.VIEW_FAMILY.allows(FamilyRole.INVITED_GUARDIAN)).isTrue();
        assertThat(FamilyPermission.APPROVE_PLAN.allows(FamilyRole.INVITED_GUARDIAN)).isFalse();
        assertThat(FamilyPermission.CONFIRM_ANALYSIS.allows(FamilyRole.INVITED_GUARDIAN)).isFalse();
    }

    @Test
    void tokenHashIsSha256HexAndEmailIsNormalized() {
        assertThat(InvitationService.hash("abc"))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
                .hasSize(64);
        assertThat(InvitationService.normalize("  Guardian-B@Demo.Woori.TEST ")).isEqualTo("guardian-b@demo.woori.test");
    }
}
