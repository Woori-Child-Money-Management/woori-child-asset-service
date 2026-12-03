-- Run on the selected demonstration service database after 07, 08 and 09.
-- This is a manual data setup, not a Flyway migration.
SET NAMES utf8mb4;

SET @demo_policy_id = 'c93dcb45-f74e-4d89-8b1a-d9e5d6a405ed';
SET @demo_policy_version = 'f08-demo-v5.2-v1';
-- Based on backend/src/test/resources/policy/f03-v5.2-test.json.
SET @demo_policy_json = '{
  "assetAllocation": {
    "weights": {
      "CONSERVATIVE": {
        "STABILITY_FIRST": {"CASH":20,"SAVINGS":80,"BOND_FUND":0,"EQUITY_FUND":0,"INSURANCE":0},
        "FLEXIBILITY_FIRST": {"CASH":20,"SAVINGS":80,"BOND_FUND":0,"EQUITY_FUND":0,"INSURANCE":0},
        "RETURN_FIRST": {"CASH":20,"SAVINGS":80,"BOND_FUND":0,"EQUITY_FUND":0,"INSURANCE":0},
        "LIQUIDITY_FIRST": {"CASH":35,"SAVINGS":65,"BOND_FUND":0,"EQUITY_FUND":0,"INSURANCE":0},
        "BALANCED": {"CASH":20,"SAVINGS":80,"BOND_FUND":0,"EQUITY_FUND":0,"INSURANCE":0}
      },
      "MODERATE_CONSERVATIVE": {
        "STABILITY_FIRST": {"CASH":20,"SAVINGS":75,"BOND_FUND":5,"EQUITY_FUND":0,"INSURANCE":0},
        "FLEXIBILITY_FIRST": {"CASH":20,"SAVINGS":65,"BOND_FUND":15,"EQUITY_FUND":0,"INSURANCE":0},
        "RETURN_FIRST": {"CASH":20,"SAVINGS":60,"BOND_FUND":15,"EQUITY_FUND":0,"INSURANCE":5},
        "LIQUIDITY_FIRST": {"CASH":35,"SAVINGS":50,"BOND_FUND":15,"EQUITY_FUND":0,"INSURANCE":0},
        "BALANCED": {"CASH":20,"SAVINGS":60,"BOND_FUND":15,"EQUITY_FUND":0,"INSURANCE":5}
      },
      "BALANCED_RISK": {
        "STABILITY_FIRST": {"CASH":20,"SAVINGS":55,"BOND_FUND":20,"EQUITY_FUND":5,"INSURANCE":0},
        "FLEXIBILITY_FIRST": {"CASH":20,"SAVINGS":45,"BOND_FUND":20,"EQUITY_FUND":15,"INSURANCE":0},
        "RETURN_FIRST": {"CASH":20,"SAVINGS":35,"BOND_FUND":20,"EQUITY_FUND":15,"INSURANCE":10},
        "LIQUIDITY_FIRST": {"CASH":35,"SAVINGS":30,"BOND_FUND":20,"EQUITY_FUND":15,"INSURANCE":0},
        "BALANCED": {"CASH":20,"SAVINGS":35,"BOND_FUND":20,"EQUITY_FUND":15,"INSURANCE":10}
      },
      "GROWTH": {
        "STABILITY_FIRST": {"CASH":15,"SAVINGS":40,"BOND_FUND":25,"EQUITY_FUND":20,"INSURANCE":0},
        "FLEXIBILITY_FIRST": {"CASH":15,"SAVINGS":30,"BOND_FUND":25,"EQUITY_FUND":30,"INSURANCE":0},
        "RETURN_FIRST": {"CASH":15,"SAVINGS":20,"BOND_FUND":25,"EQUITY_FUND":30,"INSURANCE":10},
        "LIQUIDITY_FIRST": {"CASH":30,"SAVINGS":15,"BOND_FUND":25,"EQUITY_FUND":30,"INSURANCE":0},
        "BALANCED": {"CASH":15,"SAVINGS":20,"BOND_FUND":25,"EQUITY_FUND":30,"INSURANCE":10}
      },
      "AGGRESSIVE": {
        "STABILITY_FIRST": {"CASH":10,"SAVINGS":30,"BOND_FUND":20,"EQUITY_FUND":40,"INSURANCE":0},
        "FLEXIBILITY_FIRST": {"CASH":10,"SAVINGS":20,"BOND_FUND":20,"EQUITY_FUND":50,"INSURANCE":0},
        "RETURN_FIRST": {"CASH":10,"SAVINGS":5,"BOND_FUND":20,"EQUITY_FUND":60,"INSURANCE":5},
        "LIQUIDITY_FIRST": {"CASH":25,"SAVINGS":5,"BOND_FUND":20,"EQUITY_FUND":50,"INSURANCE":0},
        "BALANCED": {"CASH":10,"SAVINGS":15,"BOND_FUND":20,"EQUITY_FUND":50,"INSURANCE":5}
      }
    },
    "investorCaps": {
      "CONSERVATIVE": {"investmentPercent":0,"equityPercent":0,"insurancePercent":0,"combinedPercent":0},
      "MODERATE_CONSERVATIVE": {"investmentPercent":20,"equityPercent":0,"insurancePercent":5,"combinedPercent":20},
      "BALANCED_RISK": {"investmentPercent":45,"equityPercent":25,"insurancePercent":10,"combinedPercent":45},
      "GROWTH": {"investmentPercent":65,"equityPercent":45,"insurancePercent":10,"combinedPercent":65},
      "AGGRESSIVE": {"investmentPercent":85,"equityPercent":70,"insurancePercent":5,"combinedPercent":85}
    },
    "periodCaps": [
      {"throughMonths":36,"investmentPercent":0,"equityPercent":0,"insurancePercent":0,"combinedPercent":0},
      {"throughMonths":59,"investmentPercent":20,"equityPercent":10,"insurancePercent":0,"combinedPercent":20},
      {"throughMonths":119,"investmentPercent":50,"equityPercent":30,"insurancePercent":0,"combinedPercent":50}
    ]
  }
}';
SET @demo_policy_hash = SHA2(@demo_policy_json, 256);
SET @d01_rate_tiers = JSON_ARRAY(JSON_OBJECT('annualRate', 0.001));
SET @d01_original_tiers = JSON_OBJECT('raw', '전액 0.10%', 'status', 'KNOWN');

