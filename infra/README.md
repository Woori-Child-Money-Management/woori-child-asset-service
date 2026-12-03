# Infrastructure

Docker 없이 MySQL 8.4를 사용하는 현재 작업 디렉터리의 실제 서버 연동과 재실행 방법은
[로컬 DB 연동 안내](LOCAL_DEVELOPMENT.md)를 참고한다.

AWS 인프라, 컨테이너 및 배포 환경 관리

## 로컬 Mock MyData

개발용 MySQL의 빈 `mock_mydata`에 팀 설정 ZIP의 `02-mock-schema.sql`, `03-mock-demo-data.sql`을 순서대로 적용한다. Mock 서버에는 해당 DB의 `SELECT` 전용 계정을 사용한다.

`MOCK_DB_URL`에 `jdbc:mysql://127.0.0.1:<port>/mock_mydata` 형식의 JDBC 주소를 지정하고 `MOCK_DB_USER`, `MOCK_DB_PASSWORD`를 환경에서 주입한다. `backend/`에서 아래 명령으로 실행한다. 기본 주소는 `127.0.0.1:8081`이며 `MOCK_BIND_ADDRESS`와 `MOCK_PORT`로 설정할 수 있다.

```powershell
.\gradlew.bat runMockMyData
```

로컬 시드와 HTTP를 함께 확인할 때는 같은 환경 변수로 아래 테스트를 실행한다. 두 개의 기준일로 최근 완료월을 조회하며, BE1 권한 입력은 테스트 대역으로 공급한다.

```powershell
.\gradlew.bat integrationTest --tests '*MockMyDataLocalDatabaseTests'
```

조회는 `/mock/v1` 아래에서 `subjectKey`, `institutionCode`, 반복 가능한 `allowedKey`를 받는다. 목록과 상세의 페이지는 `offset`, `totalCount`, `nextCursor`를 반환한다. 기간 조회는 요청한 모든 월의 `coverage`를 반환하며 월 전체가 제공되는 경우만 `AVAILABLE`로 표시한다. 이 형식은 로컬 Mock 검증에 사용한다.

## Apidog에서 H01 분석 시작 확인

### 일반 백엔드에서 BE1·MySQL과 연결해 실행

IntelliJ에서 `ChildAssetServiceApplication`의 실행 환경에 기존 MySQL 접속 설정과
`SPRING_PROFILES_ACTIVE=local`, `SERVER_ADDRESS=127.0.0.1`, `BE2_ANALYSIS_ENABLED=true`를 넣는다.
`MOCK_MYDATA_BASE_URL`의 기본값은 `http://127.0.0.1:8081`이다. 이전 연도의 시연 원천을
읽을 때는 로컬 실행에 한해 `MOCK_ANALYSIS_INSTANT=2026-04-01T01:00:00Z`를 지정할 수 있다.
이 값은 조회 대상 월에만 적용된다. 동의 유효기간과 분석 확정 시각은 현재 시각을 사용한다.

F03으로 시연 가족을 만들고 F09로 금융정보 수집·분석에 동의한 뒤, 아래 순서대로 호출한다.

1. `X-Demo-Guardian-Id`에는 F03·F09를 호출한 시연 보호자 ID를 사용한다.
2. 생성된 가족 ID로 H01을 호출한다. H01·H05에는 각 요청별 UUID `Idempotency-Key`가 필요하다.
3. H02·H03의 검토안·거래를 확인하고, H05로 현재 버전과 보호자 선택을 전송한다.
4. H06에서 같은 확정 분석을 조회한다. 일반 서버를 다시 켜도 확정 결과와 H05의 멱등 응답은 MySQL에서 복원된다.
   작성 중인 검토안은 인스턴스 메모리에 보관하며 30분 뒤 만료된다.

