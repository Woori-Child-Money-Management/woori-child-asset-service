package com.woori.childasset;

import com.woori.childasset.portfolio.context.application.InvestmentProfile;
import com.woori.childasset.portfolio.context.application.InvestmentProfileService;
import com.woori.childasset.portfolio.context.application.ProfileInput;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static com.woori.childasset.portfolio.context.application.ProfileInput.InvestmentType.BALANCED_RISK;
import static com.woori.childasset.portfolio.context.application.ProfileInput.InvestmentType.GROWTH;
import static com.woori.childasset.portfolio.context.application.ProfileInput.PreferenceAssessment.BALANCED_UNKNOWN;
import static com.woori.childasset.portfolio.context.application.ProfileInput.PreferenceAssessment.FINAL;
import static com.woori.childasset.portfolio.context.application.ProfileInput.PreferenceType.BALANCED;
import static com.woori.childasset.portfolio.context.application.ProfileInput.PreferenceType.RETURN_FIRST;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Tag("integration")
class InvestmentProfileIntegrationTests {

    @Autowired
    private InvestmentProfileService profiles;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void storesVersionHistoryAndIsolatesGuardians() {
        UUID firstUser = insertUser();
        UUID secondUser = insertUser();
        try {
            assertThat(profiles.findLatest(firstUser)).isEmpty();
            var first = profiles.save(firstUser, new ProfileInput(BALANCED_RISK, BALANCED, null, BALANCED_UNKNOWN));
            var latest = profiles.save(firstUser, new ProfileInput(GROWTH, RETURN_FIRST, 4, FINAL));

            assertThat(first.profileVersion()).isEqualTo(1);
            assertThat(first.incomeStabilityScore()).isNull();
            assertThat(first.preferenceAssessment()).isEqualTo(BALANCED_UNKNOWN);
            assertThat(latest.profileVersion()).isEqualTo(2);
            assertThat(profiles.findLatest(firstUser)).contains(latest);
            assertThat(profiles.findLatest(secondUser)).isEmpty();
            assertThat(jdbc.queryForList("""
                    select revision_no from risk_preferences where user_id=? order by revision_no
                    """, Integer.class, firstUser.toString())).containsExactly(1, 2);
        } finally {
            cleanup(firstUser);
            cleanup(secondUser);
        }
    }

    @Test
    void serializesConcurrentFirstSavesForTheSameUser() throws Exception {
        UUID user = insertUser();
        var release = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> saveConcurrently(user, release, 2));
            var second = executor.submit(() -> saveConcurrently(user, release, 3));
            release.countDown();

            assertThat(new int[] {first.get(10, TimeUnit.SECONDS).profileVersion(),
                    second.get(10, TimeUnit.SECONDS).profileVersion()}).containsExactlyInAnyOrder(1, 2);
            assertThat(profiles.findLatest(user).orElseThrow().profileVersion()).isEqualTo(2);
        } finally {
            cleanup(user);
        }
    }

    private InvestmentProfile saveConcurrently(UUID user, CountDownLatch release, int score) throws InterruptedException {
        if (!release.await(5, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Start latch timed out");
        }
        return profiles.save(user, new ProfileInput(BALANCED_RISK, BALANCED, score, FINAL));
    }

    private UUID insertUser() {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into users(id, email, display_name, status, created_at)
                values (?, ?, 'F02 Test Guardian', 'ACTIVE', current_timestamp(6))
                """, id.toString(), id + "@example.invalid");
        return id;
    }

    private void cleanup(UUID id) {
        jdbc.update("delete from risk_preferences where user_id=?", id.toString());
        jdbc.update("delete from users where id=?", id.toString());
    }
}
