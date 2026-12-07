# 우리아이첫WON — F01 금융상품 관리 API 상세 명세

- 작성 기준: 2026-12-02 / BE3 구현 기준안 v1.0
- 기준 문서: `woori-first-won-api-spec-v0.1.pdf` (1, 7–8, 11, 13–15쪽), F01 기능 설계 v5.2 및 현재 상품 DB 구조
- 범위: A01 상품 목록 조회, A02 상품 상세 조회만 포함. 추천·시뮬레이션·계획 확정은 후속 기능이다.
- 상태: BE3 구현 기준안. FE/BE1과 추가 계약 및 공통 인증 구현 확인 필요.

## 1. 공통 계약

| 항목 | 기준 |
|---|---|
| Base Path | `/api/v1` |
| 인증 | `Authorization: Bearer <JWT>` 필수, BE1 공통 인증 사용 |
| 성공 | HTTP 200, `{"data": ...}` |
| 오류 | `{"code":"...","message":"...","details":{},"traceId":"..."}` |
| JSON | camelCase, application/json |
| 식별자 | UUID 문자열 (Java UUID) |
| 금액 | Long, 원 단위 정수 |
| 금리·수익률·수수료 | BigDecimal, 소수 비율 (0.035 = 3.5%) |
| 기간 | Long, 개월 단위. 지급 소요일은 일 단위 |
| 날짜 | LocalDate, YYYY-MM-DD |
| 빈 배열/객체 | `[]` / `{}`; 조회 실패와 구분 |
| 원천 미확인 | null + 상태 정보; 임의의 0 또는 false로 대체 금지 |

A01·A02는 공통 카탈로그 조회이므로 가족 연결, 마이데이터 동의, 자녀·목표·투자성향 등록, Idempotency-Key는 필요하지 않다. 고객별 가입 적격성 판단은 하지 않는다. JWT 인증과 기능 접근 권한은 팀 공통 보안 정책에 따른다.

## 2. A01 — 상품 목록 조회

`GET /api/v1/products` — Request Body 없음, 응답 `ProductPage`.

| Query | Java 타입 | 필수 | 기본값 | 검증 |
|---|---|---|---|---|
| assetClass | String | 선택 | 전체 | CASH / SAVINGS / BOND_FUND / EQUITY_FUND / INSURANCE |
| paymentMode | String | 선택 | 전체 | FIXED / FLEXIBLE / MONTHLY |
| active | Boolean | 선택 | true | true / false |
| page | Long | 선택 | 0 | 0 이상 |
| size | Long | 선택 | 20 | 1~100 |

내부 Java enum 사용 가능. 외부 JSON 값과 Query 값은 위 대문자 문자열로 고정한다. 잘못된 값, 빈 값, 숫자 오버플로 또는 지원하지 않는 페이지 범위는 400 INVALID_INPUT. Spring Pageable에 전달할 때 안전한 정수 범위를 검사한다.

### 필터 및 페이지네이션

- assetClass: `products.asset_class` 일치.
- active=true: `products.status=ACTIVE`; false: `INACTIVE`. 상품 운영 상태는 실제 판매 상태 및 추천 가능 여부와 별개다.
- paymentMode 지정 시 해당 방식의 ACTIVE 옵션이 하나 이상 존재하는 상품만 조회한다. NULL 옵션은 이 필터에 매칭되지 않는다. 미지정 시 납입 방식 제한 없음.
- 복합 필터는 AND. 반환 상품의 옵션은 모두 제공하고 개별 active 상태를 표시한다. 따라서 비활성 DEMO 보험 옵션은 조회 가능하지만 paymentMode 필터에는 매칭되지 않는다.
- sale_available이 NULL이어도 카탈로그 조회 가능, saleStatus=UNKNOWN.
- 원천 납입 조건으로 필터링하며 미승인 DEMO 가정값은 적용하지 않는다.
- 정렬: asset_class ASC, product_code ASC, id ASC. 옵션 정렬: option_code ASC, id ASC.
- 상품 단위 페이지네이션. totalElements는 필터 적용 후 중복 없는 상품 수. 옵션 JOIN 행 수가 아니다.
- 범위 내 요청에 결과가 없거나 마지막 페이지를 초과하면 200, items=[]; totalElements는 실제 전체 매칭 수를 유지한다.
- 상품 ID 페이지를 먼저 조회하고 옵션 및 필요한 상세를 일괄 조회하여 N+1 및 JOIN 페이지네이션 오류를 방지한다.

### ProductPage

