INSERT INTO products
(id, product_code, name, provider_name, category, status, asset_class, source_verified, catalog_version, source_attributes)
VALUES
('10000000-0000-4000-8000-000000000001', 'S-001', 'Savings', 'Fixture Bank', 'SAVINGS', 'ACTIVE', 'SAVINGS', true, 'V1', NULL),
('10000000-0000-4000-8000-000000000002', 'I-001', 'Insurance', 'Fixture Bank', 'SAVINGS_INSURANCE', 'ACTIVE', 'INSURANCE', false, 'V1', NULL),
('10000000-0000-4000-8000-000000000003', 'C-001', 'Cash', 'Fixture Bank', 'CASH', 'ACTIVE', 'CASH', false, 'V1',
 '{"max_amount":{"status":"UNLIMITED"},"withdrawal_rule":{"status":"N/A"}}'),
('10000000-0000-4000-8000-000000000004', 'F-001', 'Bond', 'Fixture Bank', 'FUND', 'ACTIVE', 'BOND_FUND', true, 'V1', NULL),
('10000000-0000-4000-8000-000000000005', 'F-002', 'Equity', 'Fixture Bank', 'FUND', 'ACTIVE', 'EQUITY_FUND', true, 'V1', NULL);

INSERT INTO deposit_savings_terms (product_id) VALUES ('10000000-0000-4000-8000-000000000001');
INSERT INTO insurance_terms (product_id) VALUES ('10000000-0000-4000-8000-000000000002');
INSERT INTO cash_terms (product_id, min_amount, payment_changeable)
VALUES ('10000000-0000-4000-8000-000000000003', 0, false);
INSERT INTO fund_terms (product_id, risk_grade)
VALUES ('10000000-0000-4000-8000-000000000004', 5), ('10000000-0000-4000-8000-000000000005', 3);

INSERT INTO product_options
(id, product_id, option_code, eligibility_rules, return_scenario_rules, status, payment_type, term_months)
VALUES
('20000000-0000-4000-8000-000000000001', '10000000-0000-4000-8000-000000000001', 'FIXED-12', '{}', '{}', 'ACTIVE', 'FIXED', 12),
('20000000-0000-4000-8000-000000000002', '10000000-0000-4000-8000-000000000001', 'FIXED-24', '{}', '{}', 'ACTIVE', 'FIXED', 24),
('20000000-0000-4000-8000-000000000003', '10000000-0000-4000-8000-000000000001', 'FLEXIBLE-12', '{}', '{}', 'ACTIVE', 'FLEXIBLE', 12),
('20000000-0000-4000-8000-000000000004', '10000000-0000-4000-8000-000000000002', 'DEMO-ONLY', '{}', '{}', 'INACTIVE', 'MONTHLY', 120),
('20000000-0000-4000-8000-000000000005', '10000000-0000-4000-8000-000000000002', 'REAL-MONTHLY', '{}', '{}', 'ACTIVE', 'MONTHLY', 120);

INSERT INTO insurance_refund_quotes
(id, product_option_id, quote_version, as_of, monthly_premium_krw, insured_age, contract_condition_snapshot,
 premium_schedule, premium_term_months, contract_term_months, contract_start_date, maturity_date,
 condition_hash, data_mode)
VALUES
('30000000-0000-4000-8000-000000000001', '20000000-0000-4000-8000-000000000004', 'DEMO_TEST_V1', '2026-01-01',
 1000, 8, '{"insured_age":8}', '[]', 120, 120, '2026-01-01', '2036-01-01', REPEAT('a', 64), 'DEMO'),
('30000000-0000-4000-8000-000000000002', '20000000-0000-4000-8000-000000000005', 'ACTUAL-V1', '2026-01-01',
 1000, 8, '{}', '[]', 120, 120, '2026-01-01', '2036-01-01', REPEAT('b', 64), 'ACTUAL'),
('30000000-0000-4000-8000-000000000003', '20000000-0000-4000-8000-000000000005', 'DEMO_TEST_V2', '2026-01-01',
 1000, 8, '{}', '[]', 120, 120, '2026-01-01', '2036-01-01', REPEAT('b', 64), 'DEMO');

INSERT INTO insurance_refund_values
(id, quote_id, elapsed_months, refund_date, available_on, payout_type, scenario,
 payout_key, refund_amount_krw, guaranteed, tax_included, fee_included)
VALUES ('40000000-0000-4000-8000-000000000001', '30000000-0000-4000-8000-000000000001', 120,
 '2036-01-01', '2036-01-01', 'MATURITY', 'PESSIMISTIC', 'MATURITY-1', 200, true, false, false);
