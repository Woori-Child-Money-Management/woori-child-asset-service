# DB명세서 및 DB모델링

개발 환경의 논리 DB는 **우리 서비스용 `woori_child_asset`**과 **금융모의서버용 `mock_mydata`**로 분리한다. 각 서버는 자신의 DB에 연결하고, 은행·카드 원천은 금융모의서버의 HTTP API로 조회한다. DB 간 물리 FK나 JOIN을 사용하지 않는다.

- [우리 서비스 DB ERD](#1-우리-서비스-db-erd-dbml)
- [금융모의서버 DB ERD](#3-금융모의서버-db-erd)
- [개발서버 배포와 초기 적재](architecture.md#개발서버-배포-구성)

DB-01~51은 기존 우리 서비스 기준이다. DB-01~06은 BE1, DB-07~13은 BE2의 쓰기 책임으로 정리한다. DB-05는 BE1이 연결과 Mock 식별자를 관리하고 BE2는 공개 인터페이스로 connectionId를 받는다. DB-07~08은 BE2 수집 실행·품질, DB-09~13은 BE2가 HTTP로 받아 검증·정규화·저장하는 원천 사본이다. 금융모의서버 DB의 모의 계좌·거래·카드 청구 행은 별도 원천이다. 서비스 DB의 P2 테이블은 후속 실행의 참조와 처리 내역 설계에 해당한다.

기준은 **팀 ERD v5.2 통합안**이다. 기존 DB-01~40을 유지하고 BE3 기존 9개 테이블을 확장했다. 새 테이블 11개에 DB-41~51을 부여해 총 **51개 테이블**을 정리했다. **2026-12-03 BE1 추가 설계 제안**으로 `auth_sessions`, `refresh_tokens` 2개를 추가한다(후보 DB-52~53, 승인 시 53개). 기존 번호와 다른 모듈의 컬럼은 유지한다. 아래 BE1 변경은 [상세 명세](features/family-and-mydata/README.md) 기준의 팀 리뷰용이며 아직 SQL 적용·ERD 이미지 갱신·구현 완료를 뜻하지 않는다.

- **P0**에는 수시입출금·적금·펀드 상세와 추천 정책 버전을 포함한다. 펀드 월말 총수익지수는 산정 방식에 따라 선택한다.
- **보험 추천 확장**의 상세·환급표 구조와 **P2** 모의 가입·모의금융 요청·만기 수령 테이블도 ERD에 표시한다. 전체 구조의 문서화와 MVP 구현·마이그레이션 승인은 별도다.
- 원화는 `BIGINT`, 금리·연수익률은 소수 비율 `DECIMAL`로 기록한다. 3.2%는 `0.032`다. 지급일은 `DATE`, 시각은 UTC `DATETIME(6)`이다. 원천 미확인 `UNKNOWN`, 적용 불가 `NA`, 한도 없음 `UNLIMITED`는 0·false와 구분한다. 승인된 대체값이 없는 필수 미확인 상품은 추천 후보에서 제외한다.

## DB-01 — users (보호자)

로그인과 가족 서비스에서 사용하는 보호자 계정. 로그인 구현 시 사전 등록 시드 계정 및 BCrypt 해시를 사용한다. **로그인 보류 기간에는 데모 계정을 `password_hash = NULL`로 시드한다(DEC-BE1-003).** 이메일 정규화(trim·소문자), 중복 검증 후 UNIQUE 적용. `password_hash`는 향후 SSO 호환을 위해 nullable 유지. `status`는 ACTIVE 호환값만 사용하며 정지/관리자 기능은 제외한다.

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| id | CHAR(36) | NO | PK |
| email | VARCHAR(254) | NO | UNIQUE (V4 적용) |
| password_hash | VARCHAR(255) | YES | - |
| display_name | VARCHAR(80) | NO | - |
| status | VARCHAR(20) | NO | - |
| created_at | DATETIME(6) | NO | - |


## DB-02 — families (가족 그룹)

서비스 이용과 가구 분석의 기준이 되는 가족. 별도 status 컬럼 없이 활성 구성원 0명이면 비활성으로 판정한다.

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| id | CHAR(36) | NO | PK |
| created_at | DATETIME(6) | NO | - |


## DB-03 — family_members (가족 보호자)

가족 소속, 모임장과 초대 보호자의 역할 및 탈퇴 상태. `role=OWNER/INVITED_GUARDIAN`, `status=ACTIVE/LEFT`. `INDEX(user_id, status)` 추가 제안. 가족당 활성 보호자 최대 2명·OWNER 1명, 사용자당 활성 가족 최대 1개를 가족/사용자 행 잠금으로 보장한다.

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| family_id | CHAR(36) | NO | PK, FK |
| user_id | CHAR(36) | NO | PK, FK |
| role | VARCHAR(20) | NO | - |
| status | VARCHAR(20) | NO | - |
| joined_at | DATETIME(6) | NO | - |
| left_at | DATETIME(6) | YES | - |
| guardian_relationship | VARCHAR(6) | YES | CHECK: MOTHER 또는 FATHER |


## DB-04 — family_invitations (가족 초대)

가족 연결 요청과 초대 처리 이력. 초대 토큰 원문 대신 SHA-256 hex 해시만 저장한다. `PENDING/ACCEPTED/CANCELED`, 만료는 시각 기준 계산. 신규 `UNIQUE(token_hash)` 제안.

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| id | CHAR(36) | NO | PK |
| family_id | CHAR(36) | NO | FK |
| inviter_user_id | CHAR(36) | NO | FK |
| invitee_user_id | CHAR(36) | YES | FK |
| token_hash | CHAR(64) | NO | UNIQUE (제안) |
| status | VARCHAR(20) | NO | - |
| expires_at | DATETIME(6) | NO | - |
| accepted_at | DATETIME(6) | YES | - |
| created_at | DATETIME(6) | NO | - |


## DB-05 — finance_connections (금융정보 연결)

보호자별 금융기관·업권 연결과 유효 상태. **BE1 쓰기 전용**, `UNIQUE(user_id, institution_code, sector)`(V4 적용). `AVAILABLE/CONNECTED/DISCONNECTED`, 만료 시 유효 상태를 계산(EXPIRED 응답 전용). AVAILABLE의 connected_at은 NULL, CONNECTED는 subject_key·connected_at·expires_at 필수. 철회/탈퇴 시 연결 행을 삭제하지 않고 DISCONNECTED로 변경한다. `subject_key`는 Mock 식별자이며 실제 금융기관 토큰이 아니므로 FE·JWT·LLM·로그에 노출하지 않는다. `resource_keys`는 연결에 속한 Mock 계좌·카드 키 JSON 배열이며, BE1이 `FinanceAccessApi`의 허용 키로 명시 전달한다(DEC-BE1-003).

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| id | CHAR(36) | NO | PK |
| user_id | CHAR(36) | NO | FK |
| institution_code | VARCHAR(40) | NO | - |
| sector | VARCHAR(16) | NO | - |
| subject_key | VARCHAR(128) | YES | V4 추가 |
| resource_keys | JSON | YES | V4 추가 |
| status | VARCHAR(20) | NO | - |
| connected_at | DATETIME(6) | YES | V4에서 NOT NULL 완화 |
| expires_at | DATETIME(6) | YES | - |
| disconnected_at | DATETIME(6) | YES | - |


## DB-06 — finance_consents (수집·분석·공유 동의)

보호자가 가족 그룹에 제공한 수집·분석·공유 동의 및 철회 이력. `consent_type=MYDATA_CONNECTION/ANALYSIS/FAMILY_SHARE`. `scope_snapshot`은 유형별 정규화 JSON이며 FAMILY_SHARE 수신자 `recipientGuardianId`를 포함한다. 원문 비밀번호·토큰은 저장하지 않는다. `INDEX(family_id, user_id, consent_type)` 추가 제안. 상태는 revoked_at/expires_at으로 계산하고 가족 행 잠금으로 유형별 유효 동의 1건을 보장한다. 기존 scope/등록시각은 유지하고 철회·재동의 이력을 보존한다.

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| id | CHAR(36) | NO | PK |
| family_id | CHAR(36) | NO | FK |
| user_id | CHAR(36) | NO | FK |
| consent_type | VARCHAR(24) | NO | - |
| policy_version | VARCHAR(32) | NO | - |
| scope_snapshot | JSON | NO | - |
| granted_at | DATETIME(6) | NO | - |
| expires_at | DATETIME(6) | YES | - |
| revoked_at | DATETIME(6) | YES | - |


## DB-07 — finance_collection_runs (금융 수집 실행)

독립 Mock HTTP 호출의 실행 결과와 요청 기간

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| id | CHAR(36) | NO | PK |
| connection_id | CHAR(36) | NO | FK |
| family_id | CHAR(36) | NO | FK |
| date_from | DATE | NO | - |
| date_to | DATE | NO | - |
| status | VARCHAR(20) | NO | - |
| failure_code | VARCHAR(50) | YES | - |
| started_at | DATETIME(6) | NO | - |
| completed_at | DATETIME(6) | YES | - |


## DB-08 — finance_collection_months (월별 수집 품질)

수집 실행·자료 유형·월별 완전성과 정상 0건 상태

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| id | CHAR(36) | NO | PK |
| run_id | CHAR(36) | NO | FK |
| resource_type | VARCHAR(24) | NO | - |
| resource_key | VARCHAR(128) | NO | - |
| month_start | DATE | NO | - |
| status | VARCHAR(24) | NO | - |
| source_row_count | INT | YES | - |
| is_page_complete | BOOLEAN | NO | - |
| failure_code | VARCHAR(50) | YES | - |


## DB-09 — bank_accounts (은행 계좌)

은행 원천의 계좌 식별 및 소유 연결

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| id | CHAR(36) | NO | PK |
| connection_id | CHAR(36) | NO | FK |
| source_account_key | VARCHAR(128) | NO | - |
| display_label | VARCHAR(80) | YES | - |
| currency_code | CHAR(3) | NO | - |


## DB-10 — bank_transactions (은행 거래)

분석 대상 은행 입출금과 취소·정정 연결 근거

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| id | CHAR(36) | NO | PK |
| account_id | CHAR(36) | NO | FK |
| source_transaction_key | VARCHAR(128) | NO | - |
| transaction_date | DATE | NO | - |
| transaction_at | DATETIME(6) | YES | - |
| direction | VARCHAR(8) | NO | - |
| transaction_type | VARCHAR(24) | NO | - |
| transaction_method | VARCHAR(24) | YES | - |
| currency_code | CHAR(3) | NO | - |
| amount_krw | BIGINT | YES | - |
| original_fx_amount | DECIMAL(23,6) | YES | - |
| balance_after_krw | BIGINT | YES | - |
| original_memo | VARCHAR(255) | YES | - |
| normalized_memo | VARCHAR(255) | YES | - |
| counterparty_account_key | VARCHAR(128) | YES | - |
| source_original_key | VARCHAR(128) | YES | - |
| card_billing_hint | VARCHAR(128) | YES | - |


## DB-11 — cards (카드)

카드 원천의 보유 카드 식별 및 소유 연결

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| id | CHAR(36) | NO | PK |
| connection_id | CHAR(36) | NO | FK |
| source_card_key | VARCHAR(128) | NO | - |
| display_label | VARCHAR(80) | YES | - |


## DB-12 — card_statements (카드 청구서)

카드별 청구월과 은행 카드대금 대조 정보

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| id | CHAR(36) | NO | PK |
| card_id | CHAR(36) | NO | FK |
| source_statement_key | VARCHAR(128) | NO | - |
| billing_month | DATE | NO | - |
| billed_total_krw | BIGINT | YES | - |
| payment_account_hint | VARCHAR(128) | YES | - |


## DB-13 — card_statement_items (카드 청구 상세)

가맹점별 당월 청구분과 할부·취소 정보

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| id | CHAR(36) | NO | PK |
| statement_id | CHAR(36) | NO | FK |
| source_item_key | VARCHAR(128) | NO | - |
| source_approval_key | VARCHAR(128) | YES | - |
| source_original_item_key | VARCHAR(128) | YES | - |
| merchant_name | VARCHAR(160) | YES | - |
| used_on | DATE | YES | - |
| currency_code | CHAR(3) | NO | - |
| billed_amount_krw | BIGINT | YES | - |
| original_purchase_amount_krw | BIGINT | YES | - |
| original_fx_amount | DECIMAL(23,6) | YES | - |
| installment_no | INT | YES | - |
| installment_count | INT | YES | - |
| adjustment_type | VARCHAR(24) | YES | - |
| adjustment_included_in_amount | BOOLEAN | YES | - |


## DB-14 — children (자녀)

최초 승인 후 가족에 등록되는 자녀 기본 정보

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| id | CHAR(36) | NO | PK |
| family_id | CHAR(36) | NO | FK |
| display_name | VARCHAR(80) | NO | - |
| birth_date | DATE | NO | - |
| created_at | DATETIME(6) | NO | - |


## DB-15 — goals (자녀 목표)

자녀별 목표금액·목표일 및 설정 예산

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| id | CHAR(36) | NO | PK |
| child_id | CHAR(36) | NO | FK |
| title | VARCHAR(30) | NO | - |
| target_amount_krw | BIGINT | NO | - |
| target_date | DATE | NO | - |
| monthly_budget_krw | BIGINT | NO | - |
| status | VARCHAR(16) | NO | - |
| active_child_id | CHAR(36) | YES | - |
| created_at | DATETIME(6) | NO | - |
| updated_at | DATETIME(6) | NO | - |


## DB-16 — finance_analysis_scopes (가구 분석 범위)

보호자·동의·금융정보 범위와 산식 버전을 묶은 비교 기준

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| family_id | CHAR(36) | NO | PK, FK |
| scope_key | CHAR(64) | NO | PK |
| scope_snapshot | JSON | NO | - |
| calculation_version | VARCHAR(32) | NO | - |
| created_at | DATETIME(6) | NO | - |


## DB-17 — finance_analyses (가구 재무 확정본)

보호자 검토를 마친 2~3개 완료월의 분석 결과

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| id | CHAR(36) | NO | PK |
| family_id | CHAR(36) | NO | FK |
| scope_key | CHAR(64) | NO | FK |
| analysis_months | JSON | NO | - |
| availability_code | VARCHAR(16) | NO | - |
| status | VARCHAR(16) | NO | - |
| monthly_avg_income_krw | BIGINT | NO | - |
| monthly_avg_fixed_expense_krw | BIGINT | NO | - |
| monthly_available_krw | BIGINT | NO | - |
| is_initial_baseline | BOOLEAN | NO | - |
| initial_baseline_family_id | CHAR(36) | YES | - |
| confirmed_by_user_id | CHAR(36) | NO | FK |
| confirmed_at | DATETIME(6) | NO | - |


## DB-18 — finance_analysis_decisions (분석 항목 확정 내역)

확정본에 사용한 거래 참조와 최종 분류·포함 여부

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| analysis_id | CHAR(36) | NO | PK, FK |
| source_item_key | CHAR(64) | NO | PK |
| review_group_key | VARCHAR(80) | YES | - |
| month_start | DATE | NO | - |
| category | VARCHAR(24) | NO | - |
| is_included | BOOLEAN | NO | - |
| applied_amount_krw | BIGINT | YES | - |
| reason_code | VARCHAR(40) | YES | - |


## DB-19 — finance_monthly_values (월별 가용금액 확정값)

가족·분석 범위별 완료월 집계와 변화 감지 입력

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| family_id | CHAR(36) | NO | PK, FK |
| scope_key | CHAR(64) | NO | PK, FK |
| month_start | DATE | NO | PK |
| total_income_krw | BIGINT | NO | - |
| total_fixed_expense_krw | BIGINT | NO | - |
| available_krw | BIGINT | NO | - |
| status | VARCHAR(16) | NO | - |
| confirmed_at | DATETIME(6) | NO | - |


## DB-20 — risk_preferences (고객 성향·선호)

보호자별 투자유형과 내부 선호의 버전 이력

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| id | CHAR(36) | NO | PK |
| user_id | CHAR(36) | NO | FK |
| revision_no | INT | NO | - |
| investor_type | VARCHAR(24) | NO | - |
| preferences | JSON | NO | - |
| created_at | DATETIME(6) | NO | - |
| income_stability_score | SMALLINT | YES | - |
| preference_type | VARCHAR(24) | YES | - |

인덱스·기본값 — UNIQUE `(user_id, revision_no)`


## DB-21 — products (상품 카탈로그)

MVP 추천 상품의 기본 정보와 상세·우대조건

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| id | CHAR(36) | NO | PK |
| product_code | VARCHAR(50) | NO | - |
| name | VARCHAR(120) | NO | - |
| provider_name | VARCHAR(100) | NO | - |
| category | VARCHAR(24) | NO | - |
| description | TEXT | YES | - |
| preferential_terms | TEXT | YES | - |
| status | VARCHAR(16) | NO | - |
| asset_class | VARCHAR(24) | YES | - |
| eligibility_rule | JSON | YES | - |
| sale_available | BOOLEAN | YES | - |
| terms_as_of | DATE | YES | - |
| source_url | TEXT | YES | - |
| source_verified | BOOLEAN | NO | - |
| catalog_version | VARCHAR(40) | YES | - |
| source_attributes | JSON | YES | - |

인덱스·기본값 — UNIQUE `(provider_name, product_code)`, INDEX `(asset_class, status, sale_available)`, `source_verified` DEFAULT `false`


## DB-22 — product_options (상품 가입 옵션)

추천 필터와 시뮬레이션에서 검사하는 상품별 선택 조건

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| id | CHAR(36) | NO | PK |
| product_id | CHAR(36) | NO | FK |
| option_code | VARCHAR(50) | NO | - |
| min_monthly_krw | BIGINT | YES | - |
| max_monthly_krw | BIGINT | YES | - |
| min_term_months | INT | YES | - |
| max_term_months | INT | YES | - |
| redemption_days | INT | YES | - |
| eligibility_rules | JSON | NO | - |
| return_scenario_rules | JSON | NO | - |
| status | VARCHAR(16) | NO | - |
| payment_type | VARCHAR(16) | YES | - |
| term_months | INT | YES | - |
| payment_term_months | INT | YES | - |
| min_initial_amount | BIGINT | YES | - |
| min_additional_amount | BIGINT | YES | - |
| max_total_krw | BIGINT | YES | - |
| base_annual_rate | DECIMAL(12,8) | YES | - |
| max_preferred_rate | DECIMAL(12,8) | YES | - |
| preferred_rate_condition | JSON | YES | - |
| payment_cycle | VARCHAR(20) | YES | - |
| payment_changeable | BOOLEAN | YES | - |
| payment_suspendable | BOOLEAN | YES | - |
| additional_payment_allowed | BOOLEAN | YES | - |
| payment_condition_rules | JSON | YES | - |
| field_provenance | JSON | YES | - |
| option_condition_overrides | JSON | YES | - |

인덱스·기본값 — UNIQUE `(product_id, option_code)`


## DB-23 — recommendation_runs (상품 추천 실행)

작성 중 목표·예산과 성향 버전을 바인딩한 추천 요청

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| id | CHAR(36) | NO | PK |
| family_id | CHAR(36) | NO | FK |
| requested_by_user_id | CHAR(36) | NO | FK |
| draft_key | CHAR(36) | NO | - |
| confirmed_analysis_id | CHAR(36) | NO | FK |
| risk_preference_id | CHAR(36) | NO | FK |
| target_input_snapshot | JSON | NO | - |
| status | VARCHAR(20) | NO | - |
| created_at | DATETIME(6) | NO | - |
| policy_version_id | CHAR(36) | YES | FK |
| catalog_version | VARCHAR(40) | YES | - |
| mode | VARCHAR(8) | YES | - |
| insurance_opt_in | BOOLEAN | YES | - |
| insurance_risk_acknowledged | BOOLEAN | YES | - |
| insurance_acknowledged_at | DATETIME(6) | YES | - |
| insurance_notice_version | VARCHAR(40) | YES | - |
| monthly_budget_krw | BIGINT | YES | - |
| unallocated_krw | BIGINT | YES | - |
| catalog_snapshot | JSON | YES | - |
| allocation_snapshot | JSON | YES | - |
| product_scores | JSON | YES | - |
| result_summary | JSON | YES | - |
| household_budget_snapshot | JSON | YES | - |
| input_hash | CHAR(64) | YES | - |
| expires_at | DATETIME(6) | YES | - |

인덱스·기본값 — INDEX `(family_id, draft_key, created_at)`, INDEX `input_hash`


## DB-24 — recommendation_candidates (상품 추천 후보)

한 추천 실행에서 반환하는 순위별 조합 후보

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| id | CHAR(36) | NO | PK |
| run_id | CHAR(36) | NO | FK |
| rank_no | INT | NO | - |
| score_details | JSON | YES | - |
| candidate_key | CHAR(64) | YES | - |
| score | DECIMAL(12,6) | YES | - |
| expected_amount_krw | BIGINT | YES | - |
| pessimistic_amount_krw | BIGINT | YES | - |
| optimistic_amount_krw | BIGINT | YES | - |
| warnings_json | JSON | YES | - |
| recommendation_reasons | JSON | YES | - |

인덱스·기본값 — UNIQUE `(run_id, rank_no)`, UNIQUE `(run_id, candidate_key)`


## DB-25 — recommendation_candidate_items (후보 구성 상품)

선택 후보 안에서 편집할 수 있는 상품 옵션과 최초 배분

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| candidate_id | CHAR(36) | NO | PK, FK |
| product_option_id | CHAR(36) | NO | PK, FK |
| proposed_monthly_krw | BIGINT | NO | - |
| term_months | INT | YES | - |
| option_snapshot | JSON | NO | - |
| forecast_snapshot | JSON | YES | - |
| product_score_snapshot | JSON | YES | - |


## DB-26 — plan_simulations (계획 계산 결과)

최초 편집 A05와 기존 계획 감액 A09의 검증된 계산 스냅샷

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| id | CHAR(36) | NO | PK |
| calculation_type | VARCHAR(16) | NO | - |
| candidate_id | CHAR(36) | YES | FK |
| base_plan_id | CHAR(36) | YES | FK |
| base_revision_no | INT | YES | FK |
| target_amount_krw | BIGINT | NO | - |
| target_date | DATE | NO | - |
| budget_krw | BIGINT | NO | - |
| allocated_krw | BIGINT | NO | - |
| unallocated_krw | BIGINT | NO | - |
| remaining_cut_krw | BIGINT | YES | - |
| expected_amount_krw | BIGINT | YES | - |
| shortfall_krw | BIGINT | YES | - |
| status | VARCHAR(20) | NO | - |
| can_confirm | BOOLEAN | NO | - |
| violations | JSON | NO | - |
| allocation_snapshot | JSON | NO | - |
| scenario_snapshot | JSON | YES | - |
| created_at | DATETIME(6) | NO | - |
| valid_until | DATETIME(6) | YES | - |
| run_id | CHAR(36) | YES | FK |
| policy_version_id | CHAR(36) | YES | FK |
| catalog_version | VARCHAR(40) | YES | - |
| risk_preference_id | CHAR(36) | YES | FK |
| requested_by_user_id | CHAR(36) | YES | FK |
| input_snapshot | JSON | YES | - |
| input_hash | CHAR(64) | YES | - |
| household_budget_snapshot | JSON | YES | - |
| forecast_basis | VARCHAR(24) | YES | - |
| registered_assets_krw | BIGINT | YES | - |
| secured_maturity_amount_krw | BIGINT | YES | - |
| warnings_json | JSON | YES | - |


## DB-27 — initial_plan_intents (최초 구성 확인안)

최초 구성 확인안의 공통 스키마. 현재 G05는 BE2 작성안과 BE3 미리보기를 연결해 모임장의 확인으로 저장한다.

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| id | CHAR(36) | NO | PK |
| family_id | CHAR(36) | NO | FK |
| draft_key | CHAR(36) | NO | - |
| revision_no | INT | NO | - |
| existing_child_id | CHAR(36) | YES | FK |
| simulation_id | CHAR(36) | NO | FK |
| child_goal_snapshot | JSON | NO | - |
| required_approver_ids | JSON | NO | - |
| status | VARCHAR(20) | NO | - |
| open_draft_key | CHAR(36) | YES | - |
| applied_draft_key | CHAR(36) | YES | - |
| first_confirmed_at | DATETIME(6) | YES | - |
| expires_at | DATETIME(6) | YES | - |
| confirmed_plan_id | CHAR(36) | YES | FK |
| created_at | DATETIME(6) | NO | - |


## DB-28 — initial_plan_confirmations (최초 구성 승인)

최초 확인안에 대한 기록용 공통 스키마. 현재 G05는 승인 회차를 만들지 않고 `be2_initial_plan_confirmation_requests`에 요청과 확정 응답의 스냅샷을 저장한다.

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| intent_id | CHAR(36) | NO | PK, FK |
| user_id | CHAR(36) | NO | PK, FK |
| confirmed_at | DATETIME(6) | NO | - |


## DB-29 — plans (자녀 포트폴리오)

목표의 최초 확정부터 변경까지 유지되는 현재 계획 식별자

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| id | CHAR(36) | NO | PK |
| goal_id | CHAR(36) | NO | FK |
| created_at | DATETIME(6) | NO | - |


## DB-30 — plan_revisions (포트폴리오 확정 버전)

확정 배분과 목표일 전망의 불변 버전 내역

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| plan_id | CHAR(36) | NO | PK, FK |
| revision_no | INT | NO | PK |
| simulation_id | CHAR(36) | NO | FK |
| is_current | BOOLEAN | NO | - |
| current_plan_key | CHAR(36) | YES | - |
| monthly_contribution_krw | BIGINT | NO | - |
| target_amount_krw | BIGINT | NO | - |
| target_date | DATE | NO | - |
| expected_amount_krw | BIGINT | YES | - |
| shortfall_krw | BIGINT | YES | - |
| surplus_krw | BIGINT | YES | - |
| achievement_rate | DECIMAL(14,6) | YES | - |
| confirmed_at | DATETIME(6) | NO | - |
| budget_snapshot_krw | BIGINT | YES | - |
| unallocated_krw | BIGINT | YES | - |
| policy_version_id | CHAR(36) | YES | FK |
| catalog_version | VARCHAR(40) | YES | - |
| forecast_assumptions | JSON | YES | - |
| household_budget_snapshot | JSON | YES | - |
| registered_assets_krw | BIGINT | YES | - |
| secured_maturity_amount_krw | BIGINT | YES | - |
| secured_maturity_snapshot | JSON | YES | - |
| confirmed_by_user_id | CHAR(36) | YES | FK |
| save_request_key | VARCHAR(128) | YES | - |
| save_request_hash | CHAR(64) | YES | - |

인덱스·기본값 — UNIQUE `current_plan_key`, UNIQUE `(plan_id, save_request_key)`


## DB-31 — plan_revision_items (확정 버전 상품 배분)

확정 버전별 상품 납입액과 당시 적용한 조건

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| id | CHAR(36) | NO | PK |
| plan_id | CHAR(36) | NO | FK |
| revision_no | INT | NO | FK |
| product_option_id | CHAR(36) | NO | FK |
| position_no | INT | NO | - |
| monthly_amount_krw | BIGINT | NO | - |
| term_months | INT | YES | - |
| option_snapshot | JSON | NO | - |
| mock_contract_key | VARCHAR(128) | YES | - |
| origin_item_id | CHAR(36) | YES | FK |
| replaces_item_id | CHAR(36) | YES | FK |
| payment_months | INT | YES | - |
| item_status | VARCHAR(16) | YES | - |
| expected_receipt_krw | BIGINT | YES | - |
| forecast_snapshot | JSON | YES | - |

인덱스·기본값 — UNIQUE `(plan_id, revision_no, product_option_id)`, UNIQUE `(plan_id, revision_no, position_no)`


## DB-32 — notification_devices (푸시 단말)

실제 알림 전송에 사용하는 보호자 단말 등록

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| id | CHAR(36) | NO | PK |
| user_id | CHAR(36) | NO | FK |
| token_hash | CHAR(64) | NO | - |
| encrypted_token | VARBINARY(1024) | NO | - |
| registered_at | DATETIME(6) | NO | - |
| disabled_at | DATETIME(6) | YES | - |


## DB-33 — review_events (가구 변화 이벤트)

동일 가구 변화의 푸시 1회와 홈 카드 1건의 공통 기록

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| id | CHAR(36) | NO | PK |
| family_id | CHAR(36) | NO | FK |
| scope_key | CHAR(64) | NO | FK |
| baseline_analysis_id | CHAR(36) | NO | FK |
| direction | VARCHAR(10) | NO | - |
| streak_start_month | DATE | NO | - |
| detected_month | DATE | NO | - |
| status | VARCHAR(20) | NO | - |
| created_at | DATETIME(6) | NO | - |
| closed_by_user_id | CHAR(36) | YES | FK |
| closed_at | DATETIME(6) | YES | - |


## DB-34 — push_deliveries (가구 이벤트 푸시)

가구 이벤트별 발송 상태와 제한적 재시도 기록

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| event_id | CHAR(36) | NO | PK, FK |
| device_id | CHAR(36) | YES | FK |
| status | VARCHAR(28) | NO | - |
| attempt_count | INT | NO | - |
| provider_request_id | VARCHAR(128) | YES | - |
| last_attempted_at | DATETIME(6) | YES | - |
| updated_at | DATETIME(6) | NO | - |


## DB-35 — plan_reviews (자녀별 감액 검토)

요청으로 선택한 자녀의 현재 계획 버전에 대한 감액 작업

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| id | CHAR(36) | NO | PK |
| event_id | CHAR(36) | NO | FK |
| plan_id | CHAR(36) | NO | FK |
| base_revision_no | INT | NO | FK |
| requested_by_user_id | CHAR(36) | NO | FK |
| status | VARCHAR(20) | NO | - |
| failure_code | VARCHAR(50) | YES | - |
| created_at | DATETIME(6) | NO | - |
| completed_at | DATETIME(6) | YES | - |


## DB-36 — plan_review_options (감액 검토 선택지)

BE3 계산 결과를 보호자가 확인할 수 있도록 연결한 옵션

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| id | CHAR(36) | NO | PK |
| review_id | CHAR(36) | NO | FK |
| simulation_id | CHAR(36) | NO | FK |
| comparison_no | INT | NO | - |
| explanation | TEXT | YES | - |
| created_at | DATETIME(6) | NO | - |


## DB-37 — plan_change_approval_rounds (변경 공동 승인 회차)

같은 자녀·기준 버전·선택안과 보호자 집합을 고정한 확인 절차

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| id | CHAR(36) | NO | PK |
| event_id | CHAR(36) | NO | FK |
| option_id | CHAR(36) | NO | FK |
| required_approver_ids | JSON | NO | - |
| status | VARCHAR(20) | NO | - |
| open_event_key | CHAR(36) | YES | - |
| first_confirmed_at | DATETIME(6) | NO | - |
| expires_at | DATETIME(6) | NO | - |
| closed_at | DATETIME(6) | YES | - |


## DB-38 — plan_change_approvals (변경 승인 기록)

회차별 서로 다른 보호자의 승인과 확인 시각

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| approval_round_id | CHAR(36) | NO | PK, FK |
| user_id | CHAR(36) | NO | PK, FK |
| approved_at | DATETIME(6) | NO | - |


## DB-39 — plan_change_apply_requests (변경 적용 재요청 기록)

같은 키의 적용 응답 재사용과 다른 옵션의 키 재사용 충돌 검사

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| event_id | CHAR(36) | NO | PK, FK |
| user_id | CHAR(36) | NO | PK, FK |
| request_key_hash | CHAR(64) | NO | PK |
| option_id | CHAR(36) | NO | FK |
| approval_round_id | CHAR(36) | NO | FK |
| recorded_at | DATETIME(6) | NO | - |


## DB-40 — plan_change_history (확정 계획 변경 이력)

하나의 이벤트에서 한 번만 적용된 계획 변경 기록

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| id | CHAR(36) | NO | PK |
| event_id | CHAR(36) | NO | FK |
| approval_round_id | CHAR(36) | NO | FK |
| plan_id | CHAR(36) | NO | FK |
| base_revision_no | INT | NO | FK |
| new_revision_no | INT | NO | FK |
| applied_at | DATETIME(6) | NO | - |


## DB-41 — cash_terms (수시입출금 상품 상세)

수시입출금 원천 속성. 옵션의 중복 필드는 파생/동기화만, cash_terms가 원천. NULL 상태는 products.source_attributes로 구분

**범위** — P0

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| product_id | CHAR(36) | NO | PK, FK |
| min_amount | BIGINT | YES | - |
| max_amount | BIGINT | YES | - |
| principal_guaranteed | BOOLEAN | YES | - |
| deposit_protected | BOOLEAN | YES | - |
| deposit_protection_rule | JSON | YES | - |
| base_rate | DECIMAL(12,8) | YES | - |
| max_preferred_rate | DECIMAL(12,8) | YES | - |
| preferred_rate_condition | JSON | YES | - |
| balance_rate_tiers | JSON | YES | - |
| interest_payment_cycle | VARCHAR(20) | YES | - |
| interest_calculation_type | VARCHAR(30) | YES | - |
| tax_rule | JSON | YES | - |
| payment_changeable | BOOLEAN | YES | - |
| payment_suspendable | BOOLEAN | YES | - |
| additional_payment_allowed | BOOLEAN | YES | - |
| partial_withdrawal_allowed | BOOLEAN | YES | - |
| full_withdrawal_allowed | BOOLEAN | YES | - |
| settlement_days | INT | YES | - |
| withdrawal_rule | JSON | YES | - |


## DB-42 — deposit_savings_terms (적금 상품 상세)

납입방식·기간별 금리·한도·유연성은 product_options. available_term_months/term_rate_tiers는 옵션 행에서 도출. 옵션별 상이한 상세 조건은 option_condition_overrides에 기록

**범위** — P0

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| product_id | CHAR(36) | NO | PK, FK |
| principal_guaranteed | BOOLEAN | YES | - |
| deposit_protected | BOOLEAN | YES | - |
| deposit_protection_rule | JSON | YES | - |
| interest_calculation_type | VARCHAR(30) | YES | - |
| interest_payment_type | VARCHAR(30) | YES | - |
| tax_rule | JSON | YES | - |
| partial_withdrawal_allowed | BOOLEAN | YES | - |
| early_termination_allowed | BOOLEAN | YES | - |
| early_termination_rate_rule | JSON | YES | - |
| settlement_days | INT | YES | - |


## DB-43 — fund_terms (펀드 상품 상세)

최초/추가/최대 투자액·납입 유연성·존속기간은 product_options. 비용 포함 범위 중복 차감 금지

**범위** — P0

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| product_id | CHAR(36) | NO | PK, FK |
| fund_code | VARCHAR(50) | YES | - |
| fund_type | VARCHAR(32) | YES | - |
| fund_class | VARCHAR(20) | YES | - |
| asset_manager | VARCHAR(100) | YES | - |
| inception_date | DATE | YES | - |
| risk_grade | SMALLINT | YES | - |
| installment_available | BOOLEAN | YES | - |
| return_1y | DECIMAL(12,8) | YES | - |
| return_3y | DECIMAL(12,8) | YES | - |
| return_5y | DECIMAL(12,8) | YES | - |
| return_as_of | DATE | YES | - |
| annual_management_fee | DECIMAL(12,8) | YES | - |
| total_expense_ratio | DECIMAL(12,8) | YES | - |
| synthetic_expense_ratio | DECIMAL(12,8) | YES | - |
| front_end_fee | DECIMAL(12,8) | YES | - |
| back_end_fee | DECIMAL(12,8) | YES | - |
| redemption_fee_rule | JSON | YES | - |
| tax_rule | JSON | YES | - |
| partial_redemption_allowed | BOOLEAN | YES | - |
| full_redemption_allowed | BOOLEAN | YES | - |
| settlement_days | INT | YES | - |
| settlement_days_after_cutoff | INT | YES | - |
| redemption_restriction | JSON | YES | - |
| historical_returns | JSON | YES | - |
| fund_attributes | JSON | YES | - |
| return_assumptions | JSON | YES | - |


## DB-44 — fund_total_return_indices (펀드 월말 총수익지수)

선택적 원천 시계열. 동일 클래스 월말 37개, q10/q50/q90 산정. 승인 가정 사용 시 불필요

**범위** — P0 선택 데이터

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| id | CHAR(36) | NO | PK |
| product_id | CHAR(36) | NO | FK |
| series_version | VARCHAR(40) | NO | - |
| month_end | DATE | NO | - |
| index_value | DECIMAL(24,10) | NO | - |
| source_url | TEXT | YES | - |
| as_of | DATE | NO | - |
| dividends_reinvested | BOOLEAN | NO | - |
| costs_included | BOOLEAN | NO | - |

인덱스·기본값 — UNIQUE `(product_id, series_version, month_end)`


## DB-45 — insurance_terms (저축성 보험 상품 상세)

원화 비변액 월납 일시금만. 보험료 한도·계약기간·납입기간·변경조건은 옵션; 환급값은 quote/values. 공시이율 직접 복리 금지

**범위** — 보험 추천 확장·구현 범위 협의

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| product_id | CHAR(36) | NO | PK, FK |
| insurance_type | VARCHAR(32) | YES | - |
| currency_code | CHAR(3) | YES | - |
| is_variable | BOOLEAN | YES | - |
| payout_type | VARCHAR(20) | YES | - |
| eligible_age_range | JSON | YES | - |
| contract_eligibility_rule | JSON | YES | - |
| sales_channel | VARCHAR(40) | YES | - |
| maturity_payout_rule | JSON | YES | - |
| deposit_protected | BOOLEAN | YES | - |
| deposit_protection_rule | JSON | YES | - |
| minimum_guaranteed_rate | DECIMAL(12,8) | YES | - |
| average_declared_rate | DECIMAL(12,8) | YES | - |
| declared_rate | DECIMAL(12,8) | YES | - |
| rate_as_of | DATE | YES | - |
| expense_rule | JSON | YES | - |
| tax_rule | JSON | YES | - |
| partial_withdrawal_allowed | BOOLEAN | YES | - |
| early_termination_allowed | BOOLEAN | YES | - |
| settlement_days | INT | YES | - |
| withdrawal_penalty | JSON | YES | - |


## DB-46 — insurance_refund_quotes (보험 환급표 버전)

실제 납입 스케줄·보험료·날짜·가입조건 일치 검증. 보험사 환급표/API 결과 불변 보관. 임의 비례·보간 금지

**범위** — 보험 추천 확장·구현 범위 협의

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| id | CHAR(36) | NO | PK |
| product_option_id | CHAR(36) | NO | FK |
| quote_version | VARCHAR(40) | NO | - |
| as_of | DATE | NO | - |
| monthly_premium_krw | BIGINT | NO | - |
| insured_age | SMALLINT | NO | - |
| contract_condition_snapshot | JSON | NO | - |
| premium_schedule | JSON | NO | - |
| premium_term_months | INT | NO | - |
| contract_term_months | INT | NO | - |
| contract_start_date | DATE | NO | - |
| maturity_date | DATE | NO | - |
| condition_hash | CHAR(64) | NO | - |
| source_url | TEXT | YES | - |
| data_mode | VARCHAR(12) | NO | - |

인덱스·기본값 — UNIQUE `(product_option_id, quote_version, condition_hash)`


## DB-47 — insurance_refund_values (보험 시점별 환급액)

12/36/60개월 보증 해지 및 목표일 시나리오. 기준=평균과 현재 중 낮은 이율, 낙관=현재, 비관=보증. 금리확정형 동일. 상호 배타 만기/해지 중복 합산 금지

**범위** — 보험 추천 확장·구현 범위 협의

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| id | CHAR(36) | NO | PK |
| quote_id | CHAR(36) | NO | FK |
| elapsed_months | INT | NO | - |
| refund_date | DATE | NO | - |
| available_on | DATE | NO | - |
| payout_type | VARCHAR(16) | NO | - |
| scenario | VARCHAR(16) | NO | - |
| payout_key | VARCHAR(80) | NO | - |
| refund_amount_krw | BIGINT | NO | - |
| guaranteed | BOOLEAN | NO | - |
| applied_rate | DECIMAL(12,8) | YES | - |
| tax_included | BOOLEAN | NO | - |
| fee_included | BOOLEAN | NO | - |
| remaining_tax_krw | BIGINT | YES | - |
| remaining_fee_krw | BIGINT | YES | - |
| liquidity_conditions | JSON | YES | - |

인덱스·기본값 — UNIQUE `(quote_id, payout_type, refund_date, scenario, payout_key)`


## DB-48 — recommendation_policy_versions (추천 정책 버전)

불변 정책: 배분표·위험 상한·SFRL/GSFL/WSM·TopK·보험 적격성·DEMO 가정. 변경은 새 버전

**범위** — P0

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| id | CHAR(36) | NO | PK |
| version_code | VARCHAR(40) | NO | - |
| config_json | JSON | NO | - |
| config_hash | CHAR(64) | NO | - |
| created_at | DATETIME(6) | NO | - |

인덱스·기본값 — UNIQUE `version_code`


## DB-49 — plan_holdings (모의 가입 계약)

P2. 최초 lineage item에 연결. 모의 원장 외부 참조는 물리 FK 없음. 보험 가입 실행 범위 별도 승인

**범위** — P2·후속 범위

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| id | CHAR(36) | NO | PK |
| plan_item_id | CHAR(36) | NO | FK |
| status | VARCHAR(24) | NO | - |
| mock_account_ref | CHAR(36) | YES | - |
| mock_instruction_ref | CHAR(36) | YES | - |
| mock_contract_ref | VARCHAR(128) | YES | - |
| actual_state_snapshot | JSON | YES | - |
| actual_state_as_of | DATETIME(6) | YES | - |
| monthly_obligation_krw | BIGINT | YES | - |
| remaining_premium_term_months | INT | YES | - |
| next_due_date | DATE | YES | - |
| payout_date | DATE | YES | - |
| current_refund_krw | BIGINT | YES | - |
| updated_at | DATETIME(6) | NO | - |

인덱스·기본값 — UNIQUE `plan_item_id`


## DB-50 — banking_operations (모의금융 요청 기록)

P2. 타임아웃 UNKNOWN, 동일 키 결과조회

**범위** — P2·후속 범위

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| id | CHAR(36) | NO | PK |
| holding_id | CHAR(36) | NO | FK |
| operation_type | VARCHAR(24) | NO | - |
| status | VARCHAR(12) | NO | - |
| request_key | CHAR(36) | NO | - |
| request_hash | CHAR(64) | NO | - |
| request_snapshot | JSON | NO | - |
| result_snapshot | JSON | YES | - |
| error_code | VARCHAR(40) | YES | - |
| created_at | DATETIME(6) | NO | - |
| updated_at | DATETIME(6) | NO | - |

인덱스·기본값 — INDEX `(holding_id, created_at)`, INDEX `(status, updated_at)`, UNIQUE `request_key`


## DB-51 — goal_maturity_receipts (모의 만기·환급 수령금)

P2. 실제 수령금 1회만 반영. 보험 복수 지급 가능성은 settlement ID별 중복 제거, 적금 만기 1회는 서비스 검증

**범위** — P2·후속 범위

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| id | CHAR(36) | NO | PK |
| goal_id | CHAR(36) | NO | FK |
| holding_id | CHAR(36) | NO | FK |
| mock_settlement_ref | VARCHAR(128) | NO | - |
| received_amount_krw | BIGINT | NO | - |
| received_at | DATETIME(6) | NO | - |
| recorded_at | DATETIME(6) | NO | - |

인덱스·기본값 — INDEX `(goal_id, received_at)`, UNIQUE `mock_settlement_ref`


## DB-52 (후보) — auth_sessions (로그인 인증 세션)

> 로그인 보류로 **미적용**(DEC-BE1-003). BE1 V4에 포함하지 않았다.

신규 BE1 설계 제안. JWT `sid`로 공통 MySQL 인증 세션을 검증하며 로그아웃·Refresh 재사용 시 해당 세션을 폐기한다. 최초 로그인 기준 최대 7일 절대 만료. Servlet 세션이나 Redis는 추가하지 않는다.

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| id | CHAR(36) | NO | PK |
| user_id | CHAR(36) | NO | FK → users.id, INDEX |
| created_at | DATETIME(6) | NO | - |
| expires_at | DATETIME(6) | NO | - |
| revoked_at | DATETIME(6) | YES | - |

## DB-53 (후보) — refresh_tokens (갱신 토큰 이력)

신규 BE1 설계 제안. 32바이트 이상 난수 토큰의 SHA-256 hex만 저장한다. Rotation 시 기존 used_at을 기록하고 새 토큰 행을 추가한다. 갱신·로그아웃은 동일 auth_sessions 행 잠금, 현재 유효 토큰은 세션당 최대 1개다. 사용 완료 토큰 해시는 재사용 탐지를 위해 세션 만료까지 보존한다. 토큰과 세션의 만료·폐기 이력 정리 정책은 별도 협의.

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| id | CHAR(36) | NO | PK |
| session_id | CHAR(36) | NO | FK → auth_sessions.id, INDEX |
| token_hash | CHAR(64) | NO | UNIQUE |
| issued_at | DATETIME(6) | NO | - |
| expires_at | DATETIME(6) | NO | - |
| used_at | DATETIME(6) | YES | - |

두 테이블은 로그인 보류로 미적용이며, DB 번호 및 신규 Flyway 버전은 로그인 구현 시 팀 승인 후 정한다. 실제 적용은 [auth.md §6](features/family-and-mydata/auth.md#6-db-설계)를 기준으로 한다. 기존 V2 마이그레이션은 변경하지 않는다.

## 적용 전 확인 사항

- **최초 추천 식별자** — v5.2 물리 모델은 목표 생성 전 `draft_key`를 사용하며, 확정 계획은 고정 `planId`와 `plan_revisions`로 관리한다. BE2 기능 명세는 최초 추천부터 `planId`로 연결하므로 BE2·BE3가 발급 시점과 `draft_key` 매핑, API DTO를 합의한다. [API 연동 명세](api-spec.md)의 미확정 항목을 참조한다.
- **가구 예산** — BE2의 가용금액 초과 경고와 v5.2의 가구 예산 부족 시 확정 보류 사이의 적용 기준을 합의한다. v5.2는 납입 전 가용금액과 산정 기준을 스냅샷에 담을 수 있다.
- **보험·P2** — 보험 추천과 모의 가입·납입·만기 처리의 구현 범위, 가입 자격에 필요한 보호자 및 보유 상품 정보 제공은 팀 확인 대상이다. P2 3개 테이블의 마이그레이션은 후속 범위이며 모의금융 원장 식별자는 외부 참조로 보관한다.
- **저장 책임·마이그레이션** — 하단 DBML의 BE1/BE2 TableGroup을 최신 R&R에 맞춘 제안으로 갱신한다. DB-05와 DB-07~13의 쓰기 경계, 식별자 매핑·FK·Flyway 순서·원천 보존 정책은 관련 담당과 합의한다. 신규 UNIQUE 적용 전에 기존 데이터 중복과 정규화 충돌을 확인하고 백필한다. DB-05 subject_key가 필요한 기존 연결은 가상 시드로만 매핑하고 미매핑 자료를 사용하지 않는다. 이미 적용된 V2 SQL은 보존하고 신규 버전을 조율한다(BE4 V3, BE1 V4 적용).
- **확정 권한 버전 보존** — H01 검토 상태 및 R06 승인 회차에 `accessVersion`을 보존하고 최종 확정에서 비교하는 연동 기준을 적용한다. 기존 `initial_plan_intents`(DB-27)와 `plan_change_approval_rounds`(DB-37)에는 전용 컬럼이 없으므로 BE2·BE3·BE4가 저장 위치·타입(예: CHAR(64))과 마이그레이션을 협의한다. `scope_key`나 계획 revision을 권한 버전으로 대체하지 않는다. 이 문서에서는 해당 모듈의 기존 컬럼을 유지한다.
- **BE1 인증 세션·동의** — 추가 DB 번호 및 인덱스/nullable 변경, 만료·폐기 토큰 이력 정리 정책을 팀 리뷰 후 확정한다. 신규 빈 DB와 기존 V2 DB의 마이그레이션 및 JPA validate, 두 노드 Rotation·로그아웃 경합, 철회-확정 경합을 MySQL 통합 테스트로 검증한다.


# DB모델링

<a id="1-통합-erd-dbml"></a>

## 1. 우리 서비스 DB ERD (DBML)

아래 DBML은 팀 ERD v5.2에 BE1의 2026-12-03 변경 제안을 반영한 통합안이다. 기존 51개 테이블 번호를 유지하고 인증 테이블 2개(후보)를 추가했으며 BE1/BE2 그룹을 최신 R&R로 정리했다. dbdiagram.io에 붙여넣어 검토할 수 있다. 실제 FK·제약·마이그레이션 검증 및 팀 승인은 별도다.

```dbml
Project woori_first_won {
  database_type: 'MySQL'
  Note: '팀 ERD v5.2 기존 51개 + BE1 인증 2개 추가 제안. P2 모의금융은 후속 범위. 원화 BIGINT, 금리 소수비율, UTC DATETIME(6).'
}

// DB-01 users (보호자)
Table users {
  id char(36) [pk, not null]
  email varchar(254) [not null, unique]
  password_hash varchar(255) [null]
  display_name varchar(80) [not null]
  status varchar(20) [not null]
  created_at datetime(6) [not null]
  Note: '로그인과 가족 서비스에서 사용하는 보호자 계정'
}

// DB-02 families (가족 그룹)
Table families {
  id char(36) [pk, not null]
  created_at datetime(6) [not null]
  Note: '서비스 이용과 가구 분석의 기준이 되는 가족'
}

// DB-03 family_members (가족 보호자)
Table family_members {
  family_id char(36) [not null]
  user_id char(36) [not null]
  role varchar(20) [not null]
  status varchar(20) [not null]
  joined_at datetime(6) [not null]
  left_at datetime(6) [null]
  guardian_relationship varchar(6) [null, note: 'MOTHER 또는 FATHER']

  indexes {
    (family_id, user_id) [pk]
    (user_id, status)
  }
  Note: '가족 소속, 모임장과 초대 보호자의 역할 및 탈퇴 상태'
}

// DB-04 family_invitations (가족 초대)
Table family_invitations {
  id char(36) [pk, not null]
  family_id char(36) [not null]
  inviter_user_id char(36) [not null]
  invitee_user_id char(36) [null]
  token_hash char(64) [not null, unique]
  status varchar(20) [not null]
  expires_at datetime(6) [not null]
  accepted_at datetime(6) [null]
  created_at datetime(6) [not null]
  Note: '가족 연결 요청과 초대 처리 이력'
}

// DB-05 finance_connections (금융정보 연결)
Table finance_connections {
  id char(36) [pk, not null]
  user_id char(36) [not null]
  institution_code varchar(40) [not null]
  sector varchar(16) [not null]
  subject_key varchar(128) [null]
  resource_keys json [null, note: 'Mock 계좌·카드 키 배열']
  status varchar(20) [not null]
  connected_at datetime(6) [null]
  expires_at datetime(6) [null]
  disconnected_at datetime(6) [null]
  indexes {
    (user_id, institution_code, sector) [unique]
  }
  Note: 'BE1 소유 Mock 연결 매핑 및 유효 상태'
}

// DB-06 finance_consents (수집·분석·공유 동의)
Table finance_consents {
  id char(36) [pk, not null]
  family_id char(36) [not null]
  user_id char(36) [not null]
  consent_type varchar(24) [not null]
  policy_version varchar(32) [not null]
  scope_snapshot json [not null]
  granted_at datetime(6) [not null]
  expires_at datetime(6) [null]
  revoked_at datetime(6) [null]
  indexes {
    (family_id, user_id, consent_type)
  }
  Note: '보호자별 수집·분석·공유 동의와 철회 이력'
}

// DB-52 (후보) auth_sessions
Table auth_sessions {
  id char(36) [pk, not null]
  user_id char(36) [not null]
  created_at datetime(6) [not null]
  expires_at datetime(6) [not null]
  revoked_at datetime(6) [null]
  indexes {
    user_id
  }
  Note: 'BE1 로그인 세션; JWT sid, 절대 만료, 폐기'
}

// DB-53 (후보) refresh_tokens
Table refresh_tokens {
  id char(36) [pk, not null]
  session_id char(36) [not null]
  token_hash char(64) [not null, unique]
  issued_at datetime(6) [not null]
  expires_at datetime(6) [not null]
  used_at datetime(6) [null]
  indexes {
    session_id
  }
  Note: 'BE1 Rotation 및 재사용 감지용 해시 이력'
}

// DB-07 finance_collection_runs (금융 수집 실행)
Table finance_collection_runs {
  id char(36) [pk, not null]
  connection_id char(36) [not null]
  family_id char(36) [not null]
  date_from date [not null]
  date_to date [not null]
  status varchar(20) [not null]
  failure_code varchar(50) [null]
  started_at datetime(6) [not null]
  completed_at datetime(6) [null]
  Note: '독립 Mock HTTP 호출의 실행 결과와 요청 기간'
}

// DB-08 finance_collection_months (월별 수집 품질)
Table finance_collection_months {
  id char(36) [pk, not null]
  run_id char(36) [not null]
  resource_type varchar(24) [not null]
  resource_key varchar(128) [not null]
  month_start date [not null]
  status varchar(24) [not null]
  source_row_count int [null]
  is_page_complete boolean [not null]
  failure_code varchar(50) [null]
  Note: '수집 실행·자료 유형·월별 완전성과 정상 0건 상태'
}

// DB-09 bank_accounts (은행 계좌)
Table bank_accounts {
  id char(36) [pk, not null]
  connection_id char(36) [not null]
  source_account_key varchar(128) [not null]
  display_label varchar(80) [null]
  currency_code char(3) [not null]
  Note: '은행 원천의 계좌 식별 및 소유 연결'
}

// DB-10 bank_transactions (은행 거래)
Table bank_transactions {
  id char(36) [pk, not null]
  account_id char(36) [not null]
  source_transaction_key varchar(128) [not null]
  transaction_date date [not null]
  transaction_at datetime(6) [null]
  direction varchar(8) [not null]
  transaction_type varchar(24) [not null]
  transaction_method varchar(24) [null]
  currency_code char(3) [not null]
  amount_krw bigint [null]
  original_fx_amount decimal(23,6) [null]
  balance_after_krw bigint [null]
  original_memo varchar(255) [null]
  normalized_memo varchar(255) [null]
  counterparty_account_key varchar(128) [null]
  source_original_key varchar(128) [null]
  card_billing_hint varchar(128) [null]
  Note: '분석 대상 은행 입출금과 취소·정정 연결 근거'
}

// DB-11 cards (카드)
Table cards {
  id char(36) [pk, not null]
  connection_id char(36) [not null]
  source_card_key varchar(128) [not null]
  display_label varchar(80) [null]
  Note: '카드 원천의 보유 카드 식별 및 소유 연결'
}

// DB-12 card_statements (카드 청구서)
Table card_statements {
  id char(36) [pk, not null]
  card_id char(36) [not null]
  source_statement_key varchar(128) [not null]
  billing_month date [not null]
  billed_total_krw bigint [null]
  payment_account_hint varchar(128) [null]
  Note: '카드별 청구월과 은행 카드대금 대조 정보'
}

// DB-13 card_statement_items (카드 청구 상세)
Table card_statement_items {
  id char(36) [pk, not null]
  statement_id char(36) [not null]
  source_item_key varchar(128) [not null]
  source_approval_key varchar(128) [null]
  source_original_item_key varchar(128) [null]
  merchant_name varchar(160) [null]
  used_on date [null]
  currency_code char(3) [not null]
  billed_amount_krw bigint [null]
  original_purchase_amount_krw bigint [null]
  original_fx_amount decimal(23,6) [null]
  installment_no int [null]
  installment_count int [null]
  adjustment_type varchar(24) [null]
  adjustment_included_in_amount boolean [null]
  Note: '가맹점별 당월 청구분과 할부·취소 정보'
}

// DB-14 children (자녀)
Table children {
  id char(36) [pk, not null]
  family_id char(36) [not null]
  display_name varchar(80) [not null]
  birth_date date [not null]
  created_at datetime(6) [not null]
  Note: '최초 승인 후 가족에 등록되는 자녀 기본 정보'
}

// DB-15 goals (자녀 목표)
Table goals {
  id char(36) [pk, not null]
  child_id char(36) [not null]
  title varchar(30) [not null]
  target_amount_krw bigint [not null]
  target_date date [not null]
  monthly_budget_krw bigint [not null]
  status varchar(16) [not null]
  active_child_id char(36) [null]
  created_at datetime(6) [not null]
  updated_at datetime(6) [not null]
  Note: '자녀별 목표금액·목표일 및 설정 예산'
}

// DB-16 finance_analysis_scopes (가구 분석 범위)
Table finance_analysis_scopes {
  family_id char(36) [not null]
  scope_key char(64) [not null]
  scope_snapshot json [not null]
  calculation_version varchar(32) [not null]
  created_at datetime(6) [not null]

  indexes {
    (family_id, scope_key) [pk]
  }
  Note: '보호자·동의·금융정보 범위와 산식 버전을 묶은 비교 기준'
}

// DB-17 finance_analyses (가구 재무 확정본)
Table finance_analyses {
  id char(36) [pk, not null]
  family_id char(36) [not null]
  scope_key char(64) [not null]
  analysis_months json [not null]
  availability_code varchar(16) [not null]
  status varchar(16) [not null]
  monthly_avg_income_krw bigint [not null]
  monthly_avg_fixed_expense_krw bigint [not null]
  monthly_available_krw bigint [not null]
  is_initial_baseline boolean [not null]
  initial_baseline_family_id char(36) [null]
  confirmed_by_user_id char(36) [not null]
  confirmed_at datetime(6) [not null]
  Note: '보호자 검토를 마친 2~3개 완료월의 분석 결과'
}

// DB-18 finance_analysis_decisions (분석 항목 확정 내역)
Table finance_analysis_decisions {
  analysis_id char(36) [not null]
  source_item_key char(64) [not null]
  review_group_key varchar(80) [null]
  month_start date [not null]
  category varchar(24) [not null]
  is_included boolean [not null]
  applied_amount_krw bigint [null]
  reason_code varchar(40) [null]

  indexes {
    (analysis_id, source_item_key) [pk]
  }
  Note: '확정본에 사용한 거래 참조와 최종 분류·포함 여부'
}

// DB-19 finance_monthly_values (월별 가용금액 확정값)
Table finance_monthly_values {
  family_id char(36) [not null]
  scope_key char(64) [not null]
  month_start date [not null]
  total_income_krw bigint [not null]
  total_fixed_expense_krw bigint [not null]
  available_krw bigint [not null]
  status varchar(16) [not null]
  confirmed_at datetime(6) [not null]

  indexes {
    (family_id, scope_key, month_start) [pk]
  }
  Note: '가족·분석 범위별 완료월 집계와 변화 감지 입력'
}

// DB-20 risk_preferences (고객 성향·선호)
Table risk_preferences {
  id char(36) [pk, not null]
  user_id char(36) [not null]
  revision_no int [not null]
  investor_type varchar(24) [not null]
  preferences json [not null]
  created_at datetime(6) [not null]
  income_stability_score smallint [note: '0~4, 신규 보험 필수']
  preference_type varchar(24) [note: '기존 preferences JSON과 동일 값, 신규 필수']
  indexes {
    (user_id, revision_no) [unique]
  }
  Note: '보호자별 투자유형과 내부 선호의 버전 이력. 보험 의사와 동의는 목표별 추천 실행에 저장, 성향과 구분'
}

// DB-21 products (상품 카탈로그)
Table products {
  id char(36) [pk, not null]
  product_code varchar(50) [not null]
  name varchar(120) [not null]
  provider_name varchar(100) [not null]
  category varchar(24) [not null]
  description text [null]
  preferential_terms text [null]
  status varchar(16) [not null]
  asset_class varchar(24) [note: 'CASH/SAVINGS/BOND_FUND/EQUITY_FUND/INSURANCE']
  eligibility_rule json [note: '가입 대상·연령·중복가입 등 구조화 규칙']
  sale_available boolean [note: 'NULL=UNKNOWN, false=판매불가; status는 운영 활성 상태']
  terms_as_of date
  source_url text
  source_verified boolean [not null, default: false]
  catalog_version varchar(40)
  source_attributes json [note: '필드별 KNOWN/UNKNOWN/NA/UNLIMITED, 출처 및 DEMO 대체값 별도']
  indexes {
    (provider_name, product_code) [unique]
    (asset_class, status, sale_available)
  }
  Note: 'MVP 추천 상품의 기본 정보와 상세·우대조건. category는 상품 유형 CASH/SAVINGS/FUND/SAVINGS_INSURANCE, name=product_name, provider_name=financial_company. 신규 필수 속성은 검증 후 등록'
}

// DB-22 product_options (상품 가입 옵션)
Table product_options {
  id char(36) [pk, not null]
  product_id char(36) [not null]
  option_code varchar(50) [not null]
  min_monthly_krw bigint [null]
  max_monthly_krw bigint [null]
  min_term_months int [null]
  max_term_months int [null]
  redemption_days int [null]
  eligibility_rules json [not null]
  return_scenario_rules json [not null, note: '펀드 3종 연율, 승인 상태·출처·기준일·정책 버전·비용 포함 플래그; 다른 상품군은 해당 없음']
  status varchar(16) [not null]
  payment_type varchar(16) [note: 'FIXED/FLEXIBLE/MONTHLY']
  term_months int [note: '정확한 계약기간, 무기한은 NULL']
  payment_term_months int [note: '보험 납입기간, 계약기간과 별도']
  min_initial_amount bigint
  min_additional_amount bigint
  max_total_krw bigint
  base_annual_rate decimal(12,8)
  max_preferred_rate decimal(12,8)
  preferred_rate_condition json
  payment_cycle varchar(20)
  payment_changeable boolean
  payment_suspendable boolean
  additional_payment_allowed boolean
  payment_condition_rules json [note: '보험 변경/중단/추가 조건·비용, 적금 누락 조건']
  field_provenance json
  option_condition_overrides json [note: '상품 유형별 조건이 옵션에 따라 다른 경우 적용, 원천과 상태 기록']
  indexes {
    (product_id, option_code) [unique]
  }
  Note: '추천 필터와 시뮬레이션에서 검사하는 상품별 선택 조건. 옵션 단위 정액/자유·기간별 금리와 한도, 보험 계약기간×납입기간 조합. min/max_term_months는 기존 호환, 정확한 옵션 우선. 상품 가입 공통조건과 옵션 추가조건 AND'
}

// DB-23 recommendation_runs (상품 추천 실행)
Table recommendation_runs {
  id char(36) [pk, not null]
  family_id char(36) [not null]
  requested_by_user_id char(36) [not null]
  draft_key char(36) [not null]
  confirmed_analysis_id char(36) [not null]
  risk_preference_id char(36) [not null]
  target_input_snapshot json [not null]
  status varchar(20) [not null]
  created_at datetime(6) [not null]
  policy_version_id char(36)
  catalog_version varchar(40)
  mode varchar(8) [note: 'DEMO/STRICT']
  insurance_opt_in boolean
  insurance_risk_acknowledged boolean
  insurance_acknowledged_at datetime(6)
  insurance_notice_version varchar(40)
  monthly_budget_krw bigint
  unallocated_krw bigint
  catalog_snapshot json
  allocation_snapshot json
  product_scores json
  result_summary json
  household_budget_snapshot json
  input_hash char(64)
  expires_at datetime(6)
  indexes {
    (family_id, draft_key, created_at)
    input_hash
  }
  Note: '작성 중 목표·예산과 성향 버전을 바인딩한 추천 요청. 최초 목표 저장 전 draft_key 유지. 보험 동의 NULL/false는 보험 제외. 성향 버전은 risk_preference_id. H 기준과 월, 분석 버전, 타 목표 확정액·의무액 스냅샷'
}

// DB-24 recommendation_candidates (상품 추천 후보)
Table recommendation_candidates {
  id char(36) [pk, not null]
  run_id char(36) [not null]
  rank_no int [not null]
  score_details json [null]
  candidate_key char(64)
  score decimal(12,6)
  expected_amount_krw bigint
  pessimistic_amount_krw bigint
  optimistic_amount_krw bigint
  warnings_json json
  recommendation_reasons json
  indexes {
    (run_id, rank_no) [unique]
    (run_id, candidate_key) [unique]
  }
  Note: '한 추천 실행에서 반환하는 순위별 조합 후보. 유효 조합 최대 243, 반환 TOP3. score_details는 GSFL 및 가중치'
}

// DB-25 recommendation_candidate_items (후보 구성 상품)
Table recommendation_candidate_items {
  candidate_id char(36) [not null]
  product_option_id char(36) [not null]
  proposed_monthly_krw bigint [not null]
  term_months int [null]
  option_snapshot json [not null]

  forecast_snapshot json [note: '상품별 3시나리오, 금액, 원금, 비용, 적용 가정·환급표 ID']
  product_score_snapshot json
  indexes {
    (candidate_id, product_option_id) [pk]
  }
  Note: '선택 후보 안에서 편집할 수 있는 상품 옵션과 최초 배분. 기존 복합 PK 유지; 동일 자산군 최대 1상품은 서비스 검증'
}

// DB-26 plan_simulations (계획 계산 결과)
Table plan_simulations {
  id char(36) [pk, not null]
  calculation_type varchar(16) [not null]
  candidate_id char(36) [null]
  base_plan_id char(36) [null]
  base_revision_no int [null]
  target_amount_krw bigint [not null]
  target_date date [not null]
  budget_krw bigint [not null]
  allocated_krw bigint [not null]
  unallocated_krw bigint [not null]
  remaining_cut_krw bigint [null]
  expected_amount_krw bigint [null]
  shortfall_krw bigint [null]
  status varchar(20) [not null]
  can_confirm boolean [not null]
  violations json [not null]
  allocation_snapshot json [not null]
  scenario_snapshot json [null]
  created_at datetime(6) [not null]
  valid_until datetime(6) [null]
  run_id char(36)
  policy_version_id char(36)
  catalog_version varchar(40)
  risk_preference_id char(36)
  requested_by_user_id char(36)
  input_snapshot json
  input_hash char(64)
  household_budget_snapshot json
  forecast_basis varchar(24)
  registered_assets_krw bigint
  secured_maturity_amount_krw bigint
  warnings_json json
  Note: '최초 편집 A05와 기존 계획 감액 A09의 검증된 계산 스냅샷. 최초는 후보/실행 출처, 변경은 기준 plan+revision. INVALID 결과 확정 금지'
}

// DB-27 initial_plan_intents (최초 구성 확인안)
Table initial_plan_intents {
  id char(36) [pk, not null]
  family_id char(36) [not null]
  draft_key char(36) [not null]
  revision_no int [not null]
  existing_child_id char(36) [null]
  simulation_id char(36) [not null]
  child_goal_snapshot json [not null]
  required_approver_ids json [not null]
  status varchar(20) [not null]
  open_draft_key char(36) [null]
  applied_draft_key char(36) [null]
  first_confirmed_at datetime(6) [null]
  expires_at datetime(6) [null]
  confirmed_plan_id char(36) [null]
  created_at datetime(6) [not null]
  Note: '최초 공식 등록 전 보호자들이 확인하는 불변 구성안'
}

// DB-28 initial_plan_confirmations (최초 구성 승인)
Table initial_plan_confirmations {
  intent_id char(36) [not null]
  user_id char(36) [not null]
  confirmed_at datetime(6) [not null]

  indexes {
    (intent_id, user_id) [pk]
  }
  Note: '같은 최초 확인안에 대한 보호자별 승인 기록'
}

// DB-29 plans (자녀 포트폴리오)
Table plans {
  id char(36) [pk, not null]
  goal_id char(36) [not null]
  created_at datetime(6) [not null]
  Note: '목표의 최초 확정부터 변경까지 유지되는 현재 계획 식별자'
}

// DB-30 plan_revisions (포트폴리오 확정 버전)
Table plan_revisions {
  plan_id char(36) [not null]
  revision_no int [not null]
  simulation_id char(36) [not null]
  is_current boolean [not null]
  current_plan_key char(36) [null]
  monthly_contribution_krw bigint [not null]
  target_amount_krw bigint [not null]
  target_date date [not null]
  expected_amount_krw bigint [null]
  shortfall_krw bigint [null]
  surplus_krw bigint [null]
  achievement_rate decimal(14,6) [null]
  confirmed_at datetime(6) [not null]

  budget_snapshot_krw bigint
  unallocated_krw bigint
  policy_version_id char(36)
  catalog_version varchar(40)
  forecast_assumptions json
  household_budget_snapshot json
  registered_assets_krw bigint
  secured_maturity_amount_krw bigint
  secured_maturity_snapshot json
  confirmed_by_user_id char(36)
  save_request_key varchar(128)
  save_request_hash char(64)
  indexes {
    current_plan_key [unique]
    (plan_id, save_request_key) [unique]
    (plan_id, revision_no) [pk]
  }
  Note: '확정 배분과 목표일 전망의 불변 버전 내역. current_plan_key는 현재 버전만 plan_id, 과거 NULL. plan 행 잠금과 원자적 교체. 월 납입액은 해당 버전 item 합계와 일치'
}

// DB-31 plan_revision_items (확정 버전 상품 배분)
Table plan_revision_items {
  id char(36) [pk, not null]
  plan_id char(36) [not null]
  revision_no int [not null]
  product_option_id char(36) [not null]
  position_no int [not null]
  monthly_amount_krw bigint [not null]
  term_months int [null]
  option_snapshot json [not null]
  mock_contract_key varchar(128) [null]
  origin_item_id char(36)
  replaces_item_id char(36)
  payment_months int
  item_status varchar(16) [note: 'PLANNED/ACTIVE/ENDED']
  expected_receipt_krw bigint
  forecast_snapshot json
  indexes {
    (plan_id, revision_no, product_option_id) [unique]
    (plan_id, revision_no, position_no) [unique]
  }
  Note: '확정 버전별 상품 납입액과 당시 적용한 조건. 동일 상품 다른 옵션 중복 및 자산군 중복은 서비스 검증. origin_item_id 최초 가입 계보; mock_contract_key 기존 호환 참조'
}

// DB-32 notification_devices (푸시 단말)
Table notification_devices {
  id char(36) [pk, not null]
  user_id char(36) [not null]
  token_hash char(64) [not null]
  encrypted_token varbinary(1024) [not null]
  registered_at datetime(6) [not null]
  disabled_at datetime(6) [null]
  Note: '실제 알림 전송에 사용하는 보호자 단말 등록'
}

// DB-33 review_events (가구 변화 이벤트)
Table review_events {
  id char(36) [pk, not null]
  family_id char(36) [not null]
  scope_key char(64) [not null]
  baseline_analysis_id char(36) [not null]
  direction varchar(10) [not null]
  streak_start_month date [not null]
  detected_month date [not null]
  status varchar(20) [not null]
  created_at datetime(6) [not null]
  closed_by_user_id char(36) [null]
  closed_at datetime(6) [null]
  Note: '동일 가구 변화의 푸시 1회와 홈 카드 1건의 공통 기록'
}

// DB-34 push_deliveries (가구 이벤트 푸시)
Table push_deliveries {
  event_id char(36) [pk, not null]
  device_id char(36) [null]
  status varchar(28) [not null]
  attempt_count int [not null]
  provider_request_id varchar(128) [null]
  last_attempted_at datetime(6) [null]
  updated_at datetime(6) [not null]
  Note: '가구 이벤트별 발송 상태와 제한적 재시도 기록'
}

// DB-35 plan_reviews (자녀별 감액 검토)
Table plan_reviews {
  id char(36) [pk, not null]
  event_id char(36) [not null]
  plan_id char(36) [not null]
  base_revision_no int [not null]
  requested_by_user_id char(36) [not null]
  status varchar(20) [not null]
  failure_code varchar(50) [null]
  created_at datetime(6) [not null]
  completed_at datetime(6) [null]
  Note: '요청으로 선택한 자녀의 현재 계획 버전에 대한 감액 작업'
}

// DB-36 plan_review_options (감액 검토 선택지)
Table plan_review_options {
  id char(36) [pk, not null]
  review_id char(36) [not null]
  simulation_id char(36) [not null]
  comparison_no int [not null]
  explanation text [null]
  created_at datetime(6) [not null]
  Note: 'BE3 계산 결과를 보호자가 확인할 수 있도록 연결한 옵션'
}

// DB-37 plan_change_approval_rounds (변경 공동 승인 회차)
Table plan_change_approval_rounds {
  id char(36) [pk, not null]
  event_id char(36) [not null]
  option_id char(36) [not null]
  required_approver_ids json [not null]
  status varchar(20) [not null]
  open_event_key char(36) [null]
  first_confirmed_at datetime(6) [not null]
  expires_at datetime(6) [not null]
  closed_at datetime(6) [null]
  Note: '같은 자녀·기준 버전·선택안과 보호자 집합을 고정한 확인 절차'
}

// DB-38 plan_change_approvals (변경 승인 기록)
Table plan_change_approvals {
  approval_round_id char(36) [not null]
  user_id char(36) [not null]
  approved_at datetime(6) [not null]

  indexes {
    (approval_round_id, user_id) [pk]
  }
  Note: '회차별 서로 다른 보호자의 승인과 확인 시각'
}

// DB-39 plan_change_apply_requests (변경 적용 재요청 기록)
Table plan_change_apply_requests {
  event_id char(36) [not null]
  user_id char(36) [not null]
  request_key_hash char(64) [not null]
  option_id char(36) [not null]
  approval_round_id char(36) [not null]
  recorded_at datetime(6) [not null]

  indexes {
    (event_id, user_id, request_key_hash) [pk]
  }
  Note: '같은 키의 적용 응답 재사용과 다른 옵션의 키 재사용 충돌 검사'
}

// DB-40 plan_change_history (확정 계획 변경 이력)
Table plan_change_history {
  id char(36) [pk, not null]
  event_id char(36) [not null]
  approval_round_id char(36) [not null]
  plan_id char(36) [not null]
  base_revision_no int [not null]
  new_revision_no int [not null]
  applied_at datetime(6) [not null]
  Note: '하나의 이벤트에서 한 번만 적용된 계획 변경 기록'
}


// BE3 catalog extensions (P0 recommendation)
Table cash_terms {
  product_id char(36) [pk, not null]
  min_amount bigint
  max_amount bigint
  principal_guaranteed boolean
  deposit_protected boolean
  deposit_protection_rule json
  base_rate decimal(12,8)
  max_preferred_rate decimal(12,8)
  preferred_rate_condition json
  balance_rate_tiers json
  interest_payment_cycle varchar(20)
  interest_calculation_type varchar(30)
  tax_rule json
  payment_changeable boolean
  payment_suspendable boolean
  additional_payment_allowed boolean
  partial_withdrawal_allowed boolean
  full_withdrawal_allowed boolean
  settlement_days int
  withdrawal_rule json
  Note: '수시입출금 원천 속성. 옵션의 중복 필드는 파생/동기화만, cash_terms가 원천. NULL 상태는 products.source_attributes로 구분'
}
Table deposit_savings_terms {
  product_id char(36) [pk, not null]
  principal_guaranteed boolean
  deposit_protected boolean
  deposit_protection_rule json
  interest_calculation_type varchar(30)
  interest_payment_type varchar(30)
  tax_rule json
  partial_withdrawal_allowed boolean
  early_termination_allowed boolean
  early_termination_rate_rule json
  settlement_days int
  Note: '납입방식·기간별 금리·한도·유연성은 product_options. available_term_months/term_rate_tiers는 옵션 행에서 도출. 옵션별 상이한 상세 조건은 option_condition_overrides에 기록'
}
Table fund_terms {
  product_id char(36) [pk, not null]
  fund_code varchar(50)
  fund_type varchar(32)
  fund_class varchar(20)
  asset_manager varchar(100)
  inception_date date
  risk_grade smallint
  installment_available boolean
  return_1y decimal(12,8)
  return_3y decimal(12,8)
  return_5y decimal(12,8)
  return_as_of date
  annual_management_fee decimal(12,8)
  total_expense_ratio decimal(12,8)
  synthetic_expense_ratio decimal(12,8)
  front_end_fee decimal(12,8)
  back_end_fee decimal(12,8)
  redemption_fee_rule json
  tax_rule json
  partial_redemption_allowed boolean
  full_redemption_allowed boolean
  settlement_days int
  settlement_days_after_cutoff int
  redemption_restriction json
  historical_returns json
  fund_attributes json
  return_assumptions json [note: '원천 아님: 옵션 return_scenario_rules의 승인된 가정 참조/호환용, 3종 연율·출처·버전·비용 포함 여부']
  Note: '최초/추가/최대 투자액·납입 유연성·존속기간은 product_options. 비용 포함 범위 중복 차감 금지'
}
Table fund_total_return_indices {
  id char(36) [pk, not null]
  product_id char(36) [not null]
  series_version varchar(40) [not null]
  month_end date [not null]
  index_value decimal(24,10) [not null]
  source_url text
  as_of date [not null]
  dividends_reinvested boolean [not null]
  costs_included boolean [not null]
  indexes {
    (product_id, series_version, month_end) [unique]
  }
  Note: '선택적 원천 시계열. 동일 클래스 월말 37개, q10/q50/q90 산정. 승인 가정 사용 시 불필요'
}
Table insurance_terms {
  product_id char(36) [pk, not null]
  insurance_type varchar(32)
  currency_code char(3)
  is_variable boolean
  payout_type varchar(20)
  eligible_age_range json
  contract_eligibility_rule json
  sales_channel varchar(40)
  maturity_payout_rule json
  deposit_protected boolean
  deposit_protection_rule json
  minimum_guaranteed_rate decimal(12,8)
  average_declared_rate decimal(12,8)
  declared_rate decimal(12,8)
  rate_as_of date
  expense_rule json
  tax_rule json
  partial_withdrawal_allowed boolean
  early_termination_allowed boolean
  settlement_days int
  withdrawal_penalty json
  Note: '원화 비변액 월납 일시금만. 보험료 한도·계약기간·납입기간·변경조건은 옵션; 환급값은 quote/values. 공시이율 직접 복리 금지'
}
Table insurance_refund_quotes {
  id char(36) [pk, not null]
  product_option_id char(36) [not null]
  quote_version varchar(40) [not null]
  as_of date [not null]
  monthly_premium_krw bigint [not null]
  insured_age smallint [not null]
  contract_condition_snapshot json [not null, note: '성별 등 필요한 가입조건·계약관계, 개인 식별정보 제외']
  premium_schedule json [not null]
  premium_term_months int [not null]
  contract_term_months int [not null]
  contract_start_date date [not null]
  maturity_date date [not null]
  condition_hash char(64) [not null]
  source_url text
  data_mode varchar(12) [not null]
  indexes {
    (product_option_id, quote_version, condition_hash) [unique]
  }
  Note: '실제 납입 스케줄·보험료·날짜·가입조건 일치 검증. 보험사 환급표/API 결과 불변 보관. 임의 비례·보간 금지'
}
Table insurance_refund_values {
  id char(36) [pk, not null]
  quote_id char(36) [not null]
  elapsed_months int [not null]
  refund_date date [not null]
  available_on date [not null]
  payout_type varchar(16) [not null, note: 'MATURITY/SURRENDER']
  scenario varchar(16) [not null, note: 'PESSIMISTIC/BASE/OPTIMISTIC']
  payout_key varchar(80) [not null, note: '동일 시나리오의 지급분 식별']
  refund_amount_krw bigint [not null]
  guaranteed boolean [not null]
  applied_rate decimal(12,8)
  tax_included boolean [not null]
  fee_included boolean [not null]
  remaining_tax_krw bigint
  remaining_fee_krw bigint
  liquidity_conditions json [note: '부분/전액·지급기간·불이익, 12/36/60개월 최악조건']
  indexes {
    (quote_id, payout_type, refund_date, scenario, payout_key) [unique]
  }
  Note: '12/36/60개월 보증 해지 및 목표일 시나리오. 기준=평균과 현재 중 낮은 이율, 낙관=현재, 비관=보증. 금리확정형 동일. 상호 배타 만기/해지 중복 합산 금지'
}
Table recommendation_policy_versions {
  id char(36) [pk, not null]
  version_code varchar(40) [not null, unique]
  config_json json [not null]
  config_hash char(64) [not null]
  created_at datetime(6) [not null]
  Note: '불변 정책: 배분표·위험 상한·SFRL/GSFL/WSM·TopK·보험 적격성·DEMO 가정. 변경은 새 버전'
}
// BE3 P2 extensions: not included in team P0 migration
Table plan_holdings {
  id char(36) [pk, not null]
  plan_item_id char(36) [not null, unique]
  status varchar(24) [not null]
  mock_account_ref char(36)
  mock_instruction_ref char(36)
  mock_contract_ref varchar(128)
  actual_state_snapshot json
  actual_state_as_of datetime(6)
  monthly_obligation_krw bigint [note: '보험 등 유효 계약 의무액, 확정 계획과 중복 금지']
  remaining_premium_term_months int
  next_due_date date
  payout_date date
  current_refund_krw bigint
  updated_at datetime(6) [not null]
  Note: 'P2. 최초 lineage item에 연결. 모의 원장 외부 참조는 물리 FK 없음. 보험 가입 실행 범위 별도 승인'
}
Table banking_operations {
  id char(36) [pk, not null]
  holding_id char(36) [not null]
  operation_type varchar(24) [not null]
  status varchar(12) [not null]
  request_key char(36) [not null, unique]
  request_hash char(64) [not null]
  request_snapshot json [not null]
  result_snapshot json
  error_code varchar(40)
  created_at datetime(6) [not null]
  updated_at datetime(6) [not null]
  indexes {
    (holding_id, created_at)
    (status, updated_at)
  }
  Note: 'P2. 타임아웃 UNKNOWN, 동일 키 결과조회'
}
Table goal_maturity_receipts {
  id char(36) [pk, not null]
  goal_id char(36) [not null]
  holding_id char(36) [not null]
  mock_settlement_ref varchar(128) [not null, unique]
  received_amount_krw bigint [not null]
  received_at datetime(6) [not null]
  recorded_at datetime(6) [not null]
  indexes {
    (goal_id, received_at)
  }
  Note: 'P2. 실제 수령금 1회만 반영. 보험 복수 지급 가능성은 settlement ID별 중복 제거, 적금 만기 1회는 서비스 검증'
}

// Foreign key relationships (inferred from spreadsheet column names)
Ref: family_members.family_id > families.id
Ref: family_members.user_id > users.id
Ref: family_invitations.family_id > families.id
Ref: family_invitations.inviter_user_id > users.id
Ref: family_invitations.invitee_user_id > users.id
Ref: finance_connections.user_id > users.id
Ref: finance_consents.family_id > families.id
Ref: finance_consents.user_id > users.id
Ref: auth_sessions.user_id > users.id
Ref: refresh_tokens.session_id > auth_sessions.id
Ref: finance_collection_runs.connection_id > finance_connections.id
Ref: finance_collection_runs.family_id > families.id
Ref: finance_collection_months.run_id > finance_collection_runs.id
Ref: bank_accounts.connection_id > finance_connections.id
Ref: bank_transactions.account_id > bank_accounts.id
Ref: cards.connection_id > finance_connections.id
Ref: card_statements.card_id > cards.id
Ref: card_statement_items.statement_id > card_statements.id
Ref: children.family_id > families.id
Ref: goals.child_id > children.id
Ref: finance_analysis_scopes.family_id > families.id
Ref: finance_analyses.(family_id, scope_key) > finance_analysis_scopes.(family_id, scope_key)
Ref: finance_analyses.confirmed_by_user_id > users.id
Ref: finance_analysis_decisions.analysis_id > finance_analyses.id
Ref: finance_monthly_values.(family_id, scope_key) > finance_analysis_scopes.(family_id, scope_key)
Ref: risk_preferences.user_id > users.id
Ref: product_options.product_id > products.id
Ref: recommendation_runs.family_id > families.id
Ref: recommendation_runs.requested_by_user_id > users.id
Ref: recommendation_runs.confirmed_analysis_id > finance_analyses.id
Ref: recommendation_runs.risk_preference_id > risk_preferences.id
Ref: recommendation_candidates.run_id > recommendation_runs.id
Ref: recommendation_candidate_items.candidate_id > recommendation_candidates.id
Ref: recommendation_candidate_items.product_option_id > product_options.id
Ref: plan_simulations.(base_plan_id, base_revision_no) > plan_revisions.(plan_id, revision_no)
Ref: plan_simulations.candidate_id > recommendation_candidates.id
Ref: initial_plan_intents.family_id > families.id
Ref: initial_plan_intents.existing_child_id > children.id
Ref: initial_plan_intents.simulation_id > plan_simulations.id
Ref: initial_plan_intents.confirmed_plan_id > plans.id
Ref: initial_plan_confirmations.intent_id > initial_plan_intents.id
Ref: initial_plan_confirmations.user_id > users.id
Ref: plans.goal_id > goals.id
Ref: plan_revisions.plan_id > plans.id
Ref: plan_revisions.simulation_id > plan_simulations.id
Ref: plan_revision_items.(plan_id, revision_no) > plan_revisions.(plan_id, revision_no)
Ref: plan_revision_items.product_option_id > product_options.id
Ref: notification_devices.user_id > users.id
Ref: review_events.(family_id, scope_key) > finance_analysis_scopes.(family_id, scope_key)
Ref: review_events.baseline_analysis_id > finance_analyses.id
Ref: review_events.closed_by_user_id > users.id
Ref: push_deliveries.event_id - review_events.id
Ref: push_deliveries.device_id > notification_devices.id
Ref: plan_reviews.(plan_id, base_revision_no) > plan_revisions.(plan_id, revision_no)
Ref: plan_reviews.event_id > review_events.id
Ref: plan_reviews.requested_by_user_id > users.id
Ref: plan_review_options.review_id > plan_reviews.id
Ref: plan_review_options.simulation_id > plan_simulations.id
Ref: plan_change_approval_rounds.event_id > review_events.id
Ref: plan_change_approval_rounds.option_id > plan_review_options.id
Ref: plan_change_approvals.approval_round_id > plan_change_approval_rounds.id
Ref: plan_change_approvals.user_id > users.id
Ref: plan_change_apply_requests.event_id > review_events.id
Ref: plan_change_apply_requests.user_id > users.id
Ref: plan_change_apply_requests.option_id > plan_review_options.id
Ref: plan_change_apply_requests.approval_round_id > plan_change_approval_rounds.id
Ref: plan_change_history.(plan_id, base_revision_no) > plan_revisions.(plan_id, revision_no)
Ref: plan_change_history.(plan_id, new_revision_no) > plan_revisions.(plan_id, revision_no)
Ref: plan_change_history.event_id > review_events.id
Ref: plan_change_history.approval_round_id > plan_change_approval_rounds.id

Ref: cash_terms.product_id - products.id
Ref: deposit_savings_terms.product_id - products.id
Ref: fund_terms.product_id - products.id
Ref: insurance_terms.product_id - products.id
Ref: fund_total_return_indices.product_id > fund_terms.product_id
Ref: insurance_refund_quotes.product_option_id > product_options.id
Ref: insurance_refund_values.quote_id > insurance_refund_quotes.id
Ref: recommendation_runs.policy_version_id > recommendation_policy_versions.id
Ref: plan_simulations.run_id > recommendation_runs.id
Ref: plan_simulations.policy_version_id > recommendation_policy_versions.id
Ref: plan_simulations.risk_preference_id > risk_preferences.id
Ref: plan_simulations.requested_by_user_id > users.id
Ref: plan_revisions.policy_version_id > recommendation_policy_versions.id
Ref: plan_revisions.confirmed_by_user_id > users.id
Ref: plan_revision_items.origin_item_id > plan_revision_items.id
Ref: plan_revision_items.replaces_item_id > plan_revision_items.id
Ref: plan_holdings.plan_item_id - plan_revision_items.id
Ref: banking_operations.holding_id > plan_holdings.id
Ref: goal_maturity_receipts.goal_id > goals.id
Ref: goal_maturity_receipts.holding_id > plan_holdings.id

TableGroup BE1 {
  users
  families
  family_members
  family_invitations
  finance_connections
  finance_consents
  auth_sessions
  refresh_tokens
}

TableGroup BE2 {
  finance_collection_runs
  finance_collection_months
  bank_accounts
  bank_transactions
  cards
  card_statements
  card_statement_items
  children
  goals
  finance_analysis_scopes
  finance_analyses
  finance_analysis_decisions
  finance_monthly_values
}

TableGroup BE3 {
  cash_terms
  deposit_savings_terms
  fund_terms
  fund_total_return_indices
  insurance_terms
  insurance_refund_quotes
  insurance_refund_values
  recommendation_policy_versions
  risk_preferences
  products
  product_options
  recommendation_runs
  recommendation_candidates
  recommendation_candidate_items
  plan_simulations
  initial_plan_intents
  initial_plan_confirmations
  plans
  plan_revisions
  plan_revision_items
}

TableGroup BE4 {
  notification_devices
  review_events
  push_deliveries
  plan_reviews
  plan_review_options
  plan_change_approval_rounds
  plan_change_approvals
  plan_change_apply_requests
  plan_change_history
}

TableGroup BE3_P2 {
  plan_holdings
  banking_operations
  goal_maturity_receipts
}
```

## 2. 영역별 ERD 이미지

모의금융 P2를 제외한 팀 ERD v5.2의 테이블 48개를 아래 영역별 PNG로 정리했다. 이미지 하단에서 출발 컬럼과 참조 컬럼을 확인할 수 있다. 추천·포트폴리오 영역은 상품 카탈로그, 추천·시뮬레이션, 최초 확정으로 나눴다. 보험은 추천 확장 설계이며, 모의금융 P2는 후속 범위다.

> 아래 PNG는 기존 v5.2 참조 이미지이며 BE1의 신규 인증 테이블·연결 필드·인덱스·저장 책임 변경은 아직 반영되지 않았다. 팀 승인 후 최신 DBML 기준으로 다시 렌더링한다.

### 가족·인증 ERD

![가족·인증 ERD v5.2](assets/erd-v5.2-family-auth.png)

### 금융정보 수집 ERD

![금융정보 수집 ERD v5.2](assets/erd-v5.2-financial-data.png)

### 재무 분석·자녀 목표 ERD

![재무 분석·자녀 목표 ERD v5.2](assets/erd-v5.2-finance-goals.png)

### 상품 카탈로그·보험 추천 확장 ERD

![상품 카탈로그·보험 추천 확장 ERD v5.2](assets/erd-v5.2-product-catalog.png)

### 상품 추천·시뮬레이션 ERD

![상품 추천·시뮬레이션 ERD v5.2](assets/erd-v5.2-recommendation.png)

### 포트폴리오·최초 확정 ERD

![포트폴리오·최초 확정 ERD v5.2](assets/erd-v5.2-portfolio.png)

### 알림·감액 검토 ERD

![알림·감액 검토 ERD v5.2](assets/erd-v5.2-notifications-reviews.png)

## 3. 금융모의서버 DB ERD

**논리 DB `mock_mydata` · MySQL 8.4 · 은행·카드 조회 MVP.** 금융모의서버가 보관하는 시연용 원천 설계다. 우리 서비스의 수집 사본, 가족·동의, 분석 결과, 계획은 `woori_child_asset`에 보관한다.

![금융모의서버 DB ERD · 컬럼과 외래 키](assets/erd-mock-mydata.png)

### 테이블과 API

| 테이블 | 저장 내용 | 조회 계약 |
| --- | --- | --- |
| `mock_subjects`, `mock_institutions` | 시연 보호자의 `subjectKey`와 은행·카드 기관 코드 | 각 요청에서 조회 대상과 기관을 식별 |
| `mock_bank_accounts`, `mock_bank_transactions` | 계좌 목록과 원천 거래 | 계좌 키로 소유 관계 확인. 거래일 범위 및 페이지별 조회 |
| `mock_cards`, `mock_card_statements`, `mock_card_statement_items` | 카드 목록, 청구월별 청구서, 상품·가맹점별 청구 상세 | 카드·청구서 키로 소유 관계 확인. 청구월 범위 및 페이지별 조회 |
| `mock_month_coverage` | 보호자·기관·자료 유형·원천 계좌/카드·월별 제공 가능 여부 | 기간 조회의 커버리지 산정. 제공 가능한 월의 정상 0건과 미확보월을 구분 |

금융모의서버는 HTTP 요청의 `subjectKey`와 `institutionCode`를 먼저 확인한다. 계좌·카드 목록은 허용 키가 지정되면 그 범위로 제한하며, 거래·청구 상세 조회에서도 소유 관계를 검증한다. 은행은 거래일, 카드는 청구월을 기준으로 조회한다. 거래일·청구월과 내부 행 ID 등으로 안정적인 정렬 순서를 정하고 커서로 이어서 조회한다. API의 청구월은 `YYYY-MM`, DB에는 해당 월의 첫날을 저장한다. `cardBillingHint`와 `paymentAccountHint`는 원천 문자열로 보존해 BE2 대조에 사용한다.

커버리지는 금융모의서버가 **제공할 수 있는 월**이다. **실제로 수집을 끝냈는지**는 우리 서비스가 페이지와 오류를 검사해 `finance_collection_months`에 기록한다. 카드 미보유는 정상으로 확인한 카드 목록에 카드가 없는 상태다. 범위 밖 자원이나 조회 실패는 정상 0건과 구분한다. 커버리지의 `resource_key`는 자료 유형에 따라 계좌 또는 카드 키를 가리키므로, 적재와 조회 때 동일 보호자·기관의 자원인지 확인한다.

### 독립 DBML

아래 블록은 금융모의서버 전용이다. 위의 우리 서비스 DBML과 각각 별개로 dbdiagram.io에 붙여넣는다.

```dbml
Project mock_mydata {
  database_type: 'MySQL'
  Note: '금융모의서버 소유. Mock MyData HTTP 조회용 원천. 서비스 DB와 물리 FK 없음.'
}

Table mock_subjects {
  id bigint [pk, increment]
  subject_key varchar(128) [not null, unique]
}

Table mock_institutions {
  id bigint [pk, increment]
  institution_code varchar(40) [not null, unique]
  sector varchar(16) [not null, note: 'BANK 또는 CARD']
}

Table mock_bank_accounts {
  id bigint [pk, increment]
  subject_id bigint [not null]
  institution_id bigint [not null]
  account_key varchar(128) [not null]
  currency_code char(3) [not null]

  indexes {
    (subject_id, institution_id, account_key) [unique]
  }
}

Table mock_bank_transactions {
  id bigint [pk, increment]
  account_id bigint [not null]
  source_row_key varchar(128) [not null]
  transaction_number varchar(128)
  transaction_date date [not null]
  transaction_at datetime(6)
  direction varchar(8) [not null]
  original_type_code varchar(24) [not null]
  method varchar(24)
  currency_code char(3) [not null]
  amount_krw bigint
  balance_after_krw bigint
  memo varchar(255)
  counterparty_account_key varchar(128)
  original_transaction_key varchar(128)
  card_billing_hint varchar(128)

  indexes {
    (account_id, source_row_key) [unique]
    (account_id, transaction_date, id)
  }
}

Table mock_cards {
  id bigint [pk, increment]
  subject_id bigint [not null]
  institution_id bigint [not null]
  card_key varchar(128) [not null]

  indexes {
    (subject_id, institution_id, card_key) [unique]
  }
}

Table mock_card_statements {
  id bigint [pk, increment]
  card_id bigint [not null]
  statement_key varchar(128) [not null]
  billing_month date [not null, note: '청구월의 첫날. HTTP는 YYYY-MM']
  billed_total_krw bigint
  payment_account_hint varchar(128)

  indexes {
    (card_id, statement_key) [unique]
    (card_id, billing_month, id)
  }
}

Table mock_card_statement_items {
  id bigint [pk, increment]
  statement_id bigint [not null]
  item_key varchar(128) [not null]
  approval_key varchar(128)
  original_item_key varchar(128)
  merchant_name varchar(160)
  used_on date
  currency_code char(3) [not null]
  purchase_amount_krw bigint
  billed_amount_krw bigint
  installment_no int
  installment_count int
  adjustment_type varchar(24)
  adjustment_included_in_amount boolean

  indexes {
    (statement_id, item_key) [unique]
  }
}

Table mock_month_coverage {
  id bigint [pk, increment]
  subject_id bigint [not null]
  institution_id bigint [not null]
  resource_type varchar(32) [not null, note: 'BANK_TRANSACTIONS 또는 CARD_STATEMENTS']
  resource_key varchar(128) [not null, note: '자료 유형에 따른 계좌 또는 카드 원천 키']
  month_start date [not null]
  coverage_status varchar(20) [not null, note: 'AVAILABLE 또는 UNAVAILABLE. 수집 품질 판정은 우리 서비스 소유']

  indexes {
    (subject_id, institution_id, resource_type, resource_key, month_start) [unique]
  }

  Note: 'resource_key의 소유 관계는 적재 및 조회 시 자료 유형에 따라 같은 보호자·기관의 계좌 또는 카드를 검증한다.'
}

Ref: mock_bank_accounts.subject_id > mock_subjects.id
Ref: mock_bank_accounts.institution_id > mock_institutions.id
Ref: mock_bank_transactions.account_id > mock_bank_accounts.id
Ref: mock_cards.subject_id > mock_subjects.id
Ref: mock_cards.institution_id > mock_institutions.id
Ref: mock_card_statements.card_id > mock_cards.id
Ref: mock_card_statement_items.statement_id > mock_card_statements.id
Ref: mock_month_coverage.subject_id > mock_subjects.id
Ref: mock_month_coverage.institution_id > mock_institutions.id
```

### 시연 데이터 적재 기준

**woori-won-mysql-setup.zip**의 SQL 파일을 개발·시연 DB 초기화와 적재에 사용한다. 기존 **첫아이-가구-시연데이터-v1.zip**은 시드 변환과 결과 대조에 사용한다.

| 첨부 파일 | 적용 대상 | 적용 방법 |
| --- | --- | --- |
| `02-mock-schema.sql` → `03-mock-demo-data.sql` | 빈 `mock_mydata` | 수동 설정 시 테이블을 만든 뒤 목업 데이터를 한 번 적재한다. 보호자 2명, 계좌 2개, 은행 거래 42건, 카드 1장, 청구서 6건, 청구 상세 12건, 제공 가능월 18건이 포함된다. |
| `04-demo-baseline.sql` → `05-demo-decrease.sql` | 격리된 우리 서비스 시연 DB | 스키마가 준비된 DB에 적용해 기존 분석·목표·계획 조회와 감액 화면을 검수한다. 수집부터 재현하는 시연은 BE1에서 보호자·가족·동의를 준비하고 분석 결과를 시연 중에 확정한다. |
| `06-verify.sql` | 개발·시연 DB 검수 | 테이블과 Mock 시드 건수, 서비스 시드를 적용했을 때 최초 기준과 월별 확정값을 조회한다. |
| `mock-mydata.json` | 시드 변환 원본 | 은행·카드 정적 응답 27개를 `03-mock-demo-data.sql`의 행으로 변환하는 데 사용했다. |
| `시연조회.sqlite`, `검수.sql` | 로컬 비교·검수 | 월별 집계 및 상품 배분을 대조한다. |
| `mock-contracts.json` | BE3·BE4 감액 검수 | 모의 계약의 기준 잔액과 감액 조건 자료다. 은행·카드 조회용 테이블을 채우는 데 사용하지 않는다. 모의 가입·자동이체 실행은 후속 설계에 포함한다. |

시드의 거래·청구월은 **2025년 10월~2026년 3월**이다. `mock_month_coverage`의 18건은 모두 `AVAILABLE`이다. 금융모의서버는 적재한 원천과 제공 가능월을 조회해 HTTP JSON을 생성한다. 카드 미보유, 정상 빈 거래, 미확보월 및 페이지 실패는 별도 테스트 사례로 검증한다. 수동 설정 ZIP에는 Flyway 이력이 없으므로 앱 연결 전 마이그레이션 적용 방식을 팀과 합의한다.

개발·시연용 업무 기준일을 **2026-01-01**로 두면 2025년 10~12월의 최초 월 가용금액 **50만 원**을 검수할 수 있다. **2026-04-01** 기준으로 2026년 1~3월의 월별 가용금액 **45만·42만·40만 원**과 BE4 하락 이벤트 한 건을 확인한다. [개발서버 초기 설정 순서](architecture.md#초기-설정-순서)
