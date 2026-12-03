package com.woori.childasset.portfolio.product.persistence;

import com.woori.childasset.portfolio.product.persistence.entity.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public class ProductCatalogRepository {

    private static final String FILTER = """
            from ProductEntity p
            where p.status = :status
              and (:assetClass is null or p.assetClass = :assetClass)
              and (:paymentMode is null or exists (
                  select 1 from ProductOptionEntity o
                  where o.productId = p.id and o.status = 'ACTIVE' and o.paymentType = :paymentMode
              ))
            """;

    private final EntityManager entityManager;

    public ProductCatalogRepository(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    public List<String> findPageIds(String status, String assetClass, String paymentMode, int offset, int size) {
        return filtered(entityManager.createQuery(
                "select p.id " + FILTER + " order by p.assetClass, p.productCode, p.id", String.class),
                status, assetClass, paymentMode).setFirstResult(offset).setMaxResults(size).getResultList();
    }

    public long count(String status, String assetClass, String paymentMode) {
        return filtered(entityManager.createQuery("select count(p) " + FILTER, Long.class),
                status, assetClass, paymentMode).getSingleResult();
    }

    private <T> TypedQuery<T> filtered(TypedQuery<T> query, String status, String assetClass, String paymentMode) {
        return query.setParameter("status", status)
                .setParameter("assetClass", assetClass)
                .setParameter("paymentMode", paymentMode);
    }

    public ProductEntity findProduct(String id) {
        return entityManager.find(ProductEntity.class, id);
    }

    public List<ProductEntity> findProducts(List<String> ids) {
        return byIds(ProductEntity.class, "id", ids, "");
    }

    public List<ProductOptionEntity> findOptions(List<String> ids) {
        return byIds(ProductOptionEntity.class, "productId", ids, " order by e.optionCode, e.id");
    }

    public List<CashTermsEntity> findCashTerms(List<String> ids) {
        return byIds(CashTermsEntity.class, "productId", ids, "");
    }

    public List<DepositSavingsTermsEntity> findSavingsTerms(List<String> ids) {
        return byIds(DepositSavingsTermsEntity.class, "productId", ids, "");
    }

    public List<FundTermsEntity> findFundTerms(List<String> ids) {
        return byIds(FundTermsEntity.class, "productId", ids, "");
    }

    public List<InsuranceTermsEntity> findInsuranceTerms(List<String> ids) {
        return byIds(InsuranceTermsEntity.class, "productId", ids, "");
    }

    public List<InsuranceRefundQuoteEntity> findRefundQuotes(List<String> optionIds) {
        return byIds(InsuranceRefundQuoteEntity.class, "productOptionId", optionIds,
                " order by e.quoteVersion, e.id");
    }

    public List<InsuranceRefundValueEntity> findRefundValues(List<String> quoteIds) {
        return byIds(InsuranceRefundValueEntity.class, "quoteId", quoteIds,
                " order by e.elapsedMonths, e.payoutType, e.payoutKey, e.scenario, e.id");
    }

    private <T> List<T> byIds(Class<T> type, String field, List<String> ids, String order) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return entityManager.createQuery("select e from " + type.getSimpleName()
                + " e where e." + field + " in :ids" + order, type)
                .setParameter("ids", ids).getResultList();
    }
}