브라우저에서 같은 API를 사용하려면 `frontend` 터미널의 환경 변수에
`BE2_DEV_API_TARGET=http://127.0.0.1:<백엔드 포트>`,
`VITE_BE2_DEMO_GUARDIAN_ID=<시연 보호자 UUID>`, `VITE_BE2_DEMO_FAMILY_ID=<시연 가족 UUID>`를 넣는다.
`npm run dev`로 실행한 뒤 `http://127.0.0.1:5173/?be2=live`를 연다. 기존 프런트의 재무 분석 화면으로
진입하며, 사전 등록한 BE1 시연 가족의 서버 확정 결과·거래 내역을 조회하고 같은 하단 버튼으로 확정한다.

목표 작성안과 대시보드도 확인하려면 백엔드에 `BE2_GOAL_ENABLED=true`와 `BE2_DASHBOARD_ENABLED=true`를
추가한다. 자녀 목표 화면의 저장 버튼은 G02~G04로 작성안을 MySQL에 저장·조회한다. 홈과 자녀 상세는
D01·D02로 확정된 목표와 계획을 읽는다. 작성안은 확정 계획 합산에 포함되지 않는다.
모임장은 목표 작성안을 저장한 뒤 추천과 미리보기를 실행하고 G05로 한 번에 최초 계획을 확정한다. 투자성향 및 시연 정책·상품 카탈로그가 준비되어 있어야 한다.

### 테스트 대역 실행

1. `runMockMyData`를 `127.0.0.1:8081`에서 실행한다.
2. IntelliJ에서 `backend` Gradle 실행 설정의 **Tasks and arguments**에 `runLocalBackend`를 입력한다. 기존 서비스 애플리케이션이 `127.0.0.1:8080`에서 뜨며, 로컬 실행에 BE1 권한·공통 DB 대역과 메모리 검토안 저장소를 연결한다. 일반 서비스 실행과 로컬 실행은 같은 백엔드 포트를 사용한다.
3. Apidog에서 아래 요청을 전송한다.

```http
POST http://127.0.0.1:8080/api/v1/families/10000000-0000-0000-0000-000000000001/finance-analyses
Authorization: Bearer be2-h01-demo
Content-Type: application/json
Idempotency-Key: 30000000-0000-0000-0000-000000000001

{}
```

`201` 응답의 `data.status=DRAFT`, `availabilityCode=NORMAL`, 2026년 1~3월과 `reviewGroups`를 확인한다. 같은 멱등 키로 재전송하면 같은 `analysisId`가 반환된다. URL의 가족 ID 마지막 자리를 `2`로 바꾸면 테스트 대역이 유효 동의 없음으로 응답하여 `200`과 `data.reasonCode=NO_CONSENT`가 반환된다.

## Apidog에서 H02 검토안 조회 확인

같은 `runLocalBackend`에서 H01을 실행해 `data.analysisId`를 복사한다. 새 요청에서 GET을 선택하고 아래 URL 끝의 `{analysisId}`를 복사한 값으로 바꾼다.

```http
GET http://127.0.0.1:8080/api/v1/families/10000000-0000-0000-0000-000000000001/finance-analyses/{analysisId}
Authorization: Bearer be2-h01-demo
```

응답 `200`의 `data.analysisId`, `status=DRAFT`, `draftVersion`이 H01과 같은지 확인한다. 메모리 저장소를 쓰는 로컬 검토안의 조회 가능 시간은 생성 후 30분이다. 만료된 검토안을 요청하면 `404 NOT_FOUND`와 `details.nextAction=RETRY_ANALYSIS`가 반환된다. 백엔드 재시작 후에는 새 멱등 키로 H01을 실행해 새 검토안을 만든다.

## Apidog에서 H03 검토 그룹 거래 상세 확인

H01 또는 H02 응답의 `data.analysisId`와 `data.reviewGroups[]`에서 `itemCount`가 2 이상인 그룹의 `groupId`를 복사한다. 두 값을 아래 URL에 넣고 전송한다.

```http
GET http://127.0.0.1:8080/api/v1/families/10000000-0000-0000-0000-000000000001/finance-analyses/{analysisId}/review-groups/{groupId}/transactions?limit=1
Authorization: Bearer be2-h01-demo
```

