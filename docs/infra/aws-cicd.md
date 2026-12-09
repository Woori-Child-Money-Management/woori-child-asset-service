# AWS CI/CD 운영 절차

이 문서는 `test.mykidfirstwon.store`에 연결된 기존 AWS APP ASG 배포용이다. 이 도메인도 현재 RDS를 사용한다. 운영 도메인의 Cloudflare Worker·DNS와 온프레미스 배포는 변경하지 않는다.

## 구성과 책임

```mermaid
flowchart TD
    Main[main의 workflow_dispatch SHA] --> CI[기존 Backend / Frontend / Mock DB CI + Release CI]
    CI --> Build[Build Role OIDC]
    Current[S3 current.json 마지막 성공] --> Build
    Build --> Diff[서비스별 이미지 커밋과 비교]
    Diff --> ECR[변경된 서비스만 ECR SHA 태그]
    Diff --> Artifact[Git 객체에서 아티팩트 생성]
    ECR --> Candidate[S3 releases/SHA/release.json 후보]
    Artifact --> Candidate
    Candidate --> Approval[production 승인]
    Approval --> Deploy[Deploy Role OIDC]
    Deploy --> Pending[S3 pending.json 조건부 잠금·작업 기록]
    Pending --> A[APP 한 대 drain / SSM / health / 등록]
    A --> B[다음 APP 동일 순서]
    B --> Verify[전체 fleet·이미지·외부 HTTP 검증]
    Verify --> Commit[current.json ETag 조건부 성공 확정]
    Commit --> Boot[신규 EC2가 성공 버전 복구]
```

- Terraform: 인프라, IAM, 전용 SSM Document, Launch Template와 ASG의 **향후 기동 버전**을 관리한다. 일반 CD는 LT/ASG 용량을 수정하지 않는다.
- GitHub Build Role: ECR 조회·업로드, `releases/*` 생성, `current.json` 읽기만 수행한다. 서버·Secret·상태 쓰기 권한은 없다.
- GitHub Deploy Role: 전용 Document로 APP ASG 인스턴스에만 명령을 보낸다. 지정 TG 등록·해제, 지정 ASG 프로세스 일시 중단·복구, 릴리스 조회와 상태 CAS 쓰기만 수행한다.
- APP Role: ECR pull, 아티팩트와 성공 상태 읽기, 기존 SSM·DB/JWT Secret 조회를 유지한다. Secret은 APP 안에서 준비한다.
- 이 저장소는 GitHub의 immutable subject를 사용한다. OIDC prefix는 `repo:Woori-Child-Money-Management@360947439/woori-child-asset-service@1471264460`이며 Build는 `:ref:refs/heads/main`, Deploy는 `:environment:production`을 정확히 붙인다. 이름만 있는 구형 subject로 바꾸거나 wildcard를 사용하지 않는다. 저장소 OIDC API와 CloudTrail의 실제 subject를 대조한다.
- `lifecycle.ignore_changes`는 추가하지 않았다. 릴리스 값을 Terraform에서 떼어냈기 때문에 서로 같은 속성을 덮어쓰지 않는다. 기존 `release.auto.tfvars`는 미추적 상태로 보존하고, 기존 변수는 선택적 호환 입력으로만 남겼다.
- LT 변경에는 `instance_refresh`가 없다. 기존 EC2를 교체하지 않고 다음 장애 복구용 인스턴스부터 새 user data를 사용한다. gzip user data와 SSM Document의 크기를 Plan에서 확인한다.

## 릴리스 계약과 상태

schema v1을 유지하고 `database`, `previous_success`, `github`, 생성·성공 시각을 확장한다. `release_sha`, 서비스별 `images.*.tag`, `artifact.key`의 SHA는 서로 독립적이다. 모든 이미지에는 ECR Digest를 기록한다.

