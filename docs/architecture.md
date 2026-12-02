# 시스템 아키텍처

## 서비스 구성

백엔드는 **우리 서비스 서버**와 **금융모의서버** 두 HTTP 서비스로 구성한다. 각 서버가 자신의 논리 DB에 연결한다.

| 서버 | 연결 DB | 이번 구현 범위 | 후속 범위 |
| --- | --- | --- | --- |
| 우리 서비스 서버 | `woori_child_asset` | 보호자 인증·가족·동의, 은행·카드 수집과 품질 검증, 가구 재무 분석·확정, 자녀·목표, 상품 추천·계획, 대시보드·변화 알림 | 모의 상품 실행 요청과 계획을 검증하고 실행 API를 호출한다. |
| 금융모의서버 | `mock_mydata` | 자기 DB의 계좌·거래·카드·청구서·청구 상세를 조회하여 Mock MyData HTTP API로 응답한다. | 모의 가입·자동이체·납입 원장은 별도로 설계한다. |

```mermaid
flowchart LR
    FE["보호자 웹"] -->|"서비스 HTTP API"| APP["우리 서비스 서버"]
    APP -->|"자기 DB 연결"| SDB[("MySQL<br/>woori_child_asset")]
    APP -->|"은행·카드 조회 HTTP 요청"| MOCK["금융모의서버"]
    MOCK -->|"조회 결과·커버리지·다음 커서"| APP
    MOCK -->|"자기 DB 연결"| MDB[("MySQL<br/>mock_mydata")]
```

보호자가 분석을 시작하면 우리 서비스 서버의 BE2가 BE1 공개 인터페이스에서 유효 동의와 허용 범위를 확인한다. BE2는 허용된 보호자·기관·자료 범위로 금융모의서버의 `/mock/v1` API를 호출한다. 금융모의서버는 소유 관계와 조회 범위를 확인하고, 자기 DB에서 기간·커서 조건에 맞는 거래 및 커버리지를 조회해 반환한다. BE2는 페이지·확보월을 검증하고 분석과 검토를 진행한다. 분석 결과는 보호자 최종 확정 시 우리 서비스 DB에 저장한다. 브라우저 요청은 우리 서비스 서버로 연결한다. [API 명세](api-spec.md#32-be2--독립-mock-mydata-http-제안)

DB 간 JOIN과 FK는 두지 않는다. `subjectKey`·`institutionCode`·계좌/카드 원천 키로 API 데이터를 식별한다. 보호자·동의와 Mock 원천의 매핑은 우리 서비스에서 관리한다. [DB 명세와 두 ERD](database.md)

## 개발서버 배포 구성

**개발 환경 권장 구성은 앱 컨테이너 2개와 MySQL 8.4 인스턴스 1개다.** MySQL 안에 논리 DB 2개를 만들고 계정과 마이그레이션을 분리한다. 두 앱은 같은 호스트에서 실행할 수 있다.

| 구성 | 개발서버 예시 | 연결 범위 |
| --- | --- | --- |
| 우리 서비스 서버 | `backend:8080` | 프런트 요청을 받고 `mysql:3306/woori_child_asset`에 연결 |
| 금융모의서버 | `mock-finance:8081` | 내부 HTTP에서 `/mock/v1` 제공. `mysql:3306/mock_mydata`에 연결 |
| MySQL 8.4 | `mysql:3306` | 공유 내부 네트워크. DB별 전용 계정으로 접근 |

포트와 컨테이너 이름은 설정 예시다. BE2의 Mock API 기본 주소는 같은 Docker 네트워크 안에서 `http://mock-finance:8081`을 사용하도록 설정할 수 있다. 외부 공개 진입점은 우리 서비스 서버로 두고, 금융모의서버와 MySQL은 내부에서 접근하도록 구성한다. 동일 인스턴스를 사용하면 개발 비용과 관리 작업을 줄일 수 있으며, 물리 격리가 필요해지면 금융모의서버의 DB 연결 주소를 별도 인스턴스로 옮길 수 있다.

### 초기 설정 순서

1. **논리 DB와 계정을 준비한다.** DB 관리자가 아래 SQL로 두 DB를 만든다. 예시 런타임 계정은 서비스용 `woori_app`과 금융모의서버용 `mock_mydata_reader`다. 서비스에는 자기 DB의 필요한 읽기·쓰기 권한, 조회용 Mock 서버에는 자기 DB의 읽기 권한을 준다. 테이블 생성과 시드 적재는 각 DB에 권한을 가진 별도 작업으로 실행한다. 비밀번호는 개발서버 환경 변수 또는 비밀 설정으로 주입한다.

   ```sql
   CREATE DATABASE IF NOT EXISTS woori_child_asset
     CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
   CREATE DATABASE IF NOT EXISTS mock_mydata
     CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
   ```

2. **스키마를 준비한다.** 우리 서비스 Flyway는 `woori_child_asset`을 대상으로 하고 금융모의서버는 `mock_mydata`의 스키마를 별도로 관리한다. 빈 개발·시연 DB를 수동 초기화할 때는 `woori-won-mysql-setup.zip`의 `00-create-databases.sql`, `01-service-schema.sql`, `02-mock-schema.sql`을 순서대로 적용한다. 수동 스키마에는 Flyway 이력이 없으므로 앱 연결 전 마이그레이션 적용 방식을 팀과 합의한다. 현재 Compose에는 서비스용 MySQL과 백엔드가 정의되어 있어 금융모의서버와 두 번째 DB·계정 설정은 구현 시 추가한다.
3. **SQL 시드를 Mock DB에 적재한다.** 빈 `mock_mydata`에 `03-mock-demo-data.sql`을 한 번 적용한다. 금융모의서버는 은행·카드 원천과 `mock_month_coverage`를 DB에서 조회해 기간·페이지 조건에 맞는 HTTP JSON 응답을 생성한다. [시연 데이터 적재 기준](database.md#시연-데이터-적재-기준)
4. **서비스 테스트는 목적에 맞춰 준비한다.** 수집부터 보여주는 시연은 수동 설정 기준 `03`까지 준비하고 BE1의 테스트 계정·가족·동의를 설정한 뒤 거래 조회부터 재무 분석 확정까지 진행한다. 이미 저장된 화면은 스키마가 준비된 별도 시연용 `woori_child_asset`에 `04-demo-baseline.sql` → `05-demo-decrease.sql`을 순서대로 적용해 검수한다. 적용 전 시드와 대상 스키마의 호환성을 확인한다.
5. **분리된 연결을 확인한다.** 각 앱이 자기 DB에 접속할 수 있고 상대 DB 접근이 차단되는지 확인한다. 서비스 서버에서 Mock API를 호출해 허용 범위, 기간·페이지, 정상 0건과 미확보월 구분을 확인하고, 보호자 확정 후 서비스 DB에 분석 결과가 저장되는지 검수한다.

### AWS 배포 구성도

공개 ALB는 각 AZ의 우리 서비스 서버로 연결한다. 금융모의서버는 같은 노드에서 별도 앱으로 실행하는 구성 예시이며 서비스 서버와 내부 HTTP로 통신한다. 두 앱은 같은 RDS 엔드포인트에서 각자의 논리 DB에 연결한다. 기존 AWS 2개 AZ, NAT, RDS Multi-AZ와 AWS와 분리된 온프레미스 배포 기준을 적용한다.

![두 애플리케이션과 두 논리 DB를 표시한 AWS 배포 구성도](assets/architecture-two-services-two-databases.png)
