# F12 모의금융 상품 가입

> BE3 기능 설계 v5.2 · 팀 ERD 정합화본 · 2026-12-01 · 구현 전 검토용

> 범위: P2 후속 구현. P0 추천 및 계획 확정과 분리하며 보험 모의 계약까지의 범위는 미승인.

## 1. 기능 목적

확정 계획 항목을 모의금융 계좌/계약으로 가입한다.

## 2. 핵심 설계 방향 및 설계 의도

서비스 DB와 모의금융 원장을 분리한다. 가입은 확정 계획 저장과 별개 명령으로 실행한다.

## 3. 입력·출력 데이터

planId/itemId, 명의자, 가입 확인, Idempotency-Key → operationId, holding 상태, 모의 계좌 참조.

## 4. 상세 처리 흐름

1. 현재 계획·권한·상품 계약 조건 검증.
2. 요청 상태 PENDING 저장.
3. 동일 requestId로 모의 서버 가입 호출.
4. 결과 저장 또는 UNKNOWN 후 상태 조회.

## 5. 비즈니스 정책 및 제약조건

수시·적금·펀드 모의 가입 지원. 보험 모의 가입은 기존 API/원장 확장 및 팀 범위 합의 후 지원한다. 추천 시 보험 편입·위험 확인 동의는 가입 승인과 별개이다. 상태 NOT_STARTED→OPENING→OPENED 등은 기존 후속 설계 제안. 실제 금융 거래 아님.

### v5.2 연계
보험 계약 지원 시 contractId, goalId, 월 의무액, 남은 납입기간, 상태, 다음 납입일, 지급일, 현재 환급금 관리가 필요하다. 구체 원장·연동 API는 미확정으로 기존 A10/A13 계약을 임의 변경하지 않는다. 가입 시 별도 고객 확인 및 최신 계약조건 검증 필요.

## 6. 데이터 정합성 및 예외 처리

중복 키/요청 해시 검증, 외부 호출을 장기 DB 트랜잭션으로 감싸지 않음. 타임아웃 결과 불명은 FAILED로 단정하지 않고 동일 키로 조회·재처리.

## 7. API 및 DB 연계

P2 후속 설계. A10 POST /plans/{planId}/items/{itemId}/enrollments, A13 GET /banking-operations/{operationId}. 현재 plan_revisions의 plan_revision_items.id와 origin_item_id를 확인하여 최초 가입 계보에 `plan_holdings.plan_item_id`(unique)를 연결한다. 후속 버전에서 동일 계약을 신규 가입하지 않는다. banking_operations.holding_id, request_key, request_hash, status 및 요청/결과 스냅샷으로 멱등 처리한다. mock_account_ref/mock_contract_ref는 독립 원장의 외부 식별자이며 물리 FK 없음. 보험 의무액·잔여 납입기간·지급일은 plan_holdings에 보존. 모의 원장 accounts/idempotent_requests 및 API는 후속 협의. P0 마이그레이션/추천 경로에서 이 테이블을 요구하지 않는다.

## 8. 테스트 및 검증 기준

중복 가입, 타임아웃 후 조회, 응답 유실, 권한/명의 불일치, 가입 실패.

## 기준 문서 및 범위
- BE1-BE4_MVP_통합개발명세_4 (2026-11-30), BE3 통합 개발 설계서 v1.2.1, 기존 API/DTO v1.1.3(연동 계약 참고), 물리 모델은 WOORI_WON_team_ERD_v5.2.dbml 및 WOORI_WON_team_ERD_v5.2_changes.md 우선. decisions.md의 DEC-BE3-001~003 및 DEC-BE1-BE2-001 적용.
- 아이자금마련 포트폴리오 추천정책 최종정의서 v5.2 (2026-12-01), 특히 p6~9, p12~16, p24~26. 정책 산식은 반영하되 실제 상품/환급표, DTO 연동 계약, 모의 보험 계약 및 팀 연동 범위는 미확정이다. 팀 ERD는 물리 설계 기준안이며 DDL 실행/마이그레이션 승인 전이다. 기존 A01~A13 번호 유지. 팀 P0는 추천·확정·감액 비교이며 보험 추천 확장은 범위 승인 필요, F12/F13 모의 가입·납입·만기 대체는 P2로 분리한다. 실제 금융 거래가 아닌 모의 서비스이다.