| 위치 | 용도 | 갱신 규칙 |
| --- | --- | --- |
| `releases/{SHA}/deployment.tar.gz` | 허용된 배포 파일만 포함한 아카이브 | `If-None-Match: *`; 재실행은 같은 bytes만 재사용 |
| `releases/{SHA}/deployment.tar.gz.sha256` | 아카이브 체크섬 | 동일 규칙 |
| `releases/{SHA}/release.json` | `CANDIDATE`, 빌드 당시 이전 성공 참조 | 불변; 성공 상태로 덮어쓰지 않음 |
| `state/current.json` | 모든 검증을 통과한 `SUCCEEDED` | 이전 ETag에 대한 `If-Match`로만 확정 |
| `state/pending.json` | 잠금 소유 Run ID, 이전·후보 Manifest, 대상·명령·drain·복구·검증 기록 | 최초 조건부 생성, 이후 ETag CAS; 완료해도 삭제하지 않음 |

S3 Bucket Policy도 릴리스의 무조건 쓰기와 상태의 무조건 쓰기를 거부한다. `aws s3 cp`로 기존 릴리스를 덮어쓰는 수동 절차는 사용할 수 없다. 버전 고정된 이전 아티팩트는 유지한다.

Build/Deploy Role은 아티팩트 버킷 한 곳의 `s3:ListBucket`도 가진다. S3는 이 권한이 없으면 존재하지 않는 키의 GetObject에도 403을 반환하므로, 최초 release.json/pending.json의 부재와 실제 권한 오류를 안전하게 구분하는 데 필요하다. 이 버킷에는 Terraform State나 금융 데이터가 없다. 권한 오류를 미존재로 취급하지 않으며 Build Role의 current/pending 쓰기는 허용하지 않는다.

`pending.active=true`는 TTL만 보고 해제하지 않는다. 다음 배포는 중단하고 복구를 요구한다. 완료 상태는 `SUCCEEDED` 또는 `ROLLED_BACK`, 미해결 상태는 `RECOVERY_REQUIRED`다. S3 상태 쓰기 응답을 잃었을 때도 자동으로 새 current를 추측해서 덮어쓰지 않는다.

## 선택적 빌드와 컨테이너

- 마지막 성공 릴리스의 **각 이미지 태그 커밋**과 대상 커밋을 비교한다. Git 전체 이력을 checkout한다.
- Backend·Mock 공통 Java, resources, Gradle 및 ignore 변경은 둘 다 빌드한다. 서비스 전용 Dockerfile은 해당 서비스만 빌드한다.
- Backend·Mock context는 `backend/`다. Mock SQL migration은 이 context 밖의 `infra/database/mock/migration/`이며 이미지와 별도로 DB 검토 대상이다.
- Frontend context는 `frontend/`, Dockerfile은 `infra/aws/deploy/Dockerfile.frontend`다. 외부 `nginx_config=infra/aws/deploy`와 기존 인증·데모 build args를 유지한다. 외부 context ignore도 변경 감지한다.
- `linux/amd64`, 단일 manifest를 사용하고 provenance index를 비활성화해 EC2에서 검증하는 RepoDigest와 ECR Digest를 일치시킨다.
- 동일 SHA 이미지가 이미 있으면 재빌드·재업로드하지 않는다. 재사용 이미지가 없거나 기존 성공 Digest와 다르면 배포를 중단한다.
- 캐시는 직전 이미지의 inline cache만 사용한다. 별도 cache 태그·Repository·S3 Bucket은 만들지 않는다.
- CD가 기존 Backend CI를 호출할 때 별도 Mock 검증 이미지를 중복 빌드하지 않는다. PR/push의 기존 Mock Docker 검증은 유지한다.
- Compose up은 `--no-build --pull never`다. 로컬에 없는 이미지만 먼저 pull한다. 실행 Image ID·RepoDigest·태그를 확인하고 전후 Container ID를 비교한다.
- CA 입력이 같으면 기존 truststore를 재사용한다. CA 변경으로 truststore가 달라지면 Backend·Mock을 재생성한다. Secret/env·Compose 변경에 따른 재생성 예외도 보고서에 기록한다. 이유 없는 동일 이미지 컨테이너 재생성은 실패로 처리한다.

아티팩트는 worktree가 아닌 Git blob에서 생성한다. 미커밋 파일·비밀 설정은 포함하지 않는다. 파일 허용 목록, LF, 크기 제한, symlink/hardlink/device/중복/path traversal 검사를 추출 전에 수행한다. 서버에서도 checksum과 전체 목록 검사를 반복한다. 기존 `manual-baseline`의 5개 파일 형식과 공통 `IMAGE_TAG`는 명시적으로 지원한다.

