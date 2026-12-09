# BE1 모듈 공개 인터페이스 — 가족 권한과 금융정보 접근

[BE1 개요](README.md) · [API 명세 §7](../../api-spec.md#7-서버-내부-연동) · 관련 결정 BE1-D4, BE1-D8

같은 애플리케이션 안의 Java 인터페이스다. 다른 모듈은 `family.api`, `consent.api` 패키지만 참조한다. 시그니처는 BE2·BE3·BE4와 합의한 뒤 고정한다. actorId는 검증된 공통 인증 컨텍스트에서 가져온다. 브라우저/LLM 입력을 인증 근거로 신뢰하지 않는다. 예약 자동 수집의 시스템 주체는 별도 권한 계약 전에는 지원하지 않는다.

## 1. FamilyAccessApi

```java
public interface FamilyAccessApi {
    /** 활성 구성원이 아니면 BusinessException(FORBIDDEN). */
    FamilyMembership requireActiveMember(UUID actorId, UUID familyId);

    /** 활성 구성원이 아니거나 역할 권한이 없으면 FORBIDDEN. */
    FamilyMembership requirePermission(UUID actorId, UUID familyId, FamilyPermission permission);

    /** 공동 확인 대상. 활성 보호자 ID 목록(1~2명). 활성 구성원 0명이면 빈 목록. */
    List<UUID> activeGuardianIds(UUID familyId);

    /** 요청자의 현재 활성 가족. 없으면 Optional.empty(). */
    Optional<FamilyMembership> findActiveMembership(UUID actorId);
}

public record FamilyMembership(UUID familyId, UUID guardianId, FamilyRole role) {}
```

- activeGuardianIds 호출 전 requireActiveMember/requirePermission 수행. 0명 가족은 승인·확정 불가. 대상 자녀·목표·계획의 소속 및 기능 권한은 소유 모듈도 검증한다.
- 공동 확인 규칙: `activeGuardianIds`가 2명이면 서로 다른 두 명의 확인이 필요하고, 1명이면 단독 확인한다.
- 권한 목록은 [family.md §2](family.md#2-역할별-권한)를 따른다.

## 2. FinanceAccessApi

```java
public interface FinanceAccessApi {
    /** 조회용. 잠금 없음. 요청자가 활성 구성원이 아니면 FORBIDDEN. */
    FinanceAccess getFinanceAccess(UUID actorId, UUID familyId);

    /**
     * 확정용. 호출자의 트랜잭션 안에서만 호출(Propagation.MANDATORY).
     * families 행을 FOR UPDATE로 잠근 뒤 판정한다. 잠금은 호출자 커밋까지 유지된다.
     */
    FinanceAccess getFinanceAccessForUpdate(UUID actorId, UUID familyId);
}
```

## 3. 응답 모델

```java
public record FinanceAccess(
        UUID familyId,
        UUID actorId,
        FamilyRole actorRole,
        List<GuardianAccess> guardians,   // 가족의 활성 보호자 전원(요청자 포함)
        String accessVersion,             // 아래 §5
        Instant evaluatedAt) {}

public record GuardianAccess(
        UUID guardianId,
        ConsentRef collectionConsent,     // MYDATA_CONNECTION, 유효하지 않으면 null
        ConsentRef analysisConsent,       // ANALYSIS, 유효하지 않으면 null
        boolean collectable,              // 두 동의 유효 && 허용 원천 1개 이상
        List<AllowedSource> allowedSources, // collectable일 때만 채움, 아니면 []
        ShareLevel shareLevelToActor) {}  // 요청자가 이 보호자의 정보를 볼 수 있는 수준

public record AllowedSource(
        UUID connectionId,                // finance_collection_runs.connection_id에 사용
        String institutionCode,
        Sector sector,                    // BANK, CARD
        String subjectKey,                // Mock 호출의 subjectKey
        Set<DataType> dataTypes,          // BANK_TRANSACTION, CARD_STATEMENT
        Set<String> accountKeys,          // BANK: 허용 계좌 키(명시), CARD: 빈 집합
        Set<String> cardKeys) {}          // CARD: 허용 카드 키(명시), BANK: 빈 집합

public record ConsentRef(UUID consentId, String policyVersion, Instant grantedAt, Instant expiresAt) {}

public enum ShareLevel { SELF, DETAIL, SUMMARY, NONE }
public enum Sector { BANK, CARD }
public enum DataType { BANK_TRANSACTION, CARD_STATEMENT }
```

`subjectKey`는 실제 토큰이 아닌 Mock 정보주체 식별자다. FE/AI/LLM/로그에 원천 조회 DTO를 직렬화하지 않는다. BE3/BE4에는 필요한 권한 결과만 제공한다. `accountKeys/cardKeys`는 연결의 `resource_keys`를 명시적으로 담는다. 빈 집합은 "전체 허용"이 아니라 허용 키 없음이며, BE2는 범위 밖으로 처리한다. 계좌·카드 개별 선택 동의는 후속 범위이고 미지원 제한 요청은 거부한다. `toString()`은 subjectKey를 출력하지 않는다. allowedSources는 수집/분석 동의 모두 유효한 경우에만 채운다.

## 4. 판정 규칙

| 항목 | 규칙 |
| --- | --- |
| 수집 대상 (`collectable`) | `MYDATA_CONNECTION`과 `ANALYSIS`가 모두 ACTIVE이고 allowedSources가 비어 있지 않은 보호자. 동의한 보호자가 없으면 모두 `false`이고 BE2의 Mock 호출은 0회 |
| 허용 원천 | 수집 동의 범위 ∩ `CONNECTED`이면서 만료되지 않은 연결 ∩ 지원 DataType. 정확한 subjectKey 필수 |
| 공유 수준 | 본인이면 `SELF`. 상대방의 FAMILY_SHARE가 ACTIVE이고 recipientGuardianId가 현재 요청자와 일치하면 해당 level(DETAIL/SUMMARY), 아니면 NONE |
| 판정 시각 | 서버 `Clock`의 현재 UTC. `expires_at <= now`는 만료 |

- **결과 사용 판정:** 현재 동의/허용 원천, 결과에 실제 포함된 범위, 공유 대상/수준 및 대상 자원 권한을 검증한다. SELF/DETAIL도 철회된 원천 사용을 우회하지 못한다. 비공유 상대 정보가 합산 결과에서 역산되지 않도록 BE2에서 검증한다. 안전하게 분리할 수 없는 결과는 노출하지 않는다. 접근 가능한 기존 확정본 재사용은 신규 수집 가능 여부와 별개로 현재 권한을 판정한다.
- **동의 없음은 정상 응답이다.** `collectable=false`나 `NONE`으로 반환한다.
- **수집 시작 및 확정 기능 권한:** START_ANALYSIS/CONFIRM_ANALYSIS/APPROVE_PLAN 등은 FamilyAccessApi에서 별도 검증한다. 동의가 없으면 해당 범위 Mock 호출 0회.
- **DB 조회 장애는 `BusinessException(UPSTREAM_UNAVAILABLE)`이다.** 호출자는 이를 동의 없음과 구분해 503으로 처리한다(요구사항 7.1).

## 5. 잠금과 재검증

**`accessVersion`** 은 아래 가족 전체 상태를 정규 JSON으로 직렬화한 UTF-8 SHA-256 hex다. 정렬·시간·null 형식을 고정하며 두 EC2와 A/B 요청에서 동일 권한 상태는 동일 값이다.

- 활성 구성원 `(guardianId, role)`
- `ACTIVE` 동의의 `consentId`
- 각 동의의 유형·약관 버전·expires_at·정규화 scope(공유 대상 및 수준 포함)
- 유효 연결의 ID·보호자·기관·업권·만료·허용 DataType/키 범위와 매핑 변경 탐지용 해시

actorId, 요청자별 shareLevelToActor, evaluatedAt, 인증 세션 ID는 버전에 넣지 않는다. 세션은 별도로 확인한다. 원천 키 원문을 버전/로그에 노출하지 않는다.

구성 변경, 승계, 동의 등록·철회가 일어나면 값이 바뀐다. 만료는 시각에 따라 판정이 바뀌므로 확정 시점에 `getFinanceAccessForUpdate`로 다시 판정한다.

**BE2 재무 분석 확정**

1. 수집 시작 시 `getFinanceAccess`의 `accessVersion`을 수집 실행·검토 상태에 저장한다.
2. 확정 트랜잭션의 **첫 업무 작업**으로 getFinanceAccessForUpdate를 호출한다. 가족 행 잠금 후 현재 읽기로 세션·권한·동의·실제 사용 범위·draftVersion을 재검증한다.
3. 권한 상실 또는 버전 불일치 시 403 FORBIDDEN/409 STALE_CONTEXT(공통 계약에 따라 구분). 동일하고 필요한 검증이 성공할 때만 확정한다.

**BE2 모임장 최초 확정(G05)**

가족 잠금 안에서 현재 모임장 권한 및 접근 가능한 확정 분석을 확인하고 유효한 미리보기를 한 번의 요청으로 확정한다.

**BE4 변경 승인(R06)**

1. 첫 확인 때 `accessVersion`과 `activeGuardianIds`를 승인 회차에 저장한다.
2. 마지막 확인과 적용 트랜잭션에서 `getFinanceAccessForUpdate`로 다시 비교한다.
3. 다르면 기존 승인을 무효로 하고 재승인을 요구한다(요구사항 6.11 보호자 구성 변경).

**잠금 순서:** 모든 모듈은 가족 행 잠금을 자기 테이블 쓰기보다 먼저 획득한다. 생성은 users, 수락·탈퇴는 families → users. 잠금 후 현재 읽기로 재조회하고 오래된 스냅샷 사용 금지. getFinanceAccessForUpdate는 호출자 트랜잭션 MANDATORY. 외부 HTTP/LLM 호출은 가족 잠금 밖에서 수행한다. 시간 만료는 잠금으로 멈출 수 없으므로 최종 저장 직전 최신 Clock으로 다시 확인한다.

로그아웃 후 새 보호 API 요청은 차단한다. 이미 진행 중인 확정은 현재 세션을 저장 직전에 다시 검증한다. 엄격한 로그아웃-확정 직렬화가 필요하면 가족 잠금 후 auth_sessions 행 잠금을 공유하는 계약을 팀 합의한다. 갱신/로그아웃은 세션 잠금 뒤 가족 잠금을 얻지 않는다.

철회가 선행 커밋되면 확정 실패. 확정이 먼저 가족 잠금을 얻고 유효하게 커밋되면 철회는 이후 처리될 수 있다. 이후 조회·사용은 차단한다. 진행 중인 수집의 응답은 권한 재검증으로 폐기/격리한다(BE2 보존 정책 협의). 공동 확인에서는 accessVersion 외에 승인 대상 및 draftVersion/plan revision도 비교한다.

## 6. 검수 기준

- A는 은행·카드, B는 은행만 동의하면 `allowedSources`는 A 2건, B 1건이다.
- 동의가 없으면 모든 보호자의 collectable=false. 두 동의가 유효하더라도 유효한 연결 0개면 false.
- A/B 동일 가족·두 노드에서 같은 accessVersion, 동일 동의 재요청 시 불변. 만료/철회/연결·범위 변경 시 변경.
- 기존 공유 수신자 B 대신 C가 합류해도 이전 공유권 사용 불가. 합산 결과의 역산 노출 방지.
- 확정 트랜잭션이 잠금을 잡은 동안 철회 요청은 대기한다. 커밋 후 철회가 반영되고 `accessVersion`이 바뀐다.
- 철회가 먼저 커밋되면 확정은 `STALE_CONTEXT`로 실패한다.
- 활성 구성원이 아닌 요청자는 `FORBIDDEN`이다. DB 장애는 `UPSTREAM_UNAVAILABLE`이다.

## 7. BE2 접근 인터페이스 어댑터 (구현)

BE1이 BE2의 접근 인터페이스를 `consent/internal`의 어댑터로 구현한다. BE2 서비스는 아직 실제 앱에 조립되지 않았으므로, BE2가 서비스를 빈으로 등록할 때 이 어댑터를 주입한다. 오류는 BE2 컨트롤러가 처리하는 `AnalysisFailure`로 바꾼다(권한 없음 `FORBIDDEN`, 저장소 장애 `UPSTREAM_UNAVAILABLE`).

| BE2 인터페이스 | 필요 권한 | 반환 |
| --- | --- | --- |
| `CollectionAccess.authorizedGrants` | `START_ANALYSIS` | 수집 가능한 보호자의 허용 원천을 `Grant(subjectKey, 기관, 업권, 계좌·카드 키)`로 반환. 동의가 없으면 빈 목록 |
| `FinanceAnalysisService.Access.requireStart` / `requireDraftRead` / `requireTransferRelease` | `START_ANALYSIS` | `AccessSnapshot` |
| `FinanceAnalysisService.Access.requireConfirm` | `CONFIRM_ANALYSIS` | `AccessSnapshot`. 호출자 트랜잭션 안이면 `getFinanceAccessForUpdate`로 가족 행을 잠근다 |
| `FinanceAnalysisService.Access.requireTransactionRead` | `VIEW_FAMILY` | 공유 수준이 `SELF`·`DETAIL`인 보호자의 Grant(원천 상세) |
| `FinanceAnalysisService.Access.requireConfirmedRead` | `VIEW_FAMILY` | 공유 수준이 `NONE`이 아닌 보호자의 Grant(확정 결과) |
| `ChildService.ChildReadAccess.allowed`, `DashboardQueryService.Access.canRead` | `VIEW_FAMILY` | 구성원이면 true, 아니면 false |
| `InitialPlanService.Access.find` | READ `VIEW_FAMILY`, EDIT·DELETE `MANAGE_CHILD_GOAL`, CONFIRM `CONFIGURE_INITIAL_PLAN` | 권한이 없으면 null, 있으면 모임장과 활성 보호자 목록. CONFIRM은 트랜잭션 안에서 가족 행을 잠근다 |

`AccessSnapshot` 매핑:

- `version` = `accessVersion`, `activeGuardianCount` = 활성 보호자 수
- `restrictedCollectionScope` = 수집 가능한 보호자가 자기 매핑 연결 일부를 동의에서 뺀 경우 true(BE2 문서의 "일부 범위")
- `visibleLabelSubjects` = 공유 수준이 `SELF`·`DETAIL`인 보호자의 subjectKey
- `guardianNames` = 수집 대상 subjectKey별 보호자 표시 이름(BE2 내부 이체 판별용)

**보류:** `FinanceMonthlyQueryService.ScopeAccess.canRead(familyId, scopeKey)`는 요청자가 없고 `scopeKey`가 BE2가 만든 해시라 포함 원천을 알 수 없다. BE2가 `scopeKey`별 원천 목록을 저장해 넘겨주는 계약이 정해지면 구현한다(BE1·BE2·BE4 협의).
