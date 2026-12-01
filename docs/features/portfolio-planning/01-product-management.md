# F01 금융상품 관리

> BE3 기능 설계 v5.2 · 팀 ERD 정합화본 · 2026-12-01 · 구현 전 검토용

## 1. 기능 목적

수시입출금, 적금, 채권형 펀드, 주식형 펀드, 저축성 보험의 5개 자산군에 대한 상품 원천 정보와 가입 조건을 일관된 모델로 제공한다.

## 2. 핵심 설계 방향 및 설계 의도

5개 자산군의 공통 상품 정보는 `products`, 납입방식·기간별 가입 옵션은 `product_options`, 유형별 상세 조건은 각 상세 테이블에서 관리한다. 추천 엔진은 상품 조회 인터페이스를 통해 필요한 데이터를 받는다.

상품 유형에 따라 다음 상세 테이블을 사용한다.

- 수시입출금: `cash_terms`
- 적금: `deposit_savings_terms`
- 채권형·주식형 펀드: `fund_terms`
- 저축성 보험: `insurance_terms`

저축성 보험의 환급표는 `insurance_refund_quotes`와 `insurance_refund_values`를 통해 관리한다. 보험상품 관리 및 추천은 현재 구현 범위에 포함하며, 모의 보험 가입·납입·만기 처리는 후속 구현 범위로 구분한다.

## 3. 입력·출력 데이터

상품 원천 데이터, 가입 옵션, 보험 환급표, 펀드 수익률 자료, 기준일 및 출처를 입력받아 상품 목록·상세와 추천용 상품 스냅샷을 제공한다.

## 4. 상세 처리 흐름

1. 5개 자산군의 상품 및 옵션 데이터를 등록한다.
2. 상품 유형에 해당하는 상세 조건을 등록하고 상품·옵션·상세 정보 간 정합성을 검증한다.
3. 보험 가입 옵션에 연결된 환급표 버전과 시나리오별 환급금을 등록·검증한다.
4. 펀드의 승인된 예상 수익률 가정을 관리하고, 총수익지수 기반 산정 방식을 사용하는 경우 동일 클래스의 월말 총수익지수를 관리한다.
5. 유형별 필수 속성, 데이터 상태 및 단위를 검증한다.
6. 상품 목록·상세 조회와 추천 엔진용 상품 조회 인터페이스를 제공한다.
7. 추천 필수 데이터가 부족한 상품도 원천 데이터 관리 대상으로 유지하고, F04가 추천 제외 또는 보류를 판정할 수 있도록 데이터 상태와 출처를 제공한다.

## 5. 비즈니스 정책 및 제약조건

- 저축성 보험 상품 관리와 추천은 현재 구현 범위(P0)에 포함한다. 추천 대상은 원화·비변액·월납형이며 목표일까지 일시금 수령이 가능한 저축성 보험으로 한정한다.
- 최신 후보 목록은 `우리아이첫WON_최종상품리스트_17개.xlsx`의 `00 선정 요약`을 기준으로 한다. 목록의 17개 후보 중 F01의 5개 자산군에 해당하는 후보는 수시입출금 3개, 적금 3개, 채권형 펀드 3개, 주식형 펀드 3개, 저축성 보험 2개로 총 14개다. 정기예금 3개는 현행 5개 자산군 범위 밖이다. 실제 적재 상품 수와 가입 옵션 수는 상품 식별자·조건·출처를 검증한 뒤 확정한다.
- `UNKNOWN`은 원천 미확인, N/A(ERD의 `NA`)는 적용 불가, `DEMO_ASSUMPTION`은 시연용 가정으로 구분한다. 한도 없음(`UNLIMITED`)과 확인된 0·`false`의 의미도 보존한다. 시연 가정은 승인된 정책 버전의 DEMO 실행에만 적용한다. 우대금리 적용을 확인할 수 없고 기본금리가 확인된 경우 기본금리를 적용한다.
- 보험 환급표 등 추천 필수 자료의 확보 여부와 관계없이 상품 관리 기능을 구현한다. 미확인 원천값은 상태와 함께 관리하고, 유효한 필수 자료가 부족한 상품은 F04 상품 적격성 검증에서 추천 제외 또는 보류로 처리한다.

### v5.2 원천 데이터 추가
- 보험: 가입 자격/채널, 보험료 한도, 가능한 계약·납입기간 조합, 지급일, 보호 조건, 12·36·60개월 보증 해지환급금, 목표일 보증/평균공시/현재공시 환급표, 납입 변경·중단·추가와 인출/해지 조건, 세금·비용 포함 여부, 출처·환급표 버전. 실제 보험료·가입조건·날짜와 일치하는 자료 또는 계산 API 필요.
- 펀드: pessimistic_annual_return, base_annual_return, optimistic_annual_return(DECIMAL 소수), 산정 방법·출처·기준일·가정 버전·비용 포함 범위. 승인된 값만 사용. 과거 수익률과 분리.

