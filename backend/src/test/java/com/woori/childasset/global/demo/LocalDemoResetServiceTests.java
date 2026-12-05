package com.woori.childasset.global.demo;

import com.woori.childasset.family.api.FamilyAccessApi;
import com.woori.childasset.family.api.FamilyPermission;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class LocalDemoResetServiceTests {
    @Test void rejectsNonDemoFamilyBeforeAnyStorageMutation() {
        var jdbc = mock(NamedParameterJdbcTemplate.class);
        var access = mock(FamilyAccessApi.class);
        var service = new LocalDemoResetService(jdbc, access);
        assertThatThrownBy(() -> service.reset(UUID.randomUUID(), UUID.randomUUID()))
            .isInstanceOf(ResponseStatusException.class);
        verifyNoInteractions(jdbc, access);
    }
    @Test void checksOwnerPermissionBeforeTouchingDemoData() {
        var jdbc = mock(NamedParameterJdbcTemplate.class);
        var access = mock(FamilyAccessApi.class);
        var family = UUID.fromString("b1dc353e-d90e-41dd-9b05-0f3b67c6df58");
        var actor = UUID.randomUUID();
        doThrow(new IllegalStateException("forbidden")).when(access)
            .requirePermission(actor, family, FamilyPermission.MANAGE_CHILD_GOAL);
        assertThatThrownBy(() -> new LocalDemoResetService(jdbc, access).reset(actor, family))
            .hasMessage("forbidden");
        verifyNoInteractions(jdbc);
    }
}
