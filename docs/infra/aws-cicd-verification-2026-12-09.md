# AWS CI/CD 구현·검증 기록 — 2026-12-09

> 이 문서는 초기 구현·사전 검증 시점의 기록이다. main 병합 후 실제 OIDC·Rolling 배포의 최종 결과는 [실제 통합 배포 결과](aws-cd-integration-2026-12-09.md)를 참고한다.

## 상태 구분

로컬 구현·격리 검증 후 사용자가 실제 변경까지 계속 진행하도록 승인했다. **Terraform Apply와 실제 SSM inspect/inspect-db는 완료했다.** 애플리케이션 배포·ALB 트래픽 변경·DB 변경·S3 운영 상태 쓰기·Actions 운영 배포는 아직 실행하지 않았다. 실제 CI/CD 전체 통합 배포 완료 보고서는 아니며, GitHub 필수 리뷰를 유지한 채 PR·CI·릴리스 절차를 이어간다.

## 시작 시점의 증거

- 작업 브랜치: `feature/infra-aws-terraform`; 시작 HEAD `f7c856ee6a507cf8f7d1c85ad791cb0069d35d38`, 원격 일치, clean.
- 기존 변경 감지·독립 태그 지원의 5개 파일 모두 이 커밋에 포함되어 있음을 `git show --stat`, `git ls-files`로 확인했다.
- 이번 구현 커밋: `55e7876e98f0adc9d97795d177139c5cd80bd718` (`infra: implement guarded AWS selective release and recovery pipeline`). 기능 브랜치에 커밋하고 PR #65로 push했다. 시작 HEAD는 develop의 모든 커밋을 포함하고 인프라 커밋 20개가 추가된 상태였다.
- 후속 수정: `49f6e34`(서비스·배포·DB context 안의 README-only 변경도 skip), `f7a9b96`(실제 SSM 정규식 엔진 호환성).
- 원격 develop: `9e336552823a38d9803eebf5b1f9b5c891753c1e`; main: `6ab1732a95504f43bc3ba92e58f6fe370c24bca7`. main은 앱과 Workflow가 없는 초기 문서 트리다.
- 기존 변경 감지 30개 테스트 재실행 성공. 실제 current 기준 HEAD 변경 감지는 세 이미지 모두 재사용, Compose·deploy script 때문에 artifact만 변경 필요, DB review false였다.
- 변경 전 Terraform Validate 성공, Plan `No changes`, exit 0.

## 실제 AWS 조회·외부 확인

| 항목 | 확인 결과 |
| --- | --- |
| ASG | `cmm-prod-app-asg`, 2/2/2, ELB, 중단 프로세스 없음 |
| LT | `lt-0a375a39bfa8038eb`, default/latest v4, t3a.small, Standard |
| APP-A | `i-03d66eb8a3ab585de`, InService/Healthy, SSM Online |
| APP-C | `i-072868679067e8a07`, InService/Healthy, SSM Online |
| SSM agent | 양쪽 `3.3.5828.0` |
| ALB TG | 양쪽 healthy, administrative override 없음 |
| ECR | 세 repository IMMUTABLE, 기준 태그와 Digest 모두 current와 일치 |
| current | schema 1, SUCCEEDED, manual-baseline; release `7c1e4d72afe54a9918514811451f2258175fdafa` |
| 이미지 | 세 서비스 모두 `e88cbd0f523e856174e389e38dec4ff321cda84a` |
| current Version | `n8rft0Xee1tuwtwFQKKUqh.eQdEj.Epd` |
| artifact Version | `1sJT8XeHkt5ae2dCKbJuMR.OdehJuRC_` |
| artifact SHA256 | `ce0e70786b74e951bf7aa18d6bcbbef4e3a3fe3de28134e1d3bc27f3858666b8` — 지정 Version 다운로드 후 실제 일치 |
| pending | 404, 아직 없음 |
| RDS | available, Multi-AZ, 자동 백업 7일, 삭제 보호 true |
| RDS 최신 복원 가능 시각 | 조회 당시 `2026-12-09T03:28:08Z` |
| production Environment | main만 허용, required reviewers, prevent_self_review=true, can_admins_bypass=false |
| Build Role | 코드와 실제 trust/policy 일치, 추가 managed policy 없음 |
| Deploy Role | 시작 시점 NoSuchEntity |
| 브랜치 보호 | develop required checks 빈 배열, main required_status_checks=null; 양쪽 enforce_admins=true. 조회한 develop branch rules에는 추가 rule이 없었음 |

