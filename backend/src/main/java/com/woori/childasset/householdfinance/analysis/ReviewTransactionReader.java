package com.woori.childasset.householdfinance.analysis;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.woori.childasset.householdfinance.analysis.AnalysisDraft.ReviewItem;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.AnalysisFailure;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.FailureCode;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.ReviewTransaction;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.ReviewTransactionPage;
import com.woori.childasset.householdfinance.analysis.TransactionPreprocessor.SourceRef;
import com.woori.childasset.householdfinance.analysis.TransactionPreprocessor.Entry;
import com.woori.childasset.householdfinance.collection.CollectionAccess.Grant;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.Result;

final class ReviewTransactionReader {
    record Detail(SourceRef source, YearMonth attributionMonth, LocalDate date, String label, Long amountKrw) {}
    record Snapshot(Set<Grant> grants, List<Detail> details) {}

    ReviewTransactionPage page(Snapshot snapshot, List<ReviewItem> items, List<String> reasons,
                               UUID cursor, int limit) {
        int start = startIndex(items, cursor);
        int end = start + Math.min(limit, items.size() - start);
        var page = items.subList(start, end);
        var requested = page.stream().map(ReviewItem::source).collect(Collectors.toSet());
        var details = new HashMap<SourceRef, Detail>();
        for (var detail : snapshot.details()) {
            if (requested.contains(detail.source())) {
                details.put(detail.source(), detail);
            }
        }
        var response = page.stream().map(item -> {
            var detail = details.get(item.source());
            if (detail == null) {
                throw new AnalysisFailure(FailureCode.UPSTREAM_UNAVAILABLE);
            }
            return new ReviewTransaction(item.itemId(), item.source().source().name(), detail.attributionMonth(),
                    detail.date(), detail.label(), detail.amountKrw(), reasons);
        }).toList();
        UUID next = end < items.size() ? items.get(end - 1).itemId() : null;
        return new ReviewTransactionPage(response, next);
    }

    private static int startIndex(List<ReviewItem> items, UUID cursor) {
        if (cursor == null) {
            return 0;
        }
        for (int index = 0; index < items.size(); index++) {
            if (items.get(index).itemId().equals(cursor)) {
                return index + 1;
            }
        }
        throw new AnalysisFailure(FailureCode.INVALID_INPUT);
    }

    static Snapshot snapshot(Result collection, List<Entry> entries) {
        var requested = entries.stream().map(Entry::source).collect(Collectors.toSet());
        Map<SourceRef, Detail> details = new HashMap<>();
        for (var bank : collection.bank()) {
            var source = TransactionPreprocessor.bankRef(bank);
            if (requested.contains(source)) {
                var row = bank.transaction();
                details.put(source, new Detail(source, YearMonth.from(row.transactionDate()), row.transactionDate(),
                        row.memo(), krw(row.currencyCode(), row.amountKrw())));
            }
        }
        for (var card : collection.cards()) {
            for (var row : card.items()) {
                var source = TransactionPreprocessor.cardRef(card, row);
                if (requested.contains(source)) {
                    details.put(source, new Detail(source, card.statement().billingMonth(), row.usedOn(), row.merchantName(),
                            krw(row.currencyCode(), row.billedAmountKrw())));
                }
            }
        }
        var grants = collection.quality().stream().map(quality -> quality.scope()).collect(Collectors.toUnmodifiableSet());
        return new Snapshot(grants, List.copyOf(details.values()));
    }

    private static Long krw(String currencyCode, Long amount) {
        return "KRW".equals(currencyCode) ? amount : null;
    }
}
