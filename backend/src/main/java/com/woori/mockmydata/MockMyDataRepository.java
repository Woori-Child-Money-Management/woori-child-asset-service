package com.woori.mockmydata;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import javax.sql.DataSource;

import org.springframework.jdbc.core.DataClassRowMapper;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.woori.childasset.householdfinance.collection.MockMyDataApi.*;

final class MockMyDataRepository {
    private final JdbcClient jdbc;
    private final TransactionTemplate readTransaction;

    MockMyDataRepository(DataSource dataSource) {
        jdbc = JdbcClient.create(dataSource);
        readTransaction = new TransactionTemplate(new JdbcTransactionManager(dataSource));
        readTransaction.setReadOnly(true);
        readTransaction.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
    }

    record Request(String subjectKey, String institutionCode, Set<String> allowedKeys, int offset, int limit,
                   LocalDate from, LocalDate to) {}

    private record Owner(long subjectId, long institutionId) {}

    Page<BankAccount> accounts(Request request) {
        return byOwner(request, "BANK", owner -> page(request,
                "account_key, currency_code, account_num",
                "FROM mock_bank_accounts WHERE subject_id=:subject AND institution_id=:institution "
                        + "AND account_key IN (:keys)",
                "id", params(owner, request), (rs, row) -> new BankAccount(rs.getString("account_key"),
                        rs.getString("currency_code"), rs.getString("account_num")), null));
    }

    Page<BankTransaction> transactions(Request request, String accountKey) {
        return byOwner(request, "BANK", owner -> {
            long account = resourceId(owner, request, accountKey, "mock_bank_accounts", "account_key");
            return page(request, """
                    source_row_key, transaction_number, transaction_date, transaction_at, direction,
                    original_type_code, method, currency_code, amount_krw, balance_after_krw, memo,
                    counterparty_account_key, original_transaction_key, card_billing_hint
                    """, "FROM mock_bank_transactions WHERE account_id=:id AND transaction_date BETWEEN :from AND :to",
                    "transaction_date, id", Map.of("id", account, "from", request.from(), "to", request.to()),
                    new DataClassRowMapper<>(BankTransaction.class),
                    coverage(request, owner, "BANK_TRANSACTIONS", accountKey));
        });
    }

    Page<Card> cards(Request request) {
        return byOwner(request, "CARD", owner -> page(request,
                "card_key, card_num",
                "FROM mock_cards WHERE subject_id=:subject AND institution_id=:institution AND card_key IN (:keys)",
                "id", params(owner, request), (rs, row) -> new Card(rs.getString("card_key"), rs.getString("card_num")), null));
    }

    Page<CardStatement> statements(Request request, String cardKey) {
        return byOwner(request, "CARD", owner -> {
            long card = resourceId(owner, request, cardKey, "mock_cards", "card_key");
            return page(request, "statement_key, billing_month, billed_total_krw, payment_account_hint, paid_out_date",
                    "FROM mock_card_statements WHERE card_id=:id AND billing_month BETWEEN :from AND :to",
                    "billing_month, id", Map.of("id", card, "from", request.from(), "to", request.to()),
                    (rs, row) -> new CardStatement(rs.getString("statement_key"),
                            YearMonth.from(rs.getObject("billing_month", LocalDate.class)),
                            rs.getObject("billed_total_krw", Long.class), rs.getString("payment_account_hint"),
                            rs.getObject("paid_out_date", LocalDate.class)),
                    coverage(request, owner, "CARD_STATEMENTS", cardKey));
        });
    }

    Page<CardItem> items(Request request, String cardKey, String statementKey) {
        return byOwner(request, "CARD", owner -> {
            long card = resourceId(owner, request, cardKey, "mock_cards", "card_key");
            long statement = jdbc.sql("SELECT id FROM mock_card_statements WHERE card_id=:card AND statement_key=:key")
                    .param("card", card).param("key", statementKey).query(Long.class).optional()
                    .orElseThrow(NotFound::new);
            return page(request, """
                    item_key, approval_key, original_item_key, merchant_name, used_on, currency_code,
                    purchase_amount_krw, billed_amount_krw, installment_no, installment_count,
                    adjustment_type, adjustment_included_in_amount
                    """, "FROM mock_card_statement_items WHERE statement_id=:id",
                    "id", Map.of("id", statement), new DataClassRowMapper<>(CardItem.class), null);
        });
    }

