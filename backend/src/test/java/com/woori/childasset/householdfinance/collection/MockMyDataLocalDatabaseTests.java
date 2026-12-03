package com.woori.childasset.householdfinance.collection;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import com.woori.childasset.householdfinance.collection.CollectionAccess.Grant;
import com.woori.childasset.householdfinance.collection.CollectionAccess.Sector;
import com.woori.mockmydata.MockMyDataServer;

import static com.woori.childasset.householdfinance.collection.FinanceCollectionService.*;
import static org.assertj.core.api.Assertions.*;

@Tag("integration")
@EnabledIfEnvironmentVariable(named = "MOCK_DB_URL", matches = ".+")
class MockMyDataLocalDatabaseTests {
    private static final String SUBJECT_A = "3c59f1ef-a656-586c-9d7e-7374aebdc9ef";
    private static final String SUBJECT_B = "9905b8b9-e228-5e85-b25d-497aa0bba9f9";
    private static final Grant A_BANK = new Grant(SUBJECT_A, "MOCK_BANK", Sector.BANK, Set.of("DEMO-BANK-0"));
    private static final Grant B_BANK = new Grant(SUBJECT_B, "MOCK_BANK", Sector.BANK, Set.of("DEMO-BANK-1"));
    private static final Grant A_CARD = new Grant(SUBJECT_A, "MOCK_CARD", Sector.CARD, Set.of("DEMO-CARD"));
    private MockMyDataServer server;
    private RestClient http;

    @BeforeEach
    void startServer() throws IOException {
        var dataSource = new DriverManagerDataSource(System.getenv("MOCK_DB_URL"),
                System.getenv("MOCK_DB_USER"), System.getenv("MOCK_DB_PASSWORD"));
        server = new MockMyDataServer(new InetSocketAddress("127.0.0.1", 0), dataSource);
        server.start();
        http = RestClient.builder().baseUrl("http://127.0.0.1:" + server.port()).build();
    }

    @AfterEach
    void stopServer() {
        server.close();
    }

    @Test
    void collectsBothSeedWindowsOverHttpWithTwoRowsPerPage() {
        var baseline = collect("2026-01-01T01:00:00Z");
        assertThat(baseline.availability()).isEqualTo(Availability.NORMAL);
        assertThat(baseline.bank()).hasSize(18);
        assertThat(baseline.cards()).hasSize(3);

        var recent = collect("2026-04-01T01:00:00Z");
        assertThat(recent.availability()).isEqualTo(Availability.NORMAL);
        assertThat(recent.commonMonths()).containsExactly(
                YearMonth.of(2026, 1), YearMonth.of(2026, 2), YearMonth.of(2026, 3));
        assertThat(recent.bank()).hasSize(24);
        assertThat(recent.cards()).hasSize(3).allSatisfy(statement -> assertThat(statement.items()).hasSize(2));
        assertThat(recent.quality()).allSatisfy(row -> assertThat(row.pageComplete()).isTrue());
    }

    @Test
    void checksOwnerAndAllowedKeysBeforeReadingDetails() {
        assertThatThrownBy(() -> http.get().uri("/mock/v1/bank/accounts/DEMO-BANK-1/transactions"
                        + "?subjectKey={subject}&institutionCode=MOCK_BANK&allowedKey=DEMO-BANK-1"
                        + "&from=2026-01-01&to=2026-03-31", SUBJECT_A).retrieve().toBodilessEntity())
                .isInstanceOf(HttpClientErrorException.NotFound.class);
        assertThatThrownBy(() -> http.get().uri("/mock/v1/cards/DEMO-CARD/statements/ST-2026-01/items"
                        + "?subjectKey={subject}&institutionCode=MOCK_CARD&allowedKey=other-card", SUBJECT_A)
                .retrieve().toBodilessEntity()).isInstanceOf(HttpClientErrorException.NotFound.class);
        assertThatThrownBy(() -> http.get().uri("/mock/v1/bank/accounts?subjectKey={subject}"
                        + "&institutionCode=MOCK_BANK", SUBJECT_A).retrieve().toBodilessEntity())
                .isInstanceOf(HttpClientErrorException.BadRequest.class);
    }

    private Result collect(String instant) {
        var clock = Clock.fixed(Instant.parse(instant), ZoneOffset.UTC);
        var collector = new FinanceCollectionService((actor, family, from, to) -> List.of(A_BANK, B_BANK, A_CARD),
                new MockMyDataClient(http, 2), clock);
        return collector.collect(UUID.randomUUID(), UUID.randomUUID());
    }
}
