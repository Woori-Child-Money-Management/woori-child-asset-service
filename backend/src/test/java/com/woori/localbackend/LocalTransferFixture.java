package com.woori.localbackend;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.woori.childasset.householdfinance.collection.CollectionAccess.Grant;
import com.woori.childasset.householdfinance.collection.CollectionAccess.Sector;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.Availability;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.BankSource;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.Quality;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.Resource;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.Result;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.State;
import com.woori.childasset.householdfinance.collection.MockMyDataApi.BankAccount;
import com.woori.childasset.householdfinance.collection.MockMyDataApi.BankTransaction;

final class LocalTransferFixture {
    static final Grant LEFT = new Grant("transfer-demo-a", "MOCK_BANK", Sector.BANK, Set.of("H04-ACCOUNT-A"));
    static final Grant RIGHT = new Grant("transfer-demo-b", "MOCK_BANK", Sector.BANK, Set.of("H04-ACCOUNT-B"));
    static final Set<Grant> GRANTS = Set.of(LEFT, RIGHT);

    private LocalTransferFixture() {}

    static Result collect(UUID familyId, Clock clock) {
        var lastMonth = YearMonth.now(clock).minusMonths(1);
        var months = List.of(lastMonth.minusMonths(2), lastMonth.minusMonths(1), lastMonth);
        var rows = List.of(
                side(LEFT, RIGHT, "A-OUT", "OUT", 80_000, lastMonth.atDay(12), 0),
                side(RIGHT, LEFT, "A-IN", "IN", 80_000, lastMonth.atDay(12), 2),
                side(LEFT, RIGHT, "B-OUT", "OUT", 90_000, lastMonth.atDay(13), 0),
                side(RIGHT, LEFT, "B-IN", "IN", 90_000, lastMonth.atDay(13), 2));
        var quality = months.stream().flatMap(month -> GRANTS.stream().map(grant -> {
            boolean hasRows = month.equals(lastMonth);
            return new Quality(grant, Resource.BANK_TRANSACTIONS, grant.allowedKeys().iterator().next(), null, month,
                    hasRows ? State.COMPLETE : State.EMPTY, hasRows ? 2 : 0, true, null);
        })).toList();
        return new Result(UUID.randomUUID(), familyId, months.getFirst().atDay(1), lastMonth.atEndOfMonth(),
                quality, rows, List.of(), months, Availability.NORMAL, null);
    }

    private static BankSource side(Grant owner, Grant other, String item, String direction, long amount,
                                   LocalDate date, int minute) {
        String resource = owner.allowedKeys().iterator().next();
        String counterparty = other.allowedKeys().iterator().next();
        var transaction = new BankTransaction(item, item, date, date.atTime(10, minute),
                direction, "TRANSFER", "TRANSFER", "KRW", amount, null, "시연 내부이체", counterparty, null, null);
        return new BankSource(owner, new BankAccount(resource, "KRW"), transaction);
    }
}
