package com.woori.childasset.planreview.integration;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** 각 담당 모듈이 구현하는 공개 계약. 조회 실패와 사용자 권한 거절을 구분한다. */
public final class ReviewPartners {
    private ReviewPartners() {}

    public interface Access {
        void requireFamily(UUID user, UUID family, boolean manage);

        void requireChild(UUID user, UUID family, UUID child, boolean manage);

        void requirePlanOwner(UUID user, UUID family);
        void requireGoal(UUID user, UUID goal);

        void requireScope(UUID user, UUID family, String scopeKey);

        Set<UUID> currentApprovers(UUID family, UUID child);
    }

    public record Plan(
            UUID childId,
            UUID goalId,
            UUID planId,
            int revisionNo,
            LocalDate goalDate,
            long targetKrw,
            long budgetKrw,
            String financeVersion) {
        public Plan withBudget(long monthlyKrw) {
            return new Plan(childId, goalId, planId, revisionNo, goalDate, targetKrw, monthlyKrw, financeVersion);
        }
    }

    public record Item(
            String itemId,
            long currentKrw,
            long minimumKrw,
            long stepKrw,
            boolean availableAtGoal,
            String condition,
            String assetClass) {}

    public record InitialProfile(
            String investorType, String preferenceType, Map<String, Integer> targetWeightsPercent) {}

    public record Conditions(List<Item> items, int remainingPayments, InitialProfile initialProfile) {}

    public record Projection(long monthlyKrw, long expectedKrw, long shortfallKrw) {}

    public record Compared(
            UUID simulationId,
            Map<String, Long> before,
            Map<String, Long> after,
            Projection current,
            Projection proposed,
            long remainingCutKrw) {}

    public interface Planning {
        /** 활성 목표와 확정 계획을 조회. 여기서 budgetKrw는 선택한 자녀의 기존 확정 월 납입 합계다. 부재와 권한 오류를 구분한다. */
        Plan current(UUID family, UUID child);

        Conditions conditions(Plan plan);

        /** BE3가 상품·합계·만기 조건을 검증한다. 유효 후보 없음은 빈 Optional. */
        java.util.Optional<Compared> compare(Plan plan, Map<String, Long> allocations);

        /** 부모 편집은 직접 입력한 배분의 합계로 예산을 다시 검증한다. 최종 총액은 기존 확정 총액 이하여야 한다. */
        java.util.Optional<Compared> compareEdited(Plan plan, Map<String, Long> allocations);

        /** 동일 DB 트랜잭션 안에서 권한·재무·목표·기준 버전을 잠금 검증하고 새 버전을 저장한다. */
        int apply(UUID family, Plan expected, Compared option, Set<UUID> confirmedGuardians);
    }

    public static <T> T connected(ObjectProvider<T> provider) {
        T partner = provider.getIfAvailable();
        if (partner == null)
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "연동 준비 중");
        return partner;
    }
}
