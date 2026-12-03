# STEP 4. 추천·미리보기·모임장 최초 확정

1. BE2가 발급한 `compositionRef`를 BE3의 `draft_key`로 연결한다. 현재 `draftVersion`에 연결된 추천과 미리보기만 확정할 수 있다.
2. G05는 현재 모임장만 실행한다. 보호자가 한 명이든 두 명이든 모임장 한 번의 확인으로 확정한다. 작성안 및 미리보기의 버전과 유효성을 검증한다.
3. 가족 잠금 안에서 접근 가능한 최신 재무 분석, 남은 월 예산, 자녀·활성 목표 중복, 미리보기의 소속·버전·유효기간을 확인한다.
4. 트랜잭션 하나에서 신규 자녀 또는 기존 자녀, 활성 목표, BE3 최초 계획 버전 1을 연결하고 `201 APPLIED`와 확정 ID를 반환한다. 쓰기가 실패하면 전체를 되돌리고, 같은 요청을 다시 보내면 중복 없이 처리한다.
5. 작성안과 미리보기는 확정 납입액에 포함되지 않는다. 확정 후 D01과 D02는 같은 계획 버전과 실제 상품별 월 납입 합계를 표시한다.

[기능 흐름과 공통 정책](README.md)

일반 백엔드와 MySQL에 연결하려면 [로컬 실행 안내](../../../../infra/README.md)를 참고한다. 시연 보호자 인증은 `local` 프로필의 `X-Demo-Guardian-Id` 헤더를 사용한다.

## 최초 작성안 추천·미리보기 연결

일반 Spring Boot의 `local` 프로필에서 BE2 목표 기능을 켜고, 시연 정책·카탈로그와
보호자의 완료된 BE3 투자성향을 준비한다. 추천은 기존 시연 카탈로그 및 적격 옵션을 사용한다.

| 메서드와 경로 | 요청 | 동작 |
| --- | --- | --- |
| `POST /api/v1/families/{familyId}/initial-plans/{compositionRef}/recommendations` | `expectedDraftVersion` | 저장된 목표·월 예산으로 BE3 추천을 실행하고 `runId`와 후보를 반환한다. |
| `POST /api/v1/families/{familyId}/initial-plans/{compositionRef}/simulations` | `expectedDraftVersion`, `preview` (A05 요청 본문) | 같은 작성안·버전의 후보를 비교하고 `simulationId`와 계산 결과를 반환한다. |

BE3는 `compositionRef`를 추천 실행의 `draft_key`로 저장하고, 작성안 버전을 추천과
미리보기 입력 스냅샷에 남긴다. 작성안이 수정됐거나 연결된 확정 분석이 바뀌면 다시 추천해야
한다. `?be2=live` 목표 화면에서 작성안을 저장한 후 서버 추천과 후보별 미리보기를 연다.