`200` 응답의 `data.items` 첫 거래와 `data.nextCursor`를 확인한다. 같은 URL에 `&cursor={nextCursor}`를 추가하면 다음 거래가 반환된다. 마지막 페이지의 `nextCursor`는 `null`이다. `limit`은 기본 20건이며 1~100건을 요청할 수 있다. H03은 현재 원천 상세 권한이 있는 거래만 반환한다.

## Apidog에서 H04 내부이체 해제 확인

확정 내부이체가 보이는 로컬 시연 가족 `10000000-0000-0000-0000-000000000003`으로 H01을 실행한다. 이 가족은 로컬 테스트 데이터의 이체 두 쌍을 사용한다. H01의 `data.analysisId`와 `reviewGroups`에서 `decisionMode=RELEASE_TRANSFER`인 그룹의 `transferId`를 복사한다.

```http
POST http://127.0.0.1:8080/api/v1/families/10000000-0000-0000-0000-000000000003/finance-analyses/{analysisId}/internal-transfers/{transferId}/release
Authorization: Bearer be2-h01-demo
Content-Type: application/json

{"expectedDraftVersion":1}
```

`200` 응답에서 같은 `analysisId`, `draftVersion=2`, `REVIEW_SELECTIONS_RESET` 경고를 확인한다. 해제한 입출금의 새 그룹은 `REVIEW_REQUIRED`이며, 응답의 새 `groupId`를 사용해 상세를 조회한다. 같은 요청을 그대로 다시 보내면 `409 REVISION_CONFLICT`가 반환된다.

## Apidog에서 H05 재무 분석 확정 확인

H04 시연 가족 `10000000-0000-0000-0000-000000000003`에서 새 H01 초안을 만들고, 이체 한 쌍을 해제한다. H04 응답의 `analysisId`와 `category=INCOME`, `reasonCodes`에 `INTERNAL_TRANSFER_RELEASED`가 있는 그룹의 새 `groupId`를 복사한다.

```http
POST http://127.0.0.1:8080/api/v1/families/10000000-0000-0000-0000-000000000003/finance-analyses/{analysisId}/confirm
Authorization: Bearer be2-h01-demo
Content-Type: application/json
Idempotency-Key: 50000000-0000-0000-0000-000000000001

{"expectedDraftVersion":2,"decisions":[{"groupId":"{groupId}","action":"INCLUDE"}],"excludeRemainingReviewRequired":true}
```

`200`과 `data.status=CONFIRMED`를 확인한다. 선택한 입금이 80,000원이면 평균 소득과 가용금액은 각각 26,667원, 90,000원이면 각각 30,000원이며 고정지출은 0원이다. 같은 멱등 키와 본문을 다시 보내면 같은 확정본을 돌려준다. H02를 같은 ID로 조회해도 `CONFIRMED`가 나온다. 로컬 확정본과 선택 내역은 메모리 대역에 저장되며 백엔드 재시작 시 초기화된다.

## Apidog에서 H06 최신 확정본 조회 확인

같은 로컬 백엔드에서 H05를 완료한 뒤 아래 GET 요청을 전송한다. Body와 멱등 키는 필요 없다.
로컬 백엔드 실행 설정에서 `LOCAL_BACKEND_PORT`를 지정했다면 URL의 포트도 같은 값으로 변경한다.

```http
GET http://127.0.0.1:8080/api/v1/families/10000000-0000-0000-0000-000000000003/finance-analyses/latest-confirmed
Authorization: Bearer be2-h01-demo
```

`200` 응답에서 `data.availability=AVAILABLE`, `data.analysis.status=CONFIRMED`, H05와 같은 분석 ID와 가용금액을 확인한다. 확정본이 없는 가족 `10000000-0000-0000-0000-000000000002`로 조회하면 `200`, `NO_ACCESSIBLE_CONFIRMED`, `analysis: null`, `nextAction: START_ANALYSIS`가 반환된다.

