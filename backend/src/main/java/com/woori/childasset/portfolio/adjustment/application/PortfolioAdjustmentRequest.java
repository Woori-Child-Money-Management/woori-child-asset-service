package com.woori.childasset.portfolio.adjustment.application;

import java.util.List;
import java.util.UUID;

public record PortfolioAdjustmentRequest(UUID runId, UUID sourceCandidateId, long monthlyBudgetKrw,
                                         String mode, Long clientRevision, List<Item> items) {
    public static final int MAX_ITEMS = 5;

    public record Item(UUID productId, String optionCode, long monthlyAmountKrw, int paymentMonths, boolean selected) {}
}
