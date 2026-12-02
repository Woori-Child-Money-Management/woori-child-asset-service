package com.woori.childasset.portfolio.context.persistence;

import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class RecommendationPolicyRepository {

    private final EntityManager entityManager;

    public RecommendationPolicyRepository(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    public Optional<String> findVersionCode(UUID policyVersionId) {
        List<?> versions = entityManager.createNativeQuery("""
                        select version_code from recommendation_policy_versions where id = :id
                        """, String.class)
                .setParameter("id", policyVersionId.toString())
                .getResultList();
        return versions.stream().map(String.class::cast).findFirst();
    }
}
