package com.woori.childasset.householdfinance.analysis;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.woori.childasset.householdfinance.analysis.AnalysisDraft.Classification;
import com.woori.childasset.householdfinance.analysis.AnalysisDraft.DecisionMode;
import com.woori.childasset.householdfinance.analysis.AnalysisDraft.ReviewGroup;
import com.woori.childasset.householdfinance.collection.CollectionAccess.Grant;
import com.woori.childasset.householdfinance.collection.CollectionAccess.Sector;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.Availability;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.BankSource;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.CardSource;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.Result;
import com.woori.childasset.householdfinance.collection.MockMyDataApi.BankAccount;
import com.woori.childasset.householdfinance.collection.MockMyDataApi.BankTransaction;
import com.woori.childasset.householdfinance.collection.MockMyDataApi.Card;
import com.woori.childasset.householdfinance.collection.MockMyDataApi.CardItem;
import com.woori.childasset.householdfinance.collection.MockMyDataApi.CardStatement;

import static org.assertj.core.api.Assertions.assertThat;

class TransactionReviewTests {
    private static final YearMonth JAN = YearMonth.of(2026, 1);
    private static final YearMonth MAR = JAN.plusMonths(2);
    private final TransactionPreprocessor preprocessor = new TransactionPreprocessor();
    private final TransactionClassifier classifier = new TransactionClassifier();

    @Test
    void classifiesRecurringIncomeOnlyAcrossCommonMonthsAndSeparatesGuardians() {
        var rows = List.of(
                bank("A", "a", "jan", JAN.atDay(1), "IN", 100L, "(주) 한빛전자 1월 급여", null, null, null),
                bank("A", "b", "mar", MAR.atDay(1), "IN", 200L, "주식회사 한빛전자 3월 급여", null, null, null),
                bank("A", "a", "feb", JAN.plusMonths(1).atDay(1), "IN", 400L, "한빛전자 급여", null, null, null),
                bank("B", "b1", "jan", JAN.atDay(1), "IN", 150L, "한빛전자 급여", null, null, null),
                bank("B", "b1", "jan2", JAN.atDay(2), "IN", 170L, "한빛전자 급여", null, null, null));

        var groups = review(rows, List.of(), Set.of("A")).groups();
        assertThat(groups).hasSize(2);
        assertThat(groups.getFirst()).satisfies(group -> {
            assertThat(group.label()).isEqualTo("한빛전자");
            assertThat(group.classification()).isEqualTo(Classification.INCLUDED);
            assertThat(group.itemCount()).isEqualTo(2);
            assertThat(group.totalKrw()).isEqualTo(300L);
        });
        assertThat(groups.getLast()).satisfies(group -> {
            assertThat(group.classification()).isEqualTo(Classification.REVIEW_REQUIRED);
            assertThat(group.label()).isEqualTo("소득 항목");
            assertThat(group.totalKrw()).isNull();
        });
        assertThat(rows.getFirst().transaction().memo()).isEqualTo("(주) 한빛전자 1월 급여");
    }

    @Test
    void usesBilledAmountAndExcludesMatchedBankCardPayment() {
        var payment = bank("A", "a", "bank", JAN.atDay(22), "OUT", 100L, "카드대금", "statement", null, null);
        var card = new CardSource(new Grant("A", "card", Sector.CARD, Set.of("card")), new Card("card"),
                new CardStatement("statement", JAN, 100L, "a", null), List.of(
                new CardItem("installment", "approval", null, "가맹점", JAN.minusMonths(1).atDay(22), "KRW",
                        300L, 100L, 1, 3, null, null)));

        var groups = review(List.of(payment), List.of(card), Set.of("A")).groups();
        assertThat(groups).hasSize(2);
        assertThat(groups.getFirst().reasonCodes()).containsExactly("CARD_DUPLICATE");
        assertThat(groups.getFirst().decisionMode()).isEqualTo(DecisionMode.LOCKED);
        assertThat(groups.getLast().reasonCodes()).containsExactly("CARD_INSTALLMENT");
        assertThat(groups.getLast().totalKrw()).isEqualTo(100L);
    }

