package com.woori.childasset.householdfinance.analysis;

import java.text.Normalizer;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import com.woori.childasset.householdfinance.analysis.AnalysisDraft.Category;
import com.woori.childasset.householdfinance.analysis.AnalysisDraft.Classification;
import com.woori.childasset.householdfinance.analysis.AnalysisDraft.DecisionMode;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.BankSource;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.CardSource;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.Result;
import com.woori.childasset.householdfinance.collection.MockMyDataApi.BankTransaction;
import com.woori.childasset.householdfinance.collection.MockMyDataApi.CardItem;

final class TransactionPreprocessor {
    private static final Set<String> BANK_TYPES = Set.of("01", "02", "03", "04", "05", "06", "07", "98", "99",
            "TRANSFER", "NORMAL", "CANCELLATION", "CORRECTION", "DEPOSIT", "WITHDRAWAL");
    private static final Set<String> TRANSFER_TYPES = Set.of("02", "03", "TRANSFER");
    private static final Set<String> TRANSFER_METHODS = Set.of("TRANSFER", "ACCOUNT_TRANSFER", "계좌이체");
    private static final Set<String> BANK_CANCELLATIONS = Set.of("06", "07", "CANCELLATION");
    private static final Set<String> BANK_CORRECTIONS = Set.of("04", "05", "CORRECTION");
    private static final Set<String> CARD_CANCELLATIONS = Set.of("CANCEL", "CANCELLATION", "FULL_CANCEL");
    private static final Set<String> PARTIAL_CANCELLATIONS = Set.of("PARTIAL_CANCEL", "PARTIAL_CANCELLATION");

    private record Account(String subject, String institution, String key) {}
    private record BankIdentity(Account account, Object identity) {}
    private record CardIdentity(String subject, String institution, String card, String key) {}
    private record BankFacts(LocalDate date, LocalDateTime time, String direction, String type, String currency,
                             Long amount, Long balance, String memo) {
        static BankFacts from(BankTransaction row) {
            return new BankFacts(row.transactionDate(), row.transactionAt(), row.direction(), row.originalTypeCode(),
                    row.currencyCode(), row.amountKrw(), row.balanceAfterKrw(), normalize(row.memo()));
        }
    }

    enum Source { BANK, CARD }
    record SourceRef(String subject, String institution, Source source, String resource, String statement, String item) {}
    record Entry(SourceRef source, YearMonth month, Category category, String text, Long amount, Mark mark,
                 boolean installment) {
        Entry releaseTransfer() {
            var released = Mark.review("INTERNAL_TRANSFER_RELEASED", DecisionMode.INCLUDE_OR_EXCLUDE);
            return new Entry(source, month, category, text, amount, released, installment);
        }
    }
    record Mark(Classification classification, DecisionMode mode, String reason, UUID transferId) {
        static Mark locked(String reason) {
            return new Mark(Classification.EXCLUDED, DecisionMode.LOCKED, reason, null);
        }

        static Mark review(String reason, DecisionMode mode) {
            return new Mark(Classification.REVIEW_REQUIRED, mode, reason, null);
        }
    }

    List<Entry> prepare(Result result, Map<String, String> guardianNames) {
        var bank = result.bank().stream().filter(row -> result.commonMonths().contains(
                YearMonth.from(row.transaction().transactionDate()))).toList();
        var cards = result.cards().stream().filter(row -> result.commonMonths().contains(row.statement().billingMonth()))
                .toList();
        var marks = new HashMap<SourceRef, Mark>();
        markBankDuplicates(bank, marks);
        markBankAdjustments(bank, marks);
        markCardPayments(bank, cards, marks);
        markTransfers(bank, marks, guardianNames);
        markCardAdjustments(cards, marks);

        var entries = new ArrayList<Entry>();
        for (BankSource item : bank) {
            var row = item.transaction();
            var ref = bankRef(item);
            String text = normalize(row.memo());
            Mark mark = marks.get(ref);
            if (mark == null && (!BANK_TYPES.contains(normalize(row.originalTypeCode())) || text.isBlank()
                    || Set.of("01", "98", "99").contains(normalize(row.originalTypeCode())))) {
                mark = Mark.review("UNCLEAR_TRANSACTION", DecisionMode.INCLUDE_OR_EXCLUDE);
            }
            entries.add(new Entry(ref, YearMonth.from(row.transactionDate()),
                    "IN".equals(row.direction()) ? Category.INCOME : Category.FIXED_EXPENSE,
                    text, row.amountKrw(), currencyMark(row.currencyCode(), mark), false));
        }
        for (CardSource card : cards) {
            for (CardItem row : card.items()) {
                var ref = cardRef(card, row);
                String text = normalize(row.merchantName());
                Mark mark = marks.get(ref);
                boolean installment = row.installmentCount() != null && row.installmentCount() > 1
                        && row.installmentNo() != null && row.installmentNo() >= 1
                        && row.installmentNo() <= row.installmentCount();
                boolean unclearInstallment = !installment && ((row.installmentCount() != null
                        && row.installmentCount() != 1) || (row.installmentNo() != null && row.installmentNo() != 1));
                if (mark == null && (unclearInstallment || text.isBlank() || row.billedAmountKrw() == null
                        || row.billedAmountKrw() < 0)) {
                    mark = Mark.review("UNCLEAR_CARD_ITEM", DecisionMode.INCLUDE_OR_EXCLUDE);
                }
                entries.add(new Entry(ref, card.statement().billingMonth(), Category.FIXED_EXPENSE, text,
                        row.billedAmountKrw(), currencyMark(row.currencyCode(), mark), installment));
            }
        }
        return List.copyOf(entries);
    }

