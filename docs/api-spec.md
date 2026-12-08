# 우리아이첫WON 통합 API 명세서

**v0.2 제안 · BE1 상세 설계 반영 · 2026-12-03 · 팀 리뷰 전**

범위는 BE1 인증·가족·동의, BE2 재무 분석·자녀·목표·대시보드, BE3 추천·시뮬레이션·계획, BE4 변화 알림·감액 검토·적용 이력이다. BE3 A01~A13의 경로와 DTO명은 BE3 통합 개발 설계서 v1.2.1의 5장(첨부 PDF 17~38쪽) 기준이다. BE4 문서에 명시된 경로도 유지했다. 나머지 경로, 상태 코드, 새 DTO와 필드명은 팀 검토용 제안이다. 이번 BE1 변경은 [BE1 기능 상세 명세](features/family-and-mydata/README.md)에 따른 설계 제안이다. 인증 항목의 구현 상태는 `codex/auth-login` 기준이다. API·DB·모듈 연동의 공통 계약은 팀 리뷰 후 확정한다.

## 1. 공통 계약

| 항목 | 계약 |
| --- | --- |
| 기본 경로 | 우리 서비스 서버의 표기 경로 앞에 `/api/v1`을 붙인다. 기존 헬스 경로는 `GET /api/health`이며 응답은 `200 {"status":"UP"}`이다. 금융모의서버의 마이데이터 조회는 별도 서버 주소의 `/mock/v1` 경로를 사용한다. |
| 인증 | **시연용 로그인 구현 완료 (`codex/auth-login`).** 로그인 기능(`auth.enabled=true`)을 켜면 보호된 API는 `Authorization: Bearer <Access Token>`을 사용한다. 서버는 JWT 서명·필수 클레임·만료와 DB 인증 세션(`sid`, `sub` 일치, 미폐기·미만료)을 검증한다. 요청 보호자는 JWT `sub`에서 구하며 가족 소속·기능별 권한·동의·공유 범위를 별도로 확인한다. 로그인 기능이 꺼진 `local` 개발 모드에서만 `X-Demo-Guardian-Id`를 사용한다. |
| 토큰·브라우저 | Access Token은 HS256 JWT로 최대 15분 유효하며 프런트 메모리에 저장한다. Refresh Token은 난수형이며 `child_asset_refresh` HttpOnly 쿠키에 저장한다. 세션은 최초 로그인부터 최대 7일이고 토큰 갱신으로 연장되지 않는다. F14는 공개이며, F01/F12/F13은 Access Token 없이 CSRF 검증을 거친다. F12는 갱신 쿠키를 사용하며 F13은 쿠키로 해당 세션을 찾아 폐기한다. |
| JSON | 성공 `{"data": …}`. 오류 `{"code": "…", "message": "…", "details": {}, "traceId": "…"}`. `details`는 선택이며 비밀값과 원천 금융정보를 포함하지 않는다. `204`는 본문이 없다. |
| 타입 | `*Id`는 UUID 문자열을 기본으로 한다. 원천 식별자는 문자열이다. `*Krw`는 원 단위 정수이며 분석 가용금액·참고 잔여금액은 음수 허용. 날짜 `YYYY-MM-DD`, 월 `YYYY-MM`, 시각 ISO 8601 오프셋 포함. BE3 비율 `0.032`는 3.2%, `achievementRate: 86`은 86%다. |
| 표기 | `?`는 요청 필드 생략 가능 또는 응답의 명시적 선택 필드다. `nullable`은 JSON `null`을 허용한다. 정상 빈 목록은 `[]`이며 조회 장애는 오류다. |
| 중복 요청 | 표에 지정한 쓰기는 `Idempotency-Key: <UUID>` 필수. 같은 호출 주체·리소스·키·요청은 권한 재검증 후 기존 결과를 반환한다. 같은 키와 다른 요청은 `409 IDEMPOTENCY_CONFLICT`. 서로 다른 키의 동시 요청도 상태·버전·유일성으로 검증한다. |
| 민감 자료 | 요약 권한과 원천 거래 상세 조회를 별도로 확인한다. 대시보드·푸시·LLM에는 원천 거래를 넘기지 않는다. 접근 권한은 커밋 직전에도 검증한다. |

| HTTP | 대표 코드와 사용 조건 |
| --- | --- |
| 400 | `INVALID_INPUT` JSON 형식, 필수값, UUID, 범위 오류 |
| 401 / 403 | `UNAUTHENTICATED` 인증 필요, `FORBIDDEN` 가족·기능 권한 없음 또는 허용 범위 상실 |
| 404 | `NOT_FOUND` 권한 범위에서 대상 미존재 |
| 409 | `STALE_CONTEXT`, `REVISION_CONFLICT`, `IDEMPOTENCY_CONFLICT`, `ACTIVE_GOAL_EXISTS`, `APPROVAL_EXPIRED` 상태·버전·중복 충돌 |
| 422 | `PROFILE_INCOMPLETE`, `PLAN_NOT_CONFIRMABLE`, `BUDGET_EXCEEDED`, `REVIEW_INCOMPLETE`, `DATA_CONFLICT` 형식은 유효하나 해당 작업 수행 불가. A05/A09의 계산 가능한 제약 위반은 `200`의 결과 상태와 `violations`로 전달 |
| 503 | `UPSTREAM_UNAVAILABLE` 필수 인가·모듈·저장소 조회 장애. 분석 시작에서 Mock 수집 실패를 정상적으로 판정한 경우에는 §3의 `UNAVAILABLE` 결과 사용 |

BE1 추가 오류 코드 제안: `409 ALREADY_IN_FAMILY/FAMILY_FULL`, `422 INVITATION_INVALID/INVITEE_NOT_ELIGIBLE/UNSUPPORTED_SCOPE/POLICY_VERSION_MISMATCH/SOURCE_NOT_AVAILABLE`. 로그인 실패 제한 및 429 응답은 후속 협의 항목이다. 수집 동의의 비밀번호 재확인을 제거해 `REAUTHENTICATION_FAILED`는 쓰지 않는다. 인증 필터의 401/403도 공통 오류 JSON을 사용한다.

## 2. BE1 인증·가족·동의

시연용 인증 API F01·F02·F12~F14는 로그인 기능을 활성화한 상태에서 제공한다. 성공 본문은 공통 `data` 래퍼를 사용한다.

| ID | Method / URI | 요청 | 성공 응답과 조건 |
| --- | --- | --- | --- |
| F01 | `POST /auth/login` | JSON `email`, `password`, `X-XSRF-TOKEN` 헤더 | `200` 및 `data: {accessToken, tokenType, expiresAt, guardianId}`와 갱신 쿠키 발급. 시드 계정의 BCrypt 해시를 검증한다. 입력 형식 오류는 `400`, 로그인 정보 불일치는 `401` |
| F02 | `GET /me` | `Authorization: Bearer <Access Token>` | `200` 및 `data: {guardianId, displayName, status, families: [{familyId, role, membershipStatus}]}`. 활성·`LEFT` 소속 이력을 반환한다. JWT 또는 세션이 유효하지 않으면 `401` |
| F03 | `POST /families` | 빈 객체 | `201 FamilyDetail`. 생성자를 모임장으로 연결 |
| F04 | `GET /families/{familyId}` | — | `200 FamilyDetail`. 활성 가족 구성 여부 확인 |
| 보호자 관계 등록 | `PUT /families/{familyId}/members/me/relationship` | `relationship: MOTHER\|FATHER` | `200 FamilyDetail`. 활성 구성원 본인의 관계만 저장. 이름 입력 없음 |
| F05 | `POST /families/{familyId}/invitations` | `inviteeEmail` | `201 {invitationId, status, expiresAt, inviteToken}`. OWNER만, 72시간 초대, 토큰 원문 최초 한 번 반환 제안. FE 링크 공유, 메일·푸시 발송 제외 |
| F06 | `POST /family-invitations/accept` | `token` | `200 {invitationId, familyId, membershipStatus}`. 초대 대상·만료 검증. 동의는 별도로 등록 |
| F07 | `DELETE /families/{familyId}/members/me` | — | `204`. OWNER 탈퇴 시 남은 보호자 승계, 마지막 보호자 탈퇴 시 비활성. 탈퇴자의 동의·연결 및 해당 수신자 공유 철회, 이전 가족 접근 차단 |
| F08 | `GET /families/{familyId}/finance-consents/me` | — | `200 {items: ConsentSummary[]}`. 본인 동의 조회 |
| F09 | `POST /families/{familyId}/finance-consents` | `consentType`, `policyVersion`, `scope`, MYDATA_CONNECTION일 때 `renew?` (`password` 없음) | 신규·변경·갱신은 `201 ConsentSummary`, 동일 유효 동의 재요청은 `200 ConsentSummary`. 수집 동의는 동의·연결을 원자적으로 저장 |
| F10 | `POST /families/{familyId}/finance-consents/{consentId}/revoke` | 빈 객체 | `200 ConsentSummary`. 본인 철회(이미 철회·만료된 경우 현재 상태 반환). 관련 원천·분석 결과 접근 판정에 즉시 반영 |
| F11 (신규 제안) | `GET /finance-connections/me` | — | `200 {items: FinanceConnectionSummary[]}`. 본인 Mock 연결 가능 기관만 반환 |
| F12 | `POST /auth/refresh` | `child_asset_refresh` 쿠키, `X-XSRF-TOKEN` 헤더 | `200` 및 F01과 같은 응답 필드, 새 갱신 쿠키 발급. 유효하지 않은 갱신 요청은 `401` 및 갱신 쿠키 만료. 세션이 유효한 상태에서 이미 사용한 미만료 토큰을 다시 보내면 해당 세션도 폐기한다. |
| F13 | `POST /auth/logout` | `X-XSRF-TOKEN` 헤더, `child_asset_refresh` 쿠키(있으면 전송) | `204` 및 갱신 쿠키 만료. 확인된 세션을 폐기하고 해당 세션의 기존 JWT는 이후 보호 API에서 `401`. 쿠키가 없거나 대상이 없더라도 `204`, 저장소 장애는 `503` |
| F14 | `GET /auth/csrf` | 공개 요청 | `200` 및 `data: {headerName, token}`. 프런트는 `XSRF-TOKEN` 쿠키 값을 `X-XSRF-TOKEN` 헤더로 보낸다. |

