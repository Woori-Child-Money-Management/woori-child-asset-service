# F09 포트폴리오 구성 조정

> BE3 기능 설계 v5.2 · 팀 ERD 정합화본 · 2026-12-01 · 구현 전 검토용

## 1. 기능 목적

고객이 추천받은 후보 안에서 납입액·기간을 조정하고 미리보기 결과를 확인한다.

## 2. 핵심 설계 방향 및 설계 의도

추천 스냅샷과 공통 계산기를 재사용한다. 추천 엔진 전체를 다시 실행하지 않는다.

## 3. 입력·출력 데이터

draftKey 또는 기존 goalId, runId, 선택 후보, 상품별 월납입액·기간, clientRevision → simulationId, 예상액, 위반·경고, canConfirm.

## 4. 상세 처리 흐름

1. 추천 실행·후보·버전·만료 확인.
2. 선택된 후보 내 상품 및 변경 조건 검증.
3. 예산·기간·위험·계약 한도 검증.
4. F06 재계산 및 결과 저장.

## 5. 비즈니스 정책 및 제약조건

새 상품 추가는 허용하지 않음. 미사용 예산 허용. 목표금액·목표일 유지. 예산 50만원 중 실제 45만원 조정 시 전망은 45만원 기준. 목표 부족 자체는 확정 금지 사유 아님.

### v5.2 연계
보험료·기간 변경 시 F04 적격성, 현재 동의, 실제 계약 한도, 가구 예산 및 변경 조건에 맞는 F06 환급표를 재검증한다. 일치 자료 없음은 canConfirm=false; 임의 보간 금지. 후보 외 상품 추가 금지. 변경된 계획/안내 조건에 대한 재확인 범위는 FE·BE4와 합의한다.

> 가구 예산 정책 유의: v5.2의 H/의무액 불명 또는 초과 시 확정 보류는 팀 통합명세의 가구 초과 경고 정책과 조율 필요하다. 목표일 부족액과 월 예산 초과를 구분하며, 합의 전 운영 정책 확정으로 간주하지 않는다.

## 6. 데이터 정합성 및 예외 처리

음수·초과액·만기 이후 수령·범위 밖 상품 거절. 무효 미리보기의 일부 예상값을 확정 전망으로 사용하지 않음. 스냅샷 및 clientRevision으로 오래된 응답 구분.

## 7. API 및 DB 연계

A05 최초 구성 미리보기(기존 POST /goals/{goalId}/simulations; 미등록 목표용 draft_key 경로/DTO 팀 협의). `plan_simulations`에 candidate_id, run_id, target_amount_krw, target_date, budget_krw, allocated_krw, unallocated_krw, expected_amount_krw, shortfall_krw, status, can_confirm, violations, allocation_snapshot, scenario_snapshot, input_snapshot, input_hash, valid_until 및 버전·가구 예산 스냅샷 저장. 최초에는 base_plan_id/base_revision_no NULL; 후보→run의 family/draft 확인. 무효 결과는 확정 불가. 상품 옵션 변경은 선택 후보 범위와 조건 검증을 따른다.

## 8. 테스트 및 검증 기준

예산 50/실배정45, 초과액, 미사용액, 만료 후보, 신규 상품 삽입, 유효/무효 결과 구분.

## 기준 문서 및 범위
- BE1-BE4_MVP_통합개발명세_4 (2026-11-30), BE3 통합 개발 설계서 v1.2.1, 기존 API/DTO v1.1.3(연동 계약 참고), 물리 모델은 WOORI_WON_team_ERD_v5.2.dbml 및 WOORI_WON_team_ERD_v5.2_changes.md 우선. decisions.md의 DEC-BE3-001~003 및 DEC-BE1-BE2-001 적용.
- 아이자금마련 포트폴리오 추천정책 최종정의서 v5.2 (2026-12-01), 특히 p6~9, p12~16, p24~26. 정책 산식은 반영하되 실제 상품/환급표, DTO 연동 계약, 모의 보험 계약 및 팀 연동 범위는 미확정이다. 팀 ERD는 물리 설계 기준안이며 DDL 실행/마이그레이션 승인 전이다. 기존 A01~A13 번호 유지. 팀 P0는 추천·확정·감액 비교이며 보험 추천 확장은 범위 승인 필요, F12/F13 모의 가입·납입·만기 대체는 P2로 분리한다. 실제 금융 거래가 아닌 모의 서비스이다.
