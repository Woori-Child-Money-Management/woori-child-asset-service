package com.woori.childasset.householdfinance.collection;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import com.woori.childasset.householdfinance.collection.CollectionAccess.Grant;
import com.woori.childasset.householdfinance.collection.CollectionAccess.Sector;
import com.woori.childasset.householdfinance.collection.MockMyDataApi.*;

import static com.woori.childasset.householdfinance.collection.FinanceCollectionService.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class FinanceCollectionServiceTests {
    private static final UUID ACTOR = UUID.randomUUID();
    private static final UUID FAMILY = UUID.randomUUID();
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-04-01T01:00:00Z"), ZoneOffset.UTC);
    private static final YearMonth JAN = YearMonth.of(2026, 1);
    private static final YearMonth FEB = JAN.plusMonths(1);
    private static final YearMonth MAR = JAN.plusMonths(2);
    private static final Map<YearMonth, Coverage> ALL = Map.of(
            JAN, Coverage.AVAILABLE, FEB, Coverage.AVAILABLE, MAR, Coverage.AVAILABLE);
    private static final Grant BANK = new Grant("subject", "bank", Sector.BANK, Set.of("account"));
    private static final Grant CARD = new Grant("subject", "card", Sector.CARD, Set.of("card-id"));
    private static final String BASE = "http://mock.test/mock/v1";
    private static final String ACCOUNT_QUERY = BASE + "/bank/accounts?subjectKey=subject&institutionCode=bank"
            + "&limit=50&allowedKey=account";
    private static final String TRANSACTION_QUERY = BASE + "/bank/accounts/account/transactions"
            + "?subjectKey=subject&institutionCode=bank&limit=50";
    private static final String PERIOD = "&from=2026-01-01&to=2026-03-31&allowedKey=account";
    private static final String CARD_QUERY = BASE + "/cards?subjectKey=subject&institutionCode=card"
            + "&limit=50&allowedKey=card-id";
    private final JsonMapper json = JsonMapper.builder().build();
    private MockRestServiceServer mock;
    private MockMyDataClient client;

    @BeforeEach
    void setUp() {
        var builder = RestClient.builder().baseUrl("http://mock.test");
        mock = MockRestServiceServer.bindTo(builder).build();
        client = new MockMyDataClient(builder.build());
    }

    @Test
    void noConsentAndAccessFailureMakeNoHttpCalls() {
        assertThat(collect()).satisfies(result -> {
            assertThat(result.reason()).isEqualTo(Reason.NO_CONSENT);
            assertThat(result.from()).isEqualTo(LocalDate.parse("2026-01-01"));
            assertThat(result.to()).isEqualTo(LocalDate.parse("2026-03-31"));
        });
        var service = new FinanceCollectionService((actor, family, from, to) -> {
            throw new IllegalStateException("BE1 unavailable");
        }, client, CLOCK);
        assertThatThrownBy(() -> service.collect(ACTOR, FAMILY)).isInstanceOf(IllegalStateException.class);
        mock.verify();
    }

    @Test
    void emptyAllowedKeysDoNotImplyNoCardsOrTriggerAnUnfilteredRequest() {
        var result = collect(new Grant("subject", "card", Sector.CARD, Set.of()));
        assertThat(result.reason()).isEqualTo(Reason.INSUFFICIENT_PERIOD);
        assertThat(result.quality()).extracting(Quality::state).containsExactly(State.OUT_OF_SCOPE);
        mock.verify();
    }

    @Test
    void countsDuplicateRowsOnceAndDistinguishesEmptyUnavailableAndNoCards() {
        expectAccounts("account");
        BankTransaction entry = bankRow(100L);
        var coverage = Map.of(JAN, Coverage.AVAILABLE, FEB, Coverage.UNAVAILABLE, MAR, Coverage.AVAILABLE);
        expect(TRANSACTION_QUERY + PERIOD, new Page<>(List.of(entry), "next", 0, 2, coverage));
        expect(TRANSACTION_QUERY + "&cursor=next" + PERIOD, new Page<>(List.of(entry), null, 1, 2, coverage));
        expect(CARD_QUERY, new Page<>(List.of(), null, 0, 0, null));

        var result = collect(BANK, CARD);
        assertThat(result.availability()).isEqualTo(Availability.LIMITED);
        assertThat(result.commonMonths()).containsExactly(JAN, MAR);
        assertThat(result.bank()).hasSize(1);
        assertThat(result.quality()).extracting(Quality::state)
                .containsExactly(State.COMPLETE, State.COMPLETE, State.UNAVAILABLE, State.EMPTY, State.NO_CARDS);
        mock.verify();
    }

    @Test
    void rejectsResourcesOutsideGrantedScopeBeforeFetchingDetails() {
        expectAccounts("other-account");
        assertThat(collect(BANK).reason()).isEqualTo(Reason.INCOMPLETE_DATA);
        mock.verify();
    }

    @Test
    void cardDetailsUseStatementMonthAndListFailureIsNotNoCards() {
        expect(CARD_QUERY, new Page<>(List.of(new Card("card-id")), null, 0, 1, null));
        String statements = BASE + "/cards/card-id/statements";
        mock.expect(requestTo(statements + "?subjectKey=subject&institutionCode=card&limit=50"
                        + "&from=2026-01-01&to=2026-03-31&allowedKey=card-id"))
                .andExpect(queryParam("allowedKey", "card-id"))
                .andRespond(withSuccess(json.writeValueAsString(new Page<>(
                        List.of(new CardStatement("st+1", FEB, 100L, null, null)), null, 0, 1, ALL)), APPLICATION_JSON));
        var item = new CardItem("i", null, null, null, LocalDate.parse("2026-01-20"),
                "KRW", 300L, 100L, 1, 3, null, null);
        expect(statements + "/st%2B1/items?subjectKey=subject&institutionCode=card&limit=50&allowedKey=card-id",
                new Page<>(List.of(item), null, 0, 1, null));

        var result = collect(CARD);
        assertThat(result.availability()).isEqualTo(Availability.NORMAL);
        assertThat(result.cards()).singleElement().satisfies(card -> {
            assertThat(card.statement().billingMonth()).isEqualTo(FEB);
            assertThat(card.items()).containsExactly(item);
        });
        mock.verify();

        mock.reset();
        mock.expect(requestTo(CARD_QUERY)).andRespond(withServerError());
        assertThat(collect(CARD).quality()).singleElement().satisfies(row -> {
            assertThat(row.state()).isEqualTo(State.FAILED);
            assertThat(row.failure()).isEqualTo("FETCH_FAILED");
        });
        mock.verify();
    }

    @Test
    void secondPageFailureBlocksCollection() {
        expectAccounts("account");
        expect(TRANSACTION_QUERY + PERIOD, new Page<>(List.of(bankRow(100L)), "next", 0, 2, ALL));
        mock.expect(requestTo(TRANSACTION_QUERY + "&cursor=next" + PERIOD)).andRespond(withServerError());
        var result = collect(BANK);
        assertThat(result.reason()).isEqualTo(Reason.FETCH_FAILED);
        assertThat(result.bank()).isEmpty();
        mock.verify();
    }

    @Test
    void rejectsSkippedTailRepeatedCursorMissingCoverageAndIncompleteSource() {
        assertFailure(new Page<>(List.of(bankRow(100L)), null, 0, 2, ALL), "INVALID_PAGE", false);
        assertFailure(new Page<>(List.of(), null, 0, 0, null), "INVALID_COVERAGE", false);
        assertFailure(new Page<>(List.of(bankRow(null)), null, 0, 1, ALL), "INVALID_SOURCE", true);
        assertFailure(new Page<>(List.of(bankRow(100L), bankRow(200L)), null, 0, 2, ALL), "SOURCE_CONFLICT", true);

        expectAccounts("account");
        expect(TRANSACTION_QUERY + PERIOD, new Page<>(List.of(bankRow(100L)), "again", 0, 3, ALL));
        expect(TRANSACTION_QUERY + "&cursor=again" + PERIOD,
                new Page<>(List.of(bankRow(100L)), "again", 1, 3, ALL));
        assertThat(collect(BANK).reason()).isEqualTo(Reason.INCOMPLETE_DATA);
        mock.verify();
    }

    private void assertFailure(Page<BankTransaction> page, String failure, boolean pageComplete) {
        expectAccounts("account");
        expect(TRANSACTION_QUERY + PERIOD, page);
        var result = collect(BANK);
        assertThat(result.reason()).isEqualTo(Reason.INCOMPLETE_DATA);
        assertThat(result.quality().stream().filter(row -> row.state() == State.FAILED))
                .hasSize(3).allSatisfy(row -> {
                    assertThat(row.failure()).isEqualTo(failure);
                    assertThat(row.pageComplete()).isEqualTo(pageComplete);
                });
        mock.verify();
        mock.reset();
    }

    private Result collect(Grant... grants) {
        var service = new FinanceCollectionService((actor, family, from, to) -> {
            assertThat(actor).isEqualTo(ACTOR);
            assertThat(family).isEqualTo(FAMILY);
            assertThat(from).isEqualTo(JAN.atDay(1));
            assertThat(to).isEqualTo(MAR.atEndOfMonth());
            return List.of(grants);
        }, client, CLOCK);
        return service.collect(ACTOR, FAMILY);
    }

    private void expectAccounts(String accountKey) {
        expect(ACCOUNT_QUERY, new Page<>(List.of(new BankAccount(accountKey, "KRW")), null, 0, 1, null));
    }

    private void expect(String uri, Page<?> response) {
        mock.expect(requestTo(uri)).andRespond(withSuccess(json.writeValueAsString(response), APPLICATION_JSON));
    }

    private static BankTransaction bankRow(Long amount) {
        return new BankTransaction("row", null, JAN.atDay(10), null, "IN", "TRANSFER",
                null, "KRW", amount, null, "급여", null, null, null);
    }
}
