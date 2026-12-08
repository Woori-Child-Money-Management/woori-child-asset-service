# 인증 — 시드 계정 로그인, JWT, Refresh Token 및 로그아웃

[BE1 개요](README.md) · BE1-D1/D2/D9~D11 · 요구사항 1.1, 7.1, 7.7

> **구현 상태: `codex/auth-login`에서 시연용 로그인 구현 완료.**
>
> 서버에서 `auth.enabled=true`를 설정하면 F01·F02·F12~F14가 활성화된다. 프런트는 `VITE_AUTH_ENABLED=true`로 로그인 화면과 JWT 인증을 활성화한다. 로그인 기능을 끈 `local` 프로필에서만 기존 `X-Demo-Guardian-Id` 헤더 인증을 사용한다.
>
> 보호 API의 요청 주체는 인증된 `Principal`에서 가져온다. 로그인 모드에서는 JWT `sub`에 있는 보호자 ID를 사용한다.

## 1. 범위

우리WON뱅킹 슈퍼앱 내부 서비스로 가정하되 실제 SSO는 연동하지 않는다. F01 이메일·비밀번호 로그인이 슈퍼앱 인증을 대신한다. 시연은 로그인 후 모의 슈퍼앱 홈에서 시작할 수 있으나 인증을 우회하지 않는다.

