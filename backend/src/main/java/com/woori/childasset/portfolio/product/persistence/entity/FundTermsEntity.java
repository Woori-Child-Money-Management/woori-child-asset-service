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
@Table(name = "fund_terms")
public class FundTermsEntity {

    @Id
    @Column(name = "product_id", nullable = false, columnDefinition = "char(36)")
    private String productId;

    @Column(name = "fund_code", length = 50)
    private String fundCode;

    @Column(name = "fund_type", length = 32)
    private String fundType;

    @Column(name = "fund_class", length = 20)
    private String fundClass;

    @Column(name = "asset_manager", length = 100)
    private String assetManager;

    @Column(name = "inception_date")
    private LocalDate inceptionDate;

    @Column(name = "risk_grade")
    private Short riskGrade;

    @Column(name = "installment_available")
    private Boolean installmentAvailable;

    @Column(name = "return_1y", precision = 12, scale = 8)
    private BigDecimal return1y;

    @Column(name = "return_3y", precision = 12, scale = 8)
    private BigDecimal return3y;

    @Column(name = "return_5y", precision = 12, scale = 8)
    private BigDecimal return5y;

    @Column(name = "return_as_of")
    private LocalDate returnAsOf;

    @Column(name = "annual_management_fee", precision = 12, scale = 8)
    private BigDecimal annualManagementFee;

    @Column(name = "total_expense_ratio", precision = 12, scale = 8)
    private BigDecimal totalExpenseRatio;

    @Column(name = "synthetic_expense_ratio", precision = 12, scale = 8)
    private BigDecimal syntheticExpenseRatio;

    @Column(name = "front_end_fee", precision = 12, scale = 8)
    private BigDecimal frontEndFee;

    @Column(name = "back_end_fee", precision = 12, scale = 8)
    private BigDecimal backEndFee;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "redemption_fee_rule")
    private String redemptionFeeRule;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "tax_rule")
    private String taxRule;

    @Column(name = "partial_redemption_allowed")
    private Boolean partialRedemptionAllowed;

    @Column(name = "full_redemption_allowed")
    private Boolean fullRedemptionAllowed;

    @Column(name = "settlement_days")
    private Integer settlementDays;

    @Column(name = "settlement_days_after_cutoff")
    private Integer settlementDaysAfterCutoff;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "redemption_restriction")
    private String redemptionRestriction;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "historical_returns")
    private String historicalReturns;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "fund_attributes")
    private String fundAttributes;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "return_assumptions")
    private String returnAssumptions;

    protected FundTermsEntity() {
    }

    public String getProductId() {
        return productId;
    }

    public String getFundCode() {
        return fundCode;
    }

    public String getFundType() {
        return fundType;
    }

    public String getFundClass() {
        return fundClass;
    }

    public String getAssetManager() {
        return assetManager;
    }

    public LocalDate getInceptionDate() {
        return inceptionDate;
    }

    public Short getRiskGrade() {
        return riskGrade;
    }

    public Boolean getInstallmentAvailable() {
        return installmentAvailable;
    }

    public BigDecimal getReturn1y() {
        return return1y;
    }

    public BigDecimal getReturn3y() {
        return return3y;
    }

    public BigDecimal getReturn5y() {
        return return5y;
    }

    public LocalDate getReturnAsOf() {
        return returnAsOf;
    }

    public BigDecimal getAnnualManagementFee() {
        return annualManagementFee;
    }

    public BigDecimal getTotalExpenseRatio() {
        return totalExpenseRatio;
    }

    public BigDecimal getSyntheticExpenseRatio() {
        return syntheticExpenseRatio;
    }

    public BigDecimal getFrontEndFee() {
        return frontEndFee;
    }

    public BigDecimal getBackEndFee() {
        return backEndFee;
    }

    public String getRedemptionFeeRule() {
        return redemptionFeeRule;
    }

    public String getTaxRule() {
        return taxRule;
    }

    public Boolean getPartialRedemptionAllowed() {
        return partialRedemptionAllowed;
    }

    public Boolean getFullRedemptionAllowed() {
        return fullRedemptionAllowed;
    }

    public Integer getSettlementDays() {
        return settlementDays;
    }

    public Integer getSettlementDaysAfterCutoff() {
        return settlementDaysAfterCutoff;
    }

    public String getRedemptionRestriction() {
        return redemptionRestriction;
    }

    public String getHistoricalReturns() {
        return historicalReturns;
    }

    public String getFundAttributes() {
        return fundAttributes;
    }

    public String getReturnAssumptions() {
        return returnAssumptions;
    }

}
