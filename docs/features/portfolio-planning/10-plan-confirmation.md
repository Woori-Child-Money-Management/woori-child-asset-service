# F10 금융계획 확정 및 조회

> BE3 기능 설계 v5.2 · 팀 ERD 정합화본 · 2026-12-01 · 구현 전 검토용

## 1. 기능 목적

유효한 최종 시뮬레이션을 계획 버전으로 확정하고 현재 계획을 제공한다.

## 2. 핵심 설계 방향 및 설계 의도

BE3가 최초·변경 확정의 공통 저장 서비스를 소유한다. BE2는 자녀·목표 저장 및 조회, BE3는 계획 확정 저장, BE4는 변경 공동 확인·변경 흐름을 담당한다.

## 3. 입력·출력 데이터

simulationId, expectedRevision, Idempotency-Key, 유효 승인 정보 → planId, revision, 실제 월납입 합계, 확정 전망.

## 4. 상세 처리 흐름

1. 최초 G05는 draft_key·작성안 버전과 현재 모임장 권한 및 유효한 시뮬레이션을 검증한다. 변경 R06은 planId·기준 revision과 공동 승인 및 시뮬레이션을 검증한다.
2. 가족/목표/계획 잠금 및 최신 버전 확인.
3. 최초 BE2 자녀·목표 저장 및 BE3 plans 생성, revision 1과 항목 저장. 변경은 동일 plans.id에 새 revision과 항목 추가 및 현재 버전 교체.
4. A07에서 현재 확정 버전의 상품별 월 납입액·납입 기간과 확정 월 납입액 합계, 목표일 전망을 반환한다. 확정 월 납입액 합계는 해당 버전의 상품별 월 납입액을 합산한 값이다.

대시보드는 시스템이 분석한 가구 월 여유액을 전체 금액으로 두고, 같은 가구 범위의 현재 확정 계획에서 상품별 월 납입액과 남은 여유액을 표시한다. 추가 확정 계획이 없는 예에서 월 여유액이 95만 원, 설정 월예산이 80만 원이고 적금 50만 원과 펀드 25만 원을 확정했다면, 전체 95만 원을 적금 50만 원·펀드 25만 원·남은 여유액 20만 원으로 표시한다. BE3는 A07로 확정 상품별 금액·기간과 합계 75만 원을 제공한다.

## 5. 비즈니스 정책 및 제약조건

최초 G05는 모임장이 한 번 확인한다. 변경 R06에 두 보호자 확인(단독 보호자는 한 번)과 72시간 만료, 안·기준 버전·보호자 변경 시 재확인을 적용한다. 확정 월납입액은 항목 합계이며 설정 예산과 별개. 부족액이 남아도 제약 충족 시 승인 가능.

### v5.2 확정 제약 및 정합성
- 보험 포함 시 최신 소득 안정성 점수 I와 가구 납입 여력을 포함한 F04 적격성을 재검증한다. 적격 조건이 충족되지 않으면 재계산 또는 재확인 후 확정한다. 보험 편입 의사와 위험 인지 여부는 계획 확정 판정에 사용하지 않는다. 계획 공동 승인과 실제 상품 가입 동의는 각 절차의 요건을 따른다.
- B=BE2 설정 예산, A=새 확정 항목 월납입액 합계, U=B−A≥0. C=가구 활성 목표의 현재 확정 A 합, D=서비스 내 C 미반영 계약 의무액. 변경 시 C_new=C−A_old+A_new(최초 A_old=0), 여유=H−(C_new+D_new). H/의무액 확인 불가 또는 여유<0이면 확정 보류. 계약 ID로 중복 제거, 기존 보험료 의무 미충족 차액은 D에 포함하고 계약 변경 확인 전 확정 보류. 외부 보험료는 H에 이미 반영된 경우 재차 차감하지 않는다.
- 동일 가구의 여러 목표가 동시 확정할 수 있으므로 가구 단위 잠금/버전 검증 하에 최신 H·C·D 검증 및 현재 버전 교체를 원자적으로 수행한다. 구체 잠금 대상/BE2 버전 계약은 팀 협의. 실패 시 이전 버전 유지.
- v5.2는 A/U 저장을 요구하므로 기존 항목 합계 원칙을 유지하고 plan_revisions.monthly_contribution_krw 및 unallocated_krw, budget_snapshot_krw에 저장한다(항목 합계와 동일해야 함). BE2 기존 초과 경고 정책과 신규 확정 보류 범위는 팀 확인 필요.
- 테스트: 동시 다른 목표 확정, C_old 제거, 의무액 중복 제거, H 불명/초과, 기존 현재 버전 보존. 보험 편입 의사와 위험 인지가 false이거나 누락되어도 나머지 확정 요건을 충족하면 계획을 확정할 수 있는지 검증한다. 목표 부족액만으로는 확정 차단하지 않음.

