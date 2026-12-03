package com.woori.childasset.householdfinance.collection;

import java.time.YearMonth;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Predicate;

import org.springframework.web.client.RestClientException;

import com.woori.childasset.householdfinance.collection.MockMyDataApi.Coverage;
import com.woori.childasset.householdfinance.collection.MockMyDataApi.Page;

final class CollectionQualityEvaluator {
    enum Failure { FETCH_FAILED, INVALID_PAGE, INVALID_SOURCE, SOURCE_CONFLICT, INVALID_COVERAGE }

    record Verified<T>(List<T> rows, Map<YearMonth, Coverage> coverage) {}

    static final class CollectionFailure extends RuntimeException {
        final Failure reason;
        final boolean pageComplete;

        CollectionFailure(Failure reason, boolean pageComplete) {
            super(reason.name());
            this.reason = reason;
            this.pageComplete = pageComplete;
        }
    }

    <T> Verified<T> read(Function<String, Page<T>> fetch, Function<T, String> key, Predicate<T> valid,
                         List<YearMonth> months) {
        var cursors = new HashSet<String>();
        var distinct = new LinkedHashMap<String, T>();
        String cursor = null;
        Integer total = null;
        Map<YearMonth, Coverage> coverage = null;
        int offset = 0;
        Failure sourceFailure = null;
        do {
            Page<T> page = fetch(fetch, cursor);
            if (page == null || page.items() == null || !Objects.equals(page.offset(), offset)
                    || page.totalCount() == null || page.totalCount() < offset
                    || page.items().size() > page.totalCount() - offset
                    || (total != null && !total.equals(page.totalCount()))) {
                throw new CollectionFailure(Failure.INVALID_PAGE, false);
            }
            if (total == null) {
                total = page.totalCount();
                coverage = page.coverage();
            }
            if (!months.isEmpty() && (coverage == null || !coverage.keySet().equals(new HashSet<>(months))
                    || coverage.values().stream().anyMatch(Objects::isNull) || !coverage.equals(page.coverage()))) {
                throw new CollectionFailure(Failure.INVALID_COVERAGE, false);
            }
            for (T row : page.items()) {
                String rowKey = row == null ? null : key.apply(row);
                if (rowKey == null || rowKey.isBlank() || !valid.test(row)) {
                    sourceFailure = Failure.INVALID_SOURCE;
                    continue;
                }
                T prior = distinct.putIfAbsent(rowKey, row);
                if (prior != null && !prior.equals(row)) {
                    sourceFailure = Failure.SOURCE_CONFLICT;
                }
            }
            offset += page.items().size();
            cursor = page.nextCursor();
            if ((cursor == null && offset != total)
                    || (cursor != null && (cursor.isBlank() || page.items().isEmpty()
                    || offset >= total || !cursors.add(cursor)))) {
                throw new CollectionFailure(Failure.INVALID_PAGE, false);
            }
        } while (cursor != null);

        if (sourceFailure != null) {
            throw new CollectionFailure(sourceFailure, true);
        }
        return new Verified<>(List.copyOf(distinct.values()), coverage == null ? Map.of() : Map.copyOf(coverage));
    }

    private static <T> Page<T> fetch(Function<String, Page<T>> fetch, String cursor) {
        try {
            return fetch.apply(cursor);
        } catch (RestClientException exception) {
            throw new CollectionFailure(Failure.FETCH_FAILED, false);
        }
    }
}