| 필드 | Java 타입 | JSON 키 | null | 의미 |
|---|---|---|---|---|
| items | List<ProductSummary> | 필수 | 불가 | 상품 목록 |
| page | Long | 필수 | 불가 | 요청 페이지 |
| size | Long | 필수 | 불가 | 요청 크기 |
| totalElements | Long | 필수 | 불가 | 매칭 상품 전체 수 |

기존 팀 계약 유지. totalPages, hasNext는 추가하지 않는다.

### ProductSummary

| 필드 | Java 타입 | JSON 키 | null | DB 매핑/의미 |
|---|---|---|---|---|
| productId | UUID | 필수 | 불가 | products.id |
| catalogKey | String | 필수 | 불가 | provider_name + ':' + product_code (표시용 합성 키; 조회 식별은 UUID) |
| productCode | String | 선택 | 허용 | products.product_code, LOCAL 코드 포함 |
| productName | String | 필수 | 불가 | products.name |
| providerName | String | 필수 | 불가 | products.provider_name (추가) |
| assetClass | String | 필수 | 불가 | products.asset_class |
| active | Boolean | 필수 | 불가 | products.status == ACTIVE |
| saleStatus | String | 필수 | 불가 | sale_available true→AVAILABLE, false→UNAVAILABLE, null→UNKNOWN |
| riskGrade | Long | 선택 | 허용 | fund_terms.risk_grade, 1~6; 비펀드 NA |
| termsAsOf | LocalDate | 선택 | 허용 | products.terms_as_of |
| catalogVersion | String | 필수 | 불가 | products.catalog_version; 누락 시 데이터 오류, 임의 버전 생성 금지 |
| options | List<ProductOption> | 필수 | 불가 | 상품의 모든 옵션, 없으면 [] |
| warnings | List<String> | 선택 | 불가 | 미확인/DEMO/비활성 등 안내, 없으면 [] |
| sourceVerified | Boolean | 필수 | 불가 | products.source_verified |
| demoSaleAvailable | Boolean | 필수 | 불가 | 승인된 별도 DEMO 판매 정책 여부, 미승인 시 false |

### ProductOption

| 필드 | Java 타입 | JSON 키 | null | DB 매핑/의미 |
|---|---|---|---|---|
| optionCode | String | 필수 | 불가 | option_code |
| paymentMode | String | 필수 | 허용 | payment_type; 미확인 null (변경) |
| termMonths | Long | 선택 | 허용 | term_months |
| minMonthlyKrw | Long | 선택 | 허용 | min_monthly_krw |
| maxMonthlyKrw | Long | 선택 | 허용 | max_monthly_krw |
| maxTotalKrw | Long | 선택 | 허용 | max_total_krw |
| baseAnnualRate | BigDecimal | 선택 | 허용 | base_annual_rate |
| rules | Map<String,Object> | 필수 | 불가 | 아래 규칙 필드 |
| fieldProvenance | Map<String,Object> | 필수 | 불가 | 속성별 상태·출처 |
| demoEffective | Map<String,Object> | 선택 | 허용 | 로컬 상품 상세 응답의 시연 적용 최소 월 납입액(`minMonthlyKrw`), 최소액 가정 여부(`minMonthlyAssumed`), 월 최대액(`maxMonthlyKrw`), 총 납입 한도(`maxTotalKrw`). 확인된 금액만 전달하며 해당 금액이 모두 없으면 null |
| active | Boolean | 필수 | 불가 | status == ACTIVE (추가) |
| paymentTermMonths | Long | 선택 | 허용 | payment_term_months (추가) |

옵션 외부 식별은 기존 A03~A05와 동일하게 productId + optionCode 조합을 사용한다. 내부에서는 product_options.id(UUID)를 사용한다. 동일 상품 내 optionCode는 유일해야 한다.

#### rules 객체 내부 필드

아래 항목은 원천 조건이며 미확인 시 null 허용. 구조화 값은 JSON 객체/배열 또는 명시된 원천 형식에 맞춰 반환한다. 내부 정책·비밀값은 노출하지 않는다.

| 필드 | Java 타입 | DB 컬럼 |
|---|---|---|
| minInitialAmount | Long | min_initial_amount |
| minAdditionalAmount | Long | min_additional_amount |
| minTermMonths | Long | min_term_months |
| maxTermMonths | Long | max_term_months |
| maxPreferredRate | BigDecimal | max_preferred_rate |
| preferredRateCondition | String | preferred_rate_condition |
| paymentCycle | String | payment_cycle |
| paymentChangeable | Boolean | payment_changeable |
| paymentSuspendable | Boolean | payment_suspendable |
| additionalPaymentAllowed | Boolean | additional_payment_allowed |
| redemptionDays | Long | redemption_days |
| eligibilityRules | Object | eligibility_rules |
| paymentConditionRules | Object | payment_condition_rules |
| optionConditionOverrides | Object | option_condition_overrides |

