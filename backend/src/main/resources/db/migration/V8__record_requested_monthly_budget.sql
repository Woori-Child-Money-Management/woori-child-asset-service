-- NULL identifies reviews created before guardians entered their comparison budget.
ALTER TABLE plan_reviews ADD COLUMN revised_monthly_budget_krw BIGINT NULL
    CHECK (revised_monthly_budget_krw >= 0);
