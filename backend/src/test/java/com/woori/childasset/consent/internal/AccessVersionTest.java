package com.woori.childasset.consent.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.woori.childasset.consent.api.Sector;
import com.woori.childasset.consent.domain.ConsentScope;
import com.woori.childasset.consent.domain.ConsentType;
import com.woori.childasset.consent.internal.ConsentRepository.ConnectionRow;
import com.woori.childasset.consent.internal.ConsentRepository.ConsentRow;
import com.woori.childasset.consent.internal.ConsentRepository.MemberRow;
import com.woori.childasset.family.api.FamilyRole;

import tools.jackson.databind.json.JsonMapper;

class AccessVersionTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final UUID FAMILY = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static final UUID A = UUID.fromString("00000000-0000-4000-8000-00000000000a");
    private static final UUID B = UUID.fromString("00000000-0000-4000-8000-00000000000b");
    private static final Instant T = Instant.parse("2026-12-03T00:00:00Z");

    private final List<MemberRow> members = List.of(new MemberRow(A, FamilyRole.OWNER),
            new MemberRow(B, FamilyRole.INVITED_GUARDIAN));
    private final ConsentRow analysis = new ConsentRow(UUID.fromString("00000000-0000-4000-8000-0000000000c1"),
            FAMILY, A, ConsentType.ANALYSIS, "analysis-2026.12", new ConsentScope.Analysis(), T, null, null);
    private final ConnectionRow bank = new ConnectionRow(UUID.fromString("00000000-0000-4000-8000-0000000000d1"), A,
            "MOCK_BANK", Sector.BANK, "subject-a", Set.of("DEMO-BANK-0"), "CONNECTED", T, T.plusSeconds(60), null);

    @Test
    void isOrderIndependentAndHidesSubjectKey() {
        String first = AccessVersion.of(members, List.of(analysis), List.of(bank), JSON);
        String second = AccessVersion.of(members.reversed(), List.of(analysis), List.of(bank), JSON);
        assertThat(first).isEqualTo(second).hasSize(64).doesNotContain("subject");
    }

    @Test
    void changesWithRoleConsentAndConnectionState() {
        String base = AccessVersion.of(members, List.of(analysis), List.of(bank), JSON);
        assertThat(AccessVersion.of(List.of(new MemberRow(A, FamilyRole.OWNER)), List.of(analysis), List.of(bank), JSON))
                .isNotEqualTo(base);
        assertThat(AccessVersion.of(members, List.of(), List.of(bank), JSON)).isNotEqualTo(base);
        assertThat(AccessVersion.of(members, List.of(analysis), List.of(), JSON)).isNotEqualTo(base);
        var remapped = new ConnectionRow(bank.id(), A, "MOCK_BANK", Sector.BANK, "subject-x", bank.resourceKeys(),
                "CONNECTED", T, bank.expiresAt(), null);
        assertThat(AccessVersion.of(members, List.of(analysis), List.of(remapped), JSON)).isNotEqualTo(base);
    }
}
