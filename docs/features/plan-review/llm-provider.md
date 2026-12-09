# BE4 AI 검토 추론 Provider 전환 (Ollama ↔ 외부 LLM API)

- 작성일: 2026-12-09
- 배경: 서울 리전 G and VT On-Demand vCPU 할당량 승인이 끝나지 않아 GPU EC2(g4dn.xlarge)와 Ollama 환경을 발표 전에 확보하지 못할 수 있다. 발표 일정은 GPU 승인 여부와 상관없이 지켜야 한다.
- 결정: 기존 Ollama 경로는 그대로 두고 OpenAI API를 대체 Provider로 추가한다. Provider는 설정으로 명시적으로 하나만 고른다. 자동 Fallback은 만들지 않는다.
- 관련 결정: [DEC-BE4-003](../../decisions.md)

## 1. 구조

```
ReviewWorker (DB 선점·Lease, 변경 없음) ─┐
IncreaseRecommendationService (변경 없음) ┴─> SavingsReviewAgent (BE4, 변경 없음)
                                               │  ObjectProvider<ChatModel>, ToolCallingChatOptions,
                                               │  ToolCallingManager (Spring AI 공통 API만 사용)
                                               ▼
                                   GuardedChatModel (global/llm, 신규)
                                   ├ 외부 Provider: 전송 데이터 검사 → 일일 토큰 상한 → 동시 호출 제한
                                   ├ 공통: 지연·토큰·추정 비용 로그, 오류 코드 변환
                                   ▼
                     spring.ai.model.chat = ollama │ openai │ none   (LLM_PROVIDER)
                     OllamaChatModel               OpenAiChatModel    (빈 없음 → 503)
```

- Agent는 처음부터 Ollama 전용 클래스를 쓰지 않았다. Ollama에 묶인 부분은 Gradle starter와 `spring.ai.ollama.*` 설정뿐이다. 따라서 BE4 Agent 로직은 수정하지 않았다.
- Spring AI 2.0.1의 `OllamaChatModel`과 `OpenAiChatModel`은 도구를 자동 실행하지 않는다. 도구 실행은 Agent가 `ToolCallingManager`로 직접 처리한다. 그래서 증액 검토의 도구 결과(상품 후보)는 모델로 다시 전송되지 않는다. `SavingsReviewAgentProviderTest`로 확인했다.
- 금액은 지금처럼 BE3가 계산한다. 모델이 쓴 설명에서는 숫자가 든 문장을 지운다(`groundedReason`). 사용자 승인 전에는 계획을 바꾸지 않는다는 정책과 DB 작업 선점·Lease·중복 방지 구조도 바꾸지 않았다.

## 2. 변경 파일

| 파일 | 내용 |
|---|---|
| `backend/build.gradle` | `spring-ai-starter-model-openai:2.0.1` 추가 (Ollama starter는 유지) |
| `backend/src/main/resources/application.yml` | `spring.ai.model.chat=${LLM_PROVIDER:ollama}` 추가. 쓰지 않는 embedding·image·audio·moderation 자동 설정과 ChatClient를 끈다. `spring.ai.openai.*`와 `llm.guard.*` 추가 |
| `backend/src/main/java/com/woori/childasset/global/llm/*` | `LlmProvider`, `LlmConfiguration`(Provider 검증과 ChatModel 감싸기), `GuardedChatModel`, `OutboundPromptInspector`, `LlmUsageBudget`, `LlmGuardProperties`, `LlmUnavailableException` |
| `backend/src/test/java/com/woori/childasset/global/llm/*` | 전송 검사, 상한·동시성·오류 변환, Provider 선택 컨텍스트 테스트 |
| `backend/src/test/java/com/woori/childasset/SavingsReviewAgentProviderTest.java` | Ollama·OpenAI 설정 각각에서 기존 Agent의 Tool Calling 흐름과 BE3 계산 결과가 같은지 확인 |
| `infra/aws/deploy/prepare-secrets.sh` | 선택 secret `cmm/prod/ai/openai`가 있으면 `OPENAI_API_KEY`를 `backend.env`(0600)에 기록 |
| `infra/aws/deploy/compose.aws.yml` | backend에 `LLM_PROVIDER: "openai"`, 모델, 상한, 비용 추정 단가 설정 추가 |
| `infra/aws/terraform/prod/iam-app.tf` | APP 역할에 `cmm/prod/ai/openai-??????` 읽기 권한만 추가 (secret이 만들어지기 전에도 적용 가능) |
| `.env.example` | LLM 환경 변수 예시 |

