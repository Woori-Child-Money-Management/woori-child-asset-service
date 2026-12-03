package com.woori.childasset;

import com.woori.childasset.planreview.integration.ReviewPartners.Plan;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

record PlanReviewTestData(JdbcTemplate db) {
    void guardian(UUID id) {
        db.update("""
                INSERT INTO users(id,email,display_name,status,created_at)
                VALUES(?,?,'Test guardian','ACTIVE',NOW(6))
                """, id.toString(), id + "@example.test");
    }

    void baseline(UUID family, UUID analysis, long available, UUID guardian, UUID... otherGuardians) {
        db.update("INSERT INTO families(id,created_at) VALUES(?,NOW(6))", family.toString());
        familyGuardian(family, guardian);
        for (UUID other : otherGuardians) {
            familyGuardian(family, other);
        }
        db.update("""
                INSERT INTO finance_analysis_scopes(family_id,scope_key,scope_snapshot,calculation_version,created_at)
                VALUES(?,'scope',JSON_OBJECT(),'test',NOW(6))
                """, family.toString());
        db.update("""
                INSERT INTO finance_analyses(id,family_id,scope_key,analysis_months,availability_code,
                    status,monthly_avg_income_krw,monthly_avg_fixed_expense_krw,monthly_available_krw,
                    is_initial_baseline,initial_baseline_family_id,confirmed_by_user_id,confirmed_at)
                VALUES(?,?,'scope',JSON_ARRAY('2025-12'),'AVAILABLE','CONFIRMED',1000000,?,?,
                    TRUE,?,?,'2025-12-31')
                """, analysis.toString(), family.toString(), 1000000 - available, available,
                family.toString(), guardian.toString());
    }

    private void familyGuardian(UUID family, UUID id) {
        guardian(id);
        db.update("""
                INSERT INTO family_members(family_id,user_id,role,status,joined_at)
                VALUES(?,?,'GUARDIAN','ACTIVE',NOW(6))
                """, family.toString(), id.toString());
    }

    void initialPlan(UUID family, Plan plan) {
        db.update("""
                INSERT INTO children(id,family_id,display_name,birth_date,created_at)
                VALUES(?,?,'Test child','2020-01-01',NOW(6))
                """, plan.childId().toString(), family.toString());
        db.update("""
                INSERT INTO goals(id,child_id,title,target_amount_krw,target_date,monthly_budget_krw,
                                  status,created_at,updated_at)
                VALUES(?,?,'Test goal',?,?,?,'ACTIVE',NOW(6),NOW(6))
                """, plan.goalId().toString(), plan.childId().toString(), plan.targetKrw(),
                plan.goalDate(), plan.budgetKrw());
        db.update("INSERT INTO plans(id,goal_id,created_at) VALUES(?,?,NOW(6))",
                plan.planId().toString(), plan.goalId().toString());
        UUID simulation = UUID.randomUUID();
        simulation(simulation, plan, plan.budgetKrw(), "INITIAL", null, null);
        revision(plan, simulation, plan.revisionNo(), plan.budgetKrw(), true);
    }

    void comparison(UUID id, Plan plan, long budget) {
        simulation(id, plan, budget, "REVIEW", plan.planId().toString(), plan.revisionNo());
    }

    private void simulation(UUID id, Plan plan, long budget, String type, String basePlan, Integer baseRevision) {
        db.update("""
                INSERT INTO plan_simulations(id,calculation_type,base_plan_id,base_revision_no,
                    target_amount_krw,target_date,budget_krw,allocated_krw,unallocated_krw,status,
                    can_confirm,violations,allocation_snapshot,created_at)
                VALUES(?,?,?,?,?,?,?,?,0,'COMPLETED',TRUE,JSON_ARRAY(),JSON_OBJECT(),NOW(6))
                """, id.toString(), type, basePlan, baseRevision, plan.targetKrw(), plan.goalDate(), budget, budget);
    }

    void revision(Plan plan, UUID simulation, int number, long budget, boolean current) {
        db.update("""
                INSERT INTO plan_revisions(plan_id,revision_no,simulation_id,is_current,current_plan_key,
                                           monthly_contribution_krw,target_amount_krw,target_date,confirmed_at)
                VALUES(?,?,?,?,?,?,?,?,NOW(6))
                """, plan.planId().toString(), number, simulation.toString(), current,
                current ? plan.planId().toString() : null, budget, plan.targetKrw(), plan.goalDate());
    }
}