## 배포와 복구

현재 ASG 2/2/2에서는 Standby에 따른 용량 변경 대신 다음 순서로 진행한다.

1. 승인된 main SHA와 후보의 이전 성공 ETag·Version ID를 확인한다. 아티팩트·ECR 검증 후 pending 잠금을 확보한다.
2. 두 APP가 InService·Healthy이고 TG에 등록되어 있는지 확인한다. 기존 ASG 프로세스 중단이 있으면 소유권을 가져오지 않는다.
3. 두 서버의 실제 이미지·컨테이너·초기화 방지 설정을 검사한다. 첫 서버에서 두 DB의 연결·Flyway 이력 및 Mock HTTP→DB 조회를 확인한다.
4. pending에 의도를 먼저 기록하고 ASG `HealthCheck`, `ReplaceUnhealthy`만 일시 중단한다. 용량·Launch·Terminate 프로세스는 변경하지 않는다.
5. healthy peer가 있는 경우에만 한 Target을 해제한다. `draining` 종료를 확인한 뒤 SSM으로 버전 고정 Manifest·아티팩트를 적용한다.
6. 로컬 HTTP와 Digest·실행 이미지 검증 후 Target을 등록하고 healthy가 될 때까지 기다린다. 그 다음 서버로 진행한다.
7. 두 서버 상태·Container ID·외부 smoke·fleet 멤버십을 재확인한다. 일시 중단한 프로세스를 복원하고 current를 CAS 갱신한다.
8. 완료 시각, 소요 시간, 전후 인스턴스·컨테이너 비교와 current Version ID를 pending 및 Actions Artifact에 남긴다.

한 대로 전체 부하를 처리할 수 있는지는 아직 실제 서비스 부하로 검증해야 한다. 이 구현만으로 무중단을 보장하지 않는다. 배포 중 장애 복구 속도도 ASG 프로세스 중단 기간 동안 제한된다.

| 실패 | 처리 |
| --- | --- |
| ECR 누락/Digest·S3 checksum 불일치 | 서버 변경 전 중단 |
| 첫 서버 실패 | 이전 성공 이미지·아티팩트로 순차 복구; current 유지 |
| 두 번째 서버 실패 | 제외된 실패 서버부터 복구한 뒤 healthy peer 복구; 혼합 버전 해소 |
| 외부 smoke·최종 CAS 실패 | 이전 성공이 그대로인지 확인 후 롤백 |
| current 쓰기는 성공했지만 응답/후속 기록 실패 | current의 release·배포 Run ID와 실제 서버를 대조해 성공으로 정리; 성공한 current를 롤백하지 않음 |
| SSM timeout/취소 | 알려진 명령 취소·종료 확인, 노드 lock을 통해 중복 변경 차단; 복구 불가하면 기록 유지 |
| SendCommand 응답을 잃어 Command ID 불명 | 자동 추측·재전송 금지; `RECOVERY_REQUIRED`, 운영자 조사 필요 |
| Workflow 강제 종료 | pending이 잠금·복구 계획을 유지; 별도 production 승인 후 recover 실행 |
| 배포 중 ASG 멤버십 변경 | 성공 확정 금지; 현재 fleet을 다시 조회해 이전 성공으로 복구 |
| DB 비호환 변경 | 앱 배포·무조건 이미지 롤백 금지; 별도 DB 복구 결정 |

복구 불가능한 서버를 검증 없이 TG에 재등록하지 않는다. ASG 프로세스는 복원해 마지막 성공 릴리스를 사용하는 장애 복구가 가능하게 하고, 미해결 상태를 숨기지 않는다. 강제 runner 종료 등으로 cleanup 자체가 실행되지 않은 경우 recover 또는 승인된 운영자 조치가 필요하다.

신규 EC2는 pending을 읽지 않고 **current만** 읽는다. 배포 중/실패 후에는 이전 성공 버전, 성공 확정 이후에는 신규 버전을 사용한다. 부트스트랩 적용 중 current가 바뀌면 재조회해 수렴한다. 기존 EC2 재부팅은 `cmm-app.service --resume`으로 설치된 로컬 릴리스를 복구한다. `flock`은 자식 배포 프로세스에도 상속해 SSM 부모 종료만으로 동시 변경이 허용되지 않게 한다.