GPU Terraform(`security-ai.tf`, `benchmark/`), VPC, ALB, RDS, ASG, 온프레미스 설정은 바꾸지 않았다. 외부 API 호출은 기존 APP 서버 2대와 NAT Gateway를 거친다.

## 3. Provider 전환 방법

| 값 | 동작 |
|---|---|
| `LLM_PROVIDER=ollama` (로컬 기본값) | 기존 Ollama 사용. 전송 검사와 비용 상한은 적용하지 않는다. |
| `LLM_PROVIDER=openai` (전환 전 운영 값) | OpenAI 사용. `OPENAI_API_KEY`가 없으면 **기동에 실패한다**. 빈 키를 넣으면 SDK가 인증 없이 호출하므로 기동 단계에서 막는다. |
| `LLM_PROVIDER=none` | ChatModel을 만들지 않는다. AI 검토만 `FAILED`나 503으로 끝나고 일반 금융 API는 정상 동작한다. |

- 값이 없거나 알 수 없는 값이면 기동에 실패한다. 두 starter의 자동 설정은 값이 없으면 모두 켜지기 때문이다.
- `LLM_TARGET`은 추론 서버 위치 라벨이다. `ollama`는 `local`(기본), `onprem`, `aws` 중 하나이고, `openai`는 `external`만 허용한다. 맞지 않는 조합이면 기동에 실패한다. 동작은 바꾸지 않고, 기동 로그 `LLM provider=… target=… model=… endpoint=…` 한 줄로 두 APP 서버의 설정이 같은지 비교한다. AWS GPU와 온프레미스 GPU는 같은 Ollama Provider를 쓰고 `OLLAMA_BASE_URL`만 다르다.
- 로컬: `.env`에 `LLM_PROVIDER=openai`와 `OPENAI_API_KEY=...`를 넣고 백엔드를 실행한다. 키는 커밋하지 않는다.
- AWS: `compose.aws.yml`의 `LLM_PROVIDER`를 바꾼 릴리스를 기존 CD로 배포한다. 두 APP 서버가 같은 compose와 같은 secret을 쓰므로 설정도 같다. compose가 바뀌면 선택적 배포가 backend만 다시 배포한다. secret만 바뀌어도 `secret_files_changed`로 backend가 다시 배포된다.

### OpenAI 활성화 순서 (각 단계마다 사용자 승인 필요)

2026-12-09 진행 상태: 1단계(IAM 적용)와 2단계(secret 생성)는 완료했다. 3단계 compose 변경은 이 PR에 포함되어 있고, 병합 후 main 배포가 남았다.

1. Terraform 적용: `aws_iam_role_policy.app_openai_secret`만 추가된 plan인지 확인한 뒤 적용한다.
2. Secrets Manager에 `cmm/prod/ai/openai`를 만든다. 값은 `{"OPENAI_API_KEY":"sk-..."}`이다. 키는 별도 OpenAI 프로젝트에서 발급한다. 이 프로젝트에 월 예산 한도와 허용 모델 제한을 건다.
3. `compose.aws.yml`을 `LLM_PROVIDER: "openai"`로 바꾸는 PR을 병합하고, CD로 배포한다.
4. 로그에서 `LLM provider=openai`와 `LLM call ... totalTokens=` 줄을 확인한다. 키는 어떤 로그에도 출력되지 않는다.

## 4. 모델 선정