- `FamilyDetail` → `familyId`, `myRole`, `members[{guardianId, displayName, role, membershipStatus}]`, `pendingInvitation?`(nullable, OWNER만; 원문 토큰 미포함) 제안. 역할 `OWNER`, `INVITED_GUARDIAN`, 활성 보호자 최대 2명, 사용자당 활성 가족 1개.
- `ConsentSummary` → `consentId`, `consentType`, `policyVersion`, `scope`, `status`, `grantedAt`, `expiresAt`(nullable), `revokedAt`(nullable). 유형 `MYDATA_CONNECTION`, `ANALYSIS`, `FAMILY_SHARE`; 유효 상태 `ACTIVE`, `EXPIRED`, `REVOKED`.
- `FinanceConnectionSummary` → `connectionId`, `institutionCode`, `institutionName`, `sector`, `status`, `expiresAt`(nullable), `dataTypes[]`. 상태 `AVAILABLE`, `CONNECTED`, `DISCONNECTED`, 응답 전용 `EXPIRED`. `subjectKey`는 FE에 노출하지 않는다.
- 수집 동의 `scope={"sources":[{"institutionCode":"MOCK_BANK","sector":"BANK","dataTypes":["BANK_TRANSACTION"]}]}` 예시. 은행은 계좌 목록·입출금, 카드는 목록·청구서·청구 상세(`MOCK_CARD`, `CARD`, `CARD_STATEMENT`). 별도 대출·보험·증권·연금 API는 현재 없음. MVP 기관·업권·자료 유형 단위 동의; 개별 계좌·카드 제한 미지원 요청은 거부하고 전체로 확대하지 않는다.
- 분석 동의 `scope={}`. 공유 동의 `scope={"level":"SUMMARY","recipientGuardianId":"uuid"}` 또는 `DETAIL`. 수신자는 현재 같은 가족의 상대 보호자. 상대 교체·탈퇴·재합류 시 기존 공유권 자동 승계 금지. 수집·분석·공유는 독립 판정.
- MYDATA_CONNECTION은 화면의 모의 전송요구 확인으로 처리하며, 수집 동의 단계에서 보호자 비밀번호를 재확인하지 않는다. 수집 동의 기본 만료 1년(프로젝트 정책), 분석·공유는 철회 전까지. 유효 범위의 월별 조회마다 다시 확인하지 않는다. JWT·Refresh Token·초대 토큰 원문은 정해진 발급 응답 또는 Cookie 외에는 노출하지 않으며 로그·DB·동의 증적에 저장하지 않는다.
- BE1 내부 공개 계약은 §7 및 [finance-access-api.md](features/family-and-mydata/finance-access-api.md)를 따른다. 수집 전에 현재 권한 판정, 확정에는 가족 잠금과 현재 권한·버전 재검증. 권한 조회 장애는 동의 없음과 구별한다.
- 상세: [auth.md](features/family-and-mydata/auth.md), [family.md](features/family-and-mydata/family.md), [consent.md](features/family-and-mydata/consent.md). F11, F05/F09 추가 필드 및 상태코드는 공통 계약 검토 대상이다. F01/F12/F13의 CSRF 검증 실패는 `403 FORBIDDEN`이다. 인증 응답은 `Cache-Control: no-store`. Access Token 클레임 `sub`, `iss`, `aud`, `sid`, `iat`, `exp`. 로그아웃 이후 해당 세션의 기존 JWT도 다음 요청에서 거부한다.

## 3. BE2 재무 분석

### 3.1 서비스 HTTP

분석 결과와 거래별 최종 포함·제외 내역은 모임장이 최종 확정하는 H05에서만 DB에 함께 저장한다. H01~H04는 확정 전 검토를 처리한다. 검토 상태는 서버의 임시 상태로 취급하며 `finance_analyses` 및 `finance_analysis_decisions`에 작성 중 행을 만들지 않는다. 임시 상태가 만료되면 분석을 다시 시작한다. 수집 실행·월별 품질 등 원천 수집 기록은 별도다.

| ID | Method / URI | 요청 | 성공 응답과 조건 |
| --- | --- | --- | --- |
| H01 | `POST /families/{familyId}/finance-analyses` | 빈 객체, `Idempotency-Key` | `201 AnalysisDraft` 또는 `200 AnalysisUnavailable`. 유효 동의·허용 범위를 확인하고 Mock 데이터를 조회해 임시 검토안 생성. 분석 결과는 DB 저장 전. 동의 없음은 HTTP 수집 0회 |
| H02 | `GET /families/{familyId}/finance-analyses/{analysisId}` | — | `200 AnalysisDraft` 또는 `200 ConfirmedAnalysis`. 임시 검토안과 DB 확정본은 `status`로 구분. 만료된 검토안은 재시작 안내. 현재 권한 범위의 데이터 제공 |
| H03 | `GET /families/{familyId}/finance-analyses/{analysisId}/review-groups/{groupId}/transactions` | `cursor?`, `limit?` | `200 {items: ReviewTransaction[], nextCursor}`. 임시 검토안의 그룹 식별 및 원천 상세 권한 검증 |
| H04 | `POST /families/{familyId}/finance-analyses/{analysisId}/internal-transfers/{transferId}/release` | `expectedDraftVersion` | `200 AnalysisDraft`. 입출금 양쪽을 복원해 재분류하고 이전 선택을 초기화. 임시 검토안의 `draftVersion` 증가 |
| H05 | `POST /families/{familyId}/finance-analyses/{analysisId}/confirm` | `expectedDraftVersion`, `decisions[]`, `excludeRemainingReviewRequired?`, `Idempotency-Key` | `200 ConfirmedAnalysis`. 현재 동의·공유·확정 권한, 입력 버전, 거래 충돌과 선택 유효성을 재검증한 뒤 분석 결과와 최종 선택을 한 트랜잭션에서 DB에 저장 |
| H06 | `GET /families/{familyId}/finance-analyses/latest-confirmed` | — | `200 {availability: "AVAILABLE", analysis: ConfirmedAnalysis}` 또는 `200 {availability: "NO_ACCESSIBLE_CONFIRMED", analysis: null, nextAction}`. 권한 조회 실패는 `503` |

| DTO | 필드와 제약 |
| --- | --- |
| `AnalysisDraft` | `analysisId`, `familyId`, `status=DRAFT`, `availabilityCode=NORMAL/LIMITED`, `analysisMonths[]`, `scopeSummary`, `draftVersion`, `reviewGroups[]`, `warnings[]`, `preview`. `scopeSummary`는 참여 보호자 수와 일부 범위 안내를 반환하고 사용 권한 밖 원천 식별자는 숨긴다. `analysisId`는 확정 전 임시 검토를 식별한다. |

`preview.autoIncomeTotalKrw`와 `preview.autoFixedExpenseTotalKrw`는 현재 요청자가 요약을 볼 수 있는 범위에서 자동 포함된 금액의 분석 기간 합계다. 화면은 직접 선택할 수 있는 항목의 증감액을 반영한 뒤 분석 개월 수로 나눠 예상금액을 표시한다. `preview.summaryOnly`는 현재 요청자에게 상세 없이 요약만 공유한 수집 범위가 있는지 나타낸다. 이 경우에도 해당 거래의 건별·그룹별 금액과 상세에는 기존 상세 공유 권한을 적용한다.
| `AnalysisUnavailable` | `availabilityCode=UNAVAILABLE`, `reasonCode=NO_CONSENT/INSUFFICIENT_PERIOD/FETCH_FAILED/INCOMPLETE_DATA`, `analysisMonths[]`, `latestAccessibleAnalysisId`(nullable), `nextAction`. 실패한 신규 수집의 분석 확정 ID는 발급하지 않는다. |
| `ReviewGroup` | `groupId`, `category=INCOME/FIXED_EXPENSE`, `label`, `classification=INCLUDED/EXCLUDED/REVIEW_REQUIRED`, `decisionMode=INCLUDE_OR_EXCLUDE/EXCLUDE_ONLY/LOCKED/RELEASE_TRANSFER`, `reasonCodes[]`, `itemCount`, `totalKrw`, `transferId?`. |
| `ReviewTransaction` | `itemId`, `sourceType=BANK/CARD`, `attributionMonth`, `transactionDate`(nullable), `label`(nullable), `amountKrw`(nullable), `reasonCodes[]`. 상세 권한 범위에서만 반환. |
| `decisions[]` | `{groupId, action: "INCLUDE" 또는 "EXCLUDE"}`. 서버가 만든 그룹 ID만 사용. `excludeRemainingReviewRequired`는 명시적 일괄 제외이며 충돌에는 적용하지 않는다. |
| `ConfirmedAnalysis` | `analysisId`, `familyId`, `status=CONFIRMED`, `availabilityCode`, `analysisMonths[]`, `scopeSummary`, `monthlyAvgIncomeKrw`, `monthlyAvgFixedExpenseKrw`, `monthlyAvailableKrw`, `confirmedAt`, `comparison`(nullable). 비교 가능할 때 `{previousAnalysisId, monthlyAvgIncomeDeltaKrw, monthlyAvgFixedExpenseDeltaKrw, monthlyAvailableDeltaKrw}`. |

판정은 진행월을 제외한 최근 3개월의 공통 완료월을 사용한다. 3개월은 `NORMAL`, 2개월은 비연속이어도 `LIMITED`, 1개월 이하나 필수 조회·페이지 오류는 `UNAVAILABLE`이다. 정상 0건은 완료월에 포함하고 카드 미보유와 카드 목록 조회 실패를 구분한다. 은행은 거래월, 카드는 청구월을 사용한다. 원천 중복·내부이체·은행 카드대금 이중 집계를 제거하고, 할부는 당월 청구액을 사용한다. 반영된 취소액은 재차 차감하지 않는다. 최종 포함된 월평균 소득과 고정지출을 각각 원 단위 `HALF_UP` 한 뒤 차감한다. 0원·음수도 확정 가능하다. 신규 분석 실패 시 현재 접근 가능한 기존 확정본을 재사용한다.

```json
{
  "expectedDraftVersion": 2,
  "decisions": [{"groupId": "c53be074-3385-469e-8bc8-7d843d08ad00", "action": "EXCLUDE"}],
  "excludeRemainingReviewRequired": false
}
```

### 3.2 BE2 → 독립 Mock MyData HTTP 제안