START TRANSACTION;

-- Serialize repeated runs of this script on the same catalog.
SELECT id
FROM products
WHERE product_code = 'P010002352' AND catalog_version = 'catalog-20261201'
FOR UPDATE;

SET @demo_setup_ready = (
    SELECT COUNT(*) = 1
    FROM products p
    JOIN cash_terms c ON c.product_id = p.id
    JOIN product_options o ON o.product_id = p.id AND o.option_code = 'D01-OPEN'
      AND o.id = '36d705c8-64ce-5d62-bba0-c53a7c8cdec1'
    WHERE p.product_code = 'P010002352' AND p.catalog_version = 'catalog-20261201'
      AND c.base_rate = 0.001 AND o.base_annual_rate = 0.001
      AND JSON_EXTRACT(p.source_attributes, '$.balance_rate_tiers') = CAST(@d01_original_tiers AS JSON)
      AND (c.balance_rate_tiers = CAST(@d01_original_tiers AS JSON)
          OR c.balance_rate_tiers = CAST(@d01_rate_tiers AS JSON))
) AND (
    SELECT COUNT(*) = 2
    FROM products p
    JOIN fund_terms f ON f.product_id = p.id
    JOIN product_options o ON o.product_id = p.id
      AND o.option_code = CASE p.product_code WHEN 'BB040' THEN 'F01-OPEN' ELSE 'F09-OPEN' END
      AND o.id = CASE p.product_code WHEN 'BB040' THEN '249de143-1960-56b6-a630-46939b4c21f0'
          ELSE '085a8fdb-653d-5cb6-9a7a-de7190c9058e' END
    WHERE p.product_code IN ('BB040', 'CB334') AND p.catalog_version = 'catalog-20261201'
      AND JSON_UNQUOTE(JSON_EXTRACT(p.source_attributes, '$.risk_grade.status')) = 'KNOWN'
      AND JSON_UNQUOTE(JSON_EXTRACT(o.field_provenance, '$.risk_grade.status')) = 'KNOWN'
      AND JSON_UNQUOTE(JSON_EXTRACT(p.source_attributes, '$.risk_grade.raw'))
          = CASE p.product_code WHEN 'BB040' THEN '6' ELSE '1' END
      AND JSON_UNQUOTE(JSON_EXTRACT(o.field_provenance, '$.risk_grade.raw'))
          = JSON_UNQUOTE(JSON_EXTRACT(p.source_attributes, '$.risk_grade.raw'))
      AND (f.risk_grade IS NULL OR f.risk_grade
          = CAST(JSON_UNQUOTE(JSON_EXTRACT(p.source_attributes, '$.risk_grade.raw')) AS UNSIGNED))
      AND JSON_UNQUOTE(JSON_EXTRACT(f.redemption_fee_rule, '$.status')) = 'KNOWN'
      AND JSON_UNQUOTE(JSON_EXTRACT(f.redemption_fee_rule, '$.raw')) = '없음'
      AND (JSON_CONTAINS_PATH(f.redemption_fee_rule, 'one', '$.penalty') = 0
          OR JSON_EXTRACT(f.redemption_fee_rule, '$.penalty') = CAST('false' AS JSON))
) AND (
    SELECT COUNT(*) = 2
    FROM products p
    JOIN product_options o ON o.product_id = p.id
      AND o.option_code = 'DEMO-TEST-M100000-P60-T120'
    JOIN insurance_refund_quotes q ON q.product_option_id = o.id
    WHERE p.product_code IN ('LOCAL-I01', 'LOCAL-I02')
      AND p.catalog_version = 'catalog-20261201'
      AND q.data_mode = 'DEMO' AND q.quote_version = 'DEMO_TEST_V1'
      AND q.monthly_premium_krw = 100000 AND q.premium_term_months = 60
      AND q.contract_term_months = 120 AND q.insured_age = 30
      AND q.contract_start_date = '2026-12-02' AND q.maturity_date = '2036-12-02'
      AND (SELECT COUNT(*) FROM insurance_refund_values v WHERE v.quote_id = q.id) = 12
) AND NOT EXISTS (
    SELECT 1
    FROM recommendation_policy_versions r
    WHERE (r.id = @demo_policy_id OR r.version_code = @demo_policy_version)
      AND (r.id <> @demo_policy_id OR r.version_code <> @demo_policy_version
          OR r.config_hash <> @demo_policy_hash OR r.config_json <> CAST(@demo_policy_json AS JSON))
);

