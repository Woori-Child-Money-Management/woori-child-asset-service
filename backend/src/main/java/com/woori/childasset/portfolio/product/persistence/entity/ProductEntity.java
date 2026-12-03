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
@Table(name = "products")
public class ProductEntity {

    @Id
    @Column(name = "id", nullable = false, columnDefinition = "char(36)")
    private String id;

    @Column(name = "product_code", nullable = false, length = 50)
    private String productCode;

    @Column(name = "name", nullable = false, length = 120)
    private String name;

    @Column(name = "provider_name", nullable = false, length = 100)
    private String providerName;

    @Column(name = "category", nullable = false, length = 24)
    private String category;

    @Column(name = "description", columnDefinition = "text")
    private String description;

    @Column(name = "preferential_terms", columnDefinition = "text")
    private String preferentialTerms;

    @Column(name = "status", nullable = false, length = 16)
    private String status;

    @Column(name = "asset_class", length = 24)
    private String assetClass;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "eligibility_rule")
    private String eligibilityRule;

    @Column(name = "sale_available")
    private Boolean saleAvailable;

    @Column(name = "terms_as_of")
    private LocalDate termsAsOf;

    @Column(name = "source_url", columnDefinition = "text")
    private String sourceUrl;

    @Column(name = "source_verified", nullable = false)
    private Boolean sourceVerified;

    @Column(name = "catalog_version", length = 40)
    private String catalogVersion;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "source_attributes")
    private String sourceAttributes;

    protected ProductEntity() {
    }

    public String getId() {
        return id;
    }

    public String getProductCode() {
        return productCode;
    }

    public String getName() {
        return name;
    }

    public String getProviderName() {
        return providerName;
    }

    public String getCategory() {
        return category;
    }

    public String getDescription() {
        return description;
    }

    public String getPreferentialTerms() {
        return preferentialTerms;
    }

    public String getStatus() {
        return status;
    }

    public String getAssetClass() {
        return assetClass;
    }

    public String getEligibilityRule() {
        return eligibilityRule;
    }

    public Boolean getSaleAvailable() {
        return saleAvailable;
    }

    public LocalDate getTermsAsOf() {
        return termsAsOf;
    }

    public String getSourceUrl() {
        return sourceUrl;
    }

    public Boolean getSourceVerified() {
        return sourceVerified;
    }

    public String getCatalogVersion() {
        return catalogVersion;
    }

    public String getSourceAttributes() {
        return sourceAttributes;
    }
}
