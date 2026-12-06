package com.woori.childasset.householdfinance.collection;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonProperty;

public final class MockMyDataApi {
    private MockMyDataApi() {}

    public record Page<T>(List<T> items, String nextCursor, Integer offset, Integer totalCount,
                          Map<YearMonth, Coverage> coverage) {}

    public enum Coverage { AVAILABLE, UNAVAILABLE }

    public record BankAccount(String accountKey, String currencyCode, @JsonProperty("account_num") String accountNumber) {
        public BankAccount(String accountKey, String currencyCode) {
            this(accountKey, currencyCode, null);
        }
    }

    public record BankTransaction(String sourceRowKey, String transactionNumber, LocalDate transactionDate,
                                  LocalDateTime transactionAt, String direction, String originalTypeCode,
                                  String method, String currencyCode, Long amountKrw, Long balanceAfterKrw,
                                  String memo, String counterpartyAccountKey, String originalTransactionKey,
                                  String cardBillingHint) {}

    public record Card(String cardKey, @JsonProperty("card_num") String cardNumber) {
        public Card(String cardKey) {
            this(cardKey, null);
        }
    }

    public record CardStatement(String statementKey, YearMonth billingMonth, Long billedTotalKrw,
                                String paymentAccountHint, @JsonProperty("paid_out_date") LocalDate paidOutDate) {}

    public record CardItem(String itemKey, String approvalKey, String originalItemKey, String merchantName,
                           LocalDate usedOn, String currencyCode, Long purchaseAmountKrw, Long billedAmountKrw,
                           Integer installmentNo, Integer installmentCount, String adjustmentType,
                           Boolean adjustmentIncludedInAmount) {}
}