    private static void markBankDuplicates(List<BankSource> bank, Map<SourceRef, Mark> marks) {
        Map<BankIdentity, List<BankSource>> groups = new LinkedHashMap<>();
        for (BankSource item : bank) {
            var row = item.transaction();
            Object identity = hasText(row.transactionNumber()) ? row.transactionNumber() : BankFacts.from(row);
            groups.computeIfAbsent(new BankIdentity(account(item), identity), ignored -> new ArrayList<>()).add(item);
        }
        for (var group : groups.values()) {
            if (group.size() < 2) {
                continue;
            }
            var first = group.getFirst().transaction();
            var facts = BankFacts.from(first);
            if (group.stream().anyMatch(item -> !facts.equals(BankFacts.from(item.transaction())))) {
                group.forEach(item -> marks.put(bankRef(item), Mark.locked("DATA_CONFLICT")));
            } else if (hasText(first.transactionNumber())
                    || (first.transactionAt() != null && first.balanceAfterKrw() != null && hasText(first.memo()))) {
                group.subList(1, group.size()).forEach(item -> marks.put(bankRef(item), Mark.locked("DUPLICATE")));
            } else {
                group.forEach(item -> marks.put(bankRef(item), Mark.review("DUPLICATE_SUSPECTED",
                        DecisionMode.EXCLUDE_ONLY)));
            }
        }
    }

    private static void markBankAdjustments(List<BankSource> bank, Map<SourceRef, Mark> marks) {
        for (BankSource item : bank) {
            var row = item.transaction();
            String type = normalize(row.originalTypeCode());
            boolean cancellation = BANK_CANCELLATIONS.contains(type);
            if (!cancellation && !BANK_CORRECTIONS.contains(type)) {
                continue;
            }
            var ref = bankRef(item);
            if (marks.containsKey(ref)) {
                continue;
            }
            var originals = bank.stream().filter(other -> other != item && account(item).equals(account(other))
                    && hasText(row.originalTransactionKey())
                    && (row.originalTransactionKey().equals(other.transaction().sourceRowKey())
                    || row.originalTransactionKey().equals(other.transaction().transactionNumber()))
                    && !BANK_CANCELLATIONS.contains(normalize(other.transaction().originalTypeCode()))
                    && !BANK_CORRECTIONS.contains(normalize(other.transaction().originalTypeCode()))).toList();
            var original = originals.size() == 1 ? originals.getFirst() : null;
            if (original != null && !marks.containsKey(bankRef(original)) && cancellation
                    && Objects.equals(row.currencyCode(), original.transaction().currencyCode())
                    && sameAmount(row.amountKrw(), original.transaction().amountKrw())
                    && !row.direction().equals(original.transaction().direction())) {
                marks.put(ref, Mark.locked("FULL_CANCELLATION"));
                marks.put(bankRef(original), Mark.locked("FULL_CANCELLATION"));
            } else {
                var pending = Mark.review(original == null ? "UNLINKED_ADJUSTMENT" : "BANK_ADJUSTMENT",
                        cancellation && "IN".equals(row.direction())
                                ? DecisionMode.EXCLUDE_ONLY : DecisionMode.INCLUDE_OR_EXCLUDE);
                marks.put(ref, pending);
                if (original != null) {
                    marks.putIfAbsent(bankRef(original), Mark.review("BANK_ADJUSTMENT",
                            DecisionMode.INCLUDE_OR_EXCLUDE));
                }
            }
        }
    }

