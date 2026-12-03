# 마이데이터 동의와 금융기관 연결

[BE1 개요](README.md) · 관련 결정 BE1-D3, BE1-D4, BE1-D7 · 요구사항 1.4, 1.5, 1.9

## 0. 금융기관 연결 및 모의 본인확인

실제 금융기관 인증·인증서·전송요구 API·기관별 접근 토큰 발급은 제외한다. 가상 데이터만 사용한다. F11에서 본인 연결 가능 기관을 조회 → 기관·자료·이용 목적·전송요구 범위·유효기간 확인 → 모의 수집 동의 → **현재 로그인한 시드 계정 비밀번호 재확인** → F09 서버 검증 및 연결 저장 순서다. 실제 기관 본인인증 또는 MFA가 아니라 서비스 계정 재인증이라는 점을 화면에 명시한다.

MYDATA_CONNECTION 등록(최초 연결, 범위 변경, 만료 후 재연결, 명시적 갱신) 때마다 재인증한다. 다른 보호자의 ID/비밀번호는 받지 않는다. 유효 동의 범위의 이후 월별 수집마다 재인증하지 않는다. ANALYSIS와 FAMILY_SHARE는 별도 본인 동의로 관리한다. 서비스 Access/Refresh Token은 금융기관 토큰을 대체하지 않는다.

```mermaid
flowchart TD
  A[F11 기관 선택] --> B[모의 전송요구 / 수집 동의 확인]
  B --> C[현재 계정 비밀번호 재확인]
  C --> D[F09 서버 검증]
  D -->|실패| X[무변경 / 오류]
  D -->|성공| E[동의와 연결 원자적 저장]
  E --> F[분석 동의]
  F --> G[필요 시 상대 공유 동의]
  G --> H[BE2 허용 범위 수집]
```

## 1. 동의 유형

동의는 보호자 본인이 가족 단위로 등록한다. 세 유형은 각각 판정하며 서로를 대신하지 않는다.

| `consent_type` | 의미 | `scope_snapshot` | 기본 만료 |
| --- | --- | --- | --- |
| `MYDATA_CONNECTION` | 내 은행·카드 원천을 금융모의서버에서 수집하는 데 동의 | `{"sources":[{"institutionCode":"MOCK_BANK","sector":"BANK","dataTypes":["BANK_TRANSACTION"]},{"institutionCode":"MOCK_CARD","sector":"CARD","dataTypes":["CARD_STATEMENT"]}]}` | 등록 후 1년 (프로젝트 설정) |
| `ANALYSIS` | 수집한 내 정보를 가족 재무 분석에 사용하는 데 동의 | `{}` | 없음 (철회 전까지) |
| `FAMILY_SHARE` | 같은 가족의 다른 보호자가 내 금융정보를 조회하는 데 동의 | `{"level":"SUMMARY","recipientGuardianId":"uuid"}` 또는 DETAIL | 없음 (철회 전까지) |

- `SUMMARY`는 내 정보가 반영된 분석 요약·가용금액만 공유한다. `DETAIL`은 원천 거래 상세 열람까지 공유한다(요구사항 1.5).
- 수신자는 같은 가족의 현재 활성 상대 보호자여야 한다. 단독 보호자는 FAMILY_SHARE 등록 불가. SELF/NONE은 판정값이며 입력 level 아님. 탈퇴·교체·재합류 시 이전 공유권 자동 승계 금지.
- 기관 코드는 현재 Mock 시드의 MOCK_BANK, MOCK_CARD를 사용한다. BANK_TRANSACTION은 은행 계좌 목록/거래, CARD_STATEMENT는 카드 목록/청구서/청구 상세(할부·취소 포함)를 허용하는 자료 묶음이다. 별도 대출·보험·증권·연금 DataType은 추가하지 않는다. 기간·페이지·품질·저장은 BE2 책임이다.
- **MVP 범위:** 수집 범위는 기관·업권·자료 유형 단위다. 계좌·카드 개별 키 선택(`accountKeys`, `cardKeys`)은 후속 범위다. 미지원 개별 키 제한 요청은 422 UNSUPPORTED_SCOPE로 거부(제안), 기관 전체로 묵시적 확대 금지. B는 현재 시드에서 은행만 보유한다. 카드 미동의와 정상 카드 목록 0건의 별도 검수는 BE2 Fixture 협의.
- `policyVersion`은 서버 설정의 유형별 현재 약관 버전과 일치해야 한다. 다르면 `422 POLICY_VERSION_MISMATCH`(제안)다.

