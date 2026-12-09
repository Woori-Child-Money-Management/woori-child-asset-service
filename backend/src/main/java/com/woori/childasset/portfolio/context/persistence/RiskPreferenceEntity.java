package com.woori.childasset.portfolio.context.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;

@Entity
@Immutable
@Table(name = "risk_preferences")
public class RiskPreferenceEntity {

    @Id
    @Column(name = "id", columnDefinition = "char(36)", nullable = false)
    private String id;

    @Column(name = "user_id", columnDefinition = "char(36)", nullable = false)
    private String userId;

    @Column(name = "revision_no", nullable = false)
    private int revisionNo;

    @Column(name = "investor_type", length = 24, nullable = false)
    private String investorType;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "preferences", nullable = false)
    private String preferences;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "income_stability_score")
    private Short incomeStabilityScore;

    @Column(name = "preference_type", length = 24)
    private String preferenceType;

    protected RiskPreferenceEntity() {
    }

    public RiskPreferenceEntity(String id, String userId, int revisionNo, String investorType,
                                String preferences, LocalDateTime createdAt, Short incomeStabilityScore,
                                String preferenceType) {
        this.id = id;
        this.userId = userId;
        this.revisionNo = revisionNo;
        this.investorType = investorType;
        this.preferences = preferences;
        this.createdAt = createdAt;
        this.incomeStabilityScore = incomeStabilityScore;
        this.preferenceType = preferenceType;
    }

    public String getId() {
        return id;
    }

    public int getRevisionNo() {
        return revisionNo;
    }

    public String getInvestorType() {
        return investorType;
    }

    public String getPreferenceType() {
        return preferenceType;
    }

    public Short getIncomeStabilityScore() {
        return incomeStabilityScore;
    }

    public String getPreferences() {
        return preferences;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
}
