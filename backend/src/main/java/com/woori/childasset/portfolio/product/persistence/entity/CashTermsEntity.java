package com.woori.childasset.portfolio.product.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;

@Entity
@Immutable
@Table(name = "cash_terms")
public class CashTermsEntity {

    @Id
    @Column(name = "product_id", nullable = false, columnDefinition = "char(36)")
    private String productId;

    @Column(name = "min_amount")
    private Long minAmount;

    @Column(name = "max_amount")
    private Long maxAmount;

    @Column(name = "principal_guaranteed")
    private Boolean principalGuaranteed;

    @Column(name = "deposit_protected")
    private Boolean depositProtected;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "deposit_protection_rule")
    private String depositProtectionRule;

    @Column(name = "base_rate", precision = 12, scale = 8)
    private BigDecimal baseRate;

    @Column(name = "max_preferred_rate", precision = 12, scale = 8)
    private BigDecimal maxPreferredRate;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "preferred_rate_condition")
    private String preferredRateCondition;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "balance_rate_tiers")
    private String balanceRateTiers;

    @Column(name = "interest_payment_cycle", length = 20)
    private String interestPaymentCycle;

    @Column(name = "interest_calculation_type", length = 30)
    private String interestCalculationType;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "tax_rule")
    private String taxRule;

    @Column(name = "payment_changeable")
    private Boolean paymentChangeable;

    @Column(name = "payment_suspendable")
    private Boolean paymentSuspendable;

    @Column(name = "additional_payment_allowed")
    private Boolean additionalPaymentAllowed;

    @Column(name = "partial_withdrawal_allowed")
    private Boolean partialWithdrawalAllowed;

    @Column(name = "full_withdrawal_allowed")
    private Boolean fullWithdrawalAllowed;

    @Column(name = "settlement_days")
    private Integer settlementDays;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "withdrawal_rule")
    private String withdrawalRule;

    protected CashTermsEntity() {
    }

    public String getProductId() {
        return productId;
    }

    public Long getMinAmount() {
        return minAmount;
    }

    public Long getMaxAmount() {
        return maxAmount;
    }

    public Boolean getPrincipalGuaranteed() {
        return principalGuaranteed;
    }

    public Boolean getDepositProtected() {
        return depositProtected;
    }

    public String getDepositProtectionRule() {
        return depositProtectionRule;
    }

    public BigDecimal getBaseRate() {
        return baseRate;
    }

    public BigDecimal getMaxPreferredRate() {
        return maxPreferredRate;
    }

    public String getPreferredRateCondition() {
        return preferredRateCondition;
    }

    public String getBalanceRateTiers() {
        return balanceRateTiers;
    }

    public String getInterestPaymentCycle() {
        return interestPaymentCycle;
    }

    public String getInterestCalculationType() {
        return interestCalculationType;
    }

    public String getTaxRule() {
        return taxRule;
    }

    public Boolean getPaymentChangeable() {
        return paymentChangeable;
    }

    public Boolean getPaymentSuspendable() {
        return paymentSuspendable;
    }

    public Boolean getAdditionalPaymentAllowed() {
        return additionalPaymentAllowed;
    }

    public Boolean getPartialWithdrawalAllowed() {
        return partialWithdrawalAllowed;
    }

    public Boolean getFullWithdrawalAllowed() {
        return fullWithdrawalAllowed;
    }

    public Integer getSettlementDays() {
        return settlementDays;
    }

    public String getWithdrawalRule() {
        return withdrawalRule;
    }

}
