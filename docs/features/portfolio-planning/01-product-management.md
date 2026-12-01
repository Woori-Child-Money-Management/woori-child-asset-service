# F01 금융상품 관리

> BE3 기능 설계 v5.2 · 팀 ERD 정합화본 · 2026-12-01 · 구현 전 검토용

## 1. 기능 목적

상품 원천 정보와 가입 조건을 일관된 모델로 제공한다.

## 2. 핵심 설계 방향 및 설계 의도

공통 상품과 유형별 상세 조건, 납입방식·기간별 옵션을 분리한다. 추천 엔진에서 DB 조회 방식에 직접 의존하지 않도록 상품 조회 인터페이스를 제공한다.

## 3. 입력·출력 데이터

상품 원천 데이터, 옵션, 기준일, 출처 → 상품 목록·상세 및 추천용 상품 스냅샷.

## 4. 상세 처리 흐름

1. 상품 및 옵션 데이터를 등록한다.
2. 유형별 필수 속성과 단위를 검증한다.
3. 목록·상세 조회와 추천용 활성 상품 조회를 제공한다.

## 5. 비즈니스 정책 및 제약조건

기존 시연 후보는 수시 3개, 적금 3개, 펀드 6개(15옵션)이며 최종 상품 목록 및 원천 데이터는 미확정. 보험은 비변액·원화·월납·목표일 일시금 수령 가능 저축성 보험으로 확장한다(v5.2 §6). UNKNOWN과 N/A를 구분하고 공식 확인값과 DEMO 가정값을 분리한다. 미확인 우대금리는 기본금리를 적용한다.

### v5.2 원천 데이터 추가
- 보험: 가입 자격/채널, 보험료 한도, 가능한 계약·납입기간 조합, 지급일, 보호 조건, 12·36·60개월 보증 해지환급금, 목표일 보증/평균공시/현재공시 환급표, 납입 변경·중단·추가와 인출/해지 조건, 세금·비용 포함 여부, 출처·환급표 버전. 실제 보험료·가입조건·날짜와 일치하는 자료 또는 계산 API 필요.
- 펀드: pessimistic_annual_return, base_annual_return, optimistic_annual_return(DECIMAL 소수), 산정 방법·출처·기준일·가정 버전·비용 포함 범위. 승인된 값만 사용. 과거 수익률과 분리.
- 실제 원천 데이터 미확보 상품은 적격 후보에서 제외/보류. 기존 DEMO 가정은 별도 승인된 정책 버전에서만 사용.

## 6. 데이터 정합성 및 예외 처리

금융회사+상품코드 및 상품별 옵션코드 중복 방지, 상품 유형과 상세 조건 일치, 금액·기간·금리 단위 검증, 데이터 변경 시 스냅샷 재현 보장.

## 7. API 및 DB 연계

A01 GET /products, A02 GET /products/{productId}. 상품/옵션/유형별 상세를 조회한다. 아래는 최종 팀 ERD의 실제 컬럼 목록이며 신규 엔티티를 중복 생성하지 않는다.