## DB Migration

일반 CD는 SQL을 실행하지 않는다. 네 초기화 플래그는 계속 false다. DB 기준은 이미지 SHA가 아닌 `database.snapshot`의 소스 커밋·파일 SHA256·fingerprint·Flyway checksum으로 관리한다. 기존 v1 기준점에는 이 필드가 없으므로 첫 계획에서 기존 artifact release commit의 파일을 읽어 기준을 구성한다.

배포 전 `DbHistory.java`는 실행 이미지의 JDBC driver와 서버의 기존 Secret/TLS를 사용해 두 DB의 `SELECT 1`과 `flyway_schema_history`만 읽는다. 보고서에는 script·checksum·success만 남기며 DB 비밀번호·JWT·금융정보를 출력하지 않는다. 주 migration의 미적용, 적용 SQL 변경, 실패·알 수 없는 이력이 있으면 중단한다. local migration은 적용되어 있는 경우 checksum을 검사하고 자동 실행하지 않는다.

Migration 소스가 바뀌면 빌드/배포가 중단된다. 다음 사항을 BE1·해당 DB 담당자와 승인한 별도 변경으로 처리해야 한다.

1. 현재 두 DB 이력과 기존 적용 파일의 불변성 확인.
2. RDS 자동 백업·복원 가능 시각 확인, 변경 직전 수동 snapshot 및 보존·추가 저장 비용 승인.
3. 이전/신규 앱과의 expand-contract 호환성, 실패 복구와 데이터 복원 방법 검토.
4. TLS를 사용하는 통제된 단일 migrator에서 한 번만 migrate/validate. APP 두 대에서 실행하지 않음.
5. 이력·소스 fingerprint·백업 참조·호환성 검토를 독립 DB 기준으로 등록하고 새 배포 계획 생성. **그 기준 등록도 current 조건부 상태 변경이므로 별도 승인 필요.**

서비스 DB 앱 계정에는 `woori_child_asset.*`에 대한 `SELECT, INSERT, UPDATE, DELETE, CREATE, DROP, REFERENCES, INDEX, ALTER, CREATE TEMPORARY TABLES` 권한이 필요하다. `CREATE TEMPORARY TABLES`는 V12처럼 검증용 임시 테이블을 만드는 마이그레이션에 쓴다. 적용 사례와 DB 기준 등록 방법은 [V12~V15 적용 기록](aws-db-migration-v12-v15-2026-12-09.md)을 참고한다.

이 문서는 자동 migration 승인·실행·DB 기준 등록 도구를 제공하지 않는다. 기존 Mock 개발용 `migrate.sh`는 TLS가 꺼져 있으므로 RDS에서 사용하지 않는다. `clean`, `repair`, 기존 migration 수정, 전체 초기화는 허용하지 않는다. DB 복원은 이미지 롤백과 별개의 작업이다.

## 최초 도입과 팀 사용 방법

