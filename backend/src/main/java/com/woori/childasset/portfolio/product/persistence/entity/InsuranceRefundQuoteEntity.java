package com.woori.childasset.portfolio.product.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDate;

@Entity
@Immutable
@Table(name = "insurance_refund_quotes")
public class InsuranceRefundQuoteEntity {

    @Id
    @Column(name = "id", nullable = false, columnDefinition = "char(36)")
    private String id;

    @Column(name = "product_option_id", nullable = false, columnDefinition = "char(36)")
    private String productOptionId;

    @Column(name = "quote_version", nullable = false, length = 40)
    private String quoteVersion;

    @Column(name = "as_of", nullable = false)
    private LocalDate asOf;

    @Column(name = "monthly_premium_krw", nullable = false)
    private Long monthlyPremiumKrw;

    @Column(name = "insured_age", nullable = false)
    private Short insuredAge;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "contract_condition_snapshot", nullable = false)
    private String contractConditionSnapshot;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "premium_schedule", nullable = false)
    private String premiumSchedule;

    @Column(name = "premium_term_months", nullable = false)
    private Integer premiumTermMonths;

    @Column(name = "contract_term_months", nullable = false)
    private Integer contractTermMonths;

    @Column(name = "contract_start_date", nullable = false)
    private LocalDate contractStartDate;

    @Column(name = "maturity_date", nullable = false)
    private LocalDate maturityDate;

    @Column(name = "condition_hash", nullable = false, columnDefinition = "char(64)")
    private String conditionHash;

    @Column(name = "source_url", columnDefinition = "text")
    private String sourceUrl;

    @Column(name = "data_mode", nullable = false, length = 12)
    private String dataMode;

    protected InsuranceRefundQuoteEntity() {
    }

    public String getId() {
        return id;
    }

    public String getProductOptionId() {
        return productOptionId;
    }

    public String getQuoteVersion() {
        return quoteVersion;
    }

    public LocalDate getAsOf() {
        return asOf;
    }

    public Long getMonthlyPremiumKrw() {
        return monthlyPremiumKrw;
    }

    public Short getInsuredAge() {
        return insuredAge;
    }

    public String getContractConditionSnapshot() {
        return contractConditionSnapshot;
    }

    public String getPremiumSchedule() {
        return premiumSchedule;
    }

    public Integer getPremiumTermMonths() {
        return premiumTermMonths;
    }

    public Integer getContractTermMonths() {
        return contractTermMonths;
    }

    public LocalDate getContractStartDate() {
        return contractStartDate;
    }

    public LocalDate getMaturityDate() {
        return maturityDate;
    }

    public String getConditionHash() {
        return conditionHash;
    }

    public String getSourceUrl() {
        return sourceUrl;
    }

    public String getDataMode() {
        return dataMode;
    }


}
