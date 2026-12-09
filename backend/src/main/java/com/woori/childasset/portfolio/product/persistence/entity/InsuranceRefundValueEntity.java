package com.woori.childasset.portfolio.product.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@Immutable
@Table(name = "insurance_refund_values")
public class InsuranceRefundValueEntity {

    @Id
    @Column(name = "id", nullable = false, columnDefinition = "char(36)")
    private String id;

    @Column(name = "quote_id", nullable = false, columnDefinition = "char(36)")
    private String quoteId;

    @Column(name = "elapsed_months", nullable = false)
    private Integer elapsedMonths;

    @Column(name = "refund_date", nullable = false)
    private LocalDate refundDate;

    @Column(name = "available_on", nullable = false)
    private LocalDate availableOn;

    @Column(name = "payout_type", nullable = false, length = 16)
    private String payoutType;

    @Column(name = "scenario", nullable = false, length = 16)
    private String scenario;

    @Column(name = "payout_key", nullable = false, length = 80)
    private String payoutKey;

    @Column(name = "refund_amount_krw", nullable = false)
    private Long refundAmountKrw;

    @Column(name = "guaranteed", nullable = false)
    private Boolean guaranteed;

    @Column(name = "applied_rate", precision = 12, scale = 8)
    private BigDecimal appliedRate;

    @Column(name = "tax_included", nullable = false)
    private Boolean taxIncluded;

    @Column(name = "fee_included", nullable = false)
    private Boolean feeIncluded;

    @Column(name = "remaining_tax_krw")
    private Long remainingTaxKrw;

    @Column(name = "remaining_fee_krw")
    private Long remainingFeeKrw;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "liquidity_conditions")
    private String liquidityConditions;

    protected InsuranceRefundValueEntity() {
    }

    public String getId() {
        return id;
    }

    public String getQuoteId() {
        return quoteId;
    }

    public Integer getElapsedMonths() {
        return elapsedMonths;
    }

    public LocalDate getRefundDate() {
        return refundDate;
    }

    public LocalDate getAvailableOn() {
        return availableOn;
    }

    public String getPayoutType() {
        return payoutType;
    }

    public String getScenario() {
        return scenario;
    }

    public String getPayoutKey() {
        return payoutKey;
    }

    public Long getRefundAmountKrw() {
        return refundAmountKrw;
    }

    public Boolean getGuaranteed() {
        return guaranteed;
    }

    public BigDecimal getAppliedRate() {
        return appliedRate;
    }

    public Boolean getTaxIncluded() {
        return taxIncluded;
    }

    public Boolean getFeeIncluded() {
        return feeIncluded;
    }

    public Long getRemainingTaxKrw() {
        return remainingTaxKrw;
    }

    public Long getRemainingFeeKrw() {
        return remainingFeeKrw;
    }

    public String getLiquidityConditions() {
        return liquidityConditions;
    }


}
