# DB명세서 및 DB모델링

## DB-01 — users (보호자)

로그인과 가족 서비스에서 사용하는 보호자 계정

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| id | CHAR(36) | NO | PK |
| email | VARCHAR(254) | NO | - |
| password_hash | VARCHAR(255) | YES | - |
| display_name | VARCHAR(80) | NO | - |
| status | VARCHAR(20) | NO | - |
| created_at | DATETIME(6) | NO | - |


## DB-02 — families (가족 그룹)

서비스 이용과 가구 분석의 기준이 되는 가족

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| id | CHAR(36) | NO | PK |
| created_at | DATETIME(6) | NO | - |


## DB-03 — family_members (가족 보호자)

가족 소속, 모임장과 초대 보호자의 역할 및 탈퇴 상태

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| family_id | CHAR(36) | NO | PK, FK |
| user_id | CHAR(36) | NO | PK, FK |
| role | VARCHAR(20) | NO | - |
| status | VARCHAR(20) | NO | - |
| joined_at | DATETIME(6) | NO | - |
| left_at | DATETIME(6) | YES | - |


## DB-04 — family_invitations (가족 초대)

가족 연결 요청과 초대 처리 이력

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| id | CHAR(36) | NO | PK |
| family_id | CHAR(36) | NO | FK |
| inviter_user_id | CHAR(36) | NO | FK |
| invitee_user_id | CHAR(36) | YES | FK |
| token_hash | CHAR(64) | NO | - |
| status | VARCHAR(20) | NO | - |
| expires_at | DATETIME(6) | NO | - |
| accepted_at | DATETIME(6) | YES | - |
| created_at | DATETIME(6) | NO | - |


## DB-05 — finance_connections (금융정보 연결)

보호자별 금융기관·업권 연결과 유효 상태

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| id | CHAR(36) | NO | PK |
| user_id | CHAR(36) | NO | FK |
| institution_code | VARCHAR(40) | NO | - |
| sector | VARCHAR(16) | NO | - |
| status | VARCHAR(20) | NO | - |
| connected_at | DATETIME(6) | NO | - |
| expires_at | DATETIME(6) | YES | - |
| disconnected_at | DATETIME(6) | YES | - |


## DB-06 — finance_consents (분석·공유 동의)

보호자가 가족 그룹에 제공한 분석·공유 동의 및 철회 이력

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


## DB-24 — recommendation_candidates (상품 추천 후보)

한 추천 실행에서 반환하는 순위별 조합 후보

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| id | CHAR(36) | NO | PK |
| run_id | CHAR(36) | NO | FK |
| rank_no | INT | NO | - |
| score_details | JSON | YES | - |


## DB-25 — recommendation_candidate_items (후보 구성 상품)

선택 후보 안에서 편집할 수 있는 상품 옵션과 최초 배분

| 컬럼명 | 데이터 타입 및 길이 | Null 허용 | PK / FK / - |
| --- | --- | --- | --- |
| candidate_id | CHAR(36) | NO | PK, FK |
| product_option_id | CHAR(36) | NO | PK, FK |
| proposed_monthly_krw | BIGINT | NO | - |
| term_months | INT | YES | - |
| option_snapshot | JSON | NO | - |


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


## DB-27 — initial_plan_intents (최초 구성 확인안)

최초 공식 등록 전 보호자들이 확인하는 불변 구성안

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

같은 최초 확인안에 대한 보호자별 승인 기록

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


# DB모델링

## 1. 통합 ERD (DBML)