- `products`: `id`, `product_code`, `name`, `provider_name`, `category`, `description`, `preferential_terms`, `status`, `asset_class`, `eligibility_rule`, `sale_available`, `terms_as_of`, `source_url`, `source_verified`, `catalog_version`, `source_attributes`.
- `product_options`: `id`, `product_id`, `option_code`, `min_monthly_krw`, `max_monthly_krw`, `min_term_months`, `max_term_months`, `redemption_days`, `eligibility_rules`, `return_scenario_rules`, `status`, `payment_type`, `term_months`, `payment_term_months`, `min_initial_amount`, `min_additional_amount`, `max_total_krw`, `base_annual_rate`, `max_preferred_rate`, `preferred_rate_condition`, `payment_cycle`, `payment_changeable`, `payment_suspendable`, `additional_payment_allowed`, `payment_condition_rules`, `field_provenance`, `option_condition_overrides`.
- `cash_terms`: `product_id`, `min_amount`, `max_amount`, `principal_guaranteed`, `deposit_protected`, `deposit_protection_rule`, `base_rate`, `max_preferred_rate`, `preferred_rate_condition`, `balance_rate_tiers`, `interest_payment_cycle`, `interest_calculation_type`, `tax_rule`, `payment_changeable`, `payment_suspendable`, `additional_payment_allowed`, `partial_withdrawal_allowed`, `full_withdrawal_allowed`, `settlement_days`, `withdrawal_rule`.
- `deposit_savings_terms`: `product_id`, `principal_guaranteed`, `deposit_protected`, `deposit_protection_rule`, `interest_calculation_type`, `interest_payment_type`, `tax_rule`, `partial_withdrawal_allowed`, `early_termination_allowed`, `early_termination_rate_rule`, `settlement_days`.
- `fund_terms`: `product_id`, `fund_code`, `fund_type`, `fund_class`, `asset_manager`, `inception_date`, `risk_grade`, `installment_available`, `return_1y`, `return_3y`, `return_5y`, `return_as_of`, `annual_management_fee`, `total_expense_ratio`, `synthetic_expense_ratio`, `front_end_fee`, `back_end_fee`, `redemption_fee_rule`, `tax_rule`, `partial_redemption_allowed`, `full_redemption_allowed`, `settlement_days`, `settlement_days_after_cutoff`, `redemption_restriction`, `historical_returns`, `fund_attributes`, `return_assumptions`.
- `fund_total_return_indices`: `id`, `product_id`, `series_version`, `month_end`, `index_value`, `source_url`, `as_of`, `dividends_reinvested`, `costs_included`.
- `insurance_terms`: `product_id`, `insurance_type`, `currency_code`, `is_variable`, `payout_type`, `eligible_age_range`, `contract_eligibility_rule`, `sales_channel`, `maturity_payout_rule`, `deposit_protected`, `deposit_protection_rule`, `minimum_guaranteed_rate`, `average_declared_rate`, `declared_rate`, `rate_as_of`, `expense_rule`, `tax_rule`, `partial_withdrawal_allowed`, `early_termination_allowed`, `settlement_days`, `withdrawal_penalty`.
- `insurance_refund_quotes`: `id`, `product_option_id`, `quote_version`, `as_of`, `monthly_premium_krw`, `insured_age`, `contract_condition_snapshot`, `premium_schedule`, `premium_term_months`, `contract_term_months`, `contract_start_date`, `maturity_date`, `condition_hash`, `source_url`, `data_mode`.
- `insurance_refund_values`: `id`, `quote_id`, `elapsed_months`, `refund_date`, `available_on`, `payout_type`, `scenario`, `payout_key`, `refund_amount_krw`, `guaranteed`, `applied_rate`, `tax_included`, `fee_included`, `remaining_tax_krw`, `remaining_fee_krw`, `liquidity_conditions`.

공통명 매핑: product_name→name, financial_company→provider_name, product_type→category. category=CASH/SAVINGS/FUND/SAVINGS_INSURANCE; asset_class=CASH/SAVINGS/BOND_FUND/EQUITY_FUND/INSURANCE. status(운영 상태)와 sale_available(판매 가능)은 별개. 적금·보험 기간별 옵션은 product_options.term_months 및 payment_term_months 조합으로 표현한다. 펀드 최대 누적 투자액은 max_total_krw, 최초/추가 투자액은 min_initial_amount/min_additional_amount. 수시입출금 상세는 cash_terms가 원천이며 옵션 중복값은 동기화만 한다. 옵션별 상세 차이는 option_condition_overrides. 금리·비용은 소수 비율, 금액은 원. NULL+UNKNOWN/NA/UNLIMITED 상태를 source_attributes/field_provenance에 보존하고 DEMO 값과 구분한다. 펀드 가정의 권위 원천은 product_options.return_scenario_rules이며 fund_terms.return_assumptions는 호환 참조다. 보험 환급표는 옵션→quote→values 관계, 조건 해시 일치 및 지급일 확인 필수. 카탈로그 갱신 후 과거 추천·확정 스냅샷을 변경하지 않는다.

## 8. 테스트 및 검증 기준

목록 필터·페이지, 상세 없는 ID, 중복 옵션, 미확인 필수값 제외, 기준일·가정값 보존.

## 기준 문서 및 범위
- BE1-BE4_MVP_통합개발명세_4 (2026-11-30), BE3 통합 개발 설계서 v1.2.1, 기존 API/DTO v1.1.3(연동 계약 참고), 물리 모델은 WOORI_WON_team_ERD_v5.2.dbml 및 WOORI_WON_team_ERD_v5.2_changes.md 우선. decisions.md의 DEC-BE3-001~003 및 DEC-BE1-BE2-001 적용.
- 아이자금마련 포트폴리오 추천정책 최종정의서 v5.2 (2026-12-01), 특히 p6~9, p12~16, p24~26. 정책 산식은 반영하되 실제 상품/환급표, DTO 연동 계약, 모의 보험 계약 및 팀 연동 범위는 미확정이다. 팀 ERD는 물리 설계 기준안이며 DDL 실행/마이그레이션 승인 전이다. 기존 A01~A13 번호 유지. 팀 P0는 추천·확정·감액 비교이며 보험 추천 확장은 범위 승인 필요, F12/F13 모의 가입·납입·만기 대체는 P2로 분리한다. 실제 금융 거래가 아닌 모의 서비스이다.
