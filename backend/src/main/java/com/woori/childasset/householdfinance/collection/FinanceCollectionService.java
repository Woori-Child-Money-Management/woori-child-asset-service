package com.woori.childasset.householdfinance.collection;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;

import com.woori.childasset.householdfinance.collection.CollectionAccess.Grant;
import com.woori.childasset.householdfinance.collection.CollectionAccess.Sector;
import com.woori.childasset.householdfinance.collection.CollectionQualityEvaluator.CollectionFailure;
import com.woori.childasset.householdfinance.collection.CollectionQualityEvaluator.Failure;
import com.woori.childasset.householdfinance.collection.MockMyDataApi.*;

public final class FinanceCollectionService {
    public enum State { COMPLETE, EMPTY, NO_CARDS, NO_ACCOUNTS, OUT_OF_SCOPE, UNAVAILABLE, FAILED }
    public enum Resource { BANK_ACCOUNTS, BANK_TRANSACTIONS, CARDS, CARD_STATEMENTS, CARD_STATEMENT_ITEMS }
    public enum Availability { NORMAL, LIMITED, UNAVAILABLE }
    public enum Reason { NO_CONSENT, FETCH_FAILED, INCOMPLETE_DATA, INSUFFICIENT_PERIOD }

    public record Quality(Grant scope, Resource resource, String resourceKey, String statementKey,
                          YearMonth month, State state, Integer sourceCount, boolean pageComplete, String failure) {}
    public record BankSource(Grant scope, BankAccount account, BankTransaction transaction) {}
    public record CardSource(Grant scope, Card card, CardStatement statement, List<CardItem> items) {}
    public record Result(UUID runId, UUID familyId, LocalDate from, LocalDate to, List<Quality> quality,
                         List<BankSource> bank, List<CardSource> cards, List<YearMonth> commonMonths,
                         Availability availability, Reason reason) {}

    private final CollectionAccess access;
    private final MockMyDataClient client;
    private final Clock clock;
    private final CollectionQualityEvaluator evaluator = new CollectionQualityEvaluator();

    public FinanceCollectionService(CollectionAccess access, MockMyDataClient client, Clock clock) {
        this.access = access;
        this.client = client;
        this.clock = clock;
    }

    public Result collect(UUID actorId, UUID familyId) {
        var run = new Run(YearMonth.now(clock));
        var grants = new LinkedHashMap<Grant, Set<String>>();
        for (Grant grant : access.authorizedGrants(actorId, familyId, run.from, run.to)) {
            var scope = new Grant(grant.subjectKey(), grant.institutionCode(), grant.sector(), Set.of());
            grants.computeIfAbsent(scope, ignored -> new HashSet<>()).addAll(grant.allowedKeys());
        }
        grants.forEach((scope, keys) -> {
            var grant = new Grant(scope.subjectKey(), scope.institutionCode(), scope.sector(), keys);
            if (grant.sector() == Sector.BANK) {
                run.collectBank(grant);
            } else {
                run.collectCards(grant);
            }
        });
        return run.finish(familyId, grants.isEmpty());
    }

    private final class Run {
        private final List<YearMonth> months;
        private final LocalDate from;
        private final LocalDate to;
        private final List<Quality> quality = new ArrayList<>();
        private final List<BankSource> bank = new ArrayList<>();
        private final List<CardSource> cards = new ArrayList<>();

        private Run(YearMonth currentMonth) {
            months = List.of(currentMonth.minusMonths(3), currentMonth.minusMonths(2), currentMonth.minusMonths(1));
            from = months.getFirst().atDay(1);
            to = months.getLast().atEndOfMonth();
        }

        private void collectBank(Grant grant) {
            for (BankAccount account : list(grant, Resource.BANK_ACCOUNTS, State.NO_ACCOUNTS,
                    cursor -> client.accounts(grant, cursor), BankAccount::accountKey,
                    row -> hasText(row.currencyCode()))) {
                String key = account.accountKey();
                try {
                    var data = evaluator.read(cursor -> client.transactions(grant, key, from, to, cursor),
                            BankTransaction::sourceRowKey, row -> row.transactionDate() != null
                                    && !row.transactionDate().isBefore(from) && !row.transactionDate().isAfter(to)
                                    && ("IN".equals(row.direction()) || "OUT".equals(row.direction()))
                                    && hasText(row.originalTypeCode()) && validAmount(row.currencyCode(), row.amountKrw()),
                            months);
                    for (YearMonth month : months) {
                        var rows = data.rows().stream().filter(row -> YearMonth.from(row.transactionDate()).equals(month))
                                .toList();
                        if (markCoverage(grant, Resource.BANK_TRANSACTIONS, key, month, data.coverage().get(month),
                                rows.size())) {
                            rows.forEach(row -> bank.add(new BankSource(grant, account, row)));
                        }
                    }
                } catch (CollectionFailure failure) {
                    failMonths(grant, Resource.BANK_TRANSACTIONS, key, failure);
                }
            }
        }