아래 코드를 [dbdiagram.io](https://dbdiagram.io/d)에 붙여넣으면 통합 ERD를 확인할 수 있습니다. 제공된 DBML 원문을 유지했습니다. FK 대상은 원문에서 추론한 관계이며, 명시되지 않은 UNIQUE 및 DEFAULT는 추가하지 않았습니다.

```dbml
Project woori_first_won {
  database_type: 'MySQL'
  Note: '7. DB명세서 기준. FK 대상은 컬럼명과 테이블 구조에서 추론. 명시되지 않은 UNIQUE 및 DEFAULT는 추가하지 않음.'
}

// DB-01 users (보호자)
Table users {
  id char(36) [pk, not null]
  email varchar(254) [not null]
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

  indexes {
    (family_id, user_id) [pk]
  }
  Note: '가족 소속, 모임장과 초대 보호자의 역할 및 탈퇴 상태'
}

// DB-04 family_invitations (가족 초대)
Table family_invitations {
  id char(36) [pk, not null]
  family_id char(36) [not null]
  inviter_user_id char(36) [not null]
  invitee_user_id char(36) [null]
  token_hash char(64) [not null]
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
  status varchar(20) [not null]
  connected_at datetime(6) [not null]
  expires_at datetime(6) [null]
  disconnected_at datetime(6) [null]
  Note: '보호자별 금융기관·업권 연결과 유효 상태'
}

// DB-06 finance_consents (분석·공유 동의)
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
  Note: '보호자가 가족 그룹에 제공한 분석·공유 동의 및 철회 이력'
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
  Note: '보호자별 투자유형과 내부 선호의 버전 이력'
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
  Note: 'MVP 추천 상품의 기본 정보와 상세·우대조건'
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
  return_scenario_rules json [not null]
  status varchar(16) [not null]
  Note: '추천 필터와 시뮬레이션에서 검사하는 상품별 선택 조건'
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
  Note: '작성 중 목표·예산과 성향 버전을 바인딩한 추천 요청'
}

// DB-24 recommendation_candidates (상품 추천 후보)
Table recommendation_candidates {
  id char(36) [pk, not null]
  run_id char(36) [not null]
  rank_no int [not null]
  score_details json [null]
  Note: '한 추천 실행에서 반환하는 순위별 조합 후보'
}

// DB-25 recommendation_candidate_items (후보 구성 상품)
Table recommendation_candidate_items {
  candidate_id char(36) [not null]
  product_option_id char(36) [not null]
  proposed_monthly_krw bigint [not null]
  term_months int [null]
  option_snapshot json [not null]

  indexes {
    (candidate_id, product_option_id) [pk]
  }
  Note: '선택 후보 안에서 편집할 수 있는 상품 옵션과 최초 배분'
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
  Note: '최초 편집 A05와 기존 계획 감액 A09의 검증된 계산 스냅샷'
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

  indexes {
    (plan_id, revision_no) [pk]
  }
  Note: '확정 배분과 목표일 전망의 불변 버전 내역'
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
  Note: '확정 버전별 상품 납입액과 당시 적용한 조건'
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

// Foreign key relationships (inferred from spreadsheet column names)
Ref: family_members.family_id > families.id
Ref: family_members.user_id > users.id
Ref: family_invitations.family_id > families.id
Ref: family_invitations.inviter_user_id > users.id
Ref: family_invitations.invitee_user_id > users.id
Ref: finance_connections.user_id > users.id
Ref: finance_consents.family_id > families.id
Ref: finance_consents.user_id > users.id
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

TableGroup BE1 {
  users
  families
  family_members
  family_invitations
  finance_connections
  finance_consents
  finance_collection_runs
  finance_collection_months
  bank_accounts
  bank_transactions
  cards
  card_statements
  card_statement_items
}

TableGroup BE2 {
  children
  goals
  finance_analysis_scopes
  finance_analyses
  finance_analysis_decisions
  finance_monthly_values
}

TableGroup BE3 {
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
```

## 2. 영역별 ERD 이미지

### 가족/인증 관련 ERD

![가족/인증 관련 ERD](assets/가족인증%20관련%20ERD.png)

### 금융정보 수집 관련 ERD

![금융정보 수집 관련 ERD](assets/금융정보%20수집%20관련%20ERD.png)

### 재무분석/자녀 목표 관련 ERD

![재무분석/자녀 목표 관련 ERD](assets/재무분석자녀%20목표%20관련%20ERD.png)

### 추천/포트폴리오 관련 ERD

![추천/포트폴리오 관련 ERD](assets/추천포트폴리오%20관련%20ERD.png)

### 알림/계획 관련 ERD

![알림/계획 관련 ERD](assets/알림계획%20관련%20ERD.png)
