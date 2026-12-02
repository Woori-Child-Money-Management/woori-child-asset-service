package com.woori.childasset.portfolio.context.persistence;

import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public class RiskPreferenceRepository {

    private final EntityManager entityManager;

    public RiskPreferenceRepository(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    public Optional<RiskPreferenceEntity> findLatest(UUID userId) {
        return entityManager.createQuery("""
                        select profile from RiskPreferenceEntity profile
                        where profile.userId = :userId
                        order by profile.revisionNo desc
                        """, RiskPreferenceEntity.class)
                .setParameter("userId", userId.toString())
                .setMaxResults(1)
                .getResultList().stream().findFirst();
    }

    public boolean lockActiveUser(UUID userId) {
        // The parent row serializes revision allocation, including the first profile.
        return !entityManager.createNativeQuery("""
                        select id from users where id = :id and status = 'ACTIVE' for update
                        """, String.class)
                .setParameter("id", userId.toString())
                .getResultList().isEmpty();
    }

    public void insert(RiskPreferenceEntity profile) {
        entityManager.persist(profile);
        entityManager.flush();
    }
}