## Apidog에서 BE4용 최초 기준과 월별 확정값 확인

BE4 모듈은 `FinanceMonthlyQueryService`의 Java 조회 인터페이스를 사용한다. 아래 HTTP 경로는 `runLocalBackend`에서 동일 조회를 확인하는 로컬 전용 경로다.

같은 로컬 백엔드에서 가족 `10000000-0000-0000-0000-000000000003`으로 H01, H04, H05를 실행한다. 초기 상태에서 H05에 80,000원 입금을 포함한 뒤 아래 GET 요청을 보낸다.

```http
GET http://127.0.0.1:8080/local/be4/families/10000000-0000-0000-0000-000000000003/finance-monthly-values?from=2025-12&to=2026-04
Authorization: Bearer be2-h01-demo
```

- `baseline`은 기준월 `2026-03`, 가용금액 `26667`을 반환한다.
- 월별 값은 12월 `MISSING`, 1월과 2월 `CONFIRMED` 0원, 3월 `CONFIRMED` 80,000원, 시연 기준으로 진행 중인 4월은 `UNCONFIRMED`다.
- 같은 가족에서 새 H01로 시작해 이번에는 90,000원 입금을 포함한 H05를 확정하고 다시 조회한다. 동일 `scopeKey`와 최초 기준은 유지되고 3월 확정값 한 건이 90,000원으로 바뀐다.
- `scopeKey`를 생략하면 최초 기준의 범위를 조회한다. 별도 범위를 입력하면 그 범위의 월별 값만 조회한다.

## Apidog에서 G01 자녀 목록 조회 확인

같은 `runLocalBackend`에서 먼저 가족 ID 끝자리가 `003`인 가족의 H05를 완료한다. H01에서 새 초안을 만든 뒤 기본 테스트 데이터의 내부이체를 그대로 제외하려면 H05 요청에 `{"expectedDraftVersion":1,"decisions":[]}`를 사용할 수 있다.

```http
GET http://127.0.0.1:8080/api/v1/families/10000000-0000-0000-0000-000000000003/children
Authorization: Bearer be2-h01-demo
```

- `200` 응답에서 `data.items`의 `시연 자녀`와 생년월일 `2020-05-10`을 확인한다.
- 가족 ID 끝자리 `004`에서 H05를 먼저 완료한 뒤 조회하면 `200`과 `data.items: []`가 반환된다.
- 가족 ID 끝자리 `002`는 접근 가능한 확정 분석이 없는 사례다. 현재 로컬 계약은 `409 NO_ACCESSIBLE_CONFIRMED`와 `details.nextAction: START_ANALYSIS`를 반환한다.
- `LOCAL_BACKEND_PORT`를 설정했다면 모든 요청에 그 포트를 사용한다.

## Apidog에서 G02~G07 자녀 목표 흐름 확인

IntelliJ의 `runLocalBackend` 설정을 사용한다. G01과 같은 합성 가족을 사용하고 같은 프로세스에서 H05까지 끝낸다. 아래에서 `family`는 `10000000-0000-0000-0000-000000000003`이며 경로에는 `/api/v1`을 붙인다. 새 POST 요청에는 UUID `Idempotency-Key`를 추가한다. 같은 POST 요청의 재시도는 같은 키를 사용한다.

