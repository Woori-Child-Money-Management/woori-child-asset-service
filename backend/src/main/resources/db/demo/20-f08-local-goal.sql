-- Run against the local woori_child_asset schema after the V2 schema is present.
-- This fixture adds an existing goal for F08 (A03/A04) testing.
-- Policy and product catalog data are prepared separately.


SET @f08_guardian = 'c8130800-0e76-4cc9-8be3-000000000001';
SET @f08_family = 'c8130800-0e76-4cc9-8be3-000000000002';
SET @f08_child = 'c8130800-0e76-4cc9-8be3-000000000003';
SET @f08_goal = 'c8130800-0e76-4cc9-8be3-000000000004';
SET @f08_analysis = 'c8130800-0e76-4cc9-8be3-000000000005';
SET @f08_profile = 'c8130800-0e76-4cc9-8be3-000000000006';
SET @f08_scope = SHA2(CONCAT('F08 local mock scope:', @f08_family), 256);
SET @f08_timestamp = '2026-12-03 06:27:27.753451';

INSERT INTO users (id, email, display_name, status, created_at)
SELECT @f08_guardian, 'f08-local-guardian@example.test', 'F08 Mock Guardian', 'ACTIVE', @f08_timestamp
WHERE NOT EXISTS (SELECT 1 FROM users WHERE id = @f08_guardian);

INSERT INTO families (id, created_at)
SELECT @f08_family, @f08_timestamp
WHERE NOT EXISTS (SELECT 1 FROM families WHERE id = @f08_family);

INSERT INTO family_members (family_id, user_id, role, status, joined_at)
SELECT @f08_family, @f08_guardian, 'OWNER', 'ACTIVE', @f08_timestamp
WHERE NOT EXISTS (
    SELECT 1 FROM family_members WHERE family_id = @f08_family AND user_id = @f08_guardian
);

INSERT INTO children (id, family_id, display_name, birth_date, created_at)
SELECT @f08_child, @f08_family, 'F08 Mock Child', '2024-12-02', @f08_timestamp
WHERE NOT EXISTS (SELECT 1 FROM children WHERE id = @f08_child);

INSERT INTO goals (
    id, child_id, title, target_amount_krw, target_date, monthly_budget_krw,
    status, active_child_id, created_at, updated_at
)
SELECT @f08_goal, @f08_child, 'F08 Demo Education', 180000000, '2041-12-03', 1000000,
       'ACTIVE', @f08_child, @f08_timestamp, @f08_timestamp
WHERE NOT EXISTS (SELECT 1 FROM goals WHERE id = @f08_goal);

INSERT INTO finance_analysis_scopes (family_id, scope_key, scope_snapshot, calculation_version, created_at)
SELECT @f08_family, @f08_scope, JSON_OBJECT('fixture', 'F08_LOCAL', 'guardianIds', JSON_ARRAY(@f08_guardian)),
       'F08_LOCAL', @f08_timestamp
WHERE NOT EXISTS (
    SELECT 1 FROM finance_analysis_scopes WHERE family_id = @f08_family AND scope_key = @f08_scope
);

INSERT INTO finance_analyses (
    id, family_id, scope_key, analysis_months, availability_code, status,
    monthly_avg_income_krw, monthly_avg_fixed_expense_krw, monthly_available_krw,
    is_initial_baseline, initial_baseline_family_id, confirmed_by_user_id, confirmed_at
)
SELECT @f08_analysis, @f08_family, @f08_scope, JSON_ARRAY('2026-09', '2026-10', '2026-11'),
       'NORMAL', 'CONFIRMED', 4500000, 3000000, 1500000, TRUE, @f08_family, @f08_guardian, @f08_timestamp
WHERE NOT EXISTS (SELECT 1 FROM finance_analyses WHERE id = @f08_analysis);

INSERT INTO risk_preferences (
    id, user_id, revision_no, investor_type, preferences, created_at, income_stability_score, preference_type
)
SELECT @f08_profile, @f08_guardian, 1, 'BALANCED_RISK', JSON_OBJECT('preferenceAssessment', 'FINAL'),
       @f08_timestamp, 3, 'BALANCED'
WHERE NOT EXISTS (SELECT 1 FROM risk_preferences WHERE id = @f08_profile);