- 구현: 시드 계정 로그인, JWT 발급·검증, Refresh Token Rotation, 서버 로그아웃, 현재 인증 세션 검사. 마이데이터 수집 동의는 [별도 동의 절차](consent.md#0-금융기관-연결-및-모의-본인확인)를 사용한다.
- 제외: 회원가입, 비밀번호 재설정, 아이디 찾기, SUSPENDED 계정 D, 정지·해제 API 및 관리자 기능, 실제 슈퍼앱 SSO, 별도 OAuth 서버, Redis.
- 로그인은 `ACTIVE` 계정에 허용한다. F02는 `users.status`를 반환한다. 정지 관리 기능은 범위에서 제외한다. 현재 인증 세션과 업무 권한은 반드시 검증한다.
- 실제 SSO 전환 시에는 슈퍼앱 토큰 검증·교환, 고객 식별 매핑 등을 별도로 설계한다.

## 2. 시드 계정

[로컬 Flyway 시드](../../../backend/src/main/resources/db/migration-local/V10__seed_be2_institution_demo_family.sql)가 엄마·아빠 시연 계정을 등록하고, V12에서 고정 ID를 기준으로 로그인 이메일을 변경한다. `DemoAccountPasswordInitializer`는 로그인 기능이 켜진 `local` 또는 `demo` 프로필에서 `DEMO_ACCOUNT_PASSWORD`를 읽고, 두 계정을 고정 사용자 ID로 찾아, 그중 `password_hash`가 비어 있는 계정에 BCrypt 해시를 저장한다. 비밀번호가 설정된 계정은 기존 해시를 유지한다.

| 시연 계정 | 화면 이름 |
| --- | --- |
| `mom@example.test` | 이서윤 |
| `dad@example.test` | 김도현 |

가족 역할은 실제 가족 소속에서 결정한다. 계정으로 로그인하면 현재 소속을 조회한다.

## 3. JWT 및 Refresh Token

| 항목 | Access Token | Refresh Token |
| --- | --- | --- |
| 형태 | HS256 JWT | SecureRandom 32바이트 이상 Base64URL 난수형 |
| TTL | 15분 | 최초 로그인부터 최대 7일, 절대 만료 |
| 갱신 | F12에서 새 JWT | 매 갱신 시 교체, 세션 만료 연장 없음 |
| FE 저장 | React 메모리 | HttpOnly Cookie |
| 전송 | Authorization: Bearer ... | 인증 API의 Cookie |
| 서버 저장 | 원문 미저장, sid로 세션 검증 | SHA-256 hex 해시만 DB 저장 |

`JWT_SECRET`에 디코딩 결과가 32바이트 이상인 Base64 서명 키를 설정한다. 여러 서버가 같은 인증 세션을 사용하려면 동일한 서명 키와 공통 DB를 사용한다. 현재 코드는 Access Token 15분과 세션 7일을 적용한다. 새 Access Token의 만료는 세션 만료를 넘기지 않는다. 인증 시각은 UTC 기준이다.

```json
{
  "sub": "550e8400-e29b-41d4-a716-446655440000",
  "iss": "child-asset-service",
  "aud": ["child-asset-api"],
  "sid": "550e8400-e29b-41d4-a716-446655440001",
  "iat": 1796288400,
  "exp": 1796289300
}
```

예시 숫자는 설명용이다. sub=users.id, sid=auth_sessions.id, iss=발급자, aud=사용 대상, iat/exp=UTC Epoch 초. HS256만 허용하고 서명, 필수 클레임, UUID, issuer, audience, 만료를 검증한다. `jti`는 발급 시마다 새 UUID를 넣는다. 가족·역할·동의·금융 원천 및 subjectKey는 JWT에 넣지 않는다. 서명형 JWT는 암호화가 아니다. Spring Security OAuth2 Resource Server의 NimbusJwtEncoder/Decoder를 사용한다.

## 4. 인증 API

기본 경로는 `/api/v1`이다. 인증 응답에는 `Cache-Control: no-store`를 적용한다.

### F14 GET /auth/csrf (공개)

성공 시 `200`과 `data: {headerName, token}`을 반환한다. 프런트는 로그인·갱신·로그아웃 전에 이 API를 호출하고, 발급된 `XSRF-TOKEN` 쿠키 값을 읽어 `X-XSRF-TOKEN` 헤더로 전송한다. CSRF 검증 실패는 `403 FORBIDDEN`이다.

### F01 POST /auth/login (공개 + CSRF)

요청 `{ "email": "mom@example.test", "password": "…" }`.

```json
{"data":{"accessToken":"…","tokenType":"Bearer","expiresAt":"2026-12-03T06:15:00Z","guardianId":"uuid"}}
```

성공 200과 Refresh Cookie 설정. 이메일·비밀번호를 검증하고 auth_sessions와 초기 refresh_tokens를 한 트랜잭션에서 생성한 후 응답. 기존 브라우저 세션이 있으면 F13 후 계정 전환 권장; 이전 유효 Cookie가 남아 있는 상태에서 로그인에 성공하면 이전 세션을 폐기하고 새 세션 생성. 실패 로그인으로 기존 세션을 임의 변경하지 않는다.

| 오류 | 응답 |
| --- | --- |
| 필수값/형식 오류 | 400 INVALID_INPUT |
| 계정 없음/비밀번호 불일치/발급 불가 | 401 UNAUTHENTICATED, 존재 여부 비노출 |
| CSRF 실패 | 403 FORBIDDEN |
| DB 장애 | 503 UPSTREAM_UNAVAILABLE |

`BCrypt.matches`로 비밀번호를 검증한다. 반복 로그인 실패 제한과 `429` 오류 정책은 후속 협의 항목이다.

### F02 GET /me (유효 Access Token 및 인증 세션)

```json
{"data":{"guardianId":"uuid","displayName":"보호자A","status":"ACTIVE","families":[{"familyId":"uuid","role":"OWNER","membershipStatus":"ACTIVE"}]}}
```

families에는 활성 및 LEFT 소속 이력 포함(활성 최대 1개). 과거 소속은 조회 권한을 부여하지 않는다. FE는 활성 가족 유무/역할에 따라 대시보드, 가족 만들기, 초대 수락 화면을 구성한다.

### F12 POST /auth/refresh (Refresh Cookie + CSRF)

만료된 Access Token 없이 호출할 수 있다. 성공 200은 F01과 같은 JSON 구조 및 새 Refresh Cookie. Rotation 절차:

1. Cookie 난수 원문을 SHA-256 해시로 변환하고 토큰 이력과 세션 ID를 찾는다.
2. 트랜잭션에서 auth_sessions 행을 FOR UPDATE 잠금 후 토큰과 세션을 현재 읽기로 재조회한다.
3. 세션 폐기·만료, 토큰 없음·만료는 401. 유효 세션에서 이미 사용한 토큰을 재사용하면 세션 전체를 폐기하고 401. 폐기 트랜잭션을 먼저 커밋하고 HTTP 오류로 변환한다(예외 롤백 방지).
4. 기존 토큰 used_at 기록, 새 난수 해시 행 삽입. 새 토큰 expires_at은 최초 세션의 절대 만료와 동일하다.
5. 커밋 후 새 Access Token·Refresh Cookie 응답. 갱신 401이면 FE 인증 데이터/쿠키 정리 및 재로그인, DB 장애는 503.

동시 요청은 세션 잠금으로 직렬화한다. 이미 사용된 토큰 해시를 세션 만료까지 보존한다. 응답 유실 및 여러 탭의 정상 경합도 재사용으로 오인되어 재로그인할 수 있으므로 FE 조율과 테스트가 필요하다. 이전 토큰으로 무조건 재시도하지 않는다.

### F13 POST /auth/logout (Refresh Cookie + CSRF)

만료된 Access Token 없이 호출 가능. 쿠키 값의 해시로 세션을 찾고, 유효한 세션의 `revoked_at`을 갱신한다. 사용 완료 토큰도 해당 세션을 찾을 수 있으면 폐기 가능. 미존재·만료·이미 폐기된 세션은 정보 노출 없이 204. 커밋 후 동일 Cookie 경로/속성으로 만료시키고 204(본문 없음). DB 장애는 503이며 서버 폐기 성공으로 표시하지 않는다. 요청 본문 sid/guardianId는 인증 근거가 아니다.

로그아웃한 세션의 JWT는 exp가 남아도 다음 보호 API 요청에서 401이다. 진행 중인 요청의 강제 취소를 보장하지 않으므로 주요 확정 직전에 재검증한다. 로그아웃은 가족 탈퇴나 금융정보 동의 철회가 아니다.

## 5. FE·Cookie·보안 설정

- 갱신 쿠키는 `child_asset_refresh`를 사용한다. 속성은 `HttpOnly`, `SameSite=Lax`, `Path=/api/v1/auth`이며 `Domain`을 생략한다. `Max-Age`는 세션 만료까지 남은 시간이고 `Secure`는 기본값으로 켜져 있다. 갱신 토큰 원문은 쿠키에만 담아 전달한다.
- FE/API 동일 Origin HTTPS 배포 권장. 로컬 Vite proxy 사용, Secure=false는 로컬 HTTP 프로필 한정. F01/F12/F13은 CSRF 검증 필수; F14 초기화 후 헤더 전송. Bearer 전용 업무 API는 Cookie로 인증하지 않으며 CSRF 예외를 해당 경로에 한정한다. 인증 쿠키 경로는 별도의 보안 체인에서 CSRF를 검증한다. Origin/CORS 허용 범위 제한.
- Access Token은 localStorage/sessionStorage/URL에 저장하지 않는다. 새로고침 시 F14 → F12 → F02. 인증 전용 클라이언트로 재귀 갱신 방지. 만료 401에서 한 번만 F12, 403은 갱신 금지. 동시 401은 같은 탭 single-flight; 다중 탭은 Web Locks 등 조율 검토(토큰 원문 공유 금지). 경합 실패 시 재로그인. 갱신 후 자동 재시도는 `GET`·`HEAD`에만 적용한다. 쓰기 요청은 처리 상태를 확인한 뒤 다시 시도하도록 안내한다.
- 로그아웃/계정 전환 시 사용자 캐시, 토큰, 화면 및 진행 중 요청 결과를 삭제/무시한다. 서버 폐기 실패 시 재시도/재로그인 안내. A/B 동시 시연은 별도 브라우저 프로필 권장.

## 6. DB 설계

공통 MySQL InnoDB를 사용한다. [Flyway V11](../../../backend/src/main/resources/db/migration/V11__create_auth_sessions.sql)에서 인증 테이블을 추가한다. UUID는 `CHAR(36)`, 시각은 UTC 기준 `DATETIME(6)`이다.

| auth_sessions | 타입·제약 |
| --- | --- |
| id | CHAR(36) PK |
| user_id | CHAR(36) NOT NULL FK users.id, INDEX |
| created_at | DATETIME(6) NOT NULL |
| expires_at | DATETIME(6) NOT NULL |
| revoked_at | DATETIME(6) NULL |

| refresh_tokens | 타입·제약 |
| --- | --- |
| id | CHAR(36) PK |
| session_id | CHAR(36) NOT NULL FK auth_sessions.id, INDEX |
| token_hash | CHAR(64) NOT NULL UNIQUE |
| issued_at | DATETIME(6) NOT NULL |
| expires_at | DATETIME(6) NOT NULL |
| used_at | DATETIME(6) NULL |

세션별 현재 유효 Refresh Token 최대 1개를 행 잠금으로 보장한다. 사용 완료 토큰은 세션 만료까지 보존해야 재사용 감지가 가능하다. 만료·폐기 인증 이력 정리 정책은 후속 협의 항목이다.

## 7. 보호 API 검증

```mermaid
flowchart TD
  A[Bearer JWT] --> B[서명 / 필수 클레임 / 만료 검증]
  B --> C[sid로 DB 세션 확인: sub 일치 / 미폐기 / 미만료]
  C --> D[SecurityContext / CurrentGuardian]
  D --> E[가족 소속 / 역할 / 동의 / 대상 자원 인가]
```

SessionCreationPolicy.STATELESS는 Servlet 세션 미사용이며 DB 인증 세션 조회와 양립한다. JWT 또는 세션 실패 401, 업무 권한 없음 403, 필수 DB 조회 장애 503. AuthenticationEntryPoint/AccessDeniedHandler도 공통 오류 응답을 사용한다. 정지 계정 별도 검사는 하지 않지만 sid 유효성 검사와 현재 업무 인가는 생략하지 않는다. JWT sub를 @CurrentGuardian UUID로 전달하며 FE/LLM 입력 ID를 인증 주체로 신뢰하지 않는다. 헬스·F14 공개, F01 공개+CSRF, F12/F13 Cookie+CSRF 검증, 나머지 인증 필요. 보호 API에는 Refresh Cookie를 인증수단으로 사용하지 않는다.

## 8. 검수

- A/B JWT sub 및 F02 화면·권한 분리. 미인증/변조/issuer·aud 불일치/만료/폐기 세션 401.
- A 노드 로그인 → B 노드 갱신·로그아웃. 기존 JWT 차단, 이전 Refresh 재사용 시 세션 폐기 커밋.
- 7일 절대 만료 및 exp 경계, 동시 갱신에서 유효 토큰 최대 1개, 갱신·로그아웃 경합.
- CSRF 누락 거부, Cookie 보안 속성, 토큰·비밀번호 원문 미저장/미로깅.
- A 로그아웃 후 B 로그인 시 A 캐시 미노출. 가족 탈퇴·동의 철회는 별도 권한 검증으로 반영.
