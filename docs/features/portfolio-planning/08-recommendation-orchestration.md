# F08 추천 엔진 통합 실행

> BE3 기능 설계 v5.2 · 팀 ERD 정합화본 · 2026-12-01 · 구현 전 검토용

## 1. 기능 목적

추천 엔진 전체 실행 및 추천 결과 조회를 제공한다.

## 2. 핵심 설계 방향 및 설계 의도

Engine 01→02→03→04를 순차 실행하는 애플리케이션 서비스. AI 없이 결정적 실행하며 별도 Agent 확장은 미확정.

## 3. 입력·출력 데이터

familyId, draftKey, confirmedAnalysisId, riskPreferenceId, 목표 초안(기존 목표는 goalId), 고객 월예산, 선택 납입방식·기간, F02의 소득 안정성 점수와 가구 납입 여력 정보 → runId, 배정 결과, 최대 3개 후보, 상태, 버전, 만료일.

## 4. 상세 처리 흐름

1. F02 컨텍스트 생성.
2. F03 배분, F04 필터·평가·대체.
3. F05 조합 생성, F07 평가(F06 재사용).
4. 추천 스냅샷 및 결과 저장.
5. 기존 runId 조회 시 재계산 없이 반환.

## 5. 비즈니스 정책 및 제약조건

유효 일부 배정은 PARTIAL, 필수 제약 실패 BLOCKED. 서버 관리 시나리오 사용, 고객 임의 펀드 수익률 입력 금지.

### v5.2 연계
F02의 투자유형·선호도·소득 안정성 점수와 가구 예산 기준을 사용한다. F04 보험 제외 사유·대체 결과 및 F06 환급표/펀드 가정 버전을 실행 스냅샷에 기록한다. 보험 편입 의사와 위험 인지 여부는 추천 판정에 사용하지 않는다. 최초 계획 추천은 BE2에서 가족·확정 분석·목표·예산을 전달받고, BE3가 서비스 DB의 상품 카탈로그에서 상품과 옵션을 조회해 평가한다. 적금 방식이나 기간을 선택하는 입력이 없는 최초 계획 화면에서는 목표일에 맞는 등록 옵션을 비교한다. 보험 적격성 미충족 또는 자료 미비 시 비보험 후보 추천을 계속한다. 보험 적격성은 신규 추천과 확정 단계에 재검증한다. 기존 A03/A04 유지; 입력 필드 확장은 DTO 계약 협의 후 적용.

## 6. 데이터 정합성 및 예외 처리

실행·후보 스냅샷 정합성, 실패 시 불완전 추천 미노출, 권한 재검증, 정책/상품 버전 및 제외 사유 보존.

## 7. API 및 DB 연계

A03 추천 실행, A04 GET /recommendations/{runId}. 기존 A03 POST /goals/{goalId}/recommendations는 목표가 존재할 때의 레거시 경로이며 최초 목표 미생성 draft_key 요청 경로/DTO는 팀 협의 후 확정한다(신규 API 번호 임의 생성 금지). recommendation_runs는 family_id, requested_by_user_id, draft_key, confirmed_analysis_id, risk_preference_id, target_input_snapshot과 정책/카탈로그/보험/예산/평가 스냅샷을 저장한다. recommendation_candidates(run_id, rank_no, candidate_key) 및 recommendation_candidate_items(candidate_id, product_option_id, proposed_monthly_krw, term_months, option_snapshot, forecast_snapshot, product_score_snapshot)를 같은 트랜잭션으로 저장한다. A04는 가족 권한 재확인 후 저장 결과 반환. 실제 저장 후보 수 정책은 기존 TOP3 반환 기준을 유지하되 전체 유효 조합 저장 여부는 팀 합의.

## 8. 테스트 및 검증 기준

정상 통합 흐름, 후보 없음, 부분 배정, 만료/권한, 저장 실패, 동일 결과 조회. 보험 편입 의사와 위험 인지가 false이거나 누락되어도 다른 조건이 같으면 추천 결과가 동일한지 검증한다.

## 9. 기존 목표 구현 기준

- A03은 서버에서 신뢰하는 목표와 분석을 불러온다. 기존 목표 실행을 묶는 DB 키는 `goalId`를 별도 이름 공간에서 변환해 저장한다. 최초 등록의 `compositionRef`와 `draftKey` 연동은 BE2·FE2와 협의한다.
- `savingsMode`와 `savingsTermMonths`는 적금 옵션에 적용한다. 기본은 `FLEXIBLE`, 12개월이다. 적금에 배정하지 못한 금액에는 F04의 기존 대체 배분 규칙을 적용한다.
- A03은 서버에서 조회한 목표의 설정 월예산을 사용한다. 요청 예산이 저장값과 다르면 `409 STALE_CONTEXT`를 반환한다. 월 가용금액에서 해당 목표 외의 확정 납입액을 차감한 잔여액이 부족하면 `422 BUDGET_EXCEEDED`와 `details.remainingKrw`를, 상한을 확인할 수 없으면 `503 UPSTREAM_UNAVAILABLE`을 반환한다. F04·F05의 보험 적격성과 추가 계약 의무 검증은 계속 적용한다.
- 최대 3개 후보의 상세를 저장한다. 전체 조합 건수와 제외 사유는 실행 요약에 보존한다. 시연 추천은 신규 납입액 기준이며, 유효 기간은 저장 시각부터 24시간이다. 만료한 실행도 A04에서 표시하며 후보의 적용 가능 여부는 `false`로 바뀐다.
- BE1·BE2 연결은 `RecommendationSource`를 통해 서버에서 제공한다. 통합 테스트에서는 모의 DB와 권한 대역을 사용한다. 로컬에서는 `runLocalRecommendation`으로 해당 DB의 시연 목표에 A03/A04를 호출할 수 있다. 실제 인증·권한·확정 분석·목표 조회와 최초 초안 API는 담당자 연동이 필요하다.

## 기준 문서 및 범위
- BE1-BE4_MVP_통합개발명세_4 (2026-11-30), BE3 통합 개발 설계서 v1.2.1, 기존 API/DTO v1.1.3(연동 계약 참고), 물리 모델은 WOORI_WON_team_ERD_v5.2.dbml 및 WOORI_WON_team_ERD_v5.2_changes.md 우선. decisions.md의 DEC-BE3-001~003 및 DEC-BE1-BE2-001 적용.
- 아이자금마련 포트폴리오 추천정책 최종정의서 v5.2 (2026-12-01), 특히 p6~9, p12~16, p24~26. 정책 산식은 반영하되 실제 상품/환급표, DTO 연동 계약, 모의 보험 계약 및 팀 연동 범위는 미확정이다. 팀 ERD는 물리 설계 기준안이며 DDL 실행/마이그레이션 승인 전이다. 기존 A01~A13 번호 유지. 팀 P0는 추천·확정·감액 비교이며 저축성 보험 상품 관리와 추천은 P0에 포함, F12/F13 모의 가입·납입·만기 대체는 P2로 분리한다. 실제 금융 거래가 아닌 모의 서비스이다.