> 가구 예산 정책 유의: v5.2의 H/의무액 불명 또는 초과 시 확정 보류는 팀 통합명세의 가구 초과 경고 정책과 조율 필요하다. 목표일 부족액과 월 예산 초과를 구분하며, 합의 전 운영 정책 확정으로 간주하지 않는다.

## 6. 데이터 정합성 및 예외 처리

계획·버전·항목·현재 버전 표시를 단일 DB 트랜잭션으로 저장. 동일 키 동일 요청 재사용, 다른 내용 충돌 처리. 동시 확정 시 한 버전만 유효. 승인/저장 실패 시 기존 현재 버전 유지. BE4 변경이력과 원자성 계약 협의.

## 7. API 및 DB 연계

A06 최초/변경 확정, A07 GET /goals/{goalId}/plans/current. 최초 goalId 미생성 상태의 A06 경로/DTO는 팀 협의(기존 POST /goals/{goalId}/plans는 기존 목표용). `initial_plan_intents`에 family_id, draft_key, revision_no, simulation_id, child_goal_snapshot, required_approver_ids, 상태/만료를 저장하고 `initial_plan_confirmations`의 (intent_id,user_id)로 보호자별 확인을 중복 방지한다. 최초 최종 확정에서 BE2가 children/goals를 저장하고 BE3가 plans 및 revision 1과 items를 저장한다. BE2와 BE3의 공개 인터페이스 및 단일 트랜잭션 경계는 합의 필요. 확정 전 목표/자녀 임시 데이터가 있더라도 dashboard 활성화는 최종 성공 이후.

- `plans`: `id`, `goal_id`, `created_at`.
- `plan_revisions`: `plan_id`, `revision_no`, `simulation_id`, `is_current`, `current_plan_key`, `monthly_contribution_krw`, `target_amount_krw`, `target_date`, `expected_amount_krw`, `shortfall_krw`, `surplus_krw`, `achievement_rate`, `confirmed_at`, `budget_snapshot_krw`, `unallocated_krw`, `policy_version_id`, `catalog_version`, `forecast_assumptions`, `household_budget_snapshot`, `registered_assets_krw`, `secured_maturity_amount_krw`, `secured_maturity_snapshot`, `confirmed_by_user_id`, `save_request_key`, `save_request_hash`.
- `plan_revision_items`: `id`, `plan_id`, `revision_no`, `product_option_id`, `position_no`, `monthly_amount_krw`, `term_months`, `option_snapshot`, `mock_contract_key`, `origin_item_id`, `replaces_item_id`, `payment_months`, `item_status`, `expected_receipt_krw`, `forecast_snapshot`.

