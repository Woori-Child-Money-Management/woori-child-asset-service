# 발표용 데이터 초기화 (AWS 운영 DB)

발표를 **로그인부터** 다시 시작할 수 있도록 운영 서비스 DB(`woori_child_asset`)를 발표 기준 상태로 되돌린다. 기준 상태는 (a)안이다. 시연 계정과 가구만 남기고, 동의·분석·목표·계획 같은 진행 데이터는 모두 비운다.

- 실행기: [`infra/aws/demo/DemoReset.java`](../../infra/aws/demo/DemoReset.java)
- 기준 파일: [`infra/aws/demo/demo-baseline.tsv`](../../infra/aws/demo/demo-baseline.tsv) (생성물이므로 직접 고치지 않는다)
- 운영자 스크립트: [`infra/aws/scripts/demo-reset.py`](../../infra/aws/scripts/demo-reset.py)
- 회귀 테스트: `backend/src/test/java/com/woori/childasset/DemoResetIntegrationTests.java`

## 1. 기준 상태

| 분류 | 테이블 | 초기화 후 |
| --- | --- | --- |
| 기준 데이터 | `products`, `product_options`, `cash_terms`, `deposit_savings_terms`, `fund_terms`, `insurance_terms`, `insurance_refund_quotes`, `insurance_refund_values`, `recommendation_policy_versions`, `fund_total_return_indices`, `flyway_schema_history` | 쓰지 않는다. 기준 파일과 비교만 하고, 다르면 실행을 거부한다. 보험 일별 견적 2개 테이블은 적재일에 따라 UUID와 날짜가 달라지므로 행 수만 비교한다. |
| 시드 | `users`, `families`, `family_members`, `finance_connections` | Flyway `migration-local` V10·V12~V14가 만든 행과 값으로 되돌린다. 시연 중 추가된 행은 지운다. **`users.password_hash`와 날짜·시각 값은 운영 값을 유지한다.** |
| 진행 데이터 | 그 밖의 46개 테이블(동의, 분석, 자녀, 목표, 계획, 추천, 검토, 알림, 초대, 세션, refresh token 등) | 모두 비운다. |

초기화가 끝나면 가구 1~5에는 엄마 계정(`mom@`, `mom2@`~`mom5@`)만 OWNER로 남는다. 아빠 계정은 존재하지만 가구 구성원은 아니므로, 시연에서 초대를 받아 합류한다. 세션과 토큰도 비워지므로 모든 사용자가 로그아웃된다.

`mock_mydata`(Mock MyData 원천)는 앱이 쓰지 않는 조회 전용 DB이므로 대상이 아니다.

## 2. 안전장치

- 하나의 트랜잭션에서 처리한다. 아래 중 하나라도 걸리면 전체를 롤백하고 `DEMO_RESET_REFUSED`로 끝난다.
  - 분류되지 않은 테이블이 있거나, 분류된 테이블이 없다.
  - Flyway 이력(버전·체크섬)이 기준과 다르다.
  - 기준 데이터가 기준과 다르다.
  - 시드 행이 빠졌다.
  - 초기화 후 상태가 기준과 다르다.
  - 외래 키가 끊긴 행이 있다.
- 기본값은 dry run이다. 바꿀 행 수만 보고하고 아무것도 바꾸지 않는다.
- 운영자 스크립트는 실행 전에 다음을 확인한다.
  - 운영 계정이다.
  - CD journal(`state/pending.json`)이 활성 상태가 아니다.
  - ASG 인스턴스 2대가 InService·Healthy다.
  - 일시 중지된 ASG 프로세스가 없다.
  - Target Group의 두 대가 모두 healthy다.
- 노드 명령은 CD와 같은 노드 Lock(`/run/lock/cmm-release.lock`)을 잡는다. 백엔드가 멈춰 있는 동안에는 Target이 unhealthy이므로 CD가 시작을 거부한다.
- 출력에는 테이블 이름, 행 수, 합성 시연 ID만 나온다. 비밀번호, 해시, 접속 정보는 출력하지 않는다.

## 3. 실행 절차 (운영)

운영 DB 초기화는 담당자 승인을 받은 뒤 실행한다. 백엔드가 1~3분 동안 응답하지 않으므로 발표 리허설 사이에만 실행한다.

1. AWS 로그인: `aws login` (운영 계정, ap-northeast-2)
2. 수동 스냅샷: RDS 콘솔이나 CLI로 `cmm-prod` DB의 수동 스냅샷을 만들고 `available`이 될 때까지 기다린다. 이 스냅샷이 롤백 기준이다.
3. 사전 점검(dry run, 서비스 중단 없음):
   ```bash
   python infra/aws/scripts/demo-reset.py
   ```
   `activity … delete=N`, `seed … delete-added-row=…`, `seed … restore-row=…`를 검토한다. `DEMO_RESET_REFUSED`가 나오면 원인을 해결하기 전에는 진행하지 않는다.
4. 실행:
   ```bash
   python infra/aws/scripts/demo-reset.py --apply RESET
   ```
   진행 순서:
   1. ASG HealthCheck·ReplaceUnhealthy 일시 중지
   2. 두 노드의 backend 중지
   3. 첫 노드에서 초기화
   4. 두 노드의 backend 시작과 `/api/health` 확인
   5. Target이 모두 healthy가 되면 ASG 프로세스 재개

   backend는 초기화가 실패해도 다시 시작한다. 백엔드가 healthy가 되지 않으면 ASG 프로세스를 일시 중지한 채로 두고 알린다. 원인을 확인한 뒤 `aws autoscaling resume-processes --auto-scaling-group-name cmm-prod-app-asg --scaling-processes HealthCheck ReplaceUnhealthy`로 직접 재개한다.
5. 확인: dry run을 한 번 더 실행해 `DEMO_RESET_DRY_RUN no changes`가 나오는지 보고, 시연 계정으로 로그인해 본다.

## 4. 스키마가 바뀌었을 때

새 마이그레이션으로 테이블이 생기거나 시드·기준 데이터가 바뀌면 다음 순서로 고친다.

1. 새 테이블을 `DemoReset.java`의 `REFERENCE`, `SEED`, `ACTIVITY` 중 하나에 분류한다. 분류하지 않으면 통합 테스트와 운영 실행이 모두 거부된다.
2. 기준 파일을 다시 만든다(Docker 필요).
   ```bash
   cd backend
   DEMO_BASELINE_UPDATE=true ./gradlew.bat integrationTest --tests '*DemoResetIntegrationTests'
   ```
   테스트는 빈 MySQL 8.4에 운영과 같은 순서로 Flyway(`migration` + `migration-local`)와 `db/demo` 07~11을 적용하고, 그 결과로 기준 파일을 쓴다.
3. 기준 파일 변경분을 PR에서 검토한다. 운영 DB에 해당 마이그레이션이 적용된 다음에 초기화를 실행한다. Flyway 이력이 다르면 실행이 거부된다.
