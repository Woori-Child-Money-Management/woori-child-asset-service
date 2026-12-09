package com.woori.childasset.householdfinance.goal;

import java.util.Optional;
import java.util.UUID;

import com.woori.childasset.portfolio.plan.application.PlanDetail;
import com.woori.childasset.portfolio.plan.persistence.PlanRepository;

/** Projects the same committed plan used by BE3's A07. Call after checking family permissions. */
public final class CommittedGoalPlans {
    private final PlanRepository plans;

    public CommittedGoalPlans(PlanRepository plans) {
        this.plans = plans;
    }

    public Optional<PlanDetail> find(UUID family, UUID goal) {
        return plans.findGoal(goal).filter(input -> input.active() && family.equals(input.familyId()))
                .flatMap(input -> plans.findPlanId(goal))
                .flatMap(plan -> plans.currentRevision(plan).map(revision -> plans.readPlan(goal, plan, revision)));
    }
}