    private <T> Page<T> byOwner(Request request, String sector, Function<Owner, Page<T>> query) {
        return readTransaction.execute(ignored -> {
            Owner owner = jdbc.sql("""
                    SELECT s.id AS subject_id, i.id AS institution_id
                    FROM mock_subjects s CROSS JOIN mock_institutions i
                    WHERE s.subject_key=:subject AND i.institution_code=:institution AND i.sector=:sector
                    """).param("subject", request.subjectKey()).param("institution", request.institutionCode())
                    .param("sector", sector).query(new DataClassRowMapper<>(Owner.class)).optional()
                    .orElseThrow(NotFound::new);
            return query.apply(owner);
        });
    }

    private long resourceId(Owner owner, Request request, String key, String table, String column) {
        if (!request.allowedKeys().contains(key)) {
            throw new NotFound();
        }
        return jdbc.sql("SELECT id FROM " + table + " WHERE subject_id=:subject AND institution_id=:institution "
                        + "AND " + column + "=:key")
                .param("subject", owner.subjectId()).param("institution", owner.institutionId()).param("key", key)
                .query(Long.class).optional().orElseThrow(NotFound::new);
    }

    private Map<YearMonth, Coverage> coverage(Request request, Owner owner, String type, String key) {
        var months = new LinkedHashMap<YearMonth, Coverage>();
        for (var month = YearMonth.from(request.from()); !month.isAfter(YearMonth.from(request.to()));
                month = month.plusMonths(1)) {
            months.put(month, Coverage.UNAVAILABLE);
        }
        jdbc.sql("""
                SELECT month_start, coverage_status FROM mock_month_coverage
                WHERE subject_id=:subject AND institution_id=:institution AND resource_type=:type AND resource_key=:key
                  AND month_start BETWEEN :from AND :to
                """).param("subject", owner.subjectId()).param("institution", owner.institutionId())
                .param("type", type).param("key", key).param("from", request.from().withDayOfMonth(1))
                .param("to", request.to()).query((rs, row) -> {
                    LocalDate monthStart = rs.getObject("month_start", LocalDate.class);
                    YearMonth month = YearMonth.from(monthStart);
                    Coverage result = Coverage.valueOf(rs.getString("coverage_status"));
                    if (!monthStart.equals(month.atDay(1))) {
                        throw new IllegalStateException("Invalid coverage month");
                    }
                    if (!request.from().isAfter(monthStart) && !request.to().isBefore(month.atEndOfMonth())) {
                        months.put(month, result);
                    }
                    return month;
                }).list();
        return months;
    }

    private <T> Page<T> page(Request request, String columns, String source, String order, Map<String, ?> params,
                             RowMapper<T> mapper, Map<YearMonth, Coverage> coverage) {
        int total = jdbc.sql("SELECT COUNT(*) " + source).params(params).query(Integer.class).single();
        if (request.offset() > total) {
            throw new IllegalArgumentException("Cursor outside result");
        }
        var queryParams = new HashMap<String, Object>(params);
        queryParams.put("limit", request.limit());
        queryParams.put("offset", request.offset());
        var items = jdbc.sql("SELECT " + columns + " " + source + " ORDER BY " + order
                        + " LIMIT :limit OFFSET :offset")
                .params(queryParams).query(mapper).list();
        int nextOffset = request.offset() + items.size();
        return new Page<>(items, nextOffset < total ? Integer.toString(nextOffset) : null,
                request.offset(), total, coverage);
    }

    private static Map<String, ?> params(Owner owner, Request request) {
        return Map.of("subject", owner.subjectId(), "institution", owner.institutionId(), "keys", request.allowedKeys());
    }

    static final class NotFound extends RuntimeException {}
}