| 단계 | 메서드와 경로 | 확인할 결과 |
| --- | --- | --- |
| G02 | `POST /families/{family}/initial-plans` | 아래 JSON으로 `201`. `data.compositionRef`와 `data.draftVersion` 복사 |
| G03 | `GET /families/{family}/initial-plans/{ref}` | `200`과 기존 작성안, 참고 잔여금액 |
| G04 | `PATCH /families/{family}/initial-plans/{ref}` | `{"expectedDraftVersion":1,"goal":{"durationMonths":24}}`로 `200`, 버전 2 |
| 검수용 미리보기 | `GET /families/{family}/initial-plans/{ref}/demo-simulation` | 로컬 BE3 대역의 `data.simulationId`와 `data.draftVersion` 복사 |
| G05 | `POST /families/{family}/initial-plans/{ref}/confirmations` | 두 번 호출. 첫 모임장 요청 `200 PENDING`, 초대 보호자 요청 `201 APPLIED`. 응답의 `childId`, `goalId` 복사 |
| G06 | `GET /children/{childId}/goals/active` | `200`, 활성 목표와 최신 확정 계획. 아래 목표의 월 예산 100만 원, 로컬 확정 납입액 94만 원 |
| G07 | `DELETE /goals/{goalId}` | 모임장 요청 `204`. G06 재호출 시 `data.goal: null`. G01은 같은 자녀를 계속 반환 |

모임장은 `Authorization: Bearer be2-h01-demo`, G05 두 번째 승인자는 `Authorization: Bearer be2-goal-invited-demo`를 사용한다. G05 두 요청은 같은 본문에 각기 다른 멱등 키를 사용한다.

G02 JSON

```json
{
  "child": {"displayName": "시연 아이", "birthDate": "2020-05-10"},
  "goal": {"goalName": "교육비", "targetAmountKrw": 20000000, "durationMonths": 12, "monthlyBudgetKrw": 1000000}
}
```

G05 JSON에서 시뮬레이션 ID와 버전을 실제 응답값으로 바꾼다.

```json
{"simulationId": "<data.simulationId>", "expectedDraftVersion": 2}
```

가족 끝자리 `004`에서는 H05를 완료한 후 모임장 한 명으로 확정할 수 있다. 저장소는 메모리이므로 로컬 프로세스를 다시 시작하면 H05와 목표 시나리오를 다시 실행한다.

## Apidog에서 D01·D02 포트폴리오 대시보드 확인

IntelliJ에서 `runLocalBackend`를 켠다. 아래 예시의 `8080`은 `LOCAL_BACKEND_PORT`에 지정한 값으로 바꿀 수 있다. 앞 절의 가족 ID 끝자리 `003`에서 H05를 완료한 뒤 G02~G05를 따라 새 자녀와 목표 월 예산 100만 원을 확정한다. D01·D02는 요청 본문과 멱등 키가 필요 없다.

```http
GET http://127.0.0.1:8080/api/v1/families/10000000-0000-0000-0000-000000000003/dashboard
Authorization: Bearer be2-h01-demo
```

- D01의 `data.children`에서 G05의 `childId`를 찾는다. 해당 자녀 카드의 설정 월 예산은 `1000000`, 확정 월 납입액은 `940000`이다. 그 가족에 활성 목표가 하나면 `householdMonthlyContributionKrw`도 `940000`이다.
- `remainingKrw`는 분석의 월 가용금액에서 확정 월 납입 합계를 뺀 값이다. 음수이면 `overBudget: true`이며, 로컬 BE4 대역에서 활성 이벤트는 `null`이다.

```http
GET http://127.0.0.1:8080/api/v1/families/10000000-0000-0000-0000-000000000003/dashboard/children/{childId}
Authorization: Bearer be2-h01-demo
```

- D02 URL의 `{childId}`를 D01에서 찾은 값으로 바꾼다. 카드와 상세에서 `planId`, `revision`, `confirmedMonthlyContributionKrw`, `forecast`가 같은지 본다. 시연 상품의 월 납입액과 비중은 각각 `600000`원·`63.8`%, `340000`원·`36.2`%다.
- G05 첫 승인 직후에는 신규 자녀가 D01에 없고, 목표 확정 후 나타난다. G07 후에는 자녀 카드가 유지되고 D02가 `goal: null`, `items: []`를 반환한다.
- 가족 ID 끝자리 `002`의 D01은 `409 NO_ACCESSIBLE_CONFIRMED`다. 접근 가능한 다른 가족의 자녀 ID를 상세에 넣으면 `404 NOT_FOUND`다.