    @Test
    void usesActualPaymentDateAndKeepsAmbiguousPaymentMatchesUnderReview() {
        var actualDate = JAN.atDay(22);
        var payment = bank("A", "a", "correct", actualDate, "OUT", 100L, "카드대금", null, null, null);
        var otherDate = bank("A", "a", "different", actualDate.plusDays(1), "OUT", 100L, "카드대금", null, null, null);
        var secondPayment = bank("A", "a", "same", actualDate, "OUT", 100L, "카드결제대금", null, null, null);
        var grant = new Grant("A", "card", Sector.CARD, Set.of("card"));
        var detail = new CardItem("installment", null, null, "가맹점", actualDate, "KRW",
                300L, 100L, 1, 3, null, null);
        var dated = new CardSource(grant, new Card("card"), new CardStatement("statement", JAN, 100L, "a", actualDate),
                List.of(detail));
        var undated = new CardSource(grant, new Card("card"), new CardStatement("legacy", JAN, 100L, "a", null),
                List.of(detail));

        assertThat(review(List.of(payment, otherDate), List.of(dated), Set.of("A")).groups())
                .extracting(ReviewGroup::reasonCodes)
                .containsExactlyInAnyOrder(List.of("CARD_DUPLICATE"), List.of("CARD_PAYMENT_WITHOUT_STATEMENT"),
                        List.of("CARD_INSTALLMENT"));
        assertThat(review(List.of(payment, secondPayment), List.of(dated), Set.of("A")).groups())
                .anySatisfy(group -> {
                    assertThat(group.reasonCodes()).containsExactly("CARD_DUPLICATE_SUSPECTED");
                    assertThat(group.decisionMode()).isEqualTo(DecisionMode.EXCLUDE_ONLY);
                });
        assertThat(review(List.of(payment), List.of(undated), Set.of("A")).groups())
                .extracting(ReviewGroup::reasonCodes)
                .containsExactlyInAnyOrder(List.of("CARD_DUPLICATE_SUSPECTED"), List.of("CARD_INSTALLMENT"));
    }

    @Test
    void holdsMultipleAdjustmentsForOneOriginalForReview() {
        var original = new CardItem("original", null, null, "가맹점", JAN.atDay(3), "KRW",
                300L, 100L, 1, 3, null, null);
        var firstAdjustment = new CardItem("adjusted-1", null, "original", "가맹점", JAN.atDay(4), "KRW",
                300L, 80L, 1, 3, "PARTIAL_CANCEL", true);
        var secondAdjustment = new CardItem("adjusted-2", null, "original", "가맹점", JAN.atDay(5), "KRW",
                300L, 60L, 1, 3, "PARTIAL_CANCEL", true);
        var card = new CardSource(new Grant("A", "card", Sector.CARD, Set.of("card")), new Card("card"),
                new CardStatement("statement", JAN, null, null, null), List.of(original, firstAdjustment, secondAdjustment));

        assertThat(review(List.of(), List.of(card), Set.of("A")).groups()).singleElement().satisfies(group -> {
            assertThat(group.classification()).isEqualTo(Classification.REVIEW_REQUIRED);
            assertThat(group.reasonCodes()).containsExactly("CARD_ADJUSTMENT");
            assertThat(group.itemCount()).isEqualTo(3);
        });
    }

    @Test
    void excludesOnlyWellIdentifiedTransfersAndLinksBothReviewGroups() {
        LocalDateTime time = JAN.atDay(2).atTime(10, 0);
        var debit = bank("A", "a", "out", time.toLocalDate(), "OUT", 50L, "송금", null, time, "b");
        var credit = bank("B", "b", "in", time.toLocalDate(), "IN", 50L, "송금", null, time.plusMinutes(5), "a");
        var groups = review(List.of(debit, credit), List.of(), Set.of("A", "B")).groups();
        assertThat(groups).hasSize(2).allSatisfy(group -> {
            assertThat(group.decisionMode()).isEqualTo(DecisionMode.RELEASE_TRANSFER);
            assertThat(group.transferId()).isNotNull();
        });
        assertThat(groups).extracting(ReviewGroup::transferId).containsOnly(groups.getFirst().transferId());

        var ambiguous = bank("B", "b", "in", time.toLocalDate(), "IN", 50L, "송금", null, null, "a");
        assertThat(review(List.of(debit, ambiguous), List.of(), Set.of("A", "B")).groups())
                .allSatisfy(group -> {
                    assertThat(group.classification()).isEqualTo(Classification.REVIEW_REQUIRED);
                    assertThat(group.reasonCodes()).containsExactly("INTERNAL_TRANSFER_SUSPECTED");
                });
    }

    private TransactionClassifier.Review review(List<BankSource> bank, List<CardSource> card, Set<String> visible) {
        var collected = new Result(UUID.randomUUID(), UUID.randomUUID(), JAN.atDay(1), MAR.atEndOfMonth(),
                List.of(), bank, card, List.of(JAN, MAR), Availability.LIMITED, null);
        return classifier.classify(preprocessor.prepare(collected, Map.of()), visible);
    }

    private static BankSource bank(String subject, String account, String key, LocalDate date, String direction,
                                   long amount, String memo, String billing, LocalDateTime time, String counterparty) {
        var grant = new Grant(subject, "bank", Sector.BANK, Set.of(account));
        var transaction = new BankTransaction(key, null, date, time, direction, "TRANSFER", "TRANSFER", "KRW",
                amount, null, memo, counterparty, null, billing);
        return new BankSource(grant, new BankAccount(account, "KRW"), transaction);
    }
}