평가 기준: Tool Calling(도구 하나 강제, 인자 없는 호출), 한국어 금융 설명, 응답 속도, Rate Limit, 비용, 연동 난이도.

| 항목 | OpenAI `gpt-5.4-mini` (선택) | Gemini Flash 계열 | Amazon Bedrock |
|---|---|---|---|
| Spring AI 2.0.1 연동 | 공식 starter, 코드 변경 없음 | 별도 starter(google-genai)나 OpenAI 호환 엔드포인트 필요 | Converse starter 필요, IAM 역할 사용(키 불필요) |
| Tool Calling | 지원, `parallel-tool-calls=false`로 한 번에 하나 | 지원 | 모델별로 다름 |
| 단가 (USD/1M, 입력/출력) | 0.75 / 4.50 ([OpenAI 발표](https://openai.com/index/introducing-gpt-5-4-mini-and-nano/)) | 최신 Flash 0.75 / 3.75로 보도됐으나 출처끼리 다르고 1월 인상 보도도 있음 | 서울 리전 가격·지원 모델을 공식 문서로 다시 확인해야 함 |
| 추가 준비 | 키와 프로젝트 예산 한도 | 키, 결제 프로젝트 | 모델 접근 신청, 리전 지원 확인 |
| 데이터 | `store=false`. 조직의 데이터 보존 정책은 계정에서 확인 | 유료 등급만 학습 제외 | AWS 내 처리 |

- 선정 이유: 이미 받은 SDK와 Spring AI starter만으로 붙고, 기존 Agent 코드를 바꾸지 않는다. Tool Calling이 안정적이고 단가도 비슷한 수준이다. Bedrock은 키가 필요 없다는 장점이 있지만 서울 리전 지원과 모델 접근 승인이 정리되지 않아, 발표 일정 기준의 후순위 대안으로 둔다.
- 설정: `reasoning-effort=none`, `max-completion-tokens=2048`, `store=false`. Spring AI가 쓰는 `/v1/chat/completions`에서는 `gpt-5.4-mini`의 도구 호출과 `reasoning_effort`(low 등)를 함께 쓸 수 없다. 실제로 400 오류가 났으므로 `none`으로 고정한다. 실측에서 도구 선택과 설명은 `none`으로 충분했다. 모델은 `OPENAI_MODEL`로 바꿀 수 있다. 재현성이 필요하면 날짜가 붙은 스냅샷 `gpt-5.4-mini-2026-03-17`으로 고정한다.
- 가격은 2026-12-09에 확인한 공개 자료 기준이다. 실제 과금 전에 OpenAI 가격 페이지와 계정의 Rate Limit 등급을 다시 확인한다.

## 5. 제한·장애 정책

| 위험 | 대응 |
|---|---|
| 응답 지연 | `OPENAI_TIMEOUT=20s`, `OPENAI_MAX_RETRIES=1`. Spring AI 2.0.1의 `OpenAiChatOptions`는 호출별 timeout 기본값 60초가 이 설정을 덮어쓴다. 그래서 `GuardedChatModel`이 매 호출 옵션에 설정값을 다시 넣는다(실호출 1ms 테스트로 확인). 호출 한 번은 최대 약 40초(백오프 별도)이고, Agent는 최대 5번 호출하므로 약 200초다. 작업 Lease 5분 안에 끝난다. 다만 서버가 `Retry-After`를 길게 주면 이 계산을 넘을 수 있다. 그때는 기존 Lease·`worker_token` 확인이 중복 저장을 막는다. |
| Ollama 응답 지연·연결 실패 | `OLLAMA_CONNECT_TIMEOUT=5s`, `OLLAMA_READ_TIMEOUT=25s`(`OllamaClientConfiguration`). Spring AI 기본 재시도(10회, 최대 3분 대기)는 Lease를 넘으므로 `spring.ai.retry.max-attempts=1`(재시도 1회), 백오프 1초로 줄였다. 이 설정은 Ollama에만 쓰인다. 호출 한 번은 최대 약 51초, Agent 5번 호출이면 약 255초로 Lease 5분 안에 끝난다. 응답이 멈춘 서버는 `AI_TIMEOUT`, 닫힌 포트(터널 단절 등)는 `AI_CALL_FAILED`로 바로 끝난다(`LlmConfigurationTest`의 루프백 서버 테스트로 확인). 실패 로그의 `root=`로 원인(`ConnectException`, `HttpTimeoutException`)을 구분한다. 모델 첫 적재는 25초보다 길 수 있으므로 GPU 서버에서 미리 적재해 둔다(7장). |
| Rate Limit (429) | SDK가 429·408·5xx에 한 번 재시도한다. 그래도 실패하면 `AI_RATE_LIMITED`로 처리한다. |
| 동시 호출 | 모든 Provider에 프로세스별 동시 호출 상한(`LLM_MAX_CONCURRENT_CALLS`, 기본 4)을 건다. 슬롯을 10초 안에 얻지 못하면 `AI_BUSY`로 처리한다. 공유 GPU(`OLLAMA_NUM_PARALLEL=1`)에서는 서버당 1로 낮춰 GPU 대기열을 APP 서버 수 이하로 유지한다. |
| 비용 | 프로세스별 UTC 일일 토큰 상한은 300,000이다(서버 2대이면 합계 600,000). 상한을 넘으면 호출을 보내지 않고 `AI_BUDGET_EXCEEDED`로 처리한다. 응답을 받은 뒤 집계하므로 마지막 호출만큼은 넘을 수 있다. 계정 전체 상한은 OpenAI 프로젝트 예산으로 건다. |
| 인증 실패 | `AI_AUTH_FAILED`. 키 값과 응답 본문은 로그에 남기지 않는다. |
| AI 장애 | 오류는 `LlmUnavailableException`(503, 코드만 포함)으로 바뀐다. 비동기 검토는 기존대로 `FAILED/CALCULATION_FAILED`로 끝나고, 증액 후보 API는 503으로 응답한다. 일반 금융 API는 ChatModel을 쓰지 않으므로 영향이 없다. |
| Fallback | 없음. OpenAI가 실패해도 Ollama로 넘기지 않고, GPU 장애 때도 OpenAI로 넘기지 않는다. 자동 Fallback이 필요하면 데이터 전송 정책과 비용 상한을 먼저 검토하고 승인을 받는다. |

## 6. 데이터 보안

- 모델로 가는 정보: 시스템·사용자 지시문, 계획의 월 예산·목표액·목표일, 상품 항목(계획 항목 UUID, `assetClass`, 납입 단위·최소·현재 금액, "미실행 시연 계획 · … · 카탈로그 키" 조건 문구), 남은 납입 횟수, BE3 비교 결과(시뮬레이션 UUID, 항목별 금액, 예상액·부족액). 이름, 연락처, 계좌, 카드, 인증 토큰, 마이데이터 원본 거래는 포함되지 않는다.
- 증액 검토는 "월 N원, 잔여 N개월" 문장 하나만 보낸다. 상품 후보는 서버 안에서만 쓴다.
- `OutboundPromptInspector`는 외부 Provider로 보내기 직전에 모든 메시지, 도구 인자, 도구 결과를 검사한다. 이메일, 주민등록번호, 전화번호, 카드번호, 하이픈으로 구분된 10자리 이상의 계좌번호, JWT, Bearer 토큰, API 키 형태가 보이거나 본문이 24,000자를 넘으면 전송하지 않는다. 이때 규칙 이름만 남긴다(`AI_OUTBOUND_DATA_BLOCKED:PHONE_NUMBER`).
- API 키는 Secrets Manager → `prepare-secrets.sh` → `/opt/cmm/secrets/backend.env`(0600) → backend 컨테이너 `env_file` 순서로만 전달한다. Git, 프런트엔드, Docker 이미지, 로그에는 넣지 않는다. 키 형식이 맞지 않으면 배포가 실패한다.
- `store=false`로 OpenAI의 대화 저장을 요청하지 않는다.

## 7. AWS GPU(Option A) Ollama 전환 절차

2026-12-10 진행 상태: 1단계는 완료했다(사용자 승인 후 Terraform apply). 2단계 compose 변경은 전환 PR에 있고, 이 PR은 Ollama timeout·재시도 보완(PR #74)이 `main`에 함께 올라간 뒤 배포한다. 3단계 Agent 측정은 배포 뒤에 한다.

1. `infra/aws/terraform/prod/ai_gpu.tf`로 Private GPU EC2를 만든다. 기존 `security-ai.tf`의 AI SG(APP SG에서만 11434 허용)를 쓰고, IAM은 SSM 권한만 준다. Bootstrap(`templates/ai-user-data.sh`)은 체크섬을 고정한 Ollama v0.40.21을 설치하고 `qwen3.5:9b-q4_K_M`을 받는다. `OLLAMA_NUM_PARALLEL=1`, `OLLAMA_MAX_LOADED_MODELS=1`, context 8192, `OLLAMA_KEEP_ALIVE=-1`로 두고, `ollama-warmup.service`가 부팅·재시작 때마다 모델을 미리 적재한다.
   - 결과: `i-095c217f7766dfd5b`(g4dn.xlarge, Tesla T4 16GB), `http://10.0.11.144:11434`(`terraform output aws_ai_ollama_base_url`). 33/33 레이어가 GPU에 적재됐다(VRAM 약 6.6GB).
   - 실측: 처음 적재는 약 68초였고 첫 응답은 120초를 넘었다. 미리 적재한 뒤 Ollama 재시작부터 준비까지 8초였다. APP-A·APP-C 호스트와 운영 backend 컨테이너에서 `/api/tags` 200을 확인했다. 일반 추론은 1.0–1.3초, Tool Calling은 10/10 성공(각 약 1.45–1.77초, 인자 `monthlyAmountKrw=50000`, `remainingMonths=9`)이었다. 모의 프롬프트로 Ollama를 직접 호출한 측정이며, Agent 전체 측정은 3단계에서 한다.
   - Bootstrap은 생성 때만 실행된다. 템플릿을 바꿔도 실행 중인 인스턴스는 교체하지 않는다(`ignore_changes`). 같은 변경은 SSM으로 적용한다. 인스턴스를 교체하면 사설 IP가 바뀌므로 compose의 `OLLAMA_BASE_URL`도 함께 바꾼다.
   - 비용: 서울 온디맨드 시간당 $0.647이다. 쓰지 않을 때는 인스턴스를 중지할 수 있다(EBS 유지, 다시 켜면 미리 적재가 자동으로 실행된다). 제거는 `aws_ai_gpu_enabled=false` plan을 승인받아 적용한다.
2. `compose.aws.yml`의 backend 환경 변수를 `LLM_PROVIDER: "ollama"`, `LLM_TARGET: "aws"`, `OLLAMA_BASE_URL: "http://10.0.11.144:11434"`, `LLM_MAX_CONCURRENT_CALLS: "1"`로 바꾼 PR을 배포한다. OpenAI 전용 값(`OPENAI_MODEL`, 단가)은 남겨도 쓰이지 않는다.
3. 같은 검증 항목(Tool Calling, 계산 일치, 동시 1·2·4명, 처리 시간)을 Ollama로 다시 측정한다.
4. 문제가 없으면 Secrets Manager의 `cmm/prod/ai/openai`를 삭제하거나 키를 폐기한다. 이 단계도 승인 후 진행한다. IAM 정책은 남아도 secret이 없으면 효과가 없다.
5. 되돌릴 때는 `LLM_PROVIDER`만 다시 바꿔 배포한다.

## 8. 실제 측정 결과와 예상 비용

2026-12-09 로컬에서 실제 OpenAI API로 측정했다. 응답 모델은 `gpt-5.4-mini-2026-03-17`, `reasoning-effort=none`이다. 입력은 합성 데이터이고, 단가는 입력 0.75 / 출력 4.50 USD per 1M로 계산했다.

| 동시 사용자 | 검토별 처리 시간 (ms) | 호출 수 | 호출별 지연 (ms) | 토큰 (입력/출력) | 검토당 비용 (USD) |
|---|---|---|---|---|---|
| 1 | 7,350 (첫 연결 포함) | 3 | 3,256 / 1,231 / 2,210 | 1,475 / 290 | 0.0024 |
| 2 | 3,667, 3,885 | 3 | 713~1,627 | 약 1,478 / 285~316 | 0.0024~0.0025 |
| 4 | 2,698~3,542 (묶음 3,552) | 3 | 688~1,347 | 약 1,478 / 210~307 | 0.0021~0.0025 |
| 증액 후보 조회 | 1,015 | 1 | 1,002 | 200 / 15 | 0.0002 |

- 모든 검토가 `findSavingsOptions` → `compareSavingsOptions` → `compareSavingsOptions` 순으로 도구를 정확히 호출했다. BE3 계산 결과(2,920,000원과 3,020,000원)도 기대값과 같았다.
- 동시 4명까지 Rate Limit(429)이나 지연 증가가 없었다. 첫 요청만 연결 수립 때문에 느렸다.
- 검토 한 건은 약 1,750 토큰, **약 USD 0.0025**다. 설계 단계 추정치(0.015)보다 낮다.
- 하루 상한 30만 토큰이면 서버 한 대당 검토 약 170건까지 처리할 수 있다. 상한을 모두 써도 서버당 최대 약 USD 1.35다.
- 이번 검증에 든 토큰은 측정 테스트 12,499개와 기존 통합 테스트 약 2,200개로, 합계 약 USD 0.03이다.
## 9. 검증 결과와 남은 항목

| 항목 | 상태 |
|---|---|
| 기존 BE4 단위 테스트(`SavingsReviewAgentTest` 등) | 로컬 통과 |
| Provider 선택(ollama·openai·none), 키 없으면 기동 실패, 단일 ChatModel, 호출별 timeout 적용 | `LlmConfigurationTest`, `GuardedChatModelTest` 통과 |
| 전송 데이터 검사 (차단 9종, 허용 5종, 도구 인자·결과 포함) | `OutboundPromptInspectorTest` 통과 |
| 전체 빌드와 MySQL 통합 테스트 (`--no-daemon build`) | 통과: 단위 203개, 통합 95개 (skip 4개는 실모델 테스트 등 환경 변수 조건부). timeout 수정 이후에는 관련 단위 테스트만 다시 실행 |
| 선택적 이미지 배포·롤백 격리 검증, 인프라 단위 테스트, `terraform validate` | 통과 |
| **실제 OpenAI 연결과 Tool Calling** | 통과 (`LiveProviderMeasurementTest`, `LocalModelIntegrationTest`) |
| **금융 계산 결과 일치** | 통과 (동시 1·2·4명 모든 검토) |
| **대응 후보 생성 → 보호자 승인 → 계획 변경과 이력** | 통과 (`LocalModelIntegrationTest`, MySQL Testcontainers) |
| **동시 사용자 1·2·4명, 실제 처리 시간, 토큰·비용** | 측정 완료 (위 8장) |
| **Timeout, 인증 실패** | 실호출 통과: 1ms → `AI_TIMEOUT`(50ms), 잘못된 키 → `AI_AUTH_FAILED` |
| AI 장애 시 검토 `FAILED` 처리 | 첫 실행(400 오류)에서 실제 Worker가 `FAILED`로 끝나는 것을 확인 |
| Rate Limit 429 | 실제로 일으키지 못함. 가짜 모델 테스트로만 확인 |
| 한국어 설명 품질 | 숫자 제거 규칙은 통과. 문장 품질은 사람이 따로 검토해야 함 |
| **APP 서버 2대 같은 설정, 테스트 도메인 E2E** | 미검증. Terraform 적용, secret 생성, 배포 승인 필요 |