1. 인프라 기능 브랜치의 커밋과 CI 변경을 리뷰한다. 승인된 Terraform Plan을 Apply한다. 기존 EC2는 교체하지 않는다. 새 ASG LT 참조, Role, Document, S3 조건부 정책을 확인한다.
2. Terraform output `app_release_document_version`의 **숫자 버전**을 승인 후 GitHub production Environment 변수 `AWS_RELEASE_DOCUMENT_VERSION`에 설정한다. `$LATEST`는 사용하지 않는다. Document를 바꿀 때도 Apply·버전 설정을 함께 리뷰한다.
3. 인프라 브랜치 → develop PR 및 전체 CI → 리뷰/승인 후 merge. develop 전체 릴리스를 main으로 보내는 별도 Release PR을 만든다. 현재 main이 초기 문서 수준이므로 전체 앱·migration 변경을 포함한 PR을 리뷰한다. merge마다 별도 승인받는다.
4. main의 Actions → **AWS CD → Run workflow → main → deploy**. 해당 실행 SHA의 CI가 먼저 끝나며, 빌드 후보가 생성된 뒤 production 리뷰어가 배포를 승인한다. 자기 승인·관리자 우회를 사용하지 않는다.
5. 변경이 없으면 이미지와 배포를 건너뛴다. README만 바뀐 PR도 CI가 응답하도록 기존 CI의 PR paths filter를 제거했다. push 경로 필터는 유지하며 CD는 workflow_call로 전체 CI를 호출한다. Required Status Check 이름은 임의 변경하지 않는다. 2026-12-09 조회에서 develop의 required checks는 비어 있고 main은 required_status_checks=null이었다. 따라서 현재 PR merge에서 CI 성공이 강제되는 설정은 확인되지 않았다. CD 자체는 전체 CI 성공을 강제한다. 브랜치 보호 보강은 별도 승인 사항이다.
6. 실패/취소 후 pending이 active이면 **동일 main Workflow의 operation=recover**를 새 실행한다. 이전 Run이 completed인지 Actions API로 확인한 후 같은 Document 버전으로 이전 성공을 복구한다. production 승인을 다시 거친다. 잠금을 임의로 삭제하지 않는다.
7. `aws-release-*`, `aws-deployment-*`, `aws-compose-fixtures` Artifact 및 S3 상태 버전을 확인한다. Artifact에 Plan/State/tfvars/Secret을 업로드하지 않는다.

불명 SSM 명령은 `pending.command_intent`의 서버·시각과 Systems Manager 실행 기록으로 실제 Command ID 및 종료를 먼저 확인한다. 검증·승인 없이 해당 의도를 지우거나 새 배포를 시작하지 않는다. 필요한 운영자 상태 정정도 최신 ETag 조건부 쓰기로 수행하고 근거를 남긴다.

## 권한과 비용

Deploy Role의 `Resource="*"`는 리소스 단위 권한을 지원하지 않는 `DescribeAutoScalingGroups`, `DescribeTargetHealth`, `GetCommandInvocation`, `CancelCommand`에만 사용한다. 나머지는 해당 ASG·TG·전용 Document·ASG/Role 태그의 APP·ECR 세 개·정확한 S3 경로로 제한한다. IAM/Secrets 직접 조회·Terraform State·EC2 관리·ASG 용량·LT 변경 권한은 부여하지 않는다.

새 EC2/RDS/NAT/GPU/상시 실행 서비스를 추가하지 않는다. 릴리스 보존으로 ECR·S3 저장량과 배포 다운로드가 늘고, snapshot을 별도 승인하면 추가 보관 비용이 생길 수 있다. broad cache·무의미한 instance refresh는 도입하지 않는다. 전체 AWS 기존 인프라의 150 USD 예산 충족 여부는 이번 CD 변경만으로 판단하지 않는다.

Ollama/GPU는 이 절차의 성공 조건에서 제외한다. 향후 AI 서버를 연결할 때에는 모델 준비 상태, APP→AI 네트워크, timeout/fallback, 모델 버전·배포 순서와 smoke 범위를 별도 설계한다.

## 근거

- [S3 조건부 쓰기](https://docs.aws.amazon.com/AmazonS3/latest/userguide/conditional-writes.html), [정책으로 조건부 쓰기 강제](https://docs.aws.amazon.com/AmazonS3/latest/userguide/conditional-writes-enforce.html)
- [ASG 프로세스 중단 영향](https://docs.aws.amazon.com/autoscaling/ec2/userguide/understand-how-suspending-processes-affects-other-processes.html)
- [SSM 권한 표](https://docs.aws.amazon.com/service-authorization/latest/reference/list_ssm.html), [ASG 권한 표](https://docs.aws.amazon.com/service-authorization/latest/reference/list_autoscaling.html)
- [GitHub AWS OIDC 및 Environment 보호](https://docs.github.com/en/actions/how-tos/secure-your-work/security-harden-deployments/oidc-in-aws)
- [GitHub OIDC subject 형식](https://docs.github.com/en/actions/reference/security/oidc), [S3 누락 키와 ListBucket 권한](https://docs.aws.amazon.com/AmazonS3/latest/API/API_GetObject.html)
- [Flyway checksum 원리](https://github.com/flyway/flyway/blob/main/flyway-core/src/main/java/org/flywaydb/core/internal/resolver/ChecksumCalculator.java)