plans.id는 최초 한 번 생성하고 변경 때 유지한다. plan_revisions PK=(plan_id,revision_no); plan_revision_items는 복합 FK로 버전 참조, product_option_id로 상품 연결. 현재 버전은 is_current=true 및 current_plan_key=plan_id, 과거 버전은 false/NULL. 기존 버전의 확정 계산/항목은 불변이며 현재 표시만 변경한다. plan 잠금과 가족 단위 동시성 검증, 기존 current key 해제 및 새 버전 추가를 단일 트랜잭션으로 수행한다. 변경 승인은 BE4의 plan_change_approval_rounds/plan_change_approvals 및 plan_change_apply_requests를 검증하고 plan_change_history 연동(쓰기 책임 BE4). 최초 멱등성은 intent/draft 적용 상태와 트랜잭션 잠금, 변경은 (plan_id,save_request_key) 및 save_request_hash 활용. BE2/BE4는 A07 공개 인터페이스에서 같은 planId/revision, 월납입액·BASE 예상액·부족/초과액·달성률을 읽고 직접 수정하지 않는다.

## 8. 테스트 및 검증 기준

중복 요청, 동시 저장, stale revision, 승인 만료, 롤백, BE2 조회 합계, 부족액 0/null 구분.

## 9. 기존 목표 A06·A07 구현 기준

- A06은 현재 가족 권한과 승인된 `goalId·simulationId·expectedRevision`의 일치를 확인한다. 승인 정보는 서버가 `PlanAuthorization`으로 조회한다. 시뮬레이션이 먼저 만료되면 A06은 `409 STALE_CONTEXT`를 반환한다. 화면은 새로 미리보기를 계산하고 새 `simulationId`에 대해 확인을 다시 요청한다.
- 확정은 가족 행을 잠근 뒤 진행한다. 납입 전 최신 가용금액에서 대상 목표 외의 현재 확정 납입액과 별도 계약 의무액을 차감한 잔여액을 F09의 실제 배정액과 비교한다. 부족하면 `422 BUDGET_EXCEEDED`, 최신 여력을 확인할 수 없으면 `503 UPSTREAM_UNAVAILABLE`을 반환한다.
- 기존 `plan_simulations`의 유효한 계산 결과와 상품 스냅샷을 사용한다. 최초는 `expectedRevision=0`, 변경 시 미리보기의 `base_plan_id/base_revision_no`는 현재 계획 버전과 일치해야 한다. 승인된 변경은 같은 `planId`에 새 버전과 항목을 저장한다. 같은 요청 키와 동일 입력은 처음 저장했던 버전을 반환한다.
- A07은 현재 확정 버전을 조회한다. 확정 월 납입액은 `allocatedKrw`로 반환하며, `shortfallKrw`는 충족 시 0, 저장된 전망이 없으면 null이다.
- 실환경의 BE1 권한·BE2 가구 예산 및 G05/R06 마지막 승인 어댑터는 담당 모듈과 연결한다. 목표 생성 전 초안과 BE4 변경 미리보기 생성은 별도 연동 범위다. 기존 목표의 A06/A07 테스트는 실제 MySQL과 승인 대역으로 검증한다.

## 기준 문서 및 범위
- BE1-BE4_MVP_통합개발명세_4 (2026-11-30), BE3 통합 개발 설계서 v1.2.1, 기존 API/DTO v1.1.3(연동 계약 참고), 물리 모델은 WOORI_WON_team_ERD_v5.2.dbml 및 WOORI_WON_team_ERD_v5.2_changes.md 우선. decisions.md의 DEC-BE3-001~003 및 DEC-BE1-BE2-001 적용.
- 아이자금마련 포트폴리오 추천정책 최종정의서 v5.2 (2026-12-01), 특히 p6~9, p12~16, p24~26. 정책 산식은 반영하되 실제 상품/환급표, DTO 연동 계약, 모의 보험 계약 및 팀 연동 범위는 미확정이다. 팀 ERD는 물리 설계 기준안이며 DDL 실행/마이그레이션 승인 전이다. 기존 A01~A13 번호 유지. 팀 P0는 추천·확정·감액 비교이며 보험 추천 확장은 범위 승인 필요, F12/F13 모의 가입·납입·만기 대체는 P2로 분리한다. 실제 금융 거래가 아닌 모의 서비스이다.
