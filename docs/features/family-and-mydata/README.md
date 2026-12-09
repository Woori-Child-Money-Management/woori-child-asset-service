# BE1 기능 명세 및 구현 계획 — 인증·가족·마이데이터 동의

**v1.0 · BE1 최종 설계 기준안 · 2026-12-03** · BE1 내부 정책 확정, 공통 API·DB·모듈 연동은 팀 리뷰 후 확정. 기준 develop 커밋: `0c55cdcebc904b32eb0177ec883cef93f86b0212`.

> **구현 상태 (2026-12-03, 브랜치 `feat/be1-finance-consent`, [DEC-BE1-003](../../decisions.md#dec-be1-003-로그인-보류-기간의-be1-구현-기준))**
>
> - **구현:** F03~F07 가족·초대·탈퇴, F08~F11 동의·연결, 탈퇴 시 동의 철회, `FamilyAccessApi`·`FinanceAccessApi`, BE2 접근 인터페이스 어댑터, V4 마이그레이션(BE4 V3 다음), `local` 데모 시드.
> - **보류(미구현):** 로그인 전체(F01·F02·F12~F14, JWT, Refresh Token, CSRF, `auth_sessions`·`refresh_tokens`)와 수집 동의의 비밀번호 재확인. 관련 설계는 [auth.md](auth.md)에 로그인 구현 시 적용할 안으로 남긴다.
> - **임시 인증:** `local` 프로필에서만 `X-Demo-Guardian-Id` 헤더로 보호자를 지정한다([auth.md 상단](auth.md)).
> - **미구현 연동:** BE2 `FinanceMonthlyQueryService.ScopeAccess`([finance-access-api.md §7](finance-access-api.md#7-be2-접근-인터페이스-어댑터-구현)).

## 1. 담당 기능

| 기능 | 설명 | 상세 명세 |
| --- | --- | --- |
| 인증 (**보류**) | 슈퍼앱 인증을 대체하는 시드 계정 로그인, JWT, Refresh Token Rotation, 인증 세션 폐기·로그아웃. 이번 구현에서 제외, `local` 데모 헤더로 대체 | [auth.md](auth.md) |
| 가족·보호자 관계 | 가족 생성, 보호자 초대·수락, 탈퇴와 모임장 승계, 역할별 권한 | [family.md](family.md) |
| 마이데이터 동의 | 기관 선택·모의 전송요구 확인, 보호자별 수집·분석·공유 동의, 철회·만료, 금융기관 연결(DB-05) | [consent.md](consent.md) |
| 모듈 공개 인터페이스 | BE2·BE3·BE4용 가족 소속·권한 판정과 `getFinanceAccess` | [finance-access-api.md](finance-access-api.md) |
| 공통 기반 | `{data}` 응답, 오류 형식과 `traceId`, JWT 보안 설정, Flyway 순서 조율 | 이 문서 §5 |

마이데이터 업무 분장은 [DEC-BE1-BE2-001](../../decisions.md#dec-be1-be2-001-마이데이터-업무-분장-변경)을 따른다. **원천 데이터 준비·HTTP 수집·기술적 검증·정규화·저장·재무 분석은 모두 BE2가 담당한다.** BE1은 동의와 허용 범위, 연결 정보를 제공한다. DB-05 쓰기는 BE1, DB-07~13 쓰기는 BE2로 정리하되 FK와 마이그레이션 순서는 팀 합의가 필요하다.

```mermaid
flowchart TD
  FE[React 슈퍼앱 모의 화면] --> BE1[BE1 인증 / 가족 / 동의]
  BE1 --> DB[(서비스 MySQL)]
  BE1 --> ACCESS[FamilyAccessApi / FinanceAccessApi]
  BE2[BE2 수집 및 분석] --> ACCESS
  BE2 -->|허용 범위 HTTP| MOCK[독립 Mock MyData]
  MOCK --> M[(Mock DB)]
  BE2 --> DB
  BE3[BE3 추천] --> ACCESS
  BE4[BE4 공동 확인] --> ACCESS
```

[BE2 수집 명세](../household-finance/mydata-collection/README.md), [공통 API §3.2](../../api-spec.md#32-be2--독립-mock-mydata-http-제안) 기준: `BANK_TRANSACTION`은 은행 계좌 목록·입출금내역, `CARD_STATEMENT`는 카드 목록·청구서·청구 상세(할부·취소 포함). 대출·보험·증권·연금 및 현재 잔액 전용 API는 수집 범위 외. 최근 3개 완료월과 월별 품질·페이지네이션은 BE2 책임이다. 월 가용금액은 월평균 소득 − 월평균 고정지출이며 안전한 최대 납입액을 보장하지 않는다.

## 2. BE1 설계 결정

| ID | 결정 | 근거 | 상태 |
| --- | --- | --- | --- |
| BE1-D1 | **회원가입 API를 만들지 않는다.** 서비스는 우리은행 슈퍼앱 안의 서비스로 가정한다. 슈퍼앱이 인증한 고객은 시드 계정으로 대체한다. `F01` 로그인은 슈퍼앱 SSO를 흉내 낸 것이며 `ACTIVE` 사용자에게만 JWT를 발급한다. | 슈퍼앱 내 서비스는 별도 ID·비밀번호를 받지 않고 슈퍼앱의 고객 인증을 이어받는다. `users.password_hash`는 nullable로 외부 인증 전환을 허용한다. | BE1 확정 |
| BE1-D2 | 모든 모듈은 검증된 JWT `sub`(`users.id`)를 인증 주체로 사용하고 `sid`로 세션을 확인한다. 실제 슈퍼앱 연동은 별도 신뢰 인증·고객 매핑 계약을 설계한다. | 인증 방식 교체 시 영향 최소화 | BE1 확정 |
| BE1-D3 | Mock 정보주체 매핑은 `finance_connections.subject_key`에 저장한다. 보호자 × 기관 × 업권 연결 단위로 보관한다. | 실제 마이데이터도 고객 × 기관 연결 단위로 기관이 발급한 접근 토큰을 보관한다. `subject_key`는 Mock 정보주체 식별자이며 실제 접근 토큰이나 인증수단이 아니다. 동의 증적(`scope_snapshot`)과 기술 연결 정보를 분리하고, 내부 `users.id`를 외부에 노출하지 않는다. | BE1 확정 · BE2 공유 |
| BE1-D4 | **DB-05 `finance_connections`의 쓰기는 BE1이 맡는다.** 연결 가능 기관은 시드로 준비한다(`AVAILABLE`). 수집 동의를 등록하면 `CONNECTED`, 철회·탈퇴 시 `DISCONNECTED`로 바꾼다. 만료는 판정 시 계산한다. BE2는 `getFinanceAccess` 응답의 `connectionId`·`subjectKey`를 읽기만 한다. | `finance_collection_runs.connection_id` FK가 BE2 수집 전에 행이 있어야 한다. 쓰기 주체를 하나로 둬 중복 생성을 막는다. | BE2 합의 필요 |
| BE1-D5 | 한 가족의 활성 보호자는 최대 2명이다. 한 사용자는 동시에 활성 가족 1개에만 속한다. | 요구사항 4.13·6.10의 "서로 다른 두 명 또는 단독 보호자" 기준 | BE1 확정 |
| BE1-D6 | **모임장 탈퇴 시 남은 활성 보호자가 자동으로 모임장을 승계한다.** 혼자인 모임장이 탈퇴하면 가족은 비활성(활성 구성원 0명)이 되고 데이터는 보존된다. | 정원이 2명이라 승계 대상이 명확하고 위임 API가 필요 없다. 모임장 전용 기능(초대·최초 구성)이 막히는 상태를 방지한다. | BE2·BE4 공유 |
| BE1-D7 | 탈퇴하면 그 가족에서 탈퇴자의 활성 동의를 자동 철회하고 연결을 해제한다. | 요구사항 1.10 탈퇴자 접근 차단, 1.9 철회 범위 정보 차단 | BE1 확정 |
| BE1-D8 | 가족 구성 변경(수락·탈퇴·승계)과 동의 변경(등록·철회)은 `families` 행 잠금으로 직렬화한다. 다른 모듈의 확정 트랜잭션도 같은 잠금으로 검증한다. 공동 확인 무효화는 `accessVersion` 비교로 감지한다. | 요구사항 7.1 권한 상실 직전 저장 차단, 6.11 보호자 구성 변경 시 기존 승인 무효 | BE2·BE4 합의 필요 |
| BE1-D9 | Access Token HS256 기본 15분, 난수형 Refresh Token, 최초 로그인부터 최대 7일. | 자동 갱신 및 기간 제한 | BE1 확정 |
| BE1-D10 | Rotation·재사용 감지·서버 로그아웃, 공통 MySQL 세션, HttpOnly Cookie·CSRF 방어. Redis 제외. | 이중화 및 세션 폐기 | BE1 확정 / FE·인프라 협의 |
| BE1-D11 | 정지 계정 D, SUSPENDED 관리, 관리자 API 제외. 기존 users.status/F02 status는 ACTIVE로 호환 유지. | 핵심 기능 집중 | BE1 확정 |
| BE1-D12 | ~~MYDATA_CONNECTION 등록 때 현재 보호자의 비밀번호 재확인.~~ 로그인 보류로 재확인 제거(DEC-BE1-003). 실제 기관 인증·전송요구·기관 토큰 연동 제외. | 모의 업무 흐름 | BE1 확정 / FE 계약 협의 |
| BE1-D13 | FAMILY_SHARE 수신 보호자 명시, 탈퇴·교체·재합류 시 이전 공유권 자동 승계 금지. | 정보 노출 방지 | 설계 기준 / BE2·FE 협의 |
| BE1-D14 | 동일한 유효 동의 재요청은 기존 행 반환, 변경·명시 갱신·만료 후 동의는 새 행. | 불필요한 권한 버전 변경 방지 | 설계 기준 / FE 협의 |
| BE1-D15 | 저장 연결 상태와 만료 판정 분리. 만료 배치 없음. | 최신 권한 확인 | 설계 기준 |
| BE1-D16 | accessVersion에 가족·동의·유효 연결·허용 범위 반영. | 동시성·승인 일관성 | 설계 기준 / BE2·BE4 협의 |

## 3. API 요약

기본 경로는 `/api/v1`이다. `F01`~`F10`은 [API 명세 §2](../../api-spec.md#2-be1-인증가족동의)를 따른다. 굵게 표시한 항목은 신규 제안이며 공통 API 명세 §2에 제안으로 반영했다. FE·관련 담당 리뷰 후 확정한다.

| ID | Method / URI | 권한 | 상세 |
| --- | --- | --- | --- |
| F01 | `POST /auth/login` | 공개 + CSRF | [auth.md](auth.md) |
| F02 | `GET /me` | 인증 | [auth.md](auth.md) |
| F03 | `POST /families` | 인증, 활성 가족 없음 | [family.md](family.md) |
| F04 | `GET /families/{familyId}` | 활성 구성원 | [family.md](family.md) |
| F05 | `POST /families/{familyId}/invitations` | 모임장 | [family.md](family.md) — **응답에 `inviteToken` 추가** |
| F06 | `POST /family-invitations/accept` | 초대 대상 본인 | [family.md](family.md) |
| F07 | `DELETE /families/{familyId}/members/me` | 활성 구성원 | [family.md](family.md) — 승계 규칙 |
| F08 | `GET /families/{familyId}/finance-consents/me` | 활성 구성원 | [consent.md](consent.md) |
| F09 | `POST /families/{familyId}/finance-consents` | 활성 구성원 | [consent.md](consent.md) — 동일 요청 200. password는 받지 않음(DEC-BE1-003) |
| F10 | `POST /families/{familyId}/finance-consents/{consentId}/revoke` | 동의 본인 | [consent.md](consent.md) |
| **F11** | `GET /finance-connections/me` | 인증 | [consent.md](consent.md) — 연결 가능 기관 목록 |
| **F12** | `POST /auth/refresh` | Refresh Cookie + CSRF | [auth.md](auth.md) — **보류** |
| **F13** | `POST /auth/logout` | Refresh Cookie + CSRF | [auth.md](auth.md) — **보류** |
| **F14** | `GET /auth/csrf` | 공개 | [auth.md](auth.md) — CSRF 초기화, **보류** |

F11~F14 ID는 공통 API 명세에 반영 전 중복 확인이 필요하다.

## 4. 데이터 모델과 마이그레이션

BE1 기존 테이블은 `V2__create_service_schema.sql`의 DB-01~06이다. 아래 보완은 `V4__be1_family_consent.sql`로 적용했다(이메일·초대 토큰 UNIQUE, 소속 조회 인덱스, DB-05 `subject_key`·`resource_keys`·UNIQUE(user_id, institution_code, sector)·`connected_at` NULL 허용, 동의 조회 인덱스). 인증 테이블 2개는 로그인 보류로 제외했다. BE4가 V3를 먼저 사용해 BE1 보완은 V4다. 기존 적용 SQL은 변경하지 않는다. 버전 번호는 다른 담당의 신규 마이그레이션과 충돌하지 않게 팀에서 조율한다.

| 대상 | 변경 | 이유 |
| --- | --- | --- |
| `users` | `UNIQUE (email)` | 로그인 키 중복 방지 |
| `family_invitations` | `UNIQUE (token_hash)` | 초대 토큰 조회와 충돌 방지 |
| `family_members` | `INDEX (user_id, status)` | 사용자의 활성 가족 조회 |
| `finance_consents` | `INDEX (family_id, user_id, consent_type)` | 유효 동의 조회 |
| `finance_connections` | `ADD subject_key VARCHAR(128) NULL`, `UNIQUE (user_id, institution_code, sector)` | BE1-D3 Mock 정보주체 매핑, 보호자 × 기관 × 업권 연결 1건; AVAILABLE을 위해 connected_at nullable 변경 |
| `auth_sessions` (신규) | UUID PK, user_id FK, created_at/expires_at/revoked_at | 인증 세션 폐기 및 유효성 검증 |
| `refresh_tokens` (신규) | UUID PK, session_id FK, UNIQUE(token_hash), issued_at/expires_at/used_at | Rotation과 재사용 감지 |

신규 DB 번호는 기존 DB-01~51과 충돌하지 않도록 팀에서 부여한다. 상세 타입은 [auth.md](auth.md#6-db-설계)를 따른다.

상태값은 `VARCHAR`에 아래 값을 저장한다. 새 상태 컬럼은 추가하지 않는다.

| 테이블.컬럼 | 값 |
| --- | --- |
| `users.status` | `ACTIVE`만 사용 (기존 호환 필드) |
| `family_members.role` | `OWNER`, `INVITED_GUARDIAN` |
| `family_members.status` | `ACTIVE`, `LEFT` |
| `family_invitations.status` | `PENDING`, `ACCEPTED`, `CANCELED` (만료는 `expires_at`으로 판정하고 응답에 `EXPIRED`로 표시) |
| `finance_connections.status` | `AVAILABLE`, `CONNECTED`, `DISCONNECTED` |
| `finance_connections.sector` | `BANK`, `CARD` |
| `finance_consents.consent_type` | `MYDATA_CONNECTION`, `ANALYSIS`, `FAMILY_SHARE` |

`families`에는 상태 컬럼이 없다. 활성 구성원이 0명인 가족을 비활성으로 판정한다. `finance_consents`의 상태는 `revoked_at`, `expires_at`으로 계산한다([consent.md](consent.md#3-상태-판정)).

## 5. 공통 기반 (BE1 선행 제공)

모든 모듈이 사용하는 공통 코드라서 BE1이 먼저 만들어 공유한다. 적용 전에 팀에 공지한다.

- **응답:** 성공 시 `{"data": …}`. 오류 시 `{"code","message","details","traceId"}`. `GlobalExceptionHandler`가 `BusinessException(ErrorCode)`를 [API 명세 §1](../../api-spec.md#1-공통-계약)의 상태 코드로 변환한다.
- **traceId:** 요청마다 UUID를 생성해 MDC와 `X-Trace-Id` 응답 헤더에 넣는다. 로그에 토큰·비밀번호·금융 원천을 남기지 않는다.
- **보안 (구현):** F03~F11 경로만 인증 필요, 헬스 공개, 나머지 denyAll. 미인증 401·권한 없음 403을 공통 오류 JSON으로 응답한다. 인증 주체는 `local` 프로필의 `X-Demo-Guardian-Id` 헤더로만 만들며, CSRF는 쿠키 인증이 없으므로 로그인 구현 때 다시 결정한다.
- **보안 (로그인 구현 시 설계안):** 기존 `SecurityConfig` denyAll을 명시적 공개 경로 + 보호 API 인증으로 전환. 헬스·F14 공개, F01 공개+CSRF, F12/F13 Cookie+CSRF 검증, 나머지 JWT와 DB 세션 검증. `AuthenticationEntryPoint` 및 `AccessDeniedHandler`도 공통 오류 JSON 사용. HS256 키 및 공통 RDS를 두 노드가 공유한다. Servlet 세션은 사용하지 않는다. 전역 CSRF disable 금지.
- **현재 사용자:** 컨트롤러는 `@CurrentGuardian UUID guardianId`로 받는다. 요청 본문의 사용자 ID는 신뢰하지 않는다.
- **시각:** UTC 보안 Clock으로 JWT·인증 세션·초대·동의 만료를 판정한다. BE2 시연용 업무 기준일과 분리한다.
- **공개 API 경로 확인:** BE3 상품 조회처럼 공개 API가 필요하면 담당자가 `SecurityConfig` 허용 목록에 추가를 요청한다.

## 6. 패키지 구조

```
com.woori.childasset
├─ global/
│  ├─ config/      SecurityConfig, JwtConfig, ClockConfig
│  ├─ web/         ApiResponse, ErrorResponse, GlobalExceptionHandler, TraceIdFilter
│  ├─ error/       ErrorCode, BusinessException
│  └─ security/    CurrentGuardian, CurrentGuardianArgumentResolver
├─ auth/           AuthController, AuthService, JwtTokenIssuer, User, UserRepository, DemoAccountSeeder,
│                  AuthSession, RefreshToken, SessionService
├─ family/
│  ├─ api/         FamilyAccessApi, FamilyMembership, FamilyRole, FamilyPermission   ← 공개
│  └─ (internal)   FamilyController, InvitationController, FamilyService, InvitationService,
│                  Family, FamilyMember, FamilyInvitation, Repository
└─ consent/
   ├─ api/         FinanceAccessApi, FinanceAccess, GuardianAccess, AllowedSource, ConsentRef, ShareLevel ← 공개
   └─ (internal)   ConsentController, ConnectionController, ConsentService, ConnectionService,
                   FinanceConsent, FinanceConnection, ConsentScope, Repository
```

다른 모듈은 `family.api`, `consent.api` 패키지만 참조한다. BE1 엔티티와 Repository를 직접 사용하지 않는다.

## 7. 구현 순서와 완료 조건

| 단계 | 내용 | 완료 조건 |
| --- | --- | --- |
| 1 | 공통 응답·오류·traceId, 보안 설정(데모 헤더) | 미인증 보호 API 401, 오류 JSON이 명세와 일치 — **완료** |
| 2 | V4 마이그레이션(BE1) | `ddl-auto: validate` 통과 — **완료**. 로그인(F01·F02)은 **보류** |
| 2-1 | F12~F14, 세션·Rotation | **보류**(로그인 구현 시 진행) |
| 3 | F03~F07 | 타 가족 접근 403, 정원·중복 소속·만료 초대 거부, 승계와 탈퇴자 차단 — **완료** |
| 4 | F08~F11, 연결 상태 전환 | 철회·만료 즉시 반영, 초대 수락만으로 동의 미생성 — **완료** |
| 5 | `FamilyAccessApi`, `FinanceAccessApi` | 부분 허용 범위가 정확함, 철회 선행 커밋 시 확정 차단, 확정 선행 시 이후 철회 반영, BE2 어댑터 — **완료** |
| 6 | 시연 데이터, 문서 갱신 | 시연 가족(A: 은행·카드, B: 은행만)을 재현할 수 있음 — **완료** |

## 8. 테스트 계획

| 검증 | 사례 |
| --- | --- |
| 단위 | JWT/세션 만료, 동의 상태 판정(만료 경계 `expires_at == now`는 만료), 범위 검증, 권한표, `accessVersion` 변화 |
| API (`@WebMvcTest`/MockMvc) | 401·403·404·409 계약, 타 가족 ID 지정, 초대 보호자의 초대 시도, 철회 후 F08 상태 |
| MySQL 통합 (`@Tag("integration")`) | V4 적용, 이메일·토큰 UNIQUE, 동시 수락 2건 중 1건만 성공, Refresh 경합·폐기 커밋, 철회와 `getFinanceAccessForUpdate` 직렬화 |

```powershell
cd backend
./gradlew.bat test
./gradlew.bat integrationTest
./gradlew.bat --no-daemon build
```

## 9. 협의 필요 사항

| 항목 | 내용 | 담당 |
| --- | --- | --- |
| DB-05 쓰기 책임 | BE1-D4 합의, `finance_collection_runs.connection_id` 사용 방식 | BE1·BE2 |
| `subject_key` 값 | Mock 시드(`infra/database/mock/migration/V2__insert_mock_demo_data.sql`)의 정보주체 키와 기관 코드를 BE1 시드와 일치시킨다 | BE1·BE2 |
| 수집 가능 판정 | 수집 대상 = `MYDATA_CONNECTION`과 `ANALYSIS`가 모두 유효한 보호자 ([finance-access-api.md](finance-access-api.md#4-판정-규칙)) | BE1·BE2 |
| 권한표 | 초대 보호자의 재무 분석 확정 권한 | BE1·BE2 |
| 확정 시 잠금·버전 | `getFinanceAccessForUpdate` 호출 위치, `accessVersion` 저장·비교 | BE1·BE2·BE4 |
| 승계·탈퇴 영향 | 진행 중인 최초 확인(G05)·변경 승인(R06) 무효화, 알림 수신 대상 | BE1·BE2·BE4 |
| 계좌·카드 단위 선택 | MVP는 기관·업권 단위 동의이며 개별 키 선택은 후속 | BE1·BE2·FE |
| 공통 API 명세 반영 | F05 `inviteToken`, F11(F12~F14는 로그인 보류), F09 renew 및 200(password 제거), Cookie·CSRF·신규 오류 코드 | BE1·FE |
| 문서 정합성 | [plan-review README](../plan-review/README.md) 17·20행과 [change-detection.md](../plan-review/change-notification/change-detection.md) 5행의 "BE1 수집" 표현을 [마이데이터 업무 분장 변경](../../../AGENTS.md)에 맞춰 BE2로 정정함. BE4 리뷰 확인 필요 | BE4 |

## 10. 추가 팀 리뷰 및 적용 범위

- BE1·FE·인프라: 동일 Origin HTTPS 구성, Refresh Cookie 및 CSRF, 갱신 single-flight/다중 탭, 계정 전환 시 사용자 캐시 정리.
- BE1·DB: 인증 테이블 신규 번호와 Flyway 버전, DB-05 subject_key 및 connected_at 제약 변경. DB-07~13 저장 책임과 FK는 BE2와 합의.
- BE1·BE2·BE4: 공유 수신자, 합산 결과 노출, 동의 철회 후 원천 보존/접근 판정, 접근 버전 및 확정 시 잠금. 당월 수집·수집 시작점은 BE2 협의.
- BE1·BE3: 실제/모의 상품 가입과 추가 인증이 후속 범위에 들어올 경우 별도 계약.

설계 기준안은 PR #31로 반영했고, 구현은 `feat/be1-finance-consent` 브랜치에서 진행했다. 구현 범위와 보류 항목은 상단 구현 상태와 DEC-BE1-003을 따른다.