테스트 도메인에서 `/` 200, `/api/health` 200, `/api/v1/me` 401, `/api/v1/auth/csrf` 200을 직접 확인했다. 이번 초기 외부 점검은 HTTP 상태 코드 확인이다. 신규 배포 Controller는 health JSON의 `status=UP`도 확인한다.

최종 재확인에서는 같은 네 응답 코드와 함께 health JSON의 `status=UP`, CSRF JSON의 비어 있지 않은 headerName/token도 검사했다. 토큰은 출력하거나 저장하지 않았다. current의 Version/ETag, APP 두 Instance ID, LT v4와 Healthy/InService·중단 프로세스 없음이 시작 시점과 같았다.

## 생성·수정 파일과 이유

| 파일 | 이유 |
| --- | --- |
| `.github/workflows/aws-cd.yml` | 수동 main 배포, 전체 CI 의존, Build/Deploy OIDC 분리, production 승인, 직렬화·복구 |
| `.github/workflows/aws-release-ci.yml` | AWS 없는 release 회귀 검사와 실제 격리 Compose 검사 |
| 기존 CI 3개 | workflow_call 지원, PR paths 대기로 인한 검사 누락 방지, Action SHA 고정, 기존 검증 유지 |
| `infra/aws/scripts/build-release.py` | 실제 current 기반 계획, 선택적 build·cache·ECR 확인·후보 업로드 |
| `infra/aws/scripts/create-release-manifest.py` | schema v1 호환 후보 생성, 이전 성공과 DB 기준 분리 |
| `infra/aws/scripts/package-release.py` | Git blob만으로 결정적·허용 목록 아카이브 생성 |
| `infra/aws/scripts/release_lib.py` | AWS CLI adapter, 안전한 오류, S3 CAS, DB 소스 fingerprint·이력 검증 |
| `infra/aws/scripts/deploy-release.py` | 동적 ASG 발견, 순차 drain/SSM/등록, durable journal, 롤백·취소 복구 |
| `infra/aws/scripts/detect-changes.py` | 외부 frontend context의 ignore 변경 누락 보완 |
| `infra/aws/scripts/test_detect_changes.py` | 해당 ignore 회귀 사례 추가 |
| `infra/aws/scripts/test_release.py` | Manifest·패키징·build·CAS·첫/둘째 실패·취소·fleet 교체 등의 격리 테스트 |
| `infra/aws/scripts/test_node_runtime.py` | 노드 Digest/ID/초기화 검증·비밀값 제외·Linux lock 상속 테스트 |
| `infra/aws/scripts/test-compose-isolated.py` | 모의 실제 컨테이너로 선택적 재생성·재실행·롤백 검증 |
| `infra/aws/deploy/release_protocol.py` | CI/SSM/bootstrap 공통 계약·안전한 아카이브 검사 |
| `infra/aws/deploy/release-runtime.py` | 버전 고정 다운로드, 설치, 노드 검사·DB read-only 점검 |
| `infra/aws/deploy/DbHistory.java` | 기존 JDBC/TLS로 SELECT 및 Flyway 이력·Mock HTTP/DB 연결 증거 |
| `infra/aws/deploy/deploy-app.sh` | RepoDigest 추가 검사, TLS 변경 시 필요한 앱 재생성 |
| `infra/aws/deploy/prepare-rds-tls.sh` | CA가 같은 경우 truststore 재생성 방지 |
| `infra/aws/terraform/prod/github_deploy.tf` | Deploy Role·최소 권한·파라미터 제한 SSM Document |
| `infra/aws/terraform/prod/compute.tf` | Terraform의 LT 소유권 유지, current 기반 신규 부팅, gzip |
| `infra/aws/terraform/prod/templates/app-user-data.sh` | 기존 Docker/SSM 설치 유지, trusted runner 및 Compose checksum 검증 |
| `infra/aws/terraform/prod/iam-app.tf` | APP의 current 읽기 허용 |
| `infra/aws/terraform/prod/deployment-artifacts.tf` | S3 무조건 릴리스 덮어쓰기·상태 쓰기를 정책으로 차단 |
| `infra/aws/terraform/prod/variables.tf` | 기존 release tfvars 호환 입력을 optional legacy로 전환 |
| `.gitattributes` | Workflow/Python/Terraform·배포 파일 LF 일관성 |
| 이 문서와 `docs/infra/aws-cicd.md` | 증거·설계 이유·팀 사용·복구·미검증 범위 기록 |

