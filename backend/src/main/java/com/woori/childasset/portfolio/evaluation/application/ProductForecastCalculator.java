package com.woori.childasset.portfolio.evaluation.application;

import com.woori.childasset.portfolio.allocation.application.AssetClass;
import com.woori.childasset.portfolio.product.application.EffectiveProductConditions;
import com.woori.childasset.portfolio.product.application.ProductSnapshot.RefundQuote;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** F06 computes forecasts from the exact conditions evaluated by F04. */
@FunctionalInterface
public interface ProductForecastCalculator {
    Outcome calculate(Input input);

    record Input(UUID optionId, AssetClass assetClass, long monthlyKrw, LocalDate businessDate, LocalDate targetDate,
                 int calculationMonths, EffectiveProductConditions conditions, @Nullable RefundQuote refundQuote) {}

    sealed interface Outcome permits Forecast, Unavailable {}

    record Forecast(long principalKrw, long pessimisticNetKrw, long baseNetKrw, long optimisticNetKrw,
                    @Nullable BigDecimal guaranteedAnnualIrr, LocalDate availableOn,
                    @Nullable Long comparableCostKrw, String calculationVersion) implements Outcome {}

    record Unavailable(String reason) implements Outcome {}
}
