# 실제 MySQL 로컬 연동

2026-12-03에 이 작업 디렉터리에 구성한 개발 환경이다. 저장소의 모의 금융자료를 사용하며,
브라우저 → Vite 프록시 → 실제 Spring Boot → MySQL 및 독립 금융원천 HTTP 서버로 연결한다.
메모리 저장소를 사용하는 `runLocalBackend` 실행 구성은 사용하지 않는다.

| 서비스 | 주소 / 저장 위치 |
| --- | --- |
| 프런트 | http://127.0.0.1:5173/?be2=live |
| 백엔드 | http://127.0.0.1:8080/api/health |
| 금융원천 HTTP | 127.0.0.1:8081 |
| MySQL 8.4 | 127.0.0.1:3307 |
| 데이터 | 루트의 `mysql-data/instance-84/` (Git 제외) |
| 비밀 설정 | 루트 `.env`, 프런트 `frontend/.env.local` (Git 제외, 권한 600) |

서비스 DB `woori_child_asset`은 기존 Flyway V1~V7로 생성했다. 금융원천 DB `mock_mydata`는
`infra/database/mock/migration`의 V1~V2로 생성했다. 기존 SQL을 수정하거나 수동 ERD DDL을
중복 실행하거나 Flyway baseline으로 이력을 우회하지 않았다. 앱은 `ddl-auto: validate`를 유지한다.

ERD 문서의 DB-52~53 로그인 세션 테이블과 P2 후속 설계는 미적용 제안이다.
문서에 표현된 전체 구조와 현재 적용된 마이그레이션의 범위는 다르며, 이를 임의로 신규 SQL로
확정하지 않는다. 추가 계약은 BE1(로그인), BE3(P2) 및 관련 담당자와 조율한다.

앱 전용 계정 `woori`는 서비스 DB에만, `mock_mydata_migrator`는 원천 DB에만 쓰기 권한을 가진다.
원천 HTTP 서버는 `mock_mydata_reader`의 SELECT 권한만 사용한다. 암호는 로컬 `.env`에서 읽으며 출력하지 않는다.

## 다시 실행

현재 프로세스가 실행 중이면 중복 실행하지 않는다. 프로세스를 종료했거나 컴퓨터를 재시작한 뒤에는
프로젝트 루트에서 다음 명령을 각각 별도 터미널로 실행한다. macOS Homebrew MySQL 8.4와 Java 21이 필요하다.

```bash
bash infra/local-dev.sh mysql
bash infra/local-dev.sh mock
bash infra/local-dev.sh backend
bash infra/local-dev.sh frontend
```

MySQL이 준비된 다음 나머지 서비스를 실행한다. `mock`은 목업 Flyway를 먼저 실행한 뒤 조회 서버를 시작한다.
백엔드는 시작할 때 서비스 Flyway를 실행하고, `local` 프로필이면 BE2 시연 가족 시드를 적용한다.
조회 서버 없이 독립 금융원천 마이그레이션만 적용하려면 MySQL 실행 중에 다음을 사용한다.

```bash
bash infra/local-dev.sh migrate-mock
```

`local-dev.sh mysql`은 기존 데이터 디렉터리만 사용하며 초기화 SQL을 다시 실행하지 않는다.
실행한 터미널에서 Ctrl+C로 종료할 수 있다. DB 파일과 `.env`를 보존하면 저장된 계획이 유지된다.

프런트가 요구하는 Node 버전은 24다. 현재 기기에서 검증 시 사용된 버전은 26.8.2이며,
팀의 정식 빌드·CI에서는 저장소가 지정한 버전을 사용한다.

## 데이터와 검증

BE1 local 시드의 보호자 A·B로 공개 API를 통해 가족, 초대 수락, 수집·분석·가족 공유 동의를 준비했다.
원천 시드가 2026년 3월까지 있으므로 `.env`의 `MOCK_ANALYSIS_INSTANT`는
`2026-04-01T01:00:00Z`다. 수집 대상 월만 고정하며 동의 유효성·확정 시각은 현재 시각을 사용한다.
로그인 보류 기간의 `X-Demo-Guardian-Id` 인증과 local 추천 정책·상품 조건 자료를 사용한다.

실제 HTTP와 DB에서 확인한 흐름:

- 수집 → 2026-01~03 가구 분석 → 검토 항목 확정 → 월 가용금액 423,333원 저장.
- 투자 성향 저장 → 자녀 목표 작성안 → 월 100,000원 추천 → 미리보기 `canConfirm=true`.
- 보호자 A 한 명의 확정으로 `APPLIED`, 계획 revision 1 저장.
- 같은 `Idempotency-Key` 재요청에서 동일 결과 반환, 대시보드·자녀 상세 재조회.
- 백엔드 재시작 후 저장된 분석과 확정 계획 재조회.

검증용 자녀 이름은 `연동검증 자녀`다. 은행·카드 데이터와 보호자는 모두 모의 자료다.
실제 금융기관 연결·가입·거래를 수행하는 환경은 아니다.

`?be2=live`도 첫 시작 화면에서 출발한다. '우리 아이 계획 시작하기' → 서버의 보호자·가족 확인 →
동의 조회·저장 → 서버 분석 → 자녀 목표·추천·확정 순서로 직접 테스트할 수 있다.
기존 가족·계획을 유지해 보여주므로 데이터를 새로 만들거나 초기화하는 버튼은 아니다.
첫 화면을 다시 보려면 같은 주소에서 새로고침한다. 서버에 저장된 데이터는 유지된다.