수시입출금의 중복 상세 속성은 cash_terms를 원천으로 하며 옵션과 불일치하면 임의로 혼합하지 않고 데이터 오류로 검토한다. 펀드 수익률 가정의 권위 원천인 return_scenario_rules는 내부 추천용 조회로 제공하며 외부 rules에 무조건 노출하지 않는다.

### A01 응답 예시

아래 UUID, 카탈로그 버전, 미확인 상태 등은 설명용 가상값이며 실제 DB 결과가 아니다. 알려진 TOK7 납입 조건을 활용한 예시다. 선택 필드는 생략 가능하나 제공하는 미확인 값은 null과 상태를 함께 표시한다.

```http
GET /api/v1/products?assetClass=SAVINGS&page=0&size=1
Authorization: Bearer <JWT>
```

```json
{
  "data": {
    "items": [{
      "productId": "11111111-1111-4111-8111-111111111111",
      "catalogKey": "우리은행:LOCAL-S07",
      "productCode": "LOCAL-S07",
      "productName": "TOK7적금",
      "providerName": "우리은행",
      "assetClass": "SAVINGS",
      "active": true,
      "saleStatus": "UNKNOWN",
      "riskGrade": null,
      "termsAsOf": null,
      "catalogVersion": "EXAMPLE_V1",
      "sourceVerified": false,
      "demoSaleAvailable": false,
      "options": [{
        "optionCode": "S07-7",
        "paymentMode": "FIXED",
        "active": true,
        "termMonths": 7,
        "paymentTermMonths": null,
        "minMonthlyKrw": 10000,
        "maxMonthlyKrw": 500000,
        "maxTotalKrw": null,
        "baseAnnualRate": null,
        "rules": {},
        "fieldProvenance": {
          "paymentMode": {"status":"KNOWN"},
          "paymentTermMonths": {"status":"NA"},
          "maxTotalKrw": {"status":"UNKNOWN"},
          "baseAnnualRate": {"status":"UNKNOWN"}
        },
        "demoEffective": null
      }],
      "warnings": ["실제 판매 가능 여부 미확인"]
    }],
    "page": 0,
    "size": 1,
    "totalElements": 3
  }
}
```

위 예시는 응답 형태 예시로 실제 정렬의 첫 상품을 보장하지 않는다.

## 3. A02 — 상품 상세 조회

`GET /api/v1/products/{productId}` — Request Body, Query 없음. productId는 필수 UUID Path Parameter. 응답 `ProductDetail`.

- 존재하는 상품 조회: 200. 비활성 상품도 상세 조회 가능하며 상태 표시.
- 잘못된 UUID: 400 INVALID_INPUT. 미존재 상품: 404 NOT_FOUND.
- 옵션 없음: 빈 배열과 경고. 유형별 상세 행 누락, 다른 유형의 상세 행 중복 등 구조 불일치: 500 INTERNAL_SERVER_ERROR 및 내부 로그.
- 과거 계획의 적용 조건은 해당 계획의 스냅샷이 권위 원천이며 A02의 최신 카탈로그를 과거 조건으로 사용하지 않는다.

### ProductDetail

| 필드 | Java 타입 | JSON 키 | null | 의미 |
|---|---|---|---|---|
| summary | ProductSummary | 필수 | 불가 | A01과 동일 |
| terms | Map<String,Object> | 필수 | 불가 | 정규화 원천 상품 상세 조건 |
| fieldProvenance | Map<String,Object> | 필수 | 불가 | 상세 속성별 출처·상태 |
| demoOverrides | Map<String,Object> | 필수 | 불가 | 승인된 DEMO 가정값 및 정책 버전, 없으면 {} |
| sourceUrl | String | 선택 | 허용 | products.source_url |
| sourceAttributes | Map<String,Object> | 필수 | 불가 | 공개 가능한 products.source_attributes |
| sourceAttributeStatus | Map<String,Object> | 필수 | 불가 | 상세 속성 상태 |
| effectiveTerms | Map<String,Object> | 필수 | 불가 | 원천 조건 및 승인된 별도 적용값; 미승인 가정 적용 금지 |
| sourceVerified | Boolean | 필수 | 불가 | products.source_verified, summary와 일치 |