호출자는 우리 서비스 서버의 BE2이며 제공자는 금융모의서버다. 이번 구현에서 금융모의서버가 제공하는 기능은 아래 은행·카드 조회다. 모의 상품 가입·자동이체는 후속 범위다. [서버 구성](architecture.md#서비스-구성)

모든 경로에서 `subjectKey`와 `institutionCode`를 요청 범위에 맞게 지정한다. 동의가 일부 계좌·카드로 제한되면 목록 요청도 허용 키로 제한한다. 목록·거래 API는 `cursor?`를 사용하며 기간 조회에는 `from`, `to`를 전달한다. 응답은 `{items, nextCursor, coverage?}`이며 `nextCursor: null`로 종료한다. 기간 조회의 `coverage`는 실제 제공 가능 월과 확보 범위 밖의 월을 구분한다. 구체적인 목록 필터·오류 응답 계약은 Mock 운영 담당과 확정한다.

| Method / URI 후보 | 응답 주요 필드 |
| --- | --- |
| `GET /mock/v1/bank/accounts` | `accountKey`, `currencyCode` |
| `GET /mock/v1/bank/accounts/{accountKey}/transactions` | `sourceRowKey`, `transactionNumber?`, `transactionDate`, `transactionAt?`, `direction`, `originalTypeCode`, `method?`, `currencyCode`, `amountKrw?`, `balanceAfterKrw?`, `memo?`, `counterpartyAccountKey?`, `originalTransactionKey?`, `cardBillingHint?` |
| `GET /mock/v1/cards` | `cardKey`. 정상 완료의 `items: []`는 카드 미보유 |
| `GET /mock/v1/cards/{cardKey}/statements` | `statementKey`, `billingMonth`, `billedTotalKrw?`, `paymentAccountHint?` |
| `GET /mock/v1/cards/{cardKey}/statements/{statementKey}/items` | `itemKey`, `approvalKey?`, `originalItemKey?`, `merchantName?`, `usedOn?`, `currencyCode`, `purchaseAmountKrw?`, `billedAmountKrw?`, `installmentNo?`, `installmentCount?`, `adjustmentType?`, `adjustmentIncludedInAmount?` |

목업 응답의 필수 원화 금액이 없어서 분석 대상 행이 빠지면 불완전 수집이다. BE2는 `runId`, 자료 식별키, 요청/실제 기간, 월별 상태, 원천 건수, 페이지 완료·실패 사유를 관리한다. 원천 키 재사용의 범위와 동일 키의 정정·충돌 규칙은 Mock 계약과 DB 제약에서 함께 확정한다.

## 4. BE2 자녀·목표·최초 저장·대시보드

BE2는 자녀·목표의 입력값과 설정 월 예산을 추천에 제공한다. BE3가 성향·선호를 수집하고 상품을 추천한다. 최초 작성 중에는 자녀·목표를 공식 등록하지 않는다. 현재 모임장의 확인 후 자녀·목표·확정 계획을 함께 저장한다. BE2가 발급한 `compositionRef`를 BE3 `draft_key`로 쓰고 `draftVersion`으로 변경 여부를 확인한다.

| ID | Method / URI | 요청 | 성공 응답과 조건 |
| --- | --- | --- | --- |
| G01 | `GET /families/{familyId}/children` | — | `200 {items: ChildSummary[]}`. 등록된 자녀만 반환 |
| G02 | `POST /families/{familyId}/initial-plans` | `existingChildId` 또는 `child:{displayName,birthDate}`, `goal:{goalName,targetAmountKrw,durationMonths,monthlyBudgetKrw}`, `Idempotency-Key` | `201 InitialPlanDraft`. 모임장과 접근 가능한 최신 확정 분석 검증. 등록 전 작성 맥락을 준비하는 API 제안 |
| G03 | `GET /families/{familyId}/initial-plans/{compositionRef}` | — | `200 InitialPlanDraft`. 성향 입력 후 같은 작성 맥락으로 복귀 가능, 허용된 보호자가 확인안 조회 |
| G04 | `PATCH /families/{familyId}/initial-plans/{compositionRef}` | `expectedDraftVersion`, 변경할 `child?`, `goal?` | `200 InitialPlanDraft`. 모임장만 편집. 변경된 안의 이전 추천·미리보기·확인 무효화 |
| G05 | `POST /families/{familyId}/initial-plans/{compositionRef}/confirmations` | `simulationId`, `expectedDraftVersion`, `Idempotency-Key` | `201 {approvalStatus:"APPLIED", childId, goalId, planId, revision}`. 현재 모임장만 요청할 수 있으며, 해당 모임장의 확인으로 최초 계획을 원자적으로 저장한다. 동일 요청 재호출은 같은 확정 결과를 반환한다. |
| G06 | `GET /children/{childId}/goals/active` | — | `200 {goal: GoalSummary 또는 null}`. 기존 자녀의 활성 목표 조회 |
| G07 | `DELETE /goals/{goalId}` | — | `204`. 삭제 권한과 최신 접근 가능 분석 확인 후 `INACTIVE` 전환. 대시보드·변경 대상에서 제외 |
| D01 | `GET /families/{familyId}/dashboard` | — | `200 {financeSummary, householdMonthlyContributionKrw, remainingKrw, overBudget, children: ChildPlanCard[], activeReviewEvent}`. 마지막 필드는 이벤트가 없으면 `null` |
| D02 | `GET /families/{familyId}/dashboard/children/{childId}` | — | `200 ChildPlanDetail`. 자녀 소속·활성 목표·계획 버전 검증 |

- `InitialPlanDraft` → `compositionRef`(작성·확인 대상의 참조값 제안), `draftVersion`, `status`, `child`, `goal`, `targetDate`, `confirmedAnalysisId`, `approvalStatus`, `expiresAt`(nullable). 공개·확정 계획에는 최종 트랜잭션 성공 후 반영한다.
- `GoalSummary` → `goalId`, `childId`, `goalName`, `targetAmountKrw`, `targetDate`, `monthlyBudgetKrw`, `status`. 목표명 1~30자, 목표금액 1만~10억 원, 기간 정수 1~360개월, 설정 월 예산 1만~1억 원. 서버가 시작일·말일 규칙으로 예정일을 결정한다.
- G02·G04는 최신 가구 잔여액을 월 예산 상한으로 검증한다. 초과 시 `422 BUDGET_EXCEEDED`와 `details.remainingKrw`를 반환한다. 기존 초안 조회는 계속 가능하다.
- `ChildSummary` → `childId`, `displayName`, `birthDate`. `ChildPlanCard` → `childId`, `displayName`, `goal`(nullable), `planId`(nullable), `revision`(nullable), `confirmedMonthlyContributionKrw`(nullable), `forecast`(nullable).
- `ChildPlanDetail` → 카드 공통 필드 및 `items[]`의 `productId`, `productName`, `assetClass`, `providerName`, `monthlyAmountKrw`, `allocationPercent`, `termMonths?`, `description?`, `preferentialTerms?`. 목표 없는 자녀는 정상 미설정으로 응답한다.
- `forecast` → `targetAmountKrw`, `targetDate`, `expectedAmountKrw`(nullable), `shortfallKrw`(nullable), `achievementStatus=EXPECTED_TO_MEET/EXPECTED_SHORTFALL/UNAVAILABLE`. A07의 같은 확정 버전 BASE 전망을 사용한다. 부족액 0은 달성 예상이며 계산 불가는 `null`로 전달한다.

최초 구성은 현재 모임장이 작성하고 한 번 확인하면 확정한다. 작성안 변경 시 해당 버전으로 새 미리보기를 만든다. G05는 승인 대기 상태와 승인 만료 시각을 사용하지 않는다. 확정 월 납입액은 현재 확정 버전의 상품별 월 납입 합계로 계산하고 목표당 한 번만 가구 합계에 더한다. 참고 잔여금액은 월 가용금액에서 이 합계를 뺀 값이다. 필수 조회 장애 또는 활성 목표의 계획 누락·버전 불일치는 요청 오류다. 자녀가 없는 정상 응답은 빈 목록·합계 0원이다.

D01의 자녀 계획 예시에서 설정 월 예산과 확정 월 납입액은 각각 100만 원과 94만 원이다.

```json
{
  "childId": "5881605d-3154-4a77-aaa5-50992dd06817",
  "displayName": "샘플 자녀",
  "goal": {
    "goalId": "906f6916-aac3-4777-a1ab-a4da6f396096",
    "childId": "5881605d-3154-4a77-aaa5-50992dd06817",
    "goalName": "교육비 준비",
    "targetAmountKrw": 3000000,
    "targetDate": "2027-03-01",
    "monthlyBudgetKrw": 1000000,
    "status": "ACTIVE"
  },
  "planId": "8daf7e07-b8ca-4130-8863-e403a702ebad",
  "revision": 1,
  "confirmedMonthlyContributionKrw": 940000,
  "forecast": {
    "targetAmountKrw": 3000000,
    "targetDate": "2027-03-01",
    "expectedAmountKrw": 2920000,
    "shortfallKrw": 80000,
    "achievementStatus": "EXPECTED_SHORTFALL"
  }
}
```

## 5. BE3 상품·추천·시뮬레이션·계획

### 5.1 공통 프로젝트 연계 제안

| ID | Method / URI | 요청 | 성공 응답 |
| --- | --- | --- | --- |
| P01 | `GET /me/investment-profile` | — | `200 {profile: InvestmentProfile 또는 null}` |
| P02 | `PUT /me/investment-profile` | `investmentType`, `preferenceType` | `200 InvestmentProfile`. `profileVersion` 갱신. 최초 설계 복귀는 같은 `planId` 사용 |

`InvestmentProfile` → `investmentType`, `preferenceType`, `profileVersion`, `updatedAt`. 설문 평가 방식과 enum 매핑은 BE3 확정 사항이다.

### 5.2 A01~A13 원본 계약

| ID | Method / URI | 요청 | 성공 `data` 및 동작 |
| --- | --- | --- | --- |
| A01 | `GET /products` | `assetClass?`, `paymentMode?`, `active?`, `page?`(기본 0), `size?`(기본 20, 최대 100) | `200 ProductPage`. 카탈로그 조회 |
| A02 | `GET /products/{productId}` | — | `200 ProductDetail`. 원천·가정·출처 상태 구분 |
| A03 | `POST /goals/{goalId}/recommendations` | `RecommendationRequest` | `200 RecommendationResult`. 유효 추천 TOP 3 이하와 제외·경고·버전·만료 |
| A04 | `GET /recommendations/{runId}` | — | `200 RecommendationResult`. 저장본 조회. 만료 결과도 조회 가능, 적용은 제한 |
| A05 | `POST /goals/{goalId}/simulations` | `SimulationRequest` | `200 SimulationResult`. 같은 후보 내 편집, `VALID/INVALID`, `canConfirm`, `violations` |
| A06 | `POST /goals/{goalId}/plans` | `PlanSaveRequest`, `Idempotency-Key` | `201` 최초 확정 제안, 변경·동일 재요청 `200 PlanDetail`. 최초 `expectedRevision=0`, 변경은 기준 버전 |
| A07 | `GET /goals/{goalId}/plans/current` | — | `200 PlanDetail`. 저장된 현재 버전과 확정 전망. 원본의 미존재 `404`는 제안 |
| A08 | `GET /plans/{planId}/adjustable-items` | `direction?` 기본 `DECREASE` | `200 AdjustableItemsResult`. 기존 상품의 감액 범위·제약 |
| A09 | `POST /plans/{planId}/adjustments/preview` | `AdjustmentPreviewRequest` | `200 AdjustmentPreviewResult`. 같은 목표일 기준 전후 비교. 상태·감액 부족분·검증 근거 반환 |
| A10 · P2 | `POST /plans/{planId}/items/{itemId}/enrollments` | `EnrollmentRequest`, `Idempotency-Key` | `BankingOperationResult`. 모의 가입, 결과 미확정 `202` 제안 |
| A11 · P2 | `POST /holdings/{holdingId}/autopay` | `AutopayRequest`, `Idempotency-Key` | `BankingOperationResult`. 모의 자동이체 설정, 결과 미확정 `202` 제안 |
| A12 · P2 | `GET /holdings/{holdingId}` | — | `200 HoldingDetail`. 모의 계약·납입·원장 상태 |
| A13 · P2 | `GET /banking-operations/{operationId}` | — | `200 BankingOperationResult`. 모의 요청 상태 조회 |

| 요청 DTO | 필드 |
| --- | --- |
| `RecommendationRequest` | `monthlyBudgetKrw` 양수, `savingsMode?` (`FIXED/FLEXIBLE`, 기본 `FLEXIBLE`), `savingsTermMonths?`(기본 12), `mode?`(기본 `DEMO`) |
| `SimulationRequest` | `runId`, `sourceCandidateId`, `monthlyBudgetKrw`, `items[1..5]`, `clientRevision?`, `mode?`. 행마다 `productId`, `optionCode`, `monthlyAmountKrw`, `paymentMonths`, `selected?`(기본 `true`). 선택 행은 양수이며 선택한 후보에 저장된 상품·옵션만 사용 |
| `PlanSaveRequest` | `simulationId`, `expectedRevision`. 서버가 유효 시뮬레이션과 승인, 정책·상품·성향·목표 및 계획 버전을 검증 |
| `AdjustmentPreviewRequest` | `newMonthlyBudgetKrw` 0 이상, `optionType=DECREASE`, `allowSuspend?`(기본 `false`), `items?`의 `{planItemId,newMonthlyAmountKrw}`. 미지정 항목 유지 |
| `EnrollmentRequest` / `AutopayRequest` | 각각 `{confirmed:true,ownerGuardianId}`, `{sourceAccountRef,paymentDay,amountKrw}`. 납입일 1~28은 원본 제안 |

| 응답 DTO | 연동에서 사용할 주요 필드 |
| --- | --- |
| `ProductPage`, `ProductDetail` | 페이지 `items`, `page`, `size`, `totalElements`. 상세 `summary`, `terms`, `fieldProvenance`, `demoOverrides`, `sourceAttributes`, `sourceAttributeStatus`, `effectiveTerms`, `sourceVerified`. 원천 미확인은 `null`과 상태로 표시 |
| `RecommendationResult` | `runId`, `goalId`, `status=COMPLETE/PARTIAL/NO_ELIGIBLE_PRODUCTS/BLOCKED`, `topPortfolios[]`의 `candidateId`·구성·예상액·부족액, `allocation`, `warnings[]`, `policyVersion`, `catalogVersion`, `profileVersion`, `expiresAt`, `expired` |
| `SimulationResult` | `simulationId`, `status`, `canConfirm`, `allocatedKrw`, `validAllocatedKrw`, `unallocatedKrw`, `overBudgetKrw`, `draftRows[]`, `items[]`, `previewExpectedAmountKrw`, `expectedAmountKrw`(nullable), `shortfallKrw`(nullable), `scenarios`, `violations[]`, `expiresAt`, `clientRevision?`. `INVALID`일 때 유효 부분 미리보기와 확정값 구분 |
| `PlanDetail` | `planId`, `goalId`, `revision`, `monthlyBudgetKrw`, `allocatedKrw`, `unallocatedKrw`, `targetDate`, `targetAmountKrw`, `expectedAmountKrw`, `shortfallKrw`, `scenarios`, `items[]`의 `planItemId`, `itemStatus`, `forecast` 및 `savedAt`. BE2 연동의 전망 null 규칙은 §8 참조 |
| `AdjustableItemsResult` | `planId`, `revision`, `direction`, `items[]`의 `planItemId`, `currentMonthlyKrw`, `minMonthlyKrw?`, `maxMonthlyKrw?`, `changeable`, `suspendable`, `reasonCode?` |
| `AdjustmentPreviewResult` | `basePlanId`, `baseRevision`, `status=VALID/INVALID/INSUFFICIENT_ADJUSTABLE_CAPACITY`, `requiredCutKrw`, `remainingCutKrw`, 전후 월 납입액·예상액·목표일 부족액, `changes[]`, `simulationId`(nullable), `canConfirm`, `violations[]`, `explanationEvidence` |
| `BankingOperationResult`, `HoldingDetail` · P2 | 처리 결과 `operationId`, `holdingId`, `operationType`, `status=PENDING/SUCCEEDED/FAILED/UNKNOWN`, 모의 계좌·자동이체 참조, `errorCode`, `updatedAt`. 가입 현황은 상품·계약, 자동이체, 실제 모의 원장 및 납입 목록을 구분 |

BE3 DTO의 필드·타입·필수성은 [부록 A](#부록-a-be3-원본-dto-필드-사전)를 사용한다. A08·A09는 BE3 PDF의 P1이고, 공통 시연에서는 BE4 감액 경로의 선행 계약이다. A10~A13은 우리 서비스 서버의 P2 모의 상품 실행 연동 계약이다. 이를 지원할 금융모의서버의 상품 실행 API는 후속 설계에서 정의한다.

F08 시연 구현에서 A03의 `savingsMode`와 `savingsTermMonths`는 적금 옵션에 적용한다. 추천 결과의
`allocation`과 후보의 `items[].assetClass`에는 v5.2의 `INSURANCE`가 포함될 수 있다. A03 요청 예산은 저장된 목표 예산과
같아야 하며, 불일치하면 `409 STALE_CONTEXT`를 반환한다. 저장된 예산이 최신 가구 잔여액을 넘으면
`422 BUDGET_EXCEEDED` 및 `details.remainingKrw`를 반환한다. 보험의 납입 여력과 추가 의무액은 별도로 검증한다. 추천 결과는 24시간
동안 유효하다. 만료 후에도 A04 조회가 가능하며 `expired=true`와 후보의 `canApply=false`를 반환한다.

A05는 모임장 편집 권한이 있는 보호자가 후보 1개의 상품을 최대 5개까지 변경할 수 있다. A05의
`allocation`과 `items[].assetClass`도 보험을 포함한다. 계산에 사용하는 월예산과 미리보기 만료 시각은
A03 실행을 기준으로 한다. 유효한 행만 `items`에 포함하고, 편집안 전체가 무효이면 확정 예상액 대신
`previewExpectedAmountKrw`로 유효 행의 전망을 제공한다.

## 6. BE4 이벤트·감액·확인·이력

| ID | Method / URI | 요청 | 성공 응답과 조건 |
| --- | --- | --- | --- |
| R01 | `PUT /me/notification-devices/{deviceId}` | `pushToken`, `platform` | `200 {deviceId, registeredAt}`. 토큰은 응답에 포함하지 않음 |
| R02 | `DELETE /me/notification-devices/{deviceId}` | — | `204`. 본인 단말 비활성화 |
| R03 | `GET /review-events/{eventId}` | `childId?` | `200 ReviewEventDetail`. 자녀 미지정 시 가족 안내, 지정 시 선택 자녀의 현재 검토 포함. `availabilityTrend`에 최초 기준 가용액과 감지 기간의 월별 확정값 반환. 계산 작업을 생성하지 않음 |
| R04 | `POST /review-events/{eventId}/calculate` | `childId`, `revisedMonthlyBudgetKrw` (필수. 부모가 입력한 변경 후 월 납입 총액. 0 이상이고 현재 월 납입 합계보다 작은 원 단위 정수) | `202 {reviewId,childId,planId,baseRevisionNo,proposalStatus:"PREPARING"}`. 열린 하락 이벤트와 대상 자녀·기준 버전 검증. 같은 입력 금액으로 이미 완료된 동일 검토는 `200`으로 재사용하는 안을 제안 |
| R05 | `POST /review-events/{eventId}/reviews/{reviewId}/options/preview` | `baseRevisionNo`, `items[{planItemId,newMonthlyAmountKrw}]` | `200 {optionId, comparison, canConfirm}`. 보호자가 편집한 감액안의 A09 재검증 경로 제안 |
| R06 | `POST /review-events/{eventId}/apply` | `optionId`, `Idempotency-Key` | `200 {approvalStatus:"APPLIED",planId,revisionNo,changeId}`. 모임장의 한 번의 확정으로 계획·이력·이벤트 종료를 함께 커밋 |
| R07 | `POST /review-events/{eventId}/keep` | 빈 객체, `Idempotency-Key` | `200 {eventId,status:"KEPT"}`. 적용과 직렬화, 종료 후 늦은 계산 발행 차단 |
| R08 | `GET /goals/{goalId}/plan-changes` | `limit?`, `cursor?` | `200 {items: PlanChange[], nextCursor}`. 커밋된 변경만 최신순, 같은 시각은 변경 ID로 순서 고정 |

- `ReviewEventDetail` → `eventId`, `familyId`, `direction=INCREASE/DECREASE`, `status`, `streakStartMonth`, `detectedMonth`, `summary`, `review`(nullable). `review`는 `reviewId`, `childId`, `planId`, `baseRevisionNo`, `proposalStatus=PREPARING/READY/NO_OPTIONS/FAILED`, `options[]`, `approvalStatus?`, `expiresAt?`를 포함한다.
- `options[]` → `optionId`, `canConfirm`, `comparison`의 `targetDate`, `beforeMonthlyKrw`, `afterMonthlyKrw`, `remainingCutKrw`, `beforeExpectedAmountKrw`(nullable), `afterExpectedAmountKrw`(nullable), `beforeShortfallKrw`(nullable), `afterShortfallKrw`(nullable), `changes[]`, `violations[]`, `explanation?`. 금액과 제약은 A09 검증값을 사용한다.
- `PlanChange` → `changeId`, `eventId`, `childId`, `goalId`, `planId`, `baseRevisionNo`, `revisionNo`, `beforeMonthlyKrw`, `afterMonthlyKrw`, `items[{planItemId,beforeMonthlyKrw,afterMonthlyKrw}]`, `appliedAt`.
- 감지 단위는 가족이다. 최초 기준과 같은 범위에서 연속된 각 완료월의 차이가 모두 +50,000원 이상이거나 모두 -50,000원 이하면 이벤트를 생성한다. 누락·범위 불일치는 보류한다. 홈 카드와 푸시는 동일 `eventId`를 사용한다.
- 승인 대상은 같은 `optionId`와 기준 계획 버전이다. 첫 유효 승인부터 72시간, 서로 다른 두 보호자 또는 확인된 단독 보호자 규칙을 적용한다. `remainingCutKrw`와 목표일 `shortfallKrw`는 서로 다른 값이다. 목표일 부족만으로 승인 가능한 감액안을 차단하지 않는다. 적용 성공 후 D01·D02를 다시 조회한다.

## 7. 서버 내부 연동

| 제공자 → 소비자 | 계약 |
| --- | --- |
| BE1 → BE2·BE3·BE4 | `FamilyAccessApi`로 현재 가족 소속·기능 권한·활성 승인 대상을 확인. `FinanceAccessApi.getFinanceAccess(actorId, familyId)`로 보호자별 유효 동의·허용 원천·공유 수준·가족 단위 `accessVersion` 제공. 확정은 호출자 트랜잭션에서 `getFinanceAccessForUpdate`로 가족 행 잠금 후 현재 권한 재검증. |
| BE2 → BE3 | 최초 추천에는 가족·요청 보호자, 사용이 허용된 자녀 정보, 목표금액·목표일·설정 월 예산, 접근 가능한 확정 분석 ID·범위를 전달한다. 확정된 `goalId`·`planId`는 최초 추천의 필수 입력에 포함하지 않는다. 이미 저장된 계획을 조회·변경할 때는 해당 `goalId`·`planId`를 사용한다. |
| BE2 → BE4 | 가족·범위·조회 구간 기준 최초 확정 분석 ID, 기준월·월 가용금액, 월별 `{month, scopeKey, calculationVersion, availableKrw, status, confirmedAt}`. 완료·미완료·누락 및 보정 반영을 구분 |
| BE3 → BE2·BE4 | A07 현재 확정 계획 스냅샷. BE4는 A08 조건 조회와 A09 감액 비교를 사용. 기준 `planId`·버전이 바뀌면 이전 비교 무효 |
| BE2/BE4 → BE3 | 최초 G05의 유효한 모임장 확인 또는 변경 R06의 모임장 확정에서 BE3 확정 기능을 호출. 자녀·목표·계획 또는 계획·이력·이벤트 종료를 호출자의 공통 DB 트랜잭션으로 커밋 |
| BE4 → BE2 | 가족·권한 기준 활성 이벤트 요약을 D01에 제공. 호출 실패와 활성 이벤트 없음은 구분 |

BE1은 DB-05 연결 및 동의·권한을 관리하고, BE2는 독립 Mock HTTP 조회·원천 검증·정규화·저장 및 분석을 담당한다. BE2가 사용하는 `AllowedSource`는 `connectionId`, `institutionCode`, `sector`, `subjectKey`, `dataTypes`, `accountKeys`, `cardKeys`를 포함한다. 키 집합에는 연결의 Mock 계좌·카드 키(DB-05 `resource_keys`)를 명시적으로 담는다. 빈 집합은 허용 키 없음이며 BE2는 범위 밖으로 처리한다(DEC-BE1-003). `subjectKey`는 Mock 내부 식별값이고 인증수단이 아니다. BE3/BE4에는 필요한 권한 결과만 제공한다.

`collectable`은 MYDATA_CONNECTION과 ANALYSIS가 모두 유효하고 허용된 미만료 연결이 1건 이상일 때만 true다. 공유 수준 `SELF/DETAIL/SUMMARY/NONE`은 별개이며 비공유 상대가 합산에서 역산되지 않도록 결과 사용 범위도 검증한다. `accessVersion`은 요청자와 무관하게 가족 구성·역할·유효 동의·연결·범위를 정규화해 계산한다. H05/G05/R06 확정에서 세션, 기능 권한, 실제 사용 범위, 접근 버전, 승인 대상과 draft/plan 버전을 확인한다. 가족 잠금 중 외부 HTTP/LLM 호출 금지; 만료는 최신 시각 재확인. 상세 Java 계약은 [BE1 공개 인터페이스](features/family-and-mydata/finance-access-api.md) 참조.

## 8. 팀 확정이 필요한 계약

| 쟁점 | 초안 기준과 결정할 내용 | 담당 |
| --- | --- | --- |
| 최초 추천·확정 식별자 | BE2가 발급한 `compositionRef`를 BE3 `draft_key`로 사용한다. 작성안 전용 추천·미리보기 요청은 `expectedDraftVersion`을 받는다. 공식 목표와 계획 번호는 최종 저장 성공 응답에서 반환한다. | BE2·BE3·FE2 |
| A06/A07 권한과 소유 경계 | PDF는 소유 협의 상태다. 최신 공통 요구사항과 BE2는 BE3 확정/조회 계약을 재사용한다. A06을 FE에 노출할지와 무관하게 G05의 모임장 확인과 R06의 모임장 확정을 우회할 수 없도록 호출 권한과 트랜잭션 경계를 확정한다. | BE2·BE3·BE4 |
| A07 전망·버전 필드 | PDF `PlanDetail.expectedAmountKrw`는 필수, `shortfallKrw`는 선택이다. 공통 요구사항과 대시보드는 부족액 필수 키와 계산 불가 `null`을 요구한다. 통합 계약에서 nullable 범위, `revision`과 BE4 `revisionNo` 매핑, 확정 월 납입 합계와 상품 설명·우대조건 필드를 확인한다. | BE2·BE3·FE2 |
| 예산과 감액 제약 | G02·G04·A03의 설정 예산 상한은 최신 월 가용금액에서 대상 목표 외의 확정 월 납입액을 차감한 금액이다. A05는 원본 추천의 설정 예산으로 배분을 검증한다. 최종 확정의 계약 의무액 집계와 A09 전액 중단 허용은 후속 합의다. | BE2·BE3·BE4 |
| 인증·FE 계약 | F05/F09 추가 필드, 배포 환경의 동일 Origin HTTPS 설정, 프런트 다중 탭 갱신 경합, 로그인 실패 제한과 429 응답 정책. | BE1·FE·인프라 |
| 동의·수집 계약 | BE1은 DB-05 연결·동의·권한 제공, BE2는 DB-07~13 수집 실행·품질·원천 저장과 Mock HTTP 호출을 맡는 설계 기준. `subjectKey` 시드 매핑, DTO·기관 단위 scope, Mock 서버 인증/운영·수집 시작/재시도, FK/Flyway 및 원천 보존 정책을 협의한다. | BE1·BE2·DB·인프라 |
| 확정 권한·경합 | 공유 수신자·합산 결과 열람, 초대 보호자의 분석 확정 권한, accessVersion 저장 위치(검토 상태·승인 회차) 및 가족 행 잠금·확정 직전 세션 재검증, 로그아웃-확정의 엄격한 직렬화 필요 여부. | BE1·BE2·BE4 |
| BE4 R04 기존 명세 정합성 | 최신 결정 기록 DEC-BE4-001에는 `childId`와 `revisedMonthlyBudgetKrw`를 함께 전달한다고 되어 있으나 §6 R04 원본 표에는 `childId`만 기재되어 있다. 이번 BE1 변경에서는 BE4 표를 그대로 유지하며, BE4·FE2가 후속 반영한다. | BE4·FE2 |
| 재무 검토 임시 상태와 월별 확정 | 재무 분석 결과와 최종 선택은 H05에서만 DB에 저장한다. 확정 전 검토의 임시 상태 저장 방식·만료·재시작, H01 비동기 전환 필요 여부, BE4 후속 월 검토·보정·누락 조회 및 멱등키 수명·오류 계약을 확정한다. | BE2·BE4·FE1 |

## 9. 핵심 연동 검수

| 흐름 | 검수 결과 |
| --- | --- |
| A/B 로그인·갱신·로그아웃 | 두 노드에서 같은 인증 세션 검증. Rotation 및 이전 토큰 재사용 폐기 커밋, 로그아웃 후 기존 JWT 401, CSRF 누락 차단, 계정 전환 시 이전 사용자 캐시 미노출 |
| 기관 선택 → 수집 동의 | 범위·약관 검증 실패 시 동의·연결 무변경. 유효 수집·분석 동의 내에서만 조회, 같은 유효 동의 재요청은 버전 불변 |
| 한 보호자만 동의 → 분석 → 다른 보호자 공유 조회 | 동의한 대상만 Mock 조회. 개인 미동의자는 허용된 확정 요약을 사용할 수 있고 상세 권한은 별도 적용 |
| 신규 수집 실패 또는 확정 직전 철회 | 신규 확정 없음. 현재 접근 가능한 기존 확정본을 재사용. 인가 조회 장애와 미동의 구분 |
| 재무 분석 검토 → 최종 확정 | H01~H04에서 확정본과 최종 선택이 DB에 생성되지 않음. H05 성공 시에만 함께 저장. 만료된 검토 상태는 재시작 안내 |
| 자녀·목표 작성 → 첫 확인 → 마지막 확인 → A07 | 첫 확인까지 공식 자녀·목표·계획 저장 및 카드·합계 반영 전. 최종 커밋 응답의 `planId`와 버전을 A07에서 확인. 같은 키 재시도에서 중복 저장 없음 |
| 확정 월 납입·목표일 전망 | 설정 100만 원·확정 월 94만 원이면 가구에 94만 원 반영. 목표 300만 원·예상 292만 원이면 목표일 부족액 8만 원을 별도 표시 |
| 변화 알림 → 감액안 → 적용 | 알림 조회만으로 A08/A09 호출 0회. 선택 자녀만 계산. 마지막 유효 승인 후 새 버전과 이력이 함께 조회됨 |

## 참고 자료

- [개발 지침](../AGENTS.md), [공통 요구사항](requirements.md), [공통 DB 명세](database.md), [서비스 프로세스](business-process.md), [아키텍처](architecture.md)
- [BE1 기능 명세](features/family-and-mydata/README.md), [인증](features/family-and-mydata/auth.md), [동의](features/family-and-mydata/consent.md), [공개 인터페이스](features/family-and-mydata/finance-access-api.md)
- [BE2 기능 명세](features/household-finance/README.md), [가구 재무 분석](features/household-finance/finance-analysis/README.md), [목표 관리](features/household-finance/goal-management/README.md), [대시보드](features/household-finance/portfolio-dashboard/README.md)
- BE3 통합 개발 설계서 v1.2.1, 5.1~5.8(첨부 PDF 17~38쪽)
- [BE4 기능 명세](features/plan-review/README.md), [검토 요청](features/plan-review/adjustment-review/review-request.md), [모임장 확정](features/plan-review/approval-and-history/guardian-decision.md), [적용 및 이력](features/plan-review/approval-and-history/application-and-history.md)

## 부록 A. BE3 원본 DTO 필드 사전

첨부 설계서 5.5의 38개 객체다. `필수`는 JSON 키가 필요함을 뜻한다. 키 필수 여부와 값의 `null` 허용은 별개다. 이 표의 필드는 BE3 설계 원본 기준이며 §8의 통합 제안은 별도 확인이 필요하다.

### Error

| 필드 | Java 타입 | JSON 키 | 조건 |
| --- | --- | --- | --- |
| `code` | `String` | 필수 | — |
| `message` | `String` | 필수 | — |
| `details` | `Map<String, Object>` | 선택 | — |
| `traceId` | `String` | 필수 | — |

### Violation

| 필드 | Java 타입 | JSON 키 | 조건 |
| --- | --- | --- | --- |
| `code` | `String` | 필수 | — |
| `message` | `String` | 필수 | — |
| `productId` | `UUID` | 선택 | — |
| `field` | `String` | 선택 | — |

### Allocation

| 필드 | Java 타입 | JSON 키 | 조건 |
| --- | --- | --- | --- |
| `CASH` | `Long` | 필수 | 최소 0 |
| `SAVINGS` | `Long` | 필수 | 최소 0 |
| `BOND_FUND` | `Long` | 필수 | 최소 0 |
| `EQUITY_FUND` | `Long` | 필수 | 최소 0 |

### ScenarioAmounts

| 필드 | Java 타입 | JSON 키 | 조건 |
| --- | --- | --- | --- |
| `pessimistic` | `Long` | 필수 | 최소 0 |
| `base` | `Long` | 필수 | 최소 0 |
| `optimistic` | `Long` | 필수 | 최소 0 |

### ProductMetrics

| 필드 | Java 타입 | JSON 키 | 조건 |
| --- | --- | --- | --- |
| `S` | `BigDecimal` | 필수 | 최소 0 · 최대 100 · null 허용 |
| `F` | `BigDecimal` | 필수 | 최소 0 · 최대 100 · null 허용 |
| `R` | `BigDecimal` | 필수 | 최소 0 · 최대 100 · null 허용 |
| `L` | `BigDecimal` | 필수 | 최소 0 · 최대 100 · null 허용 |

### PortfolioMetrics

| 필드 | Java 타입 | JSON 키 | 조건 |
| --- | --- | --- | --- |
| `G` | `BigDecimal` | 필수 | 최소 0 · 최대 100 |
| `S` | `BigDecimal` | 필수 | 최소 0 · 최대 100 |
| `F` | `BigDecimal` | 필수 | 최소 0 · 최대 100 |
| `L` | `BigDecimal` | 필수 | 최소 0 · 최대 100 |

### ProductOption

| 필드 | Java 타입 | JSON 키 | 조건 |
| --- | --- | --- | --- |
| `optionCode` | `String` | 필수 | — |
| `paymentMode` | `String` | 필수 | FIXED / FLEXIBLE |
| `termMonths` | `Long` | 선택 | 최소 1 · null 허용 |
| `minMonthlyKrw` | `Long` | 선택 | 최소 0 · null 허용 · 모드에서 적용되는 월 최소 금액 · 원천값/DEMO 가정은 fieldProvenance 참조. |
| `maxMonthlyKrw` | `Long` | 선택 | 최소 0 · null 허용 · null은 모드 내 무제한 또는 미확인. rules/fieldProvenance 확인. |
| `maxTotalKrw` | `Long` | 선택 | 최소 0 · null 허용 |
| `baseAnnualRate` | `BigDecimal` | 선택 | null 허용 · 소수 비율(0.032 = 3.2%) |
| `rules` | `Map<String, Object>` | 필수 | — |
| `fieldProvenance` | `Map<String, Object>` | 필수 | — |
| `demoEffective` | `Map<String, Object>` | 선택 | — |

### ProductSummary

| 필드 | Java 타입 | JSON 키 | 조건 |
| --- | --- | --- | --- |
| `productId` | `UUID` | 필수 | — |
| `catalogKey` | `String` | 필수 | — |
| `productCode` | `String` | 선택 | null 허용 |
| `productName` | `String` | 필수 | — |
| `assetClass` | `String` | 필수 | CASH / SAVINGS / BOND_FUND / EQUITY_FUND |
| `active` | `Boolean` | 필수 | 카탈로그 노출 여부 · 실제 판매 여부·가입 적격성과 별개. |
| `saleStatus` | `String` | 필수 | AVAILABLE / UNAVAILABLE / UNKNOWN · 실제 신규 판매 상태. 현재 seed UNKNOWN · demoSaleAvailable과 별도. |
| `riskGrade` | `Long` | 선택 | 최소 1 · 최대 6 · null 허용 |
| `termsAsOf` | `LocalDate` | 선택 | null 허용 |
| `catalogVersion` | `String` | 필수 | — |
| `options` | `List<ProductOption>` | 필수 | — |
| `warnings` | `List<String>` | 선택 | — |
| `sourceVerified` | `Boolean` | 필수 | — |
| `demoSaleAvailable` | `Boolean` | 필수 | — |

### ProductDetail

| 필드 | Java 타입 | JSON 키 | 조건 |
| --- | --- | --- | --- |
| `summary` | `ProductSummary` | 필수 | — |
| `terms` | `Map<String, Object>` | 필수 | 정규화 원천값 · UNKNOWN은 null, sourceAttributeStatus로 구분. |
| `fieldProvenance` | `Map<String, Object>` | 필수 | — |
| `demoOverrides` | `Map<String, Object>` | 필수 | 미확인·시연 계산값과 가정ID · 실제 원천을 대체 저장하지 않음. |
| `sourceUrl` | `String` | 선택 | null 허용 |
| `sourceAttributes` | `Map<String, Object>` | 필수 | — |
| `sourceAttributeStatus` | `Map<String, Object>` | 필수 | — |
| `effectiveTerms` | `Map<String, Object>` | 필수 | — |
| `sourceVerified` | `Boolean` | 필수 | — |

### ProductPage

| 필드 | Java 타입 | JSON 키 | 조건 |
| --- | --- | --- | --- |
| `items` | `List<ProductSummary>` | 필수 | — |
| `page` | `Long` | 필수 | 최소 0 |
| `size` | `Long` | 필수 | 최소 1 |
| `totalElements` | `Long` | 필수 | 최소 0 |

### RecommendationRequest

| 필드 | Java 타입 | JSON 키 | 조건 |
| --- | --- | --- | --- |
| `monthlyBudgetKrw` | `Long` | 필수 | 최소 1 |
| `savingsMode` | `String` | 선택 | FIXED / FLEXIBLE · 기본값 FLEXIBLE |
| `savingsTermMonths` | `Long` | 선택 | 최소 1 · 기본값 12 |
| `mode` | `String` | 선택 | DEMO · 기본값 DEMO |

### ScoredProduct

| 필드 | Java 타입 | JSON 키 | 조건 |
| --- | --- | --- | --- |
| `productId` | `UUID` | 필수 | — |
| `catalogKey` | `String` | 필수 | — |
| `productName` | `String` | 선택 | — |
| `optionCode` | `String` | 필수 | — |
| `assetClass` | `String` | 선택 | CASH / SAVINGS / BOND_FUND / EQUITY_FUND |
| `monthlyAmountKrw` | `Long` | 선택 | 최소 0 |
| `cohortKey` | `String` | 필수 | — |
| `productMetrics` | `ProductMetrics` | 필수 | — |
| `productScore` | `BigDecimal` | 필수 | 최소 0 · 최대 100 |
| `cohortRank` | `Long` | 필수 | 최소 1 |
| `weights` | `Map<String, Object>` | 선택 | — |
| `warnings` | `List<String>` | 선택 | — |

### SelectedItem

| 필드 | Java 타입 | JSON 키 | 조건 |
| --- | --- | --- | --- |
| `productId` | `UUID` | 필수 | — |
| `optionCode` | `String` | 필수 | — |
| `monthlyAmountKrw` | `Long` | 필수 | 최소 1 |
| `paymentMonths` | `Long` | 필수 | 최소 1 |

### ForecastItem

| 필드 | Java 타입 | JSON 키 | 조건 |
| --- | --- | --- | --- |
| `productId` | `UUID` | 필수 | — |
| `catalogKey` | `String` | 필수 | — |
| `productName` | `String` | 선택 | — |
| `optionCode` | `String` | 필수 | — |
| `assetClass` | `String` | 필수 | CASH / SAVINGS / BOND_FUND / EQUITY_FUND |
| `paymentMode` | `String` | 필수 | FIXED / FLEXIBLE |
| `monthlyAmountKrw` | `Long` | 필수 | 최소 0 |
| `paymentMonths` | `Long` | 필수 | 최소 0 |
| `receiptDate` | `LocalDate` | 필수 | — |
| `principalKrw` | `Long` | 필수 | 최소 0 |
| `expectedReceiptKrw` | `Long` | 필수 | 최소 0 |
| `estimatedTaxKrw` | `Long` | 선택 | 최소 0 |
| `estimatedFeesKrw` | `Long` | 선택 | 최소 0 |
| `scenarios` | `ScenarioAmounts` | 필수 | — |
| `productMetrics` | `ProductMetrics` | 선택 | — |
| `productScore` | `BigDecimal` | 선택 | 최소 0 · 최대 100 |
| `assumptionRefs` | `List<String>` | 필수 | — |
| `forecastCoverageEndDate` | `LocalDate` | 선택 | — |
| `forecastBasis` | `String` | 필수 | PRODUCT_SCENARIOS |
| `dataMode` | `String` | 필수 | DEMO |

### PortfolioCandidate

| 필드 | Java 타입 | JSON 키 | 조건 |
| --- | --- | --- | --- |
| `candidateId` | `UUID` | 필수 | — |
| `rank` | `Long` | 필수 | 최소 1 |
| `score` | `BigDecimal` | 필수 | 최소 0 · 최대 100 |
| `metrics` | `PortfolioMetrics` | 필수 | — |
| `expectedAmountKrw` | `Long` | 필수 | 최소 0 |
| `achievementRate` | `BigDecimal` | 필수 | 최소 0 |
| `shortfallKrw` | `Long` | 필수 | 최소 0 |
| `scenarios` | `ScenarioAmounts` | 필수 | — |
| `items` | `List<ForecastItem>` | 필수 | — |
| `warnings` | `List<String>` | 필수 | — |
| `allocatedKrw` | `Long` | 필수 | 최소 0 |
| `unallocatedKrw` | `Long` | 필수 | 최소 0 |
| `surplusKrw` | `Long` | 필수 | 최소 0 |
| `forecastBasis` | `String` | 필수 | PRODUCT_SCENARIOS |
| `canApply` | `Boolean` | 필수 | — |
| `recommendationReasons` | `RecommendationReason` | 필수 | — |
| `weights` | `PortfolioMetrics` | 필수 | — |

### RecommendationResult

| 필드 | Java 타입 | JSON 키 | 조건 |
| --- | --- | --- | --- |
| `runId` | `UUID` | 필수 | — |
| `status` | `String` | 필수 | COMPLETE / PARTIAL / NO_ELIGIBLE_PRODUCTS / BLOCKED |
| `policyVersion` | `String` | 필수 | — |
| `catalogVersion` | `String` | 필수 | — |
| `profileVersion` | `String` | 필수 | — |
| `mode` | `String` | 필수 | DEMO |
| `monthlyBudgetKrw` | `Long` | 필수 | 최소 0 |
| `targetAmountKrw` | `Long` | 필수 | 최소 1 |
| `targetDate` | `LocalDate` | 필수 | — |
| `allocation` | `Allocation` | 필수 | — |
| `unallocatedKrw` | `Long` | 필수 | 최소 0 |
| `generatedCount` | `Long` | 필수 | 최소 0 |
| `validCount` | `Long` | 필수 | 최소 0 |
| `productCandidates` | `List<ScoredProduct>` | 선택 | — |
| `topPortfolios` | `List<PortfolioCandidate>` | 필수 | 최대 개수 3 |
| `excludedCounts` | `Map<String, Long>` | 선택 | — |
| `warnings` | `List<String>` | 필수 | — |
| `assumptions` | `Map<String, Object>` | 선택 | — |
| `expiresAt` | `OffsetDateTime` | 필수 | — |
| `forecastScope` | `String` | 필수 | NEW_CONTRIBUTIONS_ONLY / EXISTING_PLAN_REVIEW |
| `forecastBasis` | `String` | 필수 | PRODUCT_SCENARIOS |
| `registeredAssetsKrw` | `Long` | 필수 | 최소 0 |
| `allocatedKrw` | `Long` | 필수 | 최소 0 |
| `overBudgetKrw` | `Long` | 필수 | 최소 0 |
| `expired` | `Boolean` | 필수 | — |
| `goalId` | `UUID` | 필수 | — |

### SimulationRequest

| 필드 | Java 타입 | JSON 키 | 조건 |
| --- | --- | --- | --- |
| `runId` | `UUID` | 필수 | — |
| `monthlyBudgetKrw` | `Long` | 필수 | 최소 1 |
| `mode` | `String` | 선택 | DEMO · 기본값 DEMO |
| `items` | `List<DraftItem>` | 필수 | 최소 개수 1 · 최대 개수 5 |
| `sourceCandidateId` | `UUID` | 필수 | — |
| `clientRevision` | `Long` | 선택 | 최소 0 |

### SimulationResult

| 필드 | Java 타입 | JSON 키 | 조건 |
| --- | --- | --- | --- |
| `simulationId` | `UUID` | 필수 | — |
| `status` | `String` | 필수 | VALID / INVALID |
| `canConfirm` | `Boolean` | 필수 | 유효 선택 1개 이상, 모든 필수 제약 충족, 초과 없음. 미사용 예산 허용. |
| `monthlyBudgetKrw` | `Long` | 필수 | 최소 0 |
| `allocatedKrw` | `Long` | 필수 | 최소 0 |
| `unallocatedKrw` | `Long` | 필수 | 최소 0 |
| `allocation` | `Allocation` | 필수 | — |
| `items` | `List<ForecastItem>` | 필수 | 유효 선택 행의 ForecastItem만. 미선택/잘못된 행은 draftRows. |
| `expectedAmountKrw` | `Long` | 선택 | 최소 0 · null 허용 · 전체 VALID일 때만 값 제공, INVALID면 null · 일부 예상값은 previewExpectedAmountKrw. |
| `achievementRate` | `BigDecimal` | 선택 | 최소 0 · null 허용 |
| `shortfallKrw` | `Long` | 선택 | 최소 0 · null 허용 |
| `scenarios` | `ScenarioAmounts` | 선택 | null 허용 |
| `metrics` | `PortfolioMetrics` | 선택 | null 허용 |
| `score` | `BigDecimal` | 선택 | 최소 0 · 최대 100 · null 허용 |
| `violations` | `List<Violation>` | 필수 | — |
| `warnings` | `List<String>` | 필수 | — |
| `expiresAt` | `OffsetDateTime` | 필수 | — |
| `validAllocatedKrw` | `Long` | 필수 | 최소 0 |
| `overBudgetKrw` | `Long` | 필수 | 최소 0 |
| `draftRows` | `List<DraftRowResult>` | 필수 | — |
| `previewExpectedAmountKrw` | `Long` | 필수 | 최소 0 |
| `isPartialPreview` | `Boolean` | 필수 | — |
| `surplusKrw` | `Long` | 필수 | 최소 0 · null 허용 |
| `forecastBasis` | `String` | 필수 | PRODUCT_SCENARIOS |
| `forecastScope` | `String` | 필수 | NEW_CONTRIBUTIONS_ONLY / EXISTING_PLAN_REVIEW |
| `registeredAssetsKrw` | `Long` | 필수 | 최소 0 |
| `clientRevision` | `Long` | 선택 | 최소 0 · null 허용 |
| `policyVersion` | `String` | 필수 | — |
| `catalogVersion` | `String` | 필수 | — |
| `profileVersion` | `String` | 필수 | — |
| `securedMaturityAmountKrw` | `Long` | 필수 | 최소 0 |
| `goalId` | `UUID` | 필수 | — |

### PlanSaveRequest

| 필드 | Java 타입 | JSON 키 | 조건 |
| --- | --- | --- | --- |
| `simulationId` | `UUID` | 필수 | — |
| `expectedRevision` | `Long` | 필수 | 최소 0 |

기존 목표의 A06은 서버에서 해당 시뮬레이션과 기준 버전에 대한 최종 유효 승인을 확인한 후 실행한다.
미리보기가 만료되면 `409 STALE_CONTEXT`를 반환하므로 새 미리보기와 새 확인이 필요하다.
최종 저장 시 최신 가구 여력이 부족하면 `422 BUDGET_EXCEEDED` 및 `details.remainingKrw`를 반환한다.

### PlanDetail

| 필드 | Java 타입 | JSON 키 | 조건 |
| --- | --- | --- | --- |
| `planId` | `UUID` | 필수 | — |
| `goalId` | `UUID` | 필수 | — |
| `revision` | `Long` | 필수 | 최소 1 |
| `monthlyBudgetKrw` | `Long` | 필수 | 최소 0 |
| `expectedAmountKrw` | `Long` | 필수 | 최소 0 |
| `registeredAssetsKrw` | `Long` | 필수 | 최소 0 |
| `achievementRate` | `BigDecimal` | 선택 | 최소 0 |
| `shortfallKrw` | `Long` | 선택 | 최소 0 |
| `items` | `List<PlanItem>` | 필수 | — |
| `holdingStatuses` | `List<HoldingSummary>` | 선택 | — |
| `forecastAssumptions` | `Map<String, Object>` | 선택 | — |
| `savedAt` | `OffsetDateTime` | 필수 | — |
| `allocatedKrw` | `Long` | 필수 | 최소 0 |
| `unallocatedKrw` | `Long` | 필수 | 최소 0 |
| `surplusKrw` | `Long` | 필수 | 최소 0 |
| `forecastBasis` | `String` | 필수 | PRODUCT_SCENARIOS |
| `forecastScope` | `String` | 필수 | NEW_CONTRIBUTIONS_ONLY / EXISTING_PLAN_REVIEW |
| `scenarios` | `ScenarioAmounts` | 필수 | — |
| `executionStatus` | `String` | 필수 | NOT_STARTED / IN_PROGRESS / PARTIALLY_EXECUTED / EXECUTED |
| `securedMaturityAmountKrw` | `Long` | 필수 | 최소 0 |
| `targetDate` | `LocalDate` | 필수 | — |
| `targetAmountKrw` | `Long` | 필수 | 최소 1 |

### AdjustableItem

| 필드 | Java 타입 | JSON 키 | 조건 |
| --- | --- | --- | --- |
| `planItemId` | `UUID` | 필수 | — |
| `productId` | `UUID` | 필수 | — |
| `holdingStatus` | `String` | 선택 | — |
| `currentMonthlyKrw` | `Long` | 필수 | 최소 0 |
| `minMonthlyKrw` | `Long` | 선택 | 최소 0 · null 허용 |
| `maxMonthlyKrw` | `Long` | 선택 | 최소 0 · null 허용 |
| `changeable` | `Boolean` | 필수 | 현재 계약 스냅샷 기준 납입액 변경 가능 여부. |
| `suspendable` | `Boolean` | 필수 | 현재 계약 스냅샷 기준 납입 중단 가능 여부. |
| `reasonCode` | `String` | 선택 | — |

### AdjustmentPreviewRequest

| 필드 | Java 타입 | JSON 키 | 조건 |
| --- | --- | --- | --- |
| `newMonthlyBudgetKrw` | `Long` | 필수 | 최소 0 |
| `optionType` | `String` | 필수 | DECREASE |
| `allowSuspend` | `Boolean` | 선택 | 기본값 False |
| `items` | `List<AdjustmentItemRequest>` | 선택 | — |

### AdjustmentPreviewResult

| 필드 | Java 타입 | JSON 키 | 조건 |
| --- | --- | --- | --- |
| `basePlanId` | `UUID` | 필수 | — |
| `baseRevision` | `Long` | 필수 | 최소 1 |
| `status` | `String` | 필수 | VALID / INVALID / INSUFFICIENT_ADJUSTABLE_CAPACITY |
| `requiredCutKrw` | `Long` | 필수 | 최소 0 |
| `remainingCutKrw` | `Long` | 필수 | 최소 0 |
| `beforeMonthlyKrw` | `Long` | 필수 | 최소 0 |
| `afterMonthlyKrw` | `Long` | 필수 | 최소 0 |
| `changes` | `List<AdjustmentChange>` | 필수 | — |
| `beforeForecast` | `ScenarioAmounts` | 선택 | — |
| `afterForecast` | `ScenarioAmounts` | 선택 | null 허용 |
| `simulationId` | `UUID` | 선택 | null 허용 |
| `canConfirm` | `Boolean` | 필수 | 감액 부족분 없음, 변경 가능 범위 및 전체 예산·위험·계약 조건 충족. 0원 전액 중단 허용은 후속 합의. |
| `warnings` | `List<String>` | 필수 | — |
| `violations` | `List<Violation>` | 필수 | — |
| `forecastBasis` | `String` | 필수 | PRODUCT_SCENARIOS |
| `beforeExpectedAmountKrw` | `Long` | 선택 | 최소 0 · null 허용 |
| `afterExpectedAmountKrw` | `Long` | 선택 | 최소 0 · null 허용 |
| `beforeShortfallKrw` | `Long` | 선택 | 최소 0 · null 허용 |
| `afterShortfallKrw` | `Long` | 선택 | 최소 0 · null 허용 |
| `beforeAchievementRate` | `BigDecimal` | 선택 | 최소 0 · null 허용 |
| `afterAchievementRate` | `BigDecimal` | 선택 | 최소 0 · null 허용 |
| `explanationEvidence` | `Map<String, Object>` | 필수 | 서버 생성 근거: 이벤트 참조, 계약 제약, 조정 이유, 비교 계산 기준. LLM 생성값 아님. |
| `newMonthlyBudgetKrw` | `Long` | 필수 | 최소 0 |

### DraftItem

| 필드 | Java 타입 | JSON 키 | 조건 |
| --- | --- | --- | --- |
| `productId` | `UUID` | 필수 | — |
| `optionCode` | `String` | 필수 | — |
| `monthlyAmountKrw` | `Long` | 필수 | 최소 0 |
| `paymentMonths` | `Integer` | 필수 | 최소 1 |
| `selected` | `Boolean` | 선택 | 기본값 True |

### DraftRowResult

| 필드 | Java 타입 | JSON 키 | 조건 |
| --- | --- | --- | --- |
| `productId` | `UUID` | 필수 | — |
| `optionCode` | `String` | 필수 | — |
| `monthlyAmountKrw` | `Long` | 필수 | 최소 0 |
| `paymentMonths` | `Long` | 필수 | 최소 0 |
| `selected` | `Boolean` | 필수 | — |
| `validationStatus` | `String` | 필수 | VALID / INVALID / NOT_SELECTED |
| `includedInTotals` | `Boolean` | 필수 | — |
| `forecast` | `ForecastItem` | 필수 | null 허용 |
| `violations` | `List<Violation>` | 필수 | — |
| `maxAllowedPaymentMonths` | `Long` | 선택 | 최소 0 · null 허용 |

### RecommendationReason

| 필드 | Java 타입 | JSON 키 | 조건 |
| --- | --- | --- | --- |
| `allocationReasonCodes` | `List<String>` | 필수 | — |
| `productReasonCodes` | `List<String>` | 필수 | — |
| `rankingReasonCodes` | `List<String>` | 필수 | — |
| `policyVersion` | `String` | 필수 | — |

### PlanItem

| 필드 | Java 타입 | JSON 키 | 조건 |
| --- | --- | --- | --- |
| `planItemId` | `UUID` | 필수 | — |
| `itemStatus` | `String` | 필수 | PLANNED / ACTIVE / ENDED |
| `forecast` | `ForecastItem` | 필수 | — |
| `holdingId` | `UUID` | 선택 | null 허용 |

### HoldingSummary

| 필드 | Java 타입 | JSON 키 | 조건 |
| --- | --- | --- | --- |
| `holdingId` | `UUID` | 필수 | — |
| `planItemId` | `UUID` | 필수 | — |
| `status` | `String` | 필수 | NOT_STARTED / OPENING / OPENED / AUTOPAY_REGISTERED / MATURED / CLOSED |
| `actualStateAsOf` | `OffsetDateTime` | 필수 | null 허용 |

### AdjustableItemsResult

| 필드 | Java 타입 | JSON 키 | 조건 |
| --- | --- | --- | --- |
| `planId` | `UUID` | 필수 | — |
| `revision` | `Integer` | 필수 | 최소 1 |
| `direction` | `String` | 필수 | DECREASE |
| `items` | `List<AdjustableItem>` | 필수 | — |

### AdjustmentItemRequest

| 필드 | Java 타입 | JSON 키 | 조건 |
| --- | --- | --- | --- |
| `planItemId` | `UUID` | 필수 | — |
| `newMonthlyAmountKrw` | `Long` | 필수 | 최소 0 |

### AdjustmentChange

| 필드 | Java 타입 | JSON 키 | 조건 |
| --- | --- | --- | --- |
| `planItemId` | `UUID` | 필수 | — |
| `productId` | `UUID` | 필수 | — |
| `beforeMonthlyKrw` | `Long` | 필수 | 최소 0 |
| `afterMonthlyKrw` | `Long` | 필수 | 최소 0 |
| `reasonCode` | `String` | 필수 | — |

### EnrollmentRequest

| 필드 | Java 타입 | JSON 키 | 조건 |
| --- | --- | --- | --- |
| `confirmed` | `Boolean` | 필수 | True |
| `ownerGuardianId` | `UUID` | 필수 | — |

### AutopayRequest

| 필드 | Java 타입 | JSON 키 | 조건 |
| --- | --- | --- | --- |
| `sourceAccountRef` | `UUID` | 필수 | — |
| `paymentDay` | `Integer` | 필수 | 최소 1 · 최대 28 |
| `amountKrw` | `Long` | 필수 | 최소 1 |

### BankingOperationResult

| 필드 | Java 타입 | JSON 키 | 조건 |
| --- | --- | --- | --- |
| `operationId` | `UUID` | 필수 | — |
| `holdingId` | `UUID` | 필수 | — |
| `operationType` | `String` | 필수 | OPEN / REGISTER_AUTOPAY / UPDATE_AUTOPAY / CANCEL_AUTOPAY / MATURITY_QUERY |
| `status` | `String` | 필수 | PENDING / SUCCEEDED / FAILED / UNKNOWN |
| `mockAccountRef` | `UUID` | 필수 | null 허용 |
| `mockInstructionRef` | `UUID` | 필수 | null 허용 |
| `errorCode` | `String` | 필수 | null 허용 |
| `updatedAt` | `OffsetDateTime` | 필수 | — |

### AutopayDetail

| 필드 | Java 타입 | JSON 키 | 조건 |
| --- | --- | --- | --- |
| `instructionRef` | `UUID` | 필수 | — |
| `sourceAccountRef` | `UUID` | 필수 | — |
| `paymentDay` | `Integer` | 필수 | 최소 1 |
| `amountKrw` | `Long` | 필수 | 최소 0 |
| `status` | `String` | 필수 | ACTIVE / SUSPENDED / CANCELED |

### ActualHoldingState

| 필드 | Java 타입 | JSON 키 | 조건 |
| --- | --- | --- | --- |
| `asOf` | `OffsetDateTime` | 필수 | — |
| `balanceKrw` | `Long` | 필수 | 최소 0 |
| `paidPrincipalKrw` | `Long` | 필수 | 최소 0 |
| `fundUnits` | `BigDecimal` | 필수 | null 허용 |
| `navKrw` | `BigDecimal` | 필수 | null 허용 |
| `valuationKrw` | `Long` | 필수 | 최소 0 · null 허용 |
| `maturityDate` | `LocalDate` | 필수 | null 허용 |

### PaymentRecord

| 필드 | Java 타입 | JSON 키 | 조건 |
| --- | --- | --- | --- |
| `paymentRef` | `UUID` | 필수 | — |
| `scheduledOn` | `LocalDate` | 필수 | — |
| `amountKrw` | `Long` | 필수 | 최소 0 |
| `status` | `String` | 필수 | PENDING / SUCCEEDED / FAILED / UNKNOWN |
| `processedAt` | `OffsetDateTime` | 필수 | null 허용 |

### HoldingDetail

| 필드 | Java 타입 | JSON 키 | 조건 |
| --- | --- | --- | --- |
| `holdingId` | `UUID` | 필수 | — |
| `planItemId` | `UUID` | 필수 | — |
| `productId` | `UUID` | 필수 | — |
| `assetClass` | `String` | 필수 | CASH / SAVINGS / BOND_FUND / EQUITY_FUND |
| `status` | `String` | 필수 | NOT_STARTED / OPENING / OPENED / AUTOPAY_REGISTERED / MATURED / CLOSED |
| `mockAccountRef` | `UUID` | 필수 | null 허용 |
| `autopay` | `AutopayDetail` | 필수 | null 허용 |
| `actualState` | `ActualHoldingState` | 필수 | null 허용 |
| `payments` | `List<PaymentRecord>` | 필수 | — |
| `updatedAt` | `OffsetDateTime` | 필수 | — |