## 격리된 실제 Compose 결과

고유 `cmm-cd-fixture-*` 프로젝트, 가짜 registry/SHA, Alpine 모의 이미지를 사용했다. 원래 Compose의 서비스·의존 관계·네트워크·초기화 방지 환경을 유지하고, 포트와 운영 TLS mount를 제거했다. 실제 배포 스크립트의 health/Secret/TLS/SSM 전체 실행을 검증한 것은 아니다.

아래 ID는 로컬 모의 컨테이너의 앞 12자리다.

| 단계 | Backend | Frontend | Mock |
| --- | --- | --- | --- |
| 최초 | `c32296cc7fea` | `28c5eaebe3e4` | `332b3ff903a1` |
| 같은 버전 재실행 | `c32296cc7fea` | `28c5eaebe3e4` | `332b3ff903a1` |
| Frontend 단독 변경 | `c32296cc7fea` | `829cf27afc62` | `332b3ff903a1` |
| Backend·Mock 변경 | `4035bae883a9` | `829cf27afc62` | `ad26d7a8d322` |
| 이전 이미지 롤백 | `0abbedb34586` | `7d69fbe029ca` | `b75ddebdd425` |

이전 Image ID는 `sha256:bc21487101ae...`, 변경 이미지는 `sha256:8f3c6560435c...`였고 롤백 후 세 서비스 모두 이전 Image ID로 돌아왔다. 동일 버전·Frontend 단독·Backend/Mock 변경·롤백·네 초기화 플래그의 다섯 검증이 통과했다. 생성한 컨테이너·프로젝트 네트워크·모의 이미지 태그는 정리했다. 공유 base 이미지와 로컬 Docker Desktop은 테스트 도구로 남는다.

## 실행한 검사

```powershell
python -m unittest discover -s infra/aws/scripts -p 'test_*.py'
python infra/aws/scripts/test-compose-isolated.py --output <임시경로>
```

Linux 전용 lock 상속은 네트워크가 차단되고 저장소가 읽기 전용으로 마운트된 `python:3.12-alpine` 컨테이너에서 `test_node_runtime.py` 6개를 별도 실행해 모두 통과했다. Windows의 import adapter로 flock을 검증했다고 주장하지 않는다.

공식 actionlint v1.7.7 다운로드 체크섬을 대조한 뒤 전체 Workflow 검사를 통과했다. Git Bash로 배포/부트스트랩/Plan에서 생성한 SSM shell의 `bash -n`, Java 21로 DbHistory 컴파일을 확인했다. Terraform Validate·fmt와 Git diff 공백 검사를 수행했다. Plan·State·tfvars는 Artifact나 Git에 포함하지 않는다.

Windows 최종 전체 테스트는 **88개 실행, 87개 통과, Linux 전용 1개 skip**이었다(33.937초). 해당 Linux 검사는 실제 Linux 컨테이너에서 다른 노드 검증과 함께 **6개 모두 통과**했다. 두 실행은 일부 같은 사례를 포함하므로 건수를 더해 고유 테스트 수로 보고하지 않는다. 실제 Compose 검증은 별도 다섯 항목 모두 통과했다.

진행 중 AWS 세션이 만료되어 최초 IAM 시뮬레이션이 `ExpiredToken`으로 실패했다. 사용자가 CLI 로그인 링크로 기존 계정을 갱신한 뒤 다시 검증했다. Build Role의 SSM, EC2 생성, ASG 변경, Secret 조회, current 쓰기는 정책 시뮬레이션에서 implicitDeny였다. 전용 SSM Document와 실제 APP 인스턴스 ARN에 대한 SendCommand도 각각 implicitDeny였다. 이 결과는 실제 OIDC 토큰 인증 및 운영 API 실행 시험과 구분한다.

최종 도입 Plan은 **3개 생성·4개 수정·삭제 없음**이었다. 생성: Deploy Role, 해당 inline policy, SSM Document. 수정: APP S3 읽기 policy, S3 조건부 bucket policy, LT, ASG의 미래 LT 참조. RDS/VPC/ALB/EC2 교체는 포함하지 않는다. user data gzip은 **9,257 bytes**다. IAM Access Analyzer에서 Deploy 정책·S3 bucket 정책은 모두 findings가 없었다. 실제 APP 두 대에 ASG/Role 대상 태그가 있음을 확인했다. Plan은 시스템 임시 폴더에만 저장했다.