## 2. 금융기관 연결 (DB-05)

`finance_connections`는 보호자 × 기관 × 업권 연결이며 BE1만 쓴다(BE1-D4).

| 상태 | 의미 | 전환 |
| --- | --- | --- |
| `AVAILABLE` | 연결 가능한 모의 기관. 시드 준비, connected_at=NULL | 시드 |
| `CONNECTED` | 유효한 수집 동의에 포함된 연결 | F09 `MYDATA_CONNECTION` 등록 |
| `DISCONNECTED` | 철회·범위 제외·탈퇴로 명시 해제된 연결 | F10 철회, F07 탈퇴, 재동의 시 범위에서 빠진 연결 |

- 연결의 `expires_at`은 수집 동의의 `expires_at`과 같다. `expires_at <= now`이면 `status`가 `CONNECTED`여도 유효하지 않다(만료는 배치 없이 계산). F11 응답에는 EXPIRED(응답 전용 제안)로 표시한다. 재동의 시 connected_at/expires_at 갱신, disconnected_at=NULL. 기존 DB-05의 connected_at NOT NULL은 신규 마이그레이션에서 nullable 완화 제안. 연결 행 삭제 금지(FK 보존).
- `subject_key`는 Mock 정보주체 키이며 인증수단이나 실제 접근 토큰이 아니다. FE, JWT, AI, 로그에는 노출하지 않고 서버 내부 허용 DTO로 BE2에 제공한다. Mock 서버 간 인증/네트워크 통제는 BE2·인프라 담당과 별도 협의.

### 현재 Mock 시드 매핑

[Mock 시드 SQL](../../../infra/database/mock/migration/V2__insert_mock_demo_data.sql)에서 확인한 가상 식별자. 실제 연결 매핑은 BE2와 확인 후 시드한다.

| 보호자 | subjectKey | 기관 | 원천 |
| --- | --- | --- | --- |
| A | 3c59f1ef-a656-586c-9d7e-7374aebdc9ef | MOCK_BANK | DEMO-BANK-0 |
| A | 3c59f1ef-a656-586c-9d7e-7374aebdc9ef | MOCK_CARD | DEMO-CARD |
| B | 9905b8b9-e228-5e85-b25d-497aa0bba9f9 | MOCK_BANK | DEMO-BANK-1 |
| C | 미등록 | 미등록 | 추가 Fixture 협의 |

### F11 `GET /api/v1/finance-connections/me` (제안)

인증된 본인의 연결 가능 기관 목록이다. 실제 기관 검색 API가 아니며 subjectKey 및 타인 연결을 반환하지 않는다.

```json
{ "data": { "items": [ { "connectionId": "uuid", "institutionCode": "MOCK_BANK", "institutionName": "모의은행", "sector": "BANK", "status": "AVAILABLE", "expiresAt": null, "dataTypes": ["BANK_TRANSACTION"] } ] } }
```

## 3. 상태 판정

`finance_consents`에는 상태 컬럼이 없다. 응답과 판정에 쓰는 `status`는 다음 순서로 계산한다.

1. `revoked_at IS NOT NULL` → `REVOKED`
2. `expires_at IS NOT NULL AND expires_at <= now` → `EXPIRED`
3. 그 외 → `ACTIVE`

- 기존 동의 scope/약관/등록 시각을 덮어쓰지 않고 이력을 보존한다. 철회 시 revoked_at만 기록한다. 같은 `(family, user, type)`에는 ACTIVE 최대 1건이다.
- 동일 유효 동의 재요청은 기존 행 반환. 범위/약관 변경, 명시적 갱신, 만료 이후 재동의는 기존 ACTIVE 철회 및 새 행 추가. 이전 행이 동의 이력 증적이 된다.
- MySQL은 부분 UNIQUE를 지원하지 않으므로 가족 행 잠금으로 보장한다.

## 4. API

### F08 `GET /api/v1/families/{familyId}/finance-consents/me`

- 요청자가 활성 구성원이 아니면 `403`이다.
- 본인 동의 이력 전체를 최신순으로 반환한다. 동의가 없으면 `{"items": []}`이다.

`ConsentSummary`

```json
{ "consentId": "uuid", "consentType": "MYDATA_CONNECTION", "policyVersion": "mydata-2026.12",
  "scope": { "sources": [ … ] }, "status": "ACTIVE",
  "grantedAt": "…", "expiresAt": "…", "revokedAt": null }
```

### F09 `POST /api/v1/families/{familyId}/finance-consents`

