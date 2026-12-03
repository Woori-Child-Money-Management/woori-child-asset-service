package com.woori.childasset.portfolio.product.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Immutable
@Table(name = "deposit_savings_terms")
public class DepositSavingsTermsEntity {

    @Id
    @Column(name = "product_id", nullable = false, columnDefinition = "char(36)")
    private String productId;

    @Column(name = "principal_guaranteed")
    private Boolean principalGuaranteed;

    @Column(name = "deposit_protected")
    private Boolean depositProtected;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "deposit_protection_rule")
    private String depositProtectionRule;

    @Column(name = "interest_calculation_type", length = 30)
    private String interestCalculationType;

    @Column(name = "interest_payment_type", length = 30)
    private String interestPaymentType;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "tax_rule")
    private String taxRule;

    @Column(name = "partial_withdrawal_allowed")
    private Boolean partialWithdrawalAllowed;

    @Column(name = "early_termination_allowed")
    private Boolean earlyTerminationAllowed;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "early_termination_rate_rule")
    private String earlyTerminationRateRule;

    @Column(name = "settlement_days")
    private Integer settlementDays;

    protected DepositSavingsTermsEntity() {
    }

    public String getProductId() {
        return productId;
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

    public String getInterestCalculationType() {
        return interestCalculationType;
    }

    public String getInterestPaymentType() {
        return interestPaymentType;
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

    public String getEarlyTerminationRateRule() {
        return earlyTerminationRateRule;
    }

    public Integer getSettlementDays() {
        return settlementDays;
    }

}