첫 Apply에서 SSM 엔진이 `{1,1024}` 정규식 반복 수를 거부했다. Terraform Validate가 잡지 못한 실제 AWS API 제약이었다. 다른 5개 변경은 적용됐고 Document와 그 권한만 남았다. Document 패턴을 `+`로 바꾸고 런타임의 1024 길이 검증은 유지했다. 새 Plan **2개 생성·수정/삭제 없음**을 적용해 성공했다. 적용 후 Plan은 **No changes / exit 0**이었다. 신규 상시 실행 AWS 자원은 추가하지 않았다.

실제 ASG의 향후 LT 참조는 **v5**, 기존 두 인스턴스는 **v4 그대로 Healthy/InService**다. `AWS_RELEASE_DOCUMENT_VERSION=1`을 production 변수로 등록했고, 기존 승인 규칙은 유지했다.

구현 커밋에서 실제 아티팩트를 생성해 허용 파일 8개·LF·안전 목록 검사와 반복 생성 bytes 일치를 확인했다. 크기 **11,228 bytes**, SHA256 `a66ff58f21f37ac163f7e951b45e2ef12578c1386baf9c841a36d854c71f11ef`다. 동일 커밋의 실제 변경 감지도 세 이미지 재사용·artifact 변경·migration review 불필요로 확인했다.

이후 운영자 CLI 자격 증명으로 `releases/e0382f86563d3b3d0535d699a37e336374ee2bdb/deployment.tar.gz`와 checksum을 실제 조건부 업로드했다. Version ID **`R2e6paTMEdWCqx2l6p9HuwKa4e_IFT.T`**, 고정 Version 다운로드 checksum 일치, 동일 bytes 재실행 시 **같은 Version ID 유지**를 확인했다. 이 검증은 Build Role OIDC 실행과 구분한다. current/pending과 실행 서버는 바꾸지 않았고 이전 아티팩트도 유지했다.

Deploy Role 정책 시뮬레이션은 지정 Document 및 APP ASG/Role 태그 조건에서 allowed, 다른 ASG 조건의 인스턴스는 implicitDeny였다. 실제 OIDC 토큰 인증은 아직 수행하지 않았다. 부트스트랩 Compose v5.6.0의 공식 `.sha256` 다운로드 경로도 실제 확인했다.

## 실제 SSM·DB 점검

전용 Document **v1**의 inspect를 두 대에 차례로 실행했다. DB/트래픽/컨테이너를 변경하는 apply 모드는 실행하지 않았다. inspection은 임시 runner 파일과 진단용 일회성 JDBC 컨테이너를 사용하며, Secret은 서버 밖으로 출력하지 않았다.

| 서버 | Backend Container | Frontend Container | Mock Container |
| --- | --- | --- | --- |
| APP-A | `ec6cb1360956` | `5d96cd432f94` | `ade504d3d316` |
| APP-C | `54e26c646648` | `9a04741cde7e` | `0cb8329e6b8f` |

양쪽 실행 태그는 세 서비스 모두 기존 `e88cbd0...`이며 ECR Digest와 일치했다. Backend Image ID `sha256:23e07845bea434f7f88e595e31b52de44457e319816017d354a8fe0091455a3b`, Frontend `sha256:60bcf9f852e4c90fefa69d80972110a345a7ad22b2e308af1c2d0c463fc0b2ec`, Mock `sha256:c4d5cc925903f4e7421ea4c6a40720d80b607762d5333ee0fb54ac9a414d1b0a`를 확인했다. 네 초기화 플래그 false와 로컬 HTTP·health/CSRF 본문 검사도 통과했다.

APP-A에서 두 DB에 SELECT 연결하고 **서비스 DB 이력 11개·Mock DB 이력 6개**를 조회했다. 모든 필수 migration 적용과 script/checksum/success가 기존 release commit의 소스와 일치했다. Mock HTTP가 존재하지 않는 모의 scope를 DB 조회 후 404로 처리하는 연결 검사도 통과했다. 마이그레이션·데이터 수정·baseline/repair는 하지 않았다.

SSM Command ID: APP-A inspect `c1d7a46b-e90c-446b-9bea-f097a4c6a38e`, APP-C inspect `765f9169-f09d-461e-a666-4b110e8650e2`, DB inspect `b8ad9122-06cb-4b95-af01-38002b946f6e`.

## 실제 GitHub Actions와 PR

