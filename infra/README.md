# Infrastructure

AWS 인프라, 컨테이너 및 배포 환경 관리

## 로컬 Mock MyData

개발용 MySQL의 빈 `mock_mydata`에 팀 설정 ZIP의 `02-mock-schema.sql`, `03-mock-demo-data.sql`을 순서대로 적용한다. Mock 서버에는 해당 DB의 `SELECT` 전용 계정을 사용한다.

`MOCK_DB_URL`에 `jdbc:mysql://127.0.0.1:<port>/mock_mydata` 형식의 JDBC 주소를 지정하고 `MOCK_DB_USER`, `MOCK_DB_PASSWORD`를 환경에서 주입한다. `backend/`에서 아래 명령으로 실행한다. 기본 주소는 `127.0.0.1:8081`이며 `MOCK_BIND_ADDRESS`와 `MOCK_PORT`로 설정할 수 있다.

```powershell
.\gradlew.bat runMockMyData
```

로컬 시드와 HTTP를 함께 확인할 때는 같은 환경 변수로 아래 테스트를 실행한다. 두 개의 기준일로 최근 완료월을 조회하며, BE1 권한 입력은 테스트 대역으로 공급한다.

```powershell
.\gradlew.bat integrationTest --tests '*MockMyDataLocalDatabaseTests'
```

조회는 `/mock/v1` 아래에서 `subjectKey`, `institutionCode`, 반복 가능한 `allowedKey`를 받는다. 목록과 상세의 페이지는 `offset`, `totalCount`, `nextCursor`를 반환한다. 기간 조회는 요청한 모든 월의 `coverage`를 반환하며 월 전체가 제공되는 경우만 `AVAILABLE`로 표시한다. 이 형식은 로컬 Mock 검증에 사용한다.
