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
@Table(name = "product_options")
public class ProductOptionEntity {

    @Id
    @Column(name = "id", nullable = false, columnDefinition = "char(36)")
    private String id;

    @Column(name = "product_id", nullable = false, columnDefinition = "char(36)")
    private String productId;

    @Column(name = "option_code", nullable = false, length = 50)
    private String optionCode;

    @Column(name = "min_monthly_krw")
    private Long minMonthlyKrw;

    @Column(name = "max_monthly_krw")
    private Long maxMonthlyKrw;

    @Column(name = "min_term_months")
    private Integer minTermMonths;

    @Column(name = "max_term_months")
    private Integer maxTermMonths;

    @Column(name = "redemption_days")
    private Integer redemptionDays;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "eligibility_rules", nullable = false)
    private String eligibilityRules;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "return_scenario_rules", nullable = false)
    private String returnScenarioRules;

    @Column(name = "status", nullable = false, length = 16)
    private String status;

    @Column(name = "payment_type", length = 16)
    private String paymentType;

    @Column(name = "term_months")
    private Integer termMonths;

    @Column(name = "payment_term_months")
    private Integer paymentTermMonths;

    @Column(name = "min_initial_amount")
    private Long minInitialAmount;

    @Column(name = "min_additional_amount")
    private Long minAdditionalAmount;

    @Column(name = "max_total_krw")
    private Long maxTotalKrw;

    @Column(name = "base_annual_rate", precision = 12, scale = 8)
    private BigDecimal baseAnnualRate;

    @Column(name = "max_preferred_rate", precision = 12, scale = 8)
    private BigDecimal maxPreferredRate;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "preferred_rate_condition")
    private String preferredRateCondition;

    @Column(name = "payment_cycle", length = 20)
    private String paymentCycle;

    @Column(name = "payment_changeable")
    private Boolean paymentChangeable;

    @Column(name = "payment_suspendable")
    private Boolean paymentSuspendable;

    @Column(name = "additional_payment_allowed")
    private Boolean additionalPaymentAllowed;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payment_condition_rules")
    private String paymentConditionRules;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "field_provenance")
    private String fieldProvenance;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "option_condition_overrides")
    private String optionConditionOverrides;

    protected ProductOptionEntity() {
    }

    public String getId() {
        return id;
    }

    public String getProductId() {
        return productId;
    }

    public String getOptionCode() {
        return optionCode;
    }

    public Long getMinMonthlyKrw() {
        return minMonthlyKrw;
    }

    public Long getMaxMonthlyKrw() {
        return maxMonthlyKrw;
    }

    public Integer getMinTermMonths() {
        return minTermMonths;
    }

    public Integer getMaxTermMonths() {
        return maxTermMonths;
    }

    public Integer getRedemptionDays() {
        return redemptionDays;
    }

    public String getEligibilityRules() {
        return eligibilityRules;
    }

    public String getReturnScenarioRules() {
        return returnScenarioRules;
    }

    public String getStatus() {
        return status;
    }

    public String getPaymentType() {
        return paymentType;
    }

    public Integer getTermMonths() {
        return termMonths;
    }

    public Integer getPaymentTermMonths() {
        return paymentTermMonths;
    }

    public Long getMinInitialAmount() {
        return minInitialAmount;
    }

    public Long getMinAdditionalAmount() {
        return minAdditionalAmount;
    }

    public Long getMaxTotalKrw() {
        return maxTotalKrw;
    }

    public BigDecimal getBaseAnnualRate() {
        return baseAnnualRate;
    }

    public BigDecimal getMaxPreferredRate() {
        return maxPreferredRate;
    }

    public String getPreferredRateCondition() {
        return preferredRateCondition;
    }

    public String getPaymentCycle() {
        return paymentCycle;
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

    public String getPaymentConditionRules() {
        return paymentConditionRules;
    }

    public String getFieldProvenance() {
        return fieldProvenance;
    }

    public String getOptionConditionOverrides() {
        return optionConditionOverrides;
    }


}
