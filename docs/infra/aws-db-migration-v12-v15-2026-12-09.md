# 운영 RDS V12~V15 적용 기록 (2026-12-09)

[AWS CI/CD 문서](aws-cicd.md)의 "migration 변경 절차"에 따라 운영 서비스 DB(`cmm-prod-mysql`, 스키마 `woori_child_asset`)에 아래 마이그레이션을 한 번 적용했다. Mock DB(`mock_mydata`)는 바뀌지 않았다.

| 버전 | 경로 | 내용 | Flyway checksum |
| --- | --- | --- | --- |
| V12 | `db/migration-local` | 기존 시연 2계정의 로그인 이메일 변경(`mom@example.test`, `dad@example.test`) | 566487647 |
| V13 | `db/migration-local` | 시연 가구 2~5, 보호자 8계정, 가구별 모의 금융 연결 9건 | -678401901 |
| V14 | `db/migration-local` | V13 8계정의 표시 이름 | -1901442721 |
| V15 | `db/migration` | BE2 재무 분석 초안 저장 테이블 2개 | 311803535 |

V15는 `/migration/` 경로이므로, RDS에 적용되기 전에는 배포 사전 검사가 앱 배포를 막는다. V12~V14는 `migration-local`이라 배포 검사가 요구하지 않는다. 그래도 운영 시연에 필요해서 함께 적용했다. 모든 데이터는 합성 모의 데이터다.

## 수행 절차

1. **사전 점검(읽기 전용):** RDS 이력 V1~V11의 checksum이 `develop` 커밋과 일치하는지 확인했다. 새 ID와 이메일이 충돌하지 않는지, V15 테이블이 아직 없는지도 확인했다.
2. **수동 스냅샷:** `cmm-prod-pre-v12-v15-20261209`(available)를 만들었다. DB 복원이 필요하면 이 스냅샷을 쓴다.
3. **단일 실행자:** APP 서버 1대에서 SSM으로 운영 이미지의 Flyway, JDBC 드라이버, TLS 설정을 쓰는 일회용 컨테이너를 실행했다.
   - `migrate --target 15`를 1회 실행했다. `clean`과 `outOfOrder`는 쓰지 않았다.
   - 전달한 SQL 파일 4개의 sha256이 커밋 blob과 같은지 서버에서 확인했다.
   - 먼저 dry-run으로 현재 V11, 대기 V12~V15를 확인했다.
4. **시연 비밀번호:** V13 8계정은 `password_hash`가 NULL이었다. 이 8계정에만 기존 시연 계정의 bcrypt 해시를 복사했다(정확히 8건이 아니면 롤백하도록 함). 비밀번호와 해시는 출력하거나 기록하지 않았다.
5. **결과:**
   - 이력 15건이 모두 success이고, checksum이 소스와 일치한다.
   - 비밀번호가 설정된 시연 계정 10개, 가구 5개, 금융 연결 45건, V15 테이블 2개를 확인했다.

## 첫 시도 실패와 복구

- 첫 시도는 V12의 첫 문장 `CREATE TEMPORARY TABLE`에서 실패했다. 앱 DB 계정에 `CREATE TEMPORARY TABLES` 권한이 없었기 때문이다.
- 데이터는 바뀌지 않았다. V12 실패 기록(`success=0`) 1행만 남았다.
- 이 행은 배포 검사(`DbHistory`)를 막으므로, 승인을 받은 뒤 아래 두 가지를 처리했다.
  - 해당 1행만 삭제했다. `repair`는 쓰지 않았다.
  - RDS 마스터 계정으로 `GRANT CREATE TEMPORARY TABLES ON woori_child_asset.*`를 앱 계정에 부여했다.
- 마스터 자격 증명은 RDS 관리 secret에서 로컬로 읽었다. APP 서버가 만든 일회용 RSA 공개키로 암호화해 전달했고, 작업 후 서버의 키와 평문 파일을 삭제했다. 앱 서버 역할의 IAM 권한은 바꾸지 않았다.

## CD DB 기준 등록

- CD는 `state/current.json`의 `database.snapshot`과 배포 대상 커밋의 DB 소스를 비교한다. 둘이 다르면 빌드를 멈춘다(`build-release.py`).
- RDS 적용을 마친 뒤 이 기준을 `develop` 커밋 `83bb67d`의 DB 소스로 등록했다.
  - ETag 조건부 쓰기로 한 번만 바꿨다.
  - 새 S3 버전은 `FyodcvqJ6k8azGf.s4drqBEbtjZbBgBA`이고, 이전 버전은 `hR9AUWbBKtzXT_DuR1mkhpltxrSbnFKh`이다.
  - 새 fingerprint는 `9427a82d…`이다.
  - 이미지, 아티팩트, 릴리스 SHA 필드는 바꾸지 않았다. 등록 사유는 `database.baseline_registration`에 기록했다.
- 등록 전에 두 가지를 확인했다.
  - 바뀌는 파일이 V12~V15 4개뿐이다.
  - 각 checksum이 RDS 이력과 같다.
- 등록 후 `develop` DB 소스를 대상으로 CD 판정을 시뮬레이션했다.
  - `migration_required`가 false였다.
  - `validate_db_history`가 RDS 15건 이력으로 통과했다.
- 이 기준은 DB 소스가 같은 `develop` → `main` 릴리스에 그대로 쓰인다. 그 사이 DB 소스가 다시 바뀌면 CD는 이전처럼 멈춘다.

## 적용 후 주의 사항

- 운영 시연 로그인 이메일은 `mom@example.test`, `dad@example.test`, `mom2~5@example.test`, `dad2~5@example.test`다. 비밀번호는 기존 시연 비밀번호 하나로 통일되어 있다.
- 이전 main 이미지에는 V12~V15가 없다. 그래서 그 이미지를 다시 배포하면 이력 검사("Flyway history differs")에서 멈춘다. 이미지 롤백은 DB 복원 수단이 아니다.
- 앞으로 `CREATE TEMPORARY TABLE`을 쓰는 마이그레이션도 앱 계정으로 실행할 수 있다. 앱 DB 계정에 필요한 권한은 [AWS CI/CD 문서](aws-cicd.md)에 정리했다.
