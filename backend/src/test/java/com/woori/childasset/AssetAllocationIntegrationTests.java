package com.woori.childasset;

import com.woori.childasset.portfolio.allocation.application.AllocationException;
import com.woori.childasset.portfolio.allocation.application.AllocationResult;
import com.woori.childasset.portfolio.allocation.application.AssetAllocationService;
import com.woori.childasset.portfolio.context.application.InvestmentProfile;
import com.woori.childasset.portfolio.context.application.RecommendationContext;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static com.woori.childasset.portfolio.allocation.application.AllocationException.Code.POLICY_UNAVAILABLE;
import static com.woori.childasset.portfolio.allocation.application.AssetClass.INSURANCE;
import static com.woori.childasset.portfolio.context.application.ProfileInput.InvestmentType.BALANCED_RISK;
import static com.woori.childasset.portfolio.context.application.ProfileInput.PreferenceAssessment.FINAL;
import static com.woori.childasset.portfolio.context.application.ProfileInput.PreferenceType.BALANCED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Tag("integration")
class AssetAllocationIntegrationTests {

    @Autowired
    private AssetAllocationService allocations;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void loadsSelectedPolicyAndReturnsItsVersionAndHash() throws IOException {
        UUID id = UUID.randomUUID();
        String code = "f03-v5.2-test";
        String hash = "a".repeat(64);
        try (var policy = getClass().getResourceAsStream("/policy/f03-v5.2-test.json")) {
            jdbc.update("""
                    insert into recommendation_policy_versions(id, version_code, config_json, config_hash, created_at)
                    values (?, ?, ?, ?, current_timestamp(6))
                    """, id.toString(), code, new String(policy.readAllBytes(), StandardCharsets.UTF_8), hash);
        }
        try {
            var result = allocations.allocate(context(id, code));

            assertThat(result.policy()).isEqualTo(new AllocationResult.PolicyVersion(id, code, hash));
            assertThat(result.allocatedByAssetKrw()).containsEntry(INSURANCE, 100_000L);
            assertThat(result.unallocatedKrw()).isZero();
            assertThatThrownBy(() -> allocations.allocate(context(id, "different-version")))
                    .isInstanceOfSatisfying(AllocationException.class,
                            e -> assertThat(e.code()).isEqualTo(POLICY_UNAVAILABLE));
        } finally {
            jdbc.update("delete from recommendation_policy_versions where id=?", id.toString());
        }
    }

    private RecommendationContext context(UUID policyId, String version) {
        LocalDate today = LocalDate.of(2026, 12, 2);
        UUID family = UUID.randomUUID();
        var target = new RecommendationContext.Target(family, UUID.randomUUID(), null, today.plusYears(10),
                120, 5_000_000L, 1_000_000L);
        var profile = new InvestmentProfile(UUID.randomUUID(), 1, BALANCED_RISK, BALANCED, 3, FINAL, Instant.EPOCH);
        return new RecommendationContext(UUID.randomUUID(), family, UUID.randomUUID(), target, today, profile,
                policyId, version, new RecommendationContext.CatalogReference("test-catalog", today), null,
                RecommendationContext.BudgetComparison.UNAVAILABLE, null, List.of(), null);
    }
}