기존 팀 Map 계약 유지. Java 내부에서 유형별 record/DTO 사용 가능. terms에는 해당 유형의 필드만 포함한다. 아래 표의 필드는 원칙적으로 JSON 키를 유지하고 미확인 값은 null과 상태를 반환한다. 공개 가능한 JSON 속성만 허용 목록으로 매핑한다.

### 3.1 CASH — cash_terms

| terms 필드 | Java 타입 | 설명 |
|---|---|---|
| description | String | 상품 설명 (products.description) |
| preferentialTerms | String | 우대조건 (products.preferential_terms) |
| minAmount | Long | 최소 금액 |
| maxAmount | Long | 최대 금액 |
| principalGuaranteed | Boolean | 원금보장 |
| depositProtected | Boolean | 예금자보호 |
| depositProtectionRule | Object | 보호 조건 |
| baseRate | BigDecimal | 기본 금리 |
| maxPreferredRate | BigDecimal | 최대 우대 적용 금리 |
| preferredRateCondition | String | 우대금리 조건 |
| balanceRateTiers | Object | 잔액 구간별 금리 |
| interestPaymentCycle | String | 이자 지급 주기 |
| interestCalculationType | String | 이자 계산 방식 |
| paymentChangeable | Boolean | 납입 변경 가능 |
| paymentSuspendable | Boolean | 납입 중단 가능 |
| additionalPaymentAllowed | Boolean | 추가 납입 가능 |
| partialWithdrawalAllowed | Boolean | 부분 인출 가능 |
| fullWithdrawalAllowed | Boolean | 전액 인출 가능 |
| settlementDays | Long | 지급 소요일 |
| withdrawalRule | Object | 인출 조건 |
| taxRule | Object | 세금 조건 |

### 3.2 SAVINGS — deposit_savings_terms

| terms 필드 | Java 타입 | 설명 |
|---|---|---|
| description | String | 상품 설명 |
| preferentialTerms | String | 우대조건 |
| principalGuaranteed | Boolean | 원금보장 |
| depositProtected | Boolean | 예금자보호 |
| depositProtectionRule | Object | 보호 조건 |
| interestCalculationType | String | 이자 계산 방식 |
| interestPaymentType | String | 이자 지급 방식 |
| partialWithdrawalAllowed | Boolean | 부분 인출 가능 |
| earlyTerminationAllowed | Boolean | 중도해지 가능 |
| earlyTerminationRateRule | Object | 중도해지 금리 조건 |
| settlementDays | Long | 지급 소요일 |
| taxRule | Object | 세금 조건 |

기간별 납입액 및 금리는 summary.options에 제공한다. 예: 우리 SUPER주거래 자유적금의 12/24/36개월 옵션은 동일 상품 아래 별도 옵션으로 조회한다.

### 3.3 BOND_FUND / EQUITY_FUND — fund_terms

| terms 필드 | Java 타입 | 설명 |
|---|---|---|
| description | String | 상품 설명 |
| fundCode | String | 펀드 식별코드 |
| fundType | String | 펀드 유형 |
| fundClass | String | 클래스 |
| assetManager | String | 자산운용사 |
| inceptionDate | LocalDate | 설정일 |
| riskGrade | Long | 위험등급 1~6 |
| installmentAvailable | Boolean | 적립식 가능 여부 |
| return1y | BigDecimal | 과거 1년 수익률 |
| return3y | BigDecimal | 과거 3년 수익률 |
| return5y | BigDecimal | 과거 5년 수익률 |
| returnAsOf | LocalDate | 수익률 기준일 |
| annualManagementFee | BigDecimal | 연간 보수 |
| totalExpenseRatio | BigDecimal | 총보수·비용 |
| syntheticExpenseRatio | BigDecimal | 합성 총보수·비용 |
| frontEndFee | BigDecimal | 선취수수료 |
| backEndFee | BigDecimal | 후취수수료 |
| redemptionFeeRule | Object | 환매수수료 조건 |
| partialRedemptionAllowed | Boolean | 부분 환매 가능 |
| fullRedemptionAllowed | Boolean | 전액 환매 가능 |
| settlementDays | Long | 환매 소요일 |
| settlementDaysAfterCutoff | Long | 기준시간 이후 환매 소요일 |
| redemptionRestriction | Object | 환매 제한 |
| taxRule | Object | 세금 조건 |

과거 수익률은 미래 예상 수익률이 아니다. fund_total_return_indices 전체 시계열은 외부 API에서 반환하지 않고 내부 추천·시뮬레이션 조회에 사용한다. 보수와 총비용을 중복 차감하는 계산은 F06에서 방지한다.

### 3.4 INSURANCE — insurance_terms