요청 공통: consentType, policyVersion, scope. MYDATA_CONNECTION은 password 필수, 명시적 기간 갱신 renew=true 선택 필드(제안). 다른 유형에 password/renew 입력 금지.

```json
{
  "consentType":"MYDATA_CONNECTION",
  "policyVersion":"mydata-2026.12",
  "scope":{"sources":[{"institutionCode":"MOCK_BANK","sector":"BANK","dataTypes":["BANK_TRANSACTION"]}]},
  "password":"<current demo account password>"
}
```

1. 유효 JWT/세션 및 가족 소속 확인. MYDATA_CONNECTION은 인증 주체의 BCrypt password_hash와 재확인 비밀번호를 비교. 누락/형식 오류 400 INVALID_INPUT, 비밀번호 불일치 403 REAUTHENTICATION_FAILED(제안). 반복 실패 제한 적용. 비밀번호는 검증 후 버리고 증적·DB·응답·로그에 저장하지 않는다.
2. 가족 행 FOR UPDATE 후 현재 읽기로 소속·세션·약관·시각·scope를 재검증한다. BCrypt 계산은 잠금 밖에서 수행하되 검증 주체와 최종 요청이 일치해야 한다.
3. 수집 scope는 본인 연결 가능 기관·업권 및 해당 DataType, 올바른 subjectKey 검증. 없는 기관 422 SOURCE_NOT_AVAILABLE, 매핑/저장소 장애 503. 빈 sources·중복·알 수 없는 필드·잘못된 자료 조합 거부. FAMILY_SHARE 수신자는 현재 활성 상대 보호자만. scope를 정규화·정렬해 증적 저장.
4. 같은 유형/현재 유효 약관/정규 scope이며 renew=false 또는 생략이면 기존 ACTIVE 반환(200 제안). 이때도 수집 동의는 비밀번호 재확인 필요. 이력·accessVersion·기간 불변.
5. 변경/명시 갱신/만료 후 동의는 기존 ACTIVE 철회 및 새 행 생성(201). 만료 이력 보존.
6. MYDATA_CONNECTION이면 선택 연결 CONNECTED, 제외 연결 DISCONNECTED 및 시각 갱신. 동의와 연결을 동일 트랜잭션에서 원자적으로 저장한다.

응답 201 ConsentSummary 또는 동일 요청 200 ConsentSummary(공통 API 수정 제안). 재인증 실패·범위 검증 실패 시 모든 동의/연결 무변경. 멱등키를 필수로 추가하지 않는 기준안이며 동일 요청 처리 방식은 FE 협의.

### F10 `POST /api/v1/families/{familyId}/finance-consents/{consentId}/revoke`

1. 가족 행을 잠근 뒤 활성 소속과 현재 세션을 다시 확인한다. 비소속 403.
2. 본인 동의가 아니면 `404 NOT_FOUND`다.
3. 이미 `REVOKED`이거나 `EXPIRED`이면 변경 없이 현재 상태를 `200`으로 반환한다.
4. `revoked_at = now`를 기록한다. `MYDATA_CONNECTION`이면 관련 연결을 `DISCONNECTED`로 바꾼다.

응답은 `200 ConsentSummary`다.

- 철회 즉시 `getFinanceAccess` 결과와 `accessVersion`이 바뀐다.
- BE2·BE4는 이후 조회와 확정에서 철회 범위의 원천과 그 내용이 드러나는 분석 결과를 차단한다(요구사항 1.9).
- 이미 수집된 원천 사본의 삭제·보존 정책은 BE2와 협의한다.

## 5. 검수 기준

- 만료 시각과 같은 시각에는 `EXPIRED`로 판정한다.
- 철회한 수집 동의는 `getFinanceAccess`의 수집 대상에서 즉시 빠진다.
- B가 은행만 동의하면 B의 카드 연결은 `allowedSources`에 없다.
- 잘못된 비밀번호·타인 연결·미지원 개별 키 요청은 무변경.
- 동일 유효 동의는 consentId/accessVersion 유지, 변경/갱신은 새 행.
- 상대방 탈퇴·교체·재합류 후 이전 공유권 자동 복구 금지.
- 만료 F11 응답 EXPIRED, 철회 후 재동의 연결 가능, 유효 월별 수집에는 추가 재인증 없음.
- `FAMILY_SHARE`가 없는 상대방의 원천 상세 열람 레벨은 `NONE`이다.
- 다른 가족의 `consentId`로 철회하면 `403` 또는 `404`이고, 데이터는 변경되지 않는다.