INSERT INTO recommendation_policy_versions (id, version_code, config_json, config_hash, created_at)
SELECT @demo_policy_id, @demo_policy_version, CAST(@demo_policy_json AS JSON),
       @demo_policy_hash, CURRENT_TIMESTAMP(6)
WHERE @demo_setup_ready
  AND NOT EXISTS (SELECT 1 FROM recommendation_policy_versions WHERE id = @demo_policy_id);

UPDATE cash_terms c
JOIN products p ON p.id = c.product_id
JOIN product_options o ON o.product_id = p.id AND o.id = '36d705c8-64ce-5d62-bba0-c53a7c8cdec1'
SET c.balance_rate_tiers = @d01_rate_tiers
WHERE @demo_setup_ready AND p.product_code = 'P010002352'
  AND p.catalog_version = 'catalog-20261201' AND c.balance_rate_tiers = CAST(@d01_original_tiers AS JSON);

UPDATE fund_terms f
JOIN products p ON p.id = f.product_id
JOIN product_options o ON o.product_id = p.id
  AND o.id = CASE p.product_code WHEN 'BB040' THEN '249de143-1960-56b6-a630-46939b4c21f0'
      WHEN 'CB334' THEN '085a8fdb-653d-5cb6-9a7a-de7190c9058e' END
SET f.risk_grade = CAST(JSON_UNQUOTE(JSON_EXTRACT(p.source_attributes, '$.risk_grade.raw')) AS UNSIGNED),
    f.redemption_fee_rule = JSON_SET(f.redemption_fee_rule, '$.penalty', CAST('false' AS JSON))
WHERE @demo_setup_ready AND p.product_code IN ('BB040', 'CB334')
  AND p.catalog_version = 'catalog-20261201'
  AND (f.risk_grade IS NULL OR JSON_CONTAINS_PATH(f.redemption_fee_rule, 'one', '$.penalty') = 0);

COMMIT;

SELECT CASE WHEN @demo_setup_ready THEN 'READY'
    ELSE 'SKIPPED: check catalog-20261201, demo insurance fixtures and policy conflicts' END AS setup_status,
    @demo_policy_id AS demo_policy_id, @demo_policy_version AS demo_policy_version;