| terms 필드 | Java 타입 | 설명 |
|---|---|---|
| description | String | 상품 설명 |
| insuranceType | String | 보험 유형 |
| currencyCode | String | 통화코드 |
| isVariable | Boolean | 변액 여부 |
| payoutType | String | 지급 방식 |
| eligibleAgeRange | Object | 가입 가능 연령 |
| contractEligibilityRule | Object | 가입 자격 |
| salesChannel | String | 판매 채널 |
| maturityPayoutRule | Object | 만기 지급 조건 |
| depositProtected | Boolean | 보호 여부 |
| depositProtectionRule | Object | 보호 조건 |
| minimumGuaranteedRate | BigDecimal | 최저보증이율 |
| averageDeclaredRate | BigDecimal | 평균공시이율 |
| declaredRate | BigDecimal | 공시이율 |
| rateAsOf | LocalDate | 이율 기준일 |
| expenseRule | Object | 사업비 조건 |
| taxRule | Object | 세금 조건 |
| partialWithdrawalAllowed | Boolean | 중도 인출 가능 |
| earlyTerminationAllowed | Boolean | 중도해지 가능 |
| settlementDays | Long | 지급 소요일 |
| withdrawalPenalty | Object | 해지·인출 조건 |
| refundQuotes | List<InsuranceRefundQuote> | 환급표, 없으면 [] |

보험료, 납입기간, 계약기간은 옵션에 제공한다. refundQuotes는 INSURANCE의 terms에만 존재한다. 아래 보험 환급표는 정규화된 조회 DTO이며 개인 계약이나 가입 확정을 의미하지 않는다.

## 4. 보험 환급표 DTO (팀 기존 계약에 추가)

### InsuranceRefundQuote

| 필드 | Java 타입 | DB 매핑/설명 |
|---|---|---|
| quoteId | UUID | insurance_refund_quotes.id |
| optionCode | String | 연결된 product_options.option_code |
| quoteVersion | String | quote_version |
| asOf | LocalDate | as_of |
| monthlyPremiumKrw | Long | monthly_premium_krw |
| insuredAge | Long | insured_age |
| premiumTermMonths | Long | premium_term_months |
| contractTermMonths | Long | contract_term_months |
| contractStartDate | LocalDate | contract_start_date |
| maturityDate | LocalDate | maturity_date |
| contractConditionSnapshot | Object | contract_condition_snapshot (공개 가능 조건만) |
| premiumSchedule | Object | premium_schedule |
| conditionHash | String | condition_hash |
| sourceUrl | String | source_url, null 허용 |
| dataMode | String | data_mode, 실제/DEMO 구분 |
| refundValues | List<InsuranceRefundValue> | 연결된 환급금 목록 |

### InsuranceRefundValue

| 필드 | Java 타입 | 의미 |
|---|---|---|
| elapsedMonths | Long | 경과 개월 |
| refundDate | LocalDate | 환급 기준일 |
| availableOn | LocalDate | 지급 가능일 |
| payoutType | String | MATURITY / SURRENDER |
| scenario | String | PESSIMISTIC / BASE / OPTIMISTIC |
| payoutKey | String | 지급분 식별키 |
| refundAmountKrw | Long | 환급금 |
| guaranteed | Boolean | 해당 자료의 보증 시나리오 여부 |
| appliedRate | BigDecimal | 적용 이율, null 허용 |
| taxIncluded | Boolean | 세금 포함 여부 |
| feeIncluded | Boolean | 비용 포함 여부 |
| remainingTaxKrw | Long | 미반영 세금, null 허용 |
| remainingFeeKrw | Long | 미반영 비용, null 허용 |
| liquidityConditions | Object | 지급·유동성 조건, null 허용 |

환급표 및 환급금 객체의 위 필드는 응답 키를 유지한다. 원천 DDL에서 허용하는 nullable 조건을 반영하며 필수 식별·금액·시나리오 값 누락은 데이터 오류로 취급한다. dataMode의 실제 데이터 코드명은 실제 DDL/seed를 확인해 매핑한다. DEMO는 반드시 DEMO로 반환한다.

- products → product_options → insurance_refund_quotes → insurance_refund_values 관계를 검증한다.
- DEMO_TEST_V1 및 비활성 옵션은 조회 가능하되 실제 판매·가입 가능 또는 추천 가능으로 간주하지 않는다.
- 시연 자료의 guaranteed=true는 가상 자료 안의 보증 시나리오 표기일 뿐 실제 보험사 보증을 뜻하지 않는다. FE에 시연용 환급금 안내 필수.
- 조건 해시, 보험료, 기간, 연령, 지급일이 맞는 환급표만 F06 계산에 사용한다. 임의 보간·비례 조정 금지. F01은 계산하지 않는다.
- 환급표 정렬: optionCode, quoteVersion, quoteId; 환급값 정렬: elapsedMonths, payoutType, payoutKey, scenario.