## 6. 데이터 정합성 및 예외 처리

- 금융회사·상품코드 및 상품별 옵션코드 조합의 유일성, 옵션의 상품 소속, 상품 유형에 맞는 상세 테이블 한 건을 검증한다. 금액은 원, 기간은 해당 컬럼의 개월 또는 일, 금리와 연수익률은 소수 비율로 검증한다.
- 환급표는 해당 저축성 보험 옵션을 참조하고, 시나리오별 지급액은 해당 환급표를 참조해야 한다. 조회 시 실제 적용할 보험료, 가입 조건, 납입 스케줄, 계약기간, 납입기간, 계약일·만기일과 조건 해시를 대조한다. 환급표 기준일(`as_of`)과 버전이 적용 기준에 부합하는지 확인하고, 지급 가능일(`available_on`)을 목표일과 비교한다.
- 조건에 맞는 환급표나 필수 지급액이 없으면 미확인 상태를 제공하고 F04에서 추천 제외 또는 보류로 처리한다. 환급금의 임의 생성, 비례 확대, 보간 및 공시이율 직접 복리를 금지한다.
- 카탈로그와 환급표가 갱신되더라도 추천·확정 당시의 상품 조건과 적용 버전을 스냅샷으로 재현할 수 있어야 한다.

## 7. API 및 DB 연계

- A01 `GET /products`는 저축성 보험을 포함한 5개 자산군의 상품 목록과 필터를 제공한다.
- A02 `GET /products/{productId}`는 저축성 보험을 포함한 상품·가입 옵션·유형별 상세와 원천 확인 상태를 제공한다.
- BE3 내부 추천용 조회는 5개 자산군의 활성 상품·옵션과 원천 상태를 제공한다. 보험은 적용 조건과 일치하는 환급표 버전 및 시나리오별 지급액도 조회한다.
- 기존 A01·A02 번호와 경로를 유지한다. `INSURANCE` 자산군, `payment_type=MONTHLY`와 기존 `paymentMode`의 매핑, 계약기간·납입기간과 환급표 상태의 DTO 노출 범위는 세부 연동 계약에서 확정한다.

보험 관련 `insurance_terms`, `insurance_refund_quotes`, `insurance_refund_values`는 모두 F01 구현 대상이다. 기존 팀 ERD의 테이블·컬럼·FK를 사용한다. 보험 상세는 `insurance_terms.product_id → products.id`, 환급표는 `insurance_refund_quotes.product_option_id → product_options.id`, 지급액은 `insurance_refund_values.quote_id → insurance_refund_quotes.id`로 연결한다.

최종 팀 ERD의 컬럼 목록은 다음과 같다.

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

- 목록 필터·페이지, 존재하지 않는 ID의 상세 조회, 중복 옵션 처리, 기준일·가정값 및 추천 스냅샷 보존을 검증한다.
- 저축성 보험을 등록하고 A02에서 상품 상세·가입 옵션·원천 상태가 조회되는지 검증한다.
- 보험 상품과 상세·옵션·환급표·지급액 간 참조 및 타 상품 옵션 연결 거부를 검증한다.
- 보험료, 가입 조건, 계약기간·납입기간, 기준일 또는 조건 해시가 어긋난 환급표가 추천 계산에 사용되지 않는지 검증한다.
- 필수 환급금 자료가 없어도 상품 관리·상세 조회는 가능하고, F04에서는 해당 상품을 추천 제외 또는 보류하는지 검증한다.
- `UNKNOWN`, N/A(`NA`), `DEMO_ASSUMPTION`이 각각의 의미를 유지하는지 검증한다.
- 5개 자산군별 상세 조회와 추천용 데이터 제공을 검증한다.

## 기준 문서 및 범위
- BE1-BE4_MVP_통합개발명세_4 (2026-11-30), BE3 통합 개발 설계서 v1.2.1, 기존 API/DTO v1.1.3(연동 계약 참고), 물리 모델은 WOORI_WON_team_ERD_v5.2.dbml 및 WOORI_WON_team_ERD_v5.2_changes.md 우선. decisions.md의 DEC-BE3-001~003 및 DEC-BE1-BE2-001 적용.
- 아이자금마련 포트폴리오 추천정책 최종정의서 v5.2 (2026-12-01), 특히 p6~9, p12~16, p24~26을 적용한다. 기존 통합개발명세의 보험 제외 조건보다 최신 보험 추천 편입 결정을 우선 적용한다.
- **P0**에는 저축성 보험을 포함한 5개 자산군의 상품 관리와 추천이 포함된다. **P2**에는 모의금융 서버 및 DB 구축과 F12/F13의 모의 보험 가입·납입·만기 관리가 포함된다.
- 실제 상품 데이터 및 조건별 환급표 확보, 최신 API/DTO 연동 계약, 팀 ERD 기준 DDL 검증과 마이그레이션은 후속 확인 사항이다. 기존 A01~A13 번호를 유지한다.
