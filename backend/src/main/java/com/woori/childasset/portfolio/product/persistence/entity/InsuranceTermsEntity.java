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
@Table(name = "insurance_terms")
public class InsuranceTermsEntity {

    @Id
    @Column(name = "product_id", nullable = false, columnDefinition = "char(36)")
    private String productId;

    @Column(name = "insurance_type", length = 32)
    private String insuranceType;

    @Column(name = "currency_code", columnDefinition = "char(3)")
    private String currencyCode;

    @Column(name = "is_variable")
    private Boolean isVariable;

    @Column(name = "payout_type", length = 20)
    private String payoutType;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "eligible_age_range")
    private String eligibleAgeRange;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "contract_eligibility_rule")
    private String contractEligibilityRule;

    @Column(name = "sales_channel", length = 40)
    private String salesChannel;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "maturity_payout_rule")
    private String maturityPayoutRule;

    @Column(name = "deposit_protected")
    private Boolean depositProtected;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "deposit_protection_rule")
    private String depositProtectionRule;

    @Column(name = "minimum_guaranteed_rate", precision = 12, scale = 8)
    private BigDecimal minimumGuaranteedRate;

    @Column(name = "average_declared_rate", precision = 12, scale = 8)
    private BigDecimal averageDeclaredRate;

    @Column(name = "declared_rate", precision = 12, scale = 8)
    private BigDecimal declaredRate;

    @Column(name = "rate_as_of")
    private LocalDate rateAsOf;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "expense_rule")
    private String expenseRule;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "tax_rule")
    private String taxRule;

    @Column(name = "partial_withdrawal_allowed")
    private Boolean partialWithdrawalAllowed;

    @Column(name = "early_termination_allowed")
    private Boolean earlyTerminationAllowed;

    @Column(name = "settlement_days")
    private Integer settlementDays;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "withdrawal_penalty")
    private String withdrawalPenalty;

    protected InsuranceTermsEntity() {
    }

    public String getProductId() {
        return productId;
    }

    public String getInsuranceType() {
        return insuranceType;
    }

    public String getCurrencyCode() {
        return currencyCode;
    }

    public Boolean getIsVariable() {
        return isVariable;
    }

    public String getPayoutType() {
        return payoutType;
    }

    public String getEligibleAgeRange() {
        return eligibleAgeRange;
    }

    public String getContractEligibilityRule() {
        return contractEligibilityRule;
    }

    public String getSalesChannel() {
        return salesChannel;
    }

    public String getMaturityPayoutRule() {
        return maturityPayoutRule;
    }

    public Boolean getDepositProtected() {
        return depositProtected;
    }

    public String getDepositProtectionRule() {
        return depositProtectionRule;
    }

    public BigDecimal getMinimumGuaranteedRate() {
        return minimumGuaranteedRate;
    }

    public BigDecimal getAverageDeclaredRate() {
        return averageDeclaredRate;
    }

    public BigDecimal getDeclaredRate() {
        return declaredRate;
    }

    public LocalDate getRateAsOf() {
        return rateAsOf;
    }

    public String getExpenseRule() {
        return expenseRule;
    }

    public String getTaxRule() {
        return taxRule;
    }

    public Boolean getPartialWithdrawalAllowed() {
        return partialWithdrawalAllowed;
    }

    public Boolean getEarlyTerminationAllowed() {
        return earlyTerminationAllowed;
    }

    public Integer getSettlementDays() {
        return settlementDays;
    }

    public String getWithdrawalPenalty() {
        return withdrawalPenalty;
    }

}