## 5. 원천값·미확인·DEMO 처리

| 상태 | 의미 | 원천 응답 |
|---|---|---|
| KNOWN | 확인된 값 | 실제 값 |
| UNKNOWN | 적용 대상이나 미확인 | null |
| NA | 해당 없음 (N/A) | null |
| UNLIMITED | 한도 없음 | null |
| DEMO_ASSUMPTION | 시연 가정값 | 원천값 변경 없이 별도 객체 |

`sourceAttributeStatus`는 상세 필드명→상태 문자열을 매핑한다. `fieldProvenance`는 필드명→상태/출처 객체를 매핑한다. 옵션 필드에는 해당 옵션의 fieldProvenance를 사용한다. rules 내부 필드는 `rules.minInitialAmount` 같은 점 경로를 사용한다. 원천 JSON의 실제 상태 표현을 확인하여 정규화하며, 근거 없는 NA/UNLIMITED 판정은 하지 않는다.

```json
{
  "paymentMode": null,
  "minMonthlyKrw": null,
  "fieldProvenance": {
    "paymentMode": {"status":"UNKNOWN"},
    "minMonthlyKrw": {"status":"UNKNOWN"}
  },
  "demoEffective": null
}
```

- F01에서 DB를 갱신하거나 신규 DEMO 가정값을 만들어 적용하지 않는다.
- 승인된 가정값이 없으면 demoEffective=null, demoOverrides={}, demoSaleAvailable=false. effectiveTerms는 원천 조건의 복사본이다.
- 추후 F04/F06 공통 정책에서 승인된 UNKNOWN 대체값만 적용한다. NA·UNLIMITED는 임의 대체하지 않는다.
- 승인된 가정은 policyVersion 및 적용값을 별도로 기록한다. 판매 상태 UNKNOWN과 시연 가능 여부는 별개다.
- 내부 추천 조회에서는 원천 및 버전/출처를 보존하고, 실제 필수 제약 검증과 DEMO 적용은 후속 엔진에서 수행한다.

## 6. A02 JSON 예시

아래는 가상의 수시입출금 상품 응답이다. 실제 상품 약관이나 DB 값을 주장하지 않는다. 필수 응답 구조와 null 상태 처리 예시다.

```http
GET /api/v1/products/33333333-3333-4333-8333-333333333333
Authorization: Bearer <JWT>
```

```json
{
  "data": {
    "summary": {
      "productId": "33333333-3333-4333-8333-333333333333",
      "catalogKey": "예시은행:EXAMPLE-CASH",
      "productCode": "EXAMPLE-CASH",
      "productName": "예시 수시입출금 상품",
      "providerName": "예시은행",
      "assetClass": "CASH",
      "active": true,
      "saleStatus": "UNKNOWN",
      "riskGrade": null,
      "termsAsOf": null,
      "catalogVersion": "EXAMPLE_V1",
      "options": [{
        "optionCode": "EXAMPLE-OPEN",
        "paymentMode": "FLEXIBLE",
        "active": true,
        "termMonths": null,
        "paymentTermMonths": null,
        "rules": {},
        "fieldProvenance": {
          "paymentMode": {"status":"KNOWN"},
          "termMonths": {"status":"NA"},
          "paymentTermMonths": {"status":"NA"}
        },
        "demoEffective": null
      }],
      "warnings": ["실제 판매 가능 여부 미확인"],
      "sourceVerified": false,
      "demoSaleAvailable": false
    },
    "terms": {
      "description": null,
      "preferentialTerms": null,
      "minAmount": null,
      "maxAmount": null,
      "principalGuaranteed": null,
      "depositProtected": null,
      "depositProtectionRule": null,
      "baseRate": null,
      "maxPreferredRate": null,
      "preferredRateCondition": null,
      "balanceRateTiers": null,
      "interestPaymentCycle": null,
      "interestCalculationType": null,
      "paymentChangeable": null,
      "paymentSuspendable": null,
      "additionalPaymentAllowed": null,
      "partialWithdrawalAllowed": null,
      "fullWithdrawalAllowed": null,
      "settlementDays": null,
      "withdrawalRule": null,
      "taxRule": null
    },
    "fieldProvenance": {"baseRate":{"status":"UNKNOWN"}},
    "demoOverrides": {},
    "sourceUrl": null,
    "sourceAttributes": {},
    "sourceAttributeStatus": {
      "description":"UNKNOWN", "preferentialTerms":"UNKNOWN",
      "minAmount":"UNKNOWN", "maxAmount":"UNKNOWN",
      "principalGuaranteed":"UNKNOWN", "depositProtected":"UNKNOWN",
      "depositProtectionRule":"UNKNOWN", "baseRate":"UNKNOWN",
      "maxPreferredRate":"UNKNOWN", "preferredRateCondition":"UNKNOWN",
      "balanceRateTiers":"UNKNOWN", "interestPaymentCycle":"UNKNOWN",
      "interestCalculationType":"UNKNOWN", "paymentChangeable":"UNKNOWN",
      "paymentSuspendable":"UNKNOWN", "additionalPaymentAllowed":"UNKNOWN",
      "partialWithdrawalAllowed":"UNKNOWN", "fullWithdrawalAllowed":"UNKNOWN",
      "settlementDays":"UNKNOWN", "withdrawalRule":"UNKNOWN", "taxRule":"UNKNOWN"
    },
    "effectiveTerms": {
      "description":null,"preferentialTerms":null,"minAmount":null,"maxAmount":null,
      "principalGuaranteed":null,"depositProtected":null,"depositProtectionRule":null,
      "baseRate":null,"maxPreferredRate":null,"preferredRateCondition":null,
      "balanceRateTiers":null,"interestPaymentCycle":null,"interestCalculationType":null,
      "paymentChangeable":null,"paymentSuspendable":null,"additionalPaymentAllowed":null,
      "partialWithdrawalAllowed":null,"fullWithdrawalAllowed":null,"settlementDays":null,
      "withdrawalRule":null,"taxRule":null
    },
    "sourceVerified": false
  }
}
```

