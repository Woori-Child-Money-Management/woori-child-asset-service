-- Local synthetic scenarios derived from the explicitly seeded 09 fixtures.
-- Each quote binds an exact premium, option, age, start date and payment schedule.
SET @demo_quote_date = DATE(CONVERT_TZ(UTC_TIMESTAMP(), '+00:00', '+09:00'));

INSERT INTO product_options (
    id, product_id, option_code, min_monthly_krw, max_monthly_krw, min_term_months, max_term_months,
    eligibility_rules, return_scenario_rules, status, payment_type, term_months, payment_term_months,
    max_total_krw, payment_cycle, field_provenance
)
SELECT amounts.id, o.product_id, CONCAT('DEMO-TEST-M', amounts.premium, '-P60-T120'),
       amounts.premium, amounts.premium, o.min_term_months, o.max_term_months,
       o.eligibility_rules, o.return_scenario_rules, o.status, o.payment_type, o.term_months, o.payment_term_months,
       amounts.premium * o.payment_term_months, o.payment_cycle, o.field_provenance
FROM product_options o
CROSS JOIN (
    SELECT '872868f7-3a4c-5e0a-a44a-f322a6619a0e' AS id, 30000 AS premium
    UNION ALL SELECT 'e2666da8-fb9d-57b0-bfe0-c59eeed0d779', 50000
) amounts
WHERE o.id = 'd2ae3d2b-a1ad-5928-a507-3b52d9cc825d'
ON DUPLICATE KEY UPDATE product_options.id = product_options.id;

INSERT INTO insurance_refund_quotes (
    id, product_option_id, quote_version, as_of, monthly_premium_krw, insured_age,
    contract_condition_snapshot, premium_schedule, premium_term_months, contract_term_months,
    contract_start_date, maturity_date, condition_hash, source_url, data_mode
)
WITH RECURSIVE scenarios AS (
    SELECT o.id, o.min_monthly_krw AS premium, t.insured_age, t.premium_term_months, t.contract_term_months,
           JSON_SET(t.contract_condition_snapshot,
                    '$.productOptionId', o.id, '$.monthlyPremiumKrw', o.min_monthly_krw,
                    '$.contractStartDate', DATE_FORMAT(@demo_quote_date, '%Y-%m-%d'),
                    '$.maturityDate', DATE_FORMAT(DATE_ADD(@demo_quote_date, INTERVAL t.contract_term_months MONTH), '%Y-%m-%d'),
                    '$.paymentTiming', 'MONTHLY_FIRST_NEXT_MONTH') AS conditions
    FROM product_options o
    JOIN insurance_refund_quotes t ON t.product_option_id = CASE
        WHEN o.id IN ('872868f7-3a4c-5e0a-a44a-f322a6619a0e', 'e2666da8-fb9d-57b0-bfe0-c59eeed0d779')
            THEN 'd2ae3d2b-a1ad-5928-a507-3b52d9cc825d'
        ELSE o.id END AND t.quote_version = 'DEMO_TEST_V1' AND t.data_mode = 'DEMO'
    WHERE o.id IN ('d2ae3d2b-a1ad-5928-a507-3b52d9cc825d', 'f4bfefb0-385a-5d98-9a16-5c72c5492be1',
                   '872868f7-3a4c-5e0a-a44a-f322a6619a0e', 'e2666da8-fb9d-57b0-bfe0-c59eeed0d779')
), schedules AS (
    SELECT id, premium, premium_term_months, 0 AS month_no, JSON_ARRAY() AS payments
    FROM scenarios
    UNION ALL
    SELECT id, premium, premium_term_months, month_no + 1,
           JSON_ARRAY_APPEND(payments, '$', JSON_OBJECT('amountKrw', premium, 'dueDate',
               DATE_FORMAT(DATE_ADD(@demo_quote_date, INTERVAL (month_no + 1) MONTH), '%Y-%m-%d')))
    FROM schedules
    WHERE month_no < premium_term_months
)
SELECT UUID(), s.id, 'DEMO_DAILY_V1', @demo_quote_date, s.premium, s.insured_age,
       s.conditions, p.payments, s.premium_term_months, s.contract_term_months, @demo_quote_date,
       DATE_ADD(@demo_quote_date, INTERVAL s.contract_term_months MONTH),
       SHA2(CAST(s.conditions AS CHAR CHARACTER SET utf8mb4), 256), NULL, 'DEMO'
FROM scenarios s
JOIN schedules p ON p.id = s.id AND p.month_no = s.premium_term_months
ON DUPLICATE KEY UPDATE insurance_refund_quotes.id = insurance_refund_quotes.id;

INSERT INTO insurance_refund_values (
    id, quote_id, elapsed_months, refund_date, available_on, payout_type, scenario, payout_key, refund_amount_krw,
    guaranteed, applied_rate, tax_included, fee_included, remaining_tax_krw, remaining_fee_krw, liquidity_conditions
)
SELECT UUID(), q.id, v.elapsed_months, DATE_ADD(q.contract_start_date, INTERVAL v.elapsed_months MONTH),
       DATE_ADD(q.contract_start_date, INTERVAL v.elapsed_months MONTH), v.payout_type, v.scenario, v.payout_key,
       FLOOR(v.refund_amount_krw * q.monthly_premium_krw / t.monthly_premium_krw),
       v.guaranteed, v.applied_rate, v.tax_included, v.fee_included, v.remaining_tax_krw, v.remaining_fee_krw,
       v.liquidity_conditions
FROM insurance_refund_quotes q
JOIN insurance_refund_quotes t ON t.product_option_id = CASE
    WHEN q.product_option_id IN ('872868f7-3a4c-5e0a-a44a-f322a6619a0e', 'e2666da8-fb9d-57b0-bfe0-c59eeed0d779')
        THEN 'd2ae3d2b-a1ad-5928-a507-3b52d9cc825d'
    ELSE q.product_option_id END AND t.quote_version = 'DEMO_TEST_V1' AND t.data_mode = 'DEMO'
JOIN insurance_refund_values v ON v.quote_id = t.id
WHERE q.quote_version = 'DEMO_DAILY_V1' AND q.data_mode = 'DEMO' AND q.as_of = @demo_quote_date
ON DUPLICATE KEY UPDATE insurance_refund_values.id = insurance_refund_values.id;
