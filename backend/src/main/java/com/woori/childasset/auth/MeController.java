package com.woori.childasset.auth;

import java.security.Principal;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import com.woori.childasset.global.error.BusinessException;
import com.woori.childasset.global.error.ErrorCode;
import com.woori.childasset.global.security.CurrentGuardian;
import com.woori.childasset.global.web.ApiResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@ConditionalOnProperty(name = "auth.enabled", havingValue = "true")
class MeController {
    private final JdbcClient jdbc;

    MeController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/api/v1/me")
    ResponseEntity<ApiResponse<MeResponse>> me(Principal principal) {
        UUID guardianId = CurrentGuardian.require(principal);
        var rows = jdbc.sql("""
                SELECT u.display_name, u.status, m.family_id, m.role, m.status AS membership_status
                FROM users u LEFT JOIN family_members m
                  ON m.user_id = u.id AND m.status IN ('ACTIVE', 'LEFT')
                WHERE u.id = :guardianId
                ORDER BY CASE WHEN m.status = 'ACTIVE' THEN 0 ELSE 1 END, m.joined_at DESC, m.family_id
                """)
                .param("guardianId", guardianId.toString())
                .query((row, index) -> {
                    String familyId = row.getString("family_id");
                    var family = familyId == null ? null : new Family(
                            UUID.fromString(familyId), row.getString("role"), row.getString("membership_status"));
                    return new ProfileRow(row.getString("display_name"), row.getString("status"), family);
                })
                .list();
        if (rows.isEmpty()) {
            throw new BusinessException(ErrorCode.UNAUTHENTICATED);
        }
        var user = rows.getFirst();
        var families = rows.stream().map(ProfileRow::family).filter(Objects::nonNull).toList();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(ApiResponse.of(new MeResponse(guardianId, user.displayName(), user.status(), families)));
    }

    record MeResponse(UUID guardianId, String displayName, String status, List<Family> families) {}
    record Family(UUID familyId, String role, String membershipStatus) {}
    private record ProfileRow(String displayName, String status, Family family) {}
}