적금·펀드·보험은 동일한 최상위 구조에서 summary.assetClass 및 terms를 §3의 해당 유형으로 교체한다. 보험의 terms.refundQuotes는 §4 배열로 구성한다.

## 7. HTTP 상태 및 Error DTO

| HTTP | code | A01 | A02 | 조건 |
|---|---|---|---|---|
| 200 | — | O | O | 정상 조회 (A01 빈 결과 포함) |
| 400 | INVALID_INPUT | O | O | Query/UUID 형식·범위 오류 |
| 401 | UNAUTHENTICATED | O | O | JWT 누락·만료·유효하지 않음 |
| 403 | FORBIDDEN | O | O | 기능 접근 권한 없음 |
| 404 | NOT_FOUND | X | O | 상품 미존재 |
| 503 | UPSTREAM_UNAVAILABLE | O | O | 필수 저장소 조회 장애 |
| 500 | INTERNAL_SERVER_ERROR | O | O | 내부 오류·상품 데이터 구조 불일치 (추가 제안) |

| Error 필드 | Java 타입 | 필수 |
|---|---|---|
| code | String | Y |
| message | String | Y |
| details | Map<String,Object> | N |
| traceId | String | Y |

```json
{
  "code": "INVALID_INPUT",
  "message": "페이지 번호는 0 이상이어야 합니다.",
  "details": {"field":"page"},
  "traceId": "example-trace-id"
}
```

```json
{
  "code": "NOT_FOUND",
  "message": "해당 금융상품을 찾을 수 없습니다.",
  "traceId": "example-trace-id"
}
```

```json
{"data":{"items":[],"page":0,"size":20,"totalElements":0}}
```

오류에 SQL, 스택 트레이스, DB 비밀번호, JWT 등 민감정보를 반환하지 않는다. 기존 공통 예외 처리 및 인증 실패 응답을 재사용한다.

## 8. DB 연계 및 구현 기준

서비스 DB: `woori_child_asset`. Mock MyData DB와 직접 연동하지 않는다.

| 테이블 | F01 사용 |
|---|---|
| products | 공통 상품 및 출처 |
| product_options | 가입 옵션·납입 조건·출처 |
| cash_terms | 수시입출금 상세 |
| deposit_savings_terms | 적금 상세 |
| fund_terms | 펀드 상세 |
| fund_total_return_indices | 내부 원천 시계열 조회 (외부 응답 제외) |
| insurance_terms | 보험 상세 |
| insurance_refund_quotes | 보험 옵션별 환급표 |
| insurance_refund_values | 환급표별 환급금 |