    private static void markCardPayments(List<BankSource> bank, List<CardSource> cards, Map<SourceRef, Mark> marks) {
        var candidatesByPayment = new LinkedHashMap<BankSource, List<CardSource>>();
        var paymentCounts = new HashMap<CardSource, Integer>();
        for (BankSource item : bank) {
            var row = item.transaction();
            if (marks.containsKey(bankRef(item)) || !"OUT".equals(row.direction()) || !"KRW".equals(row.currencyCode())
                    || (!hasText(row.cardBillingHint()) && !normalize(row.memo()).replace(" ", "")
                            .matches(".*(카드대금|카드결제대금|카드결제금액).*"))) {
                continue;
            }
            var candidates = cards.stream().filter(card -> !card.items().isEmpty() && matchesSettlementAccount(item, card))
                    .filter(card -> matchesCardPayment(row, card)).toList();
            candidatesByPayment.put(item, candidates);
            candidates.forEach(card -> paymentCounts.merge(card, 1, Integer::sum));
        }
        candidatesByPayment.forEach((item, candidates) -> {
            boolean uniqueMatch = candidates.size() == 1 && paymentCounts.get(candidates.getFirst()) == 1;
            boolean verified = uniqueMatch && (hasText(item.transaction().cardBillingHint())
                    || candidates.getFirst().statement().paidOutDate() != null);
            Mark mark = verified ? Mark.locked("CARD_DUPLICATE")
                    : candidates.isEmpty() ? Mark.review("CARD_PAYMENT_WITHOUT_STATEMENT", DecisionMode.INCLUDE_OR_EXCLUDE)
                    : Mark.review("CARD_DUPLICATE_SUSPECTED", DecisionMode.EXCLUDE_ONLY);
            marks.put(bankRef(item), mark);
        });
    }

    private static boolean matchesCardPayment(BankTransaction row, CardSource card) {
        var statement = card.statement();
        if (hasText(row.cardBillingHint())) {
            return row.cardBillingHint().equals(statement.statementKey());
        }
        if (!sameAmount(row.amountKrw(), statement.billedTotalKrw())) {
            return false;
        }
        if (statement.paidOutDate() != null) {
            return statement.paidOutDate().equals(row.transactionDate());
        }
        YearMonth withdrawalMonth = YearMonth.from(row.transactionDate());
        return statement.billingMonth().equals(withdrawalMonth) || statement.billingMonth().equals(withdrawalMonth.minusMonths(1));
    }

    private static boolean matchesSettlementAccount(BankSource item, CardSource card) {
        String accountHint = card.statement().paymentAccountHint();
        return item.scope().subjectKey().equals(card.scope().subjectKey())
                && (!hasText(accountHint) || item.account().accountKey().equals(accountHint));
    }

    private static void markTransfers(List<BankSource> bank, Map<SourceRef, Mark> marks, Map<String, String> names) {
        var byAmount = new HashMap<Long, List<BankSource>>();
        for (BankSource item : bank) {
            var row = item.transaction();
            if (!marks.containsKey(bankRef(item)) && "KRW".equals(row.currencyCode()) && row.amountKrw() != null
                    && row.amountKrw() > 0 && TRANSFER_TYPES.contains(normalize(row.originalTypeCode()))) {
                byAmount.computeIfAbsent(row.amountKrw(), ignored -> new ArrayList<>()).add(item);
            }
        }
        for (var matches : byAmount.values()) {
            var candidates = new HashMap<BankSource, List<BankSource>>();
            for (BankSource item : matches) {
                candidates.put(item, matches.stream().filter(other -> plausibleTransfer(item, other)).toList());
            }
            for (BankSource item : matches) {
                var ref = bankRef(item);
                var related = candidates.get(item);
                if (related.isEmpty() || marks.containsKey(ref)) {
                    continue;
                }
                var other = related.getFirst();
                if (related.size() == 1 && candidates.get(other).size() == 1 && strongTransfer(item, other, names)) {
                    var mark = new Mark(Classification.EXCLUDED, DecisionMode.RELEASE_TRANSFER, "INTERNAL_TRANSFER",
                            UUID.randomUUID());
                    marks.put(ref, mark);
                    marks.put(bankRef(other), mark);
                } else {
                    marks.put(ref, Mark.review("INTERNAL_TRANSFER_SUSPECTED", DecisionMode.INCLUDE_OR_EXCLUDE));
                }
            }
        }
    }

    private static boolean plausibleTransfer(BankSource first, BankSource second) {
        var left = first.transaction();
        var right = second.transaction();
        if (account(first).equals(account(second)) || left.direction().equals(right.direction())
                || !consistentAccountHint(left, second) || !consistentAccountHint(right, first)) {
            return false;
        }
        if (left.transactionAt() == null || right.transactionAt() == null) {
            return left.transactionDate().equals(right.transactionDate());
        }
        return Duration.between(left.transactionAt(), right.transactionAt()).abs().compareTo(Duration.ofMinutes(5)) <= 0;
    }

