# AWS CD 실제 통합 배포 결과 — 2026-12-09

## 결과와 소스 동기화 상태

**main `8c557793bcb1a2f041c635bf14ceb8c24b8edaf5`를 기존 APP 두 대에 순차 배포하고 성공 확정했다.** 실제 Build/Deploy Role OIDC, production 승인, SSM 실행, ALB drain/복귀, 외부 smoke, S3 조건부 성공 확정까지 통과했다.

- 성공 실행: [AWS CD 48236289819](https://github.com/Woori-Child-Money-Management/woori-child-asset-service/actions/runs/48236289819)
- 배포 시작: `2026-12-09T05:37:32.820284Z` / KST 14:37:32
- 배포 종료: `2026-12-09T05:41:40.477298Z` / KST 14:41:40
- 실제 배포 시간: **247.657초(약 4분 8초)**. CI와 production 승인 대기 시간은 별도다.
- 이번에는 앱 소스가 기존 성공 이미지와 같아 **이미지 빌드·ECR push 0개**, 기존 이미지 3개 재사용, 배포 아티팩트·설정 갱신만 수행했다.
- EC2 2대, 컨테이너 6개와 Image ID를 모두 유지했다. DB migration·업무 데이터 변경은 없었다.

**IAM 소스 보완 [PR #67](https://github.com/Woori-Child-Money-Management/woori-child-asset-service/pull/67)은 추가 리뷰·develop/main 반영이 필요하다.** AWS에는 승인 범위에서 이미 적용했고, `fix/infra-github-oidc-subject`의 정책 코드 기준 Terraform Plan은 No changes다. 현재 main의 이전 IAM 코드로 Terraform Apply하면 교정한 Trust·ListBucket 권한을 되돌릴 수 있으므로, 해당 코드가 main에 동기화되기 전에는 이전 main 코드로 Apply하지 않는다. 앱 배포 성공과 이 소스 동기화 상태를 구분한다.

## 최종 배포 구조와 사용 방법

main의 workflow_dispatch에서 동일 SHA의 Backend/Frontend/Mock DB/Release CI를 수행하고, Build Role로 마지막 성공 서비스별 이미지 SHA를 비교한다. 필요한 이미지만 만들고 버전 고정된 S3 후보를 생성한다. production 승인 후 Deploy Role이 pending CAS 잠금을 잡고 APP 한 대씩 drain·적용·내부 검증·등록·healthy 확인을 수행한다. 두 서버와 외부 검증이 성공하면 임시 ASG 제어를 복원하고 current를 이전 ETag에 대한 CAS로 갱신한다.

Terraform은 인프라·IAM·SSM Document·향후 LT 버전을, CD는 릴리스 상태를 관리한다. CD는 EC2/LT/ASG 용량을 매번 변경하지 않는다. 신규 EC2는 pending이 아닌 마지막 성공 current를 사용한다. 설계와 전체 파일별 이유는 [운영 절차](aws-cicd.md), [구현·초기 검증 기록](aws-cicd-verification-2026-12-09.md)에 있다.

팀 사용 순서: feature → develop PR/CI/리뷰 → main Release PR/CI/리뷰 → **Actions → AWS CD → main → deploy** → 다른 등록 리뷰어의 production 승인. main 병합만으로 자동 배포되지 않는다. 중단된 active pending이 있으면 새 배포 대신 operation=recover를 승인받아 실행한다. 잠금을 임의로 지우지 않는다.

## 실제로 발견하고 수정한 두 IAM 계약

첫 실행 [48234788894](https://github.com/Woori-Child-Money-Management/woori-child-asset-service/actions/runs/48234788894)은 배포 전 단계에서 실패했다. 이때 APP·트래픽·current는 바뀌지 않았다.

1. **Immutable OIDC subject**: 이 저장소는 2026-11-25에 생성됐고 GitHub OIDC 설정은 `use_immutable_subject=true`였다. 실제 subject prefix는 `repo:Woori-Child-Money-Management@360947439/woori-child-asset-service@1471264460`이다. CloudTrail과 GitHub API로 대조한 뒤 Build의 `:ref:refs/heads/main`, Deploy의 `:environment:production`을 정확히 바인딩했다. audience, main 제한, production 승인 규칙은 유지했다.
2. **S3 누락 키 판정**: ListBucket이 없으면 존재하지 않는 release.json/pending.json도 403으로 응답한다. 두 Role에 아티팩트 버킷 한 곳의 ListBucket을 추가했다. 실제 AccessDenied는 계속 실패로 처리한다. Build의 서버 변경·current/pending 쓰기·Secret/TF State 접근은 허용하지 않았다.

두 보완은 Role Trust 2개, inline 정책 2개의 in-place 수정이며 새 EC2/RDS/NAT를 생성하지 않았다. 수정 근거는 [GitHub OIDC 문서](https://docs.github.com/en/actions/reference/security/oidc), [S3 GetObject 문서](https://docs.aws.amazon.com/AmazonS3/latest/API/API_GetObject.html)에 있다. 정책 코드·설명은 PR #67의 `58619e4`에 기록했다.

## Manifest·아티팩트·Git 기준

| 항목 | 실제 성공 값 |
| --- | --- |
| schema / environment / status | `1` / `prod` / `SUCCEEDED` |
| Release SHA | `8c557793bcb1a2f041c635bf14ceb8c24b8edaf5` |
| 세 서비스 이미지 태그 | `e88cbd0f523e856174e389e38dec4ff321cda84a` |
| Artifact key | `releases/8c557793bcb1a2f041c635bf14ceb8c24b8edaf5/deployment.tar.gz` |
| Artifact Version | `jFmscUq5C88Wq6tbrlGRNeyKeuey7UQG` |
| Artifact SHA256 | `782046b2258d10ed1e10b0f8b937445ac09ba37bebcca25daf9f89c5e58fec5a` |
| 성공 current Version | `hR9AUWbBKtzXT_DuR1mkhpltxrSbnFKh` |
| 이전 current Version | `n8rft0Xee1tuwtwFQKKUqh.eQdEj.Epd` |
| 이전 성공 release | `7c1e4d72afe54a9918514811451f2258175fdafa` |

이미지 빌드 SHA와 Release/Artifact SHA는 서로 다르며 정상적인 재사용이다. 후보 release.json은 CANDIDATE로 보존하고 current만 SUCCEEDED로 확정했다. 이전 릴리스·아티팩트도 보존했다.

지정 Version을 다시 다운로드해 checksum과 안전 목록을 검사하고, 아카이브 8개 파일 각각을 main Git blob과 byte 단위로 대조했다. 이후 서버의 실제 설치 파일 8개도 같은 해시인지 독립 SSM audit로 확인했다. 압축 파일의 체크섬은 그 릴리스의 버전 고정된 실제 아카이브를 기준으로 관리한다.

배포 코드: `55e7876`, README-only 보완 `49f6e34`, SSM 정규식 호환 `f7a9b96`, 문서 `e0382f8`, bootstrap 경합 검증 `932aee5`. PR #65 merge로 develop `1266f5e`, PR #66 merge로 main `8c55779`가 됐다. 별도 IAM 보완은 PR #67이다. Force push나 공통 브랜치 직접 push는 하지 않았다.

## 전후 EC2·Container·Image 비교

| 서버 | EC2 ID 전후 | Backend Container 전후 | Frontend Container 전후 | Mock Container 전후 |
| --- | --- | --- | --- | --- |
| APP-A | `i-03d66eb8a3ab585de` 유지 | `ec6cb1360956` 유지 | `5d96cd432f94` 유지 | `ade504d3d316` 유지 |
| APP-C | `i-072868679067e8a07` 유지 | `54e26c646648` 유지 | `9a04741cde7e` 유지 | `0cb8329e6b8f` 유지 |

Container ID는 표에서 앞 12자리를 표시했다. 전체 ID는 GitHub 배포 보고서와 S3 pending의 before/after에 보존했다. 두 서버 모두 다음 Image ID가 유지됐다.

| 서비스 | Image ID |
| --- | --- |
| Backend | `sha256:23e07845bea434f7f88e595e31b52de44457e319816017d354a8fe0091455a3b` |
| Frontend | `sha256:60bcf9f852e4c90fefa69d80972110a345a7ad22b2e308af1c2d0c463fc0b2ec` |
| Mock | `sha256:c4d5cc925903f4e7421ea4c6a40720d80b607762d5333ee0fb54ac9a414d1b0a` |

ECR Digest도 current와 실제 RepoDigest가 같음을 별도로 검사했다. Image ID와 Registry Digest를 같은 값으로 취급하지 않는다.

## 종료 후 독립 검증

- ASG Min/Desired/Max **2/2/2**, 두 인스턴스 **InService/Healthy**, 두 ALB Target **healthy**.
- 일시 중단한 `HealthCheck`/`ReplaceUnhealthy` 복원 완료, suspended process 없음.
- pending **SUCCEEDED / active=false / process_control_owned=false / drained_instance=null**.
- 외부 `/` **200**, `/api/health` **200 및 status=UP**, 비인증 `/api/v1/me` **401**, `/api/v1/auth/csrf` **200 및 정상 JSON**. CSRF 토큰은 저장하거나 출력하지 않았다.
- 두 서버의 release.env SHA·서비스별 태그/Digest·registry가 current와 일치. 소유자/모드 **root:600**.
- installed-release의 SHA와 Artifact checksum 일치, 실제 설치된 파일 8개 해시 일치, `cmm-app.service` **enabled**.
- 독립 읽기 전용 파일 audit Command: APP-A `e940b1e0-eeb0-45c7-81de-953ce986bf41`, APP-C `eb7cd993-2017-497e-a730-6a8bd4b5d749`.
- 최종 보완 코드 기준 Terraform Plan **No changes / exit 0**. main IAM 소스 동기화 주의 사항은 문서 첫 절을 따른다.

향후 기동용 LT는 **v5**, 기존 인스턴스 자체는 **v4**다. 일반 배포에 Instance Refresh를 사용하지 않았다.

## 테스트와 검증 범위

| 검증 | 결과 |
| --- | --- |
| 배포·Manifest·변경 감지·실패 복구·bootstrap CI | Linux **91개 통과** |
| Backend 단위 | **170개 통과** |
| Backend 통합 | **95개 중 91개 통과, 4개 opt-in skip, 실패 0** |
| Frontend | lint·회귀·typecheck/build 성공 |
| Mock DB | 격리 MySQL migration·재실행 성공 |
| 실제 격리 Compose | 같은 버전 유지, Frontend 단독, Backend/Mock 단독, 이전 이미지 롤백, 초기화 방지 **5항목 통과** |
| 격리 Linux 노드 | 설치 중 current 변경·후보 거부·반복 변경 중단·lock 상속 등 **9개 통과**. 위 91개와 중복 포함 |
| 실제 AWS | 두 OIDC Role, production 승인, 두 APP 순차 drain/apply/register, S3 CAS, 실제 DB/Mock 연결·이력·파일·HTTP 검사 통과 |

Backend opt-in skip은 로컬 DB 2개와 LocalModel 2개다. AI 추론 성공으로 해석하지 않는다. 숫자는 실행별 중복을 합산하지 않았다. CI와 배포 보고서는 성공 Run의 `aws-release-*`, `aws-compose-fixtures`, `backend-test-reports`, `aws-deployment-48236289819-1` Artifact에 있다. 마지막 배포 Artifact도 실제 내려받아 SUCCEEDED·247.657초·active=false를 확인했다.

실패 복구는 격리 AWS 모델에서 첫/둘째 서버 실패, stale plan, S3 CAS, SSM 취소/불확실 응답, fleet 변경 등을 검사했다. 실제 컨테이너 이전 이미지 롤백은 격리 Compose에서 검사했다. **운영 서비스에 고의 장애를 주는 롤백·취소 실험과 신규 EC2 실제 장애 교체 시험은 하지 않았다.** 한 대로 실제 전체 부하를 감당하는 부하 시험도 하지 않았으므로 무중단을 보장한다고 표현하지 않는다.

## DB·권한·비용

APP 두 대에서 Flyway는 실행하지 않았다. 네 초기화 플래그는 모두 false다. DB 기준은 이미지 SHA와 독립된 source snapshot/fingerprint로 기록하며, 실제 서비스 DB 이력 11개·Mock DB 이력 6개를 소스 checksum과 대조했다. Mock HTTP가 모의 미존재 scope를 DB 조회 후 404로 응답하는 연결 검증도 통과했다. 기존 RDS 자동 백업은 7일·Multi-AZ·삭제 보호를 유지한다. SQL 소스가 바뀌면 CD는 별도 migration 검토 없이 진행하지 않는다. 이미지 롤백은 DB 복원 수단이 아니다.

Build Role은 ECR 세 개·release 생성/조회·current 읽기·해당 artifact bucket ListBucket만, Deploy Role은 전용 SSM Document/APP ASG 태그·해당 TG·임시 ASG 프로세스 제어·정확한 상태 경로만 허용한다. APP Secret은 기존 APP Role에서만 읽는다. TF State·IAM 수정·광범위한 EC2 변경·Deploy의 Secret 직접 조회 권한은 주지 않았다. Resource `*`의 불가피한 조회/명령 결과 API와 ECR 인증 이유는 운영 절차에 정리했다.

신규 상시 실행 자원·GPU·EC2·RDS·NAT 추가와 ASG 용량 증가는 없다. 이번 실제 이미지 빌드/push는 0개이며 증가분은 작은 S3 릴리스·상태 버전 및 GitHub 보고서 저장이다. 기존 전체 인프라의 150 USD 예산 소진 여부를 이번 배포 성공만으로 판단하지 않는다. 운영 도메인의 Coming Soon/Cloudflare Worker·DNS와 온프레미스 배포는 변경하지 않았다.

## 남은 항목

1. PR #67의 IAM 보완 코드를 develop 리뷰·병합 후 main에도 동기화한다. AWS 교정은 이미 적용됐으며 실제 CD는 성공했다.
2. 앱 소스가 바뀌는 다음 릴리스에서는 실제 ECR 신규 push와 Frontend 단독 변경의 운영 Container ID 유지도 추가 관측한다. 이번 변경 감지·Docker 격리 검증과 실제 이미지 재사용 검증을 새 이미지 배포 경험으로 대신 표현하지 않는다.
3. 승인된 별도 계획에서 단일 노드 부하·운영 롤백·신규 EC2 실제 복구 시험을 진행한다. 임의 장애·재생성으로 증명하지 않는다.
4. GPU/Ollama는 미구축이다. 향후 APP→AI 네트워크, 모델 준비/버전, timeout/fallback, AI smoke·배포 순서를 별도 검증한다.

## 동일 SHA 무변경 실행

[추가 실행 48238841315](https://github.com/Woori-Child-Money-Management/woori-child-asset-service/actions/runs/48238841315)도 **SUCCESS**다. 동일 main SHA에서 전체 CI 후 계획 Artifact와 실제 Job/S3 상태를 대조했다.

- `deployment_required=false`, `artifact_changed=false`, `migration_review_required=false`, 세 서비스 모두 `build=false`.
- 이미지 build/push 단계 **skipped**, candidate.json 생성 없음, Deploy Job **skipped**. 추가 production 승인·SSM 배포·트래픽 제어 없음.
- current Version **`hR9AUWbBKtzXT_DuR1mkhpltxrSbnFKh` 유지**.
- pending은 기존 성공 Run **48236289819**의 SUCCEEDED/active=false를 유지했다.

따라서 실제 동일 SHA 재실행에서도 불필요한 이미지 빌드와 서버 배포를 생략하고 기존 성공 상태를 보존했다.