[인프라 PR #65](https://github.com/Woori-Child-Money-Management/woori-child-asset-service/pull/65)를 생성했다. 검증한 최초 PR head는 `e0382f86563d3b3d0535d699a37e336374ee2bdb`다.

| Workflow | 실제 Run | 결과·소요 시간 |
| --- | --- | --- |
| Backend CI | [48230885787](https://github.com/Woori-Child-Money-Management/woori-child-asset-service/actions/runs/48230885787) | 성공, 3분 10초. 단위 170개 모두 통과. 통합 95개 중 91개 통과·4개 skip·실패 0. Mock Docker build 성공 |
| Frontend CI | [48230885692](https://github.com/Woori-Child-Money-Management/woori-child-asset-service/actions/runs/48230885692) | 성공, 14초. lint·회귀·typecheck/build |
| Mock DB CI | [48230885856](https://github.com/Woori-Child-Money-Management/woori-child-asset-service/actions/runs/48230885856) | 성공, 32초. 격리 MySQL migration·재실행 검증 |
| AWS Release CI | [48230886303](https://github.com/Woori-Child-Money-Management/woori-child-asset-service/actions/runs/48230886303) | 성공, 1분 52초. Linux 테스트 88개(3.518초), 실제 격리 Compose 5항목 |

Backend 통합 skip 4개는 기존 로컬 DB opt-in 2개와 LocalModel 2개다. AI 기능을 검증했다고 보고하지 않는다. 테스트 숫자는 실제 Actions 보고서 집계에서 추출했다.

추가로 신규 EC2 부팅 중 current 변경·후보 기동 거부·반복 변경 시 중단의 Linux 테스트 3개를 보강했다. 최종 `test_node_runtime.py`는 격리 Linux에서 **9개 모두 통과**했다. 이 추가분의 PR CI는 후속 커밋에서 재실행된다.

[최초 main Release 초안 PR #66](https://github.com/Woori-Child-Money-Management/woori-child-asset-service/pull/66)도 준비했다. #65가 develop에 병합된 후 최종 diff/CI를 검토하고 ready 전환·main 리뷰·merge·production 승인의 순서로 진행한다.

develop/main 양쪽은 **다른 리뷰어 승인 1건**을 요구하며 enforce_admins=true다. #65는 `REVIEW_REQUIRED / BLOCKED`다. 저장소 auto-merge도 비활성화돼 있다. 이 규칙을 해제하거나 우회하지 않았다. 사용자 작업 승인은 받았지만 GitHub 리뷰를 대리·위조하지 않으며, 아직 main에 없는 CD Workflow를 임시 신뢰 정책 변경으로 실행하지 않는다.

## 실제 배포 전 남은 승인·검증

- Deploy Role의 실제 OIDC·리소스 제한 검증. Terraform Apply·정책 사전검사·Document 실제 실행·production 변수 설정은 완료했다.
- develop/main Release PR·리뷰·merge 및 main의 workflow_dispatch 실행 승인.
- 실제 Build/Deploy OIDC와 production 승인 통과. 정책 조회/시뮬레이션은 실제 토큰 인증과 다르다.
- 실제 APP Container/Image ID 전후 비교, 두 대 순차 배포, 변경 없는 서비스 유지와 운영 롤백.
- 사용자 인증을 포함하는 전체 업무 흐름의 DB/Mock 연동 점검은 별도다. read-only JDBC 이력·checksum·Mock HTTP/DB 조회 점검은 완료했다.
- 새 EC2 실제 장애 복구 시험은 생성·장애 유발 승인이 필요하다. 현재 검증은 bootstrap 코드·Plan·격리 테스트 수준이다.
- 한 대 서비스 처리 용량·드레이닝 실측. 승인 없는 의도적 운영 장애는 유발하지 않는다.
- 배포 후 current·실행 상태 일치와 Terraform Plan 재확인. 현재 실제 배포 소요 시간은 아직 측정하지 않았다.
- AI/Ollama 추론 및 전체 Agent 기능은 범위 밖이다.

현재 아키텍처 문서의 AWS 부분은 구성 예시이며 실제 CD 절차를 설명하지 않았다. AWS 배포의 최신 책임·절차는 이 문서와 운영 절차에 기록하고, BE1/인프라 담당자가 Release PR에서 함께 검토한다. 애플리케이션 공개 API·공통 DB 계약이나 온프레미스 스크립트는 수정하지 않았다.