매핑: category=CASH/SAVINGS/FUND/SAVINGS_INSURANCE, asset_class=CASH/SAVINGS/BOND_FUND/EQUITY_FUND/INSURANCE. 유형 일치 및 각 상품의 상세 행 1개를 검증한다. snake_case DB 컬럼은 위 표의 camelCase API 필드로 명시 매핑한다. productId는 products.id이고 외부 상품코드와 혼동하지 않는다.

추천 구현과 분리된 상품 조회 인터페이스를 제공하고 Controller → QueryService → Repository 구조를 사용한다. 읽기 트랜잭션에서 일관된 상품/옵션/상세를 조회한다. JPA Entity를 직접 응답으로 직렬화하지 않는다. 팀 기존 DDL을 우선하고 임의 신규 테이블 또는 ddl-auto=create/update를 사용하지 않는다. 실제 Java 자료형과 JSON 컬럼 구조는 DDL·seed·공통 모듈을 확인하여 매핑한다.

## 9. 테스트 및 완료 기준

- [ ] JWT 정상/누락/만료/권한 오류, 공통 Error 구조 검증
- [ ] 기본 목록 및 5개 자산군별 조회
- [ ] 납입 방식 3종 및 NULL 처리, 비활성 옵션 필터 제외
- [ ] 복합 AND 필터, active=true/false 및 기본값 검증
- [ ] 상품 단위 페이지네이션, 복수 옵션 중복 방지, 안정적 정렬
- [ ] 빈 결과 및 마지막 페이지 초과, 전체 매칭 수 유지
- [ ] page/size/Enum/Boolean 오류 → 400
- [ ] A02 5개 자산군 상세 조회, 유형별 DTO 구조
- [ ] 적금 복수 옵션 조회, 상품 ID+optionCode 식별
- [ ] 보험 옵션과 환급표·환급값 연결, DEMO/INACTIVE 표시
- [ ] 존재하지 않는 UUID → 404, 잘못된 UUID → 400
- [ ] 비활성 상품 상세 조회
- [ ] UNKNOWN/NA/UNLIMITED/null/실제 0 및 false 구분
- [ ] 승인되지 않은 DEMO 가정값 미적용
- [ ] 금액·금리·기간 단위 검증 및 원천 출처 보존
- [ ] 상세 행 누락·불일치 오류 및 저장소 장애 처리
- [ ] 실제 DB 연동 및 N+1 방지 확인
- [ ] 기존 DB 데이터 변경 없음, 공통 인증 및 API 응답 호환 확인

테스트는 JUnit 및 프로젝트 기존 테스트 규칙을 따르며 Repository/Service/Controller 단위 및 MySQL 통합 테스트를 포함한다. 현재 적재 건수(사용자 검증 기준 14상품, 16옵션, 보험 환급표 2개 및 환급값 24개)는 로컬 smoke test 참고용이며 변경 가능한 seed 건수를 비즈니스 로직에 하드코딩하지 않는다.

## 10. 기존 통합 API v0.1 대비 변경 및 협의 사항

| 항목 | 변경/결정 |
|---|---|
| AssetClass | INSURANCE 추가 |
| PaymentMode | MONTHLY 추가, 응답 paymentMode null 허용 |
| ProductSummary | providerName 필수 추가, active 운영 상태로 매핑 |
| ProductOption | active, paymentTermMonths 추가 |
| ProductPage | 기존 4개 필드 및 Long 타입 유지 |
| ProductDetail | 기존 Map 구조 유지, 유형별 내부 필드 확정안 |
| rules | 최신 DB의 추가 납입 조건 매핑 |
| 보험 | terms.refundQuotes 및 Quote/Value DTO 추가 |
| 필터 | active 기본 true, 납입 방식은 활성 옵션 기준 |
| 정렬 | 자산군→상품코드→UUID |
| 인증 | BE1 JWT 공통 인증, 개인 금융 권한 검증은 카탈로그에 요구하지 않는 안 |
| 예외 | 팀 공통 코드 우선, 500 INTERNAL_SERVER_ERROR 추가 제안 |
| 가정값 | 원천 유지, 미승인 DEMO 가정 미적용 |

FE와 추가 응답 필드, 보험 표시, 필터 의미를 확인하고 BE1과 JWT·공통 오류 응답 구현을 확인한다. catalogVersion 필수값, 실제 JSON provenance 구조, dataMode 값 및 DDL nullable 범위는 구현 전에 실제 저장소·DB와 대조한다. 본 문서는 기존 팀 API 초안을 상세화한 기준안이지 팀 승인 또는 실행 테스트 완료를 의미하지 않는다. 현재 Git 소스코드 및 실행 환경을 직접 검증하지 않았으며 F02 이후 API 계약은 변경하지 않는다.