    private static boolean strongTransfer(BankSource first, BankSource second, Map<String, String> names) {
        var left = first.transaction();
        var right = second.transaction();
        if (left.transactionAt() == null || right.transactionAt() == null) {
            return false;
        }
        boolean bothMethods = TRANSFER_METHODS.contains(normalize(left.method()))
                && TRANSFER_METHODS.contains(normalize(right.method()));
        boolean leftNamed = mentions(left.memo(), names.get(second.scope().subjectKey()));
        boolean rightNamed = mentions(right.memo(), names.get(first.scope().subjectKey()));
        return hasText(left.counterpartyAccountKey()) || hasText(right.counterpartyAccountKey())
                || (leftNamed && rightNamed) || (bothMethods && (leftNamed || rightNamed))
                || (bothMethods && first.scope().subjectKey().equals(second.scope().subjectKey())
                && Duration.between(left.transactionAt(), right.transactionAt()).abs().compareTo(Duration.ofMinutes(1)) <= 0);
    }

    private static boolean mentions(String memo, String name) {
        return hasText(name) && normalize(memo).contains(normalize(name));
    }

    private static boolean consistentAccountHint(BankTransaction row, BankSource other) {
        return !hasText(row.counterpartyAccountKey()) || row.counterpartyAccountKey().equals(other.account().accountKey());
    }

    private static void markCardAdjustments(List<CardSource> cards, Map<SourceRef, Mark> marks) {
        var originals = new HashMap<CardIdentity, List<SourceRef>>();
        var adjustmentCounts = new HashMap<CardIdentity, Integer>();
        for (CardSource card : cards) {
            for (CardItem row : card.items()) {
                if (!hasText(row.adjustmentType()) || "NORMAL".equals(normalize(row.adjustmentType()))) {
                    originals.computeIfAbsent(cardIdentity(card, row.itemKey()), ignored -> new ArrayList<>())
                            .add(cardRef(card, row));
                } else if (hasText(row.originalItemKey())) {
                    adjustmentCounts.merge(cardIdentity(card, row.originalItemKey()), 1, Integer::sum);
                }
            }
        }
        for (CardSource card : cards) {
            for (CardItem row : card.items()) {
                String type = normalize(row.adjustmentType());
                if (type.isBlank() || "NORMAL".equals(type)) {
                    continue;
                }
                var ref = cardRef(card, row);
                var originalKey = cardIdentity(card, row.originalItemKey());
                var candidate = originals.getOrDefault(originalKey, List.of());
                boolean unambiguousAdjustment = adjustmentCounts.getOrDefault(originalKey, 0) <= 1;
                if (unambiguousAdjustment && CARD_CANCELLATIONS.contains(type) && candidate.size() == 1) {
                    marks.put(ref, Mark.locked("FULL_CANCELLATION"));
                    marks.put(candidate.getFirst(), Mark.locked("FULL_CANCELLATION"));
                } else if (unambiguousAdjustment && PARTIAL_CANCELLATIONS.contains(type)
                        && Boolean.TRUE.equals(row.adjustmentIncludedInAmount())
                        && row.billedAmountKrw() != null && row.billedAmountKrw() >= 0 && candidate.size() <= 1) {
                    if (!candidate.isEmpty()) {
                        marks.putIfAbsent(candidate.getFirst(), Mark.locked("REPLACED_BY_ADJUSTED_AMOUNT"));
                    }
                } else {
                    var mark = Mark.review(candidate.isEmpty() ? "UNLINKED_ADJUSTMENT" : "CARD_ADJUSTMENT",
                            DecisionMode.INCLUDE_OR_EXCLUDE);
                    marks.put(ref, mark);
                    candidate.forEach(original -> marks.putIfAbsent(original, mark));
                }
            }
        }
    }

    private static CardIdentity cardIdentity(CardSource card, String key) {
        return new CardIdentity(card.scope().subjectKey(), card.scope().institutionCode(), card.card().cardKey(), key);
    }

    private static Account account(BankSource item) {
        return new Account(item.scope().subjectKey(), item.scope().institutionCode(), item.account().accountKey());
    }

    static SourceRef bankRef(BankSource item) {
        return new SourceRef(item.scope().subjectKey(), item.scope().institutionCode(), Source.BANK,
                item.account().accountKey(), null, item.transaction().sourceRowKey());
    }

    static SourceRef cardRef(CardSource card, CardItem item) {
        return new SourceRef(card.scope().subjectKey(), card.scope().institutionCode(), Source.CARD,
                card.card().cardKey(), card.statement().statementKey(), item.itemKey());
    }

    private static Mark currencyMark(String currency, Mark mark) {
        return "KRW".equals(currency) || (mark != null && "DATA_CONFLICT".equals(mark.reason()))
                ? mark : Mark.locked("FOREIGN_CURRENCY");
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static boolean sameAmount(Long first, Long second) {
        return first != null && first.equals(second);
    }

    static String normalize(String value) {
        return value == null ? "" : Normalizer.normalize(value, Normalizer.Form.NFKC).strip()
                .replaceAll("(?U)\\s+", " ").toUpperCase(Locale.ROOT);
    }
}
