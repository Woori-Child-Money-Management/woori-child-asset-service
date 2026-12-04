# 디자인 원본 (Claude 디자인 캔버스 · Page 2 "구현 대상")

이 폴더의 HTML 파일은 화면 디자인의 **기준 원본**이에요. 코드에 디자인을 옮길 때는 기존 화면이 아니라 이 파일을 기준으로 섹션 순서, 글자 크기, 간격, 색, 모서리를 맞춰요.

## 파일과 대상 코드

코드 파일 경로는 `frontend/` 기준이에요. (`src/Home.tsx` → `frontend/src/Home.tsx`)

| 디자인 파일 | 코드 파일 | 화면(`screen`) |
|---|---|---|
| `01-home.html` | `src/Home.tsx` | `home` |
| `02-survey-intro.html` | `src/SurveyFlow.tsx` | `survey-intro` |
| `03-survey.html` | `src/SurveyFlow.tsx` | `survey` |
| `04-survey-result.html` | `src/SurveyFlow.tsx` | `survey-result` |
| `05-portfolio.html` | `src/RecommendedPortfolio.tsx` | `portfolio` |
| `06-approval.html` | `src/PlanFlow.tsx` | `approval` (계획 확정) |
| `07-complete.html` | `src/App.tsx` | `complete` |
| `08-surplus.html` | `src/ReplanFlow.tsx` | `surplus-proposal` |
| `09-splash.html` | `src/App.tsx` | `splash` |
| `10-connect.html` | `src/Onboarding.tsx` | `connect` |
| `11-household-analysis.html` | `src/HouseholdAnalysis.tsx` | `household-analysis` (확인·요약형 대표) |
| `12-child.html` | `src/ChildInformation.tsx` | `child` (입력형 대표) |
| `13-dashboard.html` | `src/PlanFlow.tsx` | `dashboard` |
| `14-goal.html` | `src/GoalEntry.tsx` | `goal` (자녀별 목표 설정) |
| `15-products.html` | `src/DirectProductDesigner.tsx` (PlanFlow) | `products` (상품 고르기) |
| `16-replan-compare.html` | `src/ReplanFlow.tsx` | `replan-compare` (변경 전후 비교, `replan-products`도 같은 틀) |
| `17-replan-complete.html` | `src/ReplanFlow.tsx` | `replan-complete` |
| `18-invite.html` | `src/Onboarding.tsx` | `invite` (배우자 초대) |

같은 틀을 따르는 화면:
- 입력형(`12-child.html`): 목표금액·기간(`goal-details`), 배우자 초대(`invite`), 자산 등록(`assets`)
- 선택형(`03-survey.html`의 답변 카드): 자녀 수(`child-count`), 목표 선택(`goal`)
- 확인·요약형(`11-household-analysis.html`): 가족·연결 상태(`family`), 변경 전후 비교(`replan-compare`)
- 안내형(`02-survey-intro.html`): 가족 등록 시작(`start`)

## 파일 읽는 법

- 디자인 캔버스 형식이에요. 화면은 `<x-dc>` 안의 마크업이고, 스타일은 각 요소의 `style="..."`에 들어 있어요.
- `{{bg}}`처럼 중괄호로 된 값은 파일 맨 아래 `<script>`의 `renderVals()`에서 정해요. 기본 테마 값(대부분 `light`)을 기준으로 읽어요.
- `<sc-for>`는 반복, `<sc-if>`는 조건부 표시예요.
- 화면 크기는 폭 390px 기준이에요. 높이는 캔버스용이라 코드에서는 내용 길이에 맞춰요.
- 숫자·이름(지우, 5,000만 원 등)은 예시예요. 코드에서는 실제 상태 데이터에 연결해요.
- 색은 코드에서 `src/index.css`의 CSS 변수로 바꿔 써요. (#316FEB → `--color-primary`, #1F4FB5 → `--color-primary-strong`, #E8F3FE → `--color-sky`, #F1F3F5 → `--color-gray-bg`, #E3E6E9 → `--color-border`, #34393F → `--color-ink`, #6B7178 → `--color-muted`)
- 글꼴은 Wooridaum. 굵기는 세 가지만 써요.
  - 얇게 300: 큰 숫자
  - 일반 400: 본문, 설명, 라벨, 목록의 값, 알약·배지, 아바타 글자
  - 굵게 700: 큰 화면 제목, 버튼, 카드·섹션 제목, AI 배너 제목, 선택된 항목, 합계처럼 화면에서 가장 중요한 값 한두 개
  - 200, 500, 600은 쓰지 않아요.

디자인을 바꾸면 캔버스에서 다시 내보내 이 폴더를 갱신해요.

2026-12-03 사용자 승인 사항: 큰 화면 제목은 화면 전체에서 700(Bold)으로 통일해요.
기존 HTML 원본의 큰 제목 300보다 이 기준을 우선 적용하며, 숫자·본문의 굵기는 유지해요.

2026-12-04 사용자 승인 사항: 설문 문항은 iPhone 16 프레임 안에 질문·선택지·다음 버튼이 함께 보이도록 배치해요.
헤더는 한 줄, 문항 제목은 28px, 선택지 터치 영역은 56px 이상으로 두고 긴 답변은 줄바꿈해요.
하단과 홈 표시줄까지 하늘색 배경을 유지하며 다음 버튼은 중앙에 배치해요.
크기는 `src/index.css`의 설문 토큰, 배치는 `src/phone-layout.css`에서 관리해요.