        private void collectCards(Grant grant) {
            for (Card card : list(grant, Resource.CARDS, State.NO_CARDS,
                    cursor -> client.cards(grant, cursor), Card::cardKey, row -> true)) {
                String key = card.cardKey();
                try {
                    var data = evaluator.read(cursor -> client.statements(grant, key, from, to, cursor),
                            CardStatement::statementKey, row -> row.billingMonth() != null
                                    && months.contains(row.billingMonth()), months);
                    for (YearMonth month : months) {
                        var rows = data.rows().stream().filter(row -> row.billingMonth().equals(month)).toList();
                        if (markCoverage(grant, Resource.CARD_STATEMENTS, key, month, data.coverage().get(month),
                                rows.size())) {
                            rows.forEach(statement -> collectItems(grant, card, statement));
                        }
                    }
                } catch (CollectionFailure failure) {
                    failMonths(grant, Resource.CARD_STATEMENTS, key, failure);
                }
            }
        }

        private void collectItems(Grant grant, Card card, CardStatement statement) {
            try {
                var data = evaluator.read(cursor -> client.items(grant, card.cardKey(), statement.statementKey(), cursor),
                        CardItem::itemKey, row -> validAmount(row.currencyCode(), row.billedAmountKrw()), List.of());
                quality.add(new Quality(grant, Resource.CARD_STATEMENT_ITEMS, card.cardKey(), statement.statementKey(),
                        statement.billingMonth(), state(data.rows().size()), data.rows().size(), true, null));
                cards.add(new CardSource(grant, card, statement, data.rows()));
            } catch (CollectionFailure failure) {
                fail(grant, Resource.CARD_STATEMENT_ITEMS, card.cardKey(), statement.statementKey(),
                        statement.billingMonth(), failure);
            }
        }

        private <T> List<T> list(Grant grant, Resource resource, State emptyState, Function<String, Page<T>> fetch,
                                 Function<T, String> key, Predicate<T> valid) {
            if (grant.allowedKeys().isEmpty()) {
                quality.add(new Quality(grant, resource, null, null, null, State.OUT_OF_SCOPE, null, false, null));
                return List.of();
            }
            try {
                var rows = evaluator.read(fetch, key, row -> grant.allowedKeys().contains(key.apply(row))
                        && valid.test(row), List.of()).rows();
                quality.add(new Quality(grant, resource, null, null, null,
                        rows.isEmpty() ? emptyState : State.COMPLETE, rows.size(), true, null));
                return rows;
            } catch (CollectionFailure failure) {
                fail(grant, resource, null, null, null, failure);
                return List.of();
            }
        }

        private boolean markCoverage(Grant grant, Resource resource, String key, YearMonth month, Coverage coverage,
                                     int rows) {
            boolean available = coverage == Coverage.AVAILABLE;
            quality.add(new Quality(grant, resource, key, null, month, available ? state(rows) : State.UNAVAILABLE,
                    available ? rows : null, true, null));
            return available;
        }

        private void failMonths(Grant grant, Resource resource, String key, CollectionFailure failure) {
            months.forEach(month -> fail(grant, resource, key, null, month, failure));
        }

        private void fail(Grant grant, Resource resource, String key, String statement, YearMonth month,
                          CollectionFailure failure) {
            quality.add(new Quality(grant, resource, key, statement, month, State.FAILED, null, failure.pageComplete,
                    failure.reason.name()));
        }

        private Result finish(UUID family, boolean noConsent) {
            Set<YearMonth> common = new LinkedHashSet<>();
            Reason reason = null;
            if (noConsent) {
                reason = Reason.NO_CONSENT;
            } else if (quality.stream().anyMatch(row -> Failure.FETCH_FAILED.name().equals(row.failure()))) {
                reason = Reason.FETCH_FAILED;
            } else if (quality.stream().anyMatch(row -> row.state() == State.FAILED)) {
                reason = Reason.INCOMPLETE_DATA;
            } else {
                var monthly = quality.stream().filter(row -> row.month() != null).toList();
                if (!monthly.isEmpty()) {
                    common.addAll(months);
                    monthly.stream().filter(row -> row.state() == State.UNAVAILABLE)
                            .map(Quality::month).forEach(common::remove);
                }
                if (common.size() < 2) {
                    reason = Reason.INSUFFICIENT_PERIOD;
                }
            }
            Availability availability = reason != null ? Availability.UNAVAILABLE
                    : common.size() == 3 ? Availability.NORMAL : Availability.LIMITED;
            return new Result(UUID.randomUUID(), family, from, to, List.copyOf(quality), List.copyOf(bank),
                    List.copyOf(cards), List.copyOf(common), availability, reason);
        }
    }

    private static State state(int rows) {
        return rows == 0 ? State.EMPTY : State.COMPLETE;
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static boolean validAmount(String currency, Long amount) {
        return hasText(currency) && (!"KRW".equals(currency) || amount != null);
    }
}
