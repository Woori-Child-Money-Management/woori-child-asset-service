# 가족·보호자 관계

[BE1 개요](README.md) · 관련 결정 BE1-D5, BE1-D6, BE1-D7, BE1-D8 · 요구사항 1.2, 1.3, 1.10

## 1. 규칙

- 가족의 활성 보호자는 최대 2명이고, 역할은 `OWNER` 1명과 `INVITED_GUARDIAN` 최대 1명이다.
- 한 사용자는 동시에 활성 가족 1개에만 속한다.
- 초대를 수락해도 동의는 생기지 않는다. 동의는 본인이 별도로 등록한다. 자녀는 BE2 목표 관리 대상이며 별도 로그인 주체가 아니다. 재합류 시 이전 동의·공유·승인은 재활성화하지 않는다.
- 가족 구성을 바꾸는 쓰기(생성 제외)는 트랜잭션 처음에 `SELECT … FROM families WHERE id = ? FOR UPDATE`로 가족 행을 잠근다. 다른 모듈의 확정 검증과 같은 잠금을 공유한다([finance-access-api.md](finance-access-api.md#5-잠금과-재검증)).
- 사용자 활성 가족 1개 제약은 users 행 잠금 후 확인한다. 생성은 users, 수락·탈퇴는 families → users 순서. 잠금 후 현재 읽기로 조건을 재검증한다. JWT sub와 유효 세션에서 요청자를 구한다.

## 2. 역할별 권한

`FamilyPermission`으로 정의하고 `FamilyAccessApi.requirePermission`으로 판정한다. 다른 모듈의 권한 이름은 각 담당과 확정한다.

| 권한 | OWNER | INVITED_GUARDIAN | 사용처 |
| --- | :-: | :-: | --- |
| `VIEW_FAMILY` 가족·자녀·목표·대시보드 조회 | ✅ | ✅ | BE1·BE2·BE4 |
| `INVITE_GUARDIAN` 보호자 초대 | ✅ | ❌ | BE1 |
| 가구 재무 분석 시작 | ✅ | — | BE2 시작 API는 모임장과 현재 동의 상태를 검증 |
| `CONFIRM_ANALYSIS` 재무 분석 확정 | ✅ | ❌ | BE2 |
| `MANAGE_CHILD_GOAL` 자녀·목표 작성 | ✅ | ❌ (최초 구성은 모임장만, 요구사항 1.3) | BE2 |
| `CONFIGURE_INITIAL_PLAN` 최초 포트폴리오 구성·편집 | ✅ | ❌ (요구사항 4.6) | BE3 |
| `APPROVE_PLAN` 계획 최종 확정 및 유지 결정 | ✅ | ❌ | BE4 |
| `REQUEST_REVIEW` 감액 검토 요청 | ✅ | ✅ | BE4 |

G05 최초 확정은 모임장 전용 `CONFIGURE_INITIAL_PLAN`을 사용한다. H05 분석 확정과 R06 변경안 적용은 현재 모임장 권한을 검증한다. 초대 보호자의 최초 이후 목표 수정 권한은 BE2 협의. 권한은 원천 금융정보 열람과 별개다. 다른 보호자의 원천·요약 조회는 [동의](consent.md)의 `FAMILY_SHARE`로 판정한다.

## 3. API

### F03 `POST /api/v1/families`

- 요청은 빈 객체 `{}`다. users 행 잠금 후 활성 소속을 현재 읽기로 확인한다.
- 요청자에게 활성 가족이 있으면 `409 ALREADY_IN_FAMILY`(제안 코드)다.
- `families`를 생성하고 요청자를 `OWNER`/`ACTIVE`로 등록한다.
- 응답은 `201 FamilyDetail`이다.

`FamilyDetail`

```json
{ "familyId": "uuid", "myRole": "OWNER",
  "members": [ { "guardianId": "uuid", "displayName": "보호자A", "role": "OWNER", "membershipStatus": "ACTIVE", "relationship": null } ],
  "pendingInvitation": { "invitationId": "uuid", "status": "PENDING", "expiresAt": "…" } }
```

- `members`는 활성 구성원만 포함한다.
- `pendingInvitation`(nullable)은 제안 필드이며 모임장에게만 채운다.

### F04 `GET /api/v1/families/{familyId}`

- 요청자가 해당 가족의 활성 구성원이 아니면 `403 FORBIDDEN`이다. 존재하지 않는 가족도 `403`으로 응답해 존재 여부를 드러내지 않는다.

### 보호자 관계 등록 `PUT /api/v1/families/{familyId}/members/me/relationship`

- 요청은 `{"relationship":"MOTHER"}` 또는 `{"relationship":"FATHER"}`다. 이름은 계정의 기존 정보를 사용한다.
- 활성 구성원이 본인의 관계를 등록하거나 수정한다. 미등록 관계는 `null`이고 가족 내 권한은 기존 `role`로 관리한다.
- 성공 시 `200 FamilyDetail`을 반환한다. 관계 값이 누락되거나 지원 범위를 벗어나면 `400 INVALID_INPUT`, 활성 구성원이 아니면 `403 FORBIDDEN`이다.

### F05 `POST /api/v1/families/{familyId}/invitations`

요청 `{ "inviteeEmail": "…" }`

1. 가족 행을 잠그고 `INVITE_GUARDIAN` 권한을 확인한다. 없으면 `403`.
2. 활성 구성원이 이미 2명이면 `409 FAMILY_FULL`(제안).
3. 초대 대상이 없거나, `ACTIVE`가 아니거나, 이미 활성 가족이 있거나, 본인이면 `422 INVITEE_NOT_ELIGIBLE`(제안). 하나의 코드로 응답해 사유를 드러내지 않는다.
4. 이 가족의 기존 `PENDING` 초대는 `CANCELED`로 바꾼다. 가족당 대기 초대는 1건이다.
5. 32바이트 난수 토큰을 만들고, SHA-256 hex(64자)를 `token_hash`에 저장한다. `invitee_user_id`를 기록하고 `expires_at = now + 72h`로 둔다.

응답 `201 { invitationId, status: "PENDING", expiresAt, inviteToken }`

- `inviteToken` 원문은 이 응답에서만 한 번 반환한다(공통 명세 대비 추가 필드).
- MVP는 메일·푸시를 발송하지 않는다. FE가 초대 링크를 공유한다. URL fragment 방식 우선 검토, 토큰을 읽은 즉시 주소에서 제거하고 로그/외부 Referer 노출 방지. 로그인 전후 필요한 짧은 기간에만 제한적으로 보관한다.

### F06 `POST /api/v1/family-invitations/accept`

요청 `{ "token": "…" }`

- `GET /api/v1/family-invitations/received`는 현재 보호자에게 온 미만료 `PENDING` 초대의 ID, 상태, 만료 시각을 반환한다.
- `POST /api/v1/family-invitations/{invitationId}/accept`는 받은 초대를 ID로 수락한다. 링크 수락과 동일한 대상자·만료·가족 상태·정원 검사를 적용한다.

1. `token_hash`로 초대를 찾는다.
2. 대상 가족 행을 잠그고, 이어서 요청자 `users` 행을 잠근다. 초대/소속을 현재 읽기로 재조회한다.
3. 다음 중 하나라도 해당하면 `422 INVITATION_INVALID`(제안)다.
   - 초대 없음
   - `status != PENDING`
   - `expires_at <= now`
   - `invitee_user_id != 요청자`
   - 활성 OWNER 없는 비활성 가족
4. 요청자에게 활성 가족이 있으면 `409 ALREADY_IN_FAMILY`, 정원이 찼으면 `409 FAMILY_FULL`이다.
5. `family_members`에 `INVITED_GUARDIAN`/`ACTIVE`를 추가한다.
   - 같은 가족에 다시 합류하는 경우에는 `(family_id, user_id)` PK 때문에 기존 행을 `ACTIVE`로 갱신한다. `joined_at`을 갱신하고 `left_at`을 비운다.
   - 이 경우 이전 소속 기간 이력은 남지 않는다. 이력이 필요하면 별도 테이블로 후속 처리한다.
6. 초대를 `ACCEPTED`로 바꾸고 `accepted_at`을 기록한다.

응답 `200 { invitationId, familyId, membershipStatus: "ACTIVE" }`. 동의는 생성하지 않는다.

### F07 `DELETE /api/v1/families/{familyId}/members/me`

가족 행 → 요청자 users 행을 잠그고 요청자의 활성 소속 및 권한을 재검증한다. 활성 소속이 아니면 `403`이다.

| 요청자 | 처리 |
| --- | --- |
| `INVITED_GUARDIAN` | 요청자를 `LEFT`, `left_at = now`로 바꾼다 |
| `OWNER`, 다른 활성 보호자 있음 | 다른 보호자를 `OWNER`로 승계하고, 요청자를 `LEFT`로 바꾼다 |
| `OWNER`, 혼자 | 요청자를 `LEFT`로 바꾼다. 가족은 활성 구성원 0명인 비활성 상태가 된다 |

모든 경우에 같은 트랜잭션에서 다음을 함께 처리한다.

- 탈퇴자의 이 가족 내 활성 동의를 모두 철회한다(`revoked_at = now`).
- 남은 보호자가 탈퇴자를 수신자로 지정한 활성 FAMILY_SHARE도 철회한다.
- 탈퇴자의 `CONNECTED` 연결을 `DISCONNECTED`로 바꾸고 disconnected_at 기록. 수집 실행 FK를 보존하기 위해 행 삭제 금지.
- 해당 가족의 모든 `PENDING` 초대를 `CANCELED`로 바꾼다.
- 결과적으로 `accessVersion`이 바뀌어 진행 중인 계획 검토이 무효화된다.

응답은 `204`다.

- 가족 데이터(자녀·목표·계획·이력)는 삭제하지 않는다.
- 탈퇴자는 이후 이 가족의 어떤 자원도 조회할 수 없다. 보존이 조회 권한을 의미하지 않는다(요구사항 1.10).

## 4. 검수 기준

- 다른 가족의 ID로 F04·F05·F07을 호출하면 `403`이다.
- 초대 보호자가 F05를 호출하면 `403`이다.
- 만료 시각과 같은 시각에 수락하면 거부된다.
- 같은 초대 토큰으로 동시에 두 번 수락해도 구성원은 1명만 추가된다.
- 최초 수락 직후 F08 결과는 빈 목록이다. 재합류 시 과거 이력만 존재하고 유효 동의 없음.
- 신규 보호자 합류 후 이전 상대방에 대한 공유 동의가 자동 적용되지 않는다.
- 마지막 보호자 탈퇴 후 기존 초대로 비활성 가족에 합류할 수 없다.
- 모임장 탈퇴 후 남은 보호자의 `myRole`은 `OWNER`이고, 탈퇴자의 F04는 `403`이다.

로그아웃은 인증 세션 폐기이며 가족 탈퇴가 아니다. 보존된 계획·이력도 현재 동의 및 공유 범위 안에서만 조회한다.
