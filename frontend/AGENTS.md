# 프런트엔드 화면 작업 지침 (frontend/)

이 지침은 `frontend/` 안에서만 적용돼요. 저장소 공통 규칙(담당 범위, 작업 절차, 브랜치·PR, 데이터 보안)은 루트 [`AGENTS.md`](../AGENTS.md)를 따르고, 아래는 화면 디자인 작업에 필요한 규칙이에요. 경로는 모두 `frontend/` 기준이에요.

서비스: 부모가 함께 자녀의 교육·독립자금을 준비하는 모바일 웹 서비스예요. 우리WON뱅킹 앱 안의 추가 기능이라는 설정이에요. React 19 + TypeScript + Vite 8 + Tailwind CSS v4, 화면 폭 390px(모바일) 기준이에요.

## 지금 작업의 원칙 (가장 중요)

- **이미 동작하는 화면에 디자인을 얹는 작업** 중이에요. 디자인 기준 원본은 [`design/`](design/README.md) 폴더의 HTML이에요. 기존 화면 모양이 아니라 이 파일을 기준으로 맞춰요.
- 디자인 작업을 할 때 `useState`, 이벤트 핸들러, props, 계산 함수, 화면 이동(`go`) 로직은 **바꾸지 않아요**. JSX 구조, className, CSS만 바꿔요.
- 로직을 꼭 바꿔야 하면 먼저 이유와 바꿀 부분을 설명하고 확인을 받아요.
- 큰 작업은 바로 고치지 말고, 어떤 파일을 어떻게 바꿀지 계획부터 보여줘요.
- 한 번에 한 화면씩 작업해요.

## 디자인 규칙

- 색·글자 크기·간격·모서리는 `src/index.css`의 `:root` CSS 변수만 써요. `#316FEB` 같은 색을 직접 쓰지 않아요.
  - 주요 색: `--color-primary`(#316FEB), `--color-primary-strong`(#1F4FB5), `--color-primary-mid`, `--color-primary-soft`, `--color-sky`(#E8F3FE), `--color-gray-bg`, `--color-border`, `--color-line`(하늘색 바탕 위 테두리), `--color-ink`(본문), `--color-muted`(보조 글자)
  - 큰 숫자·제목: `--text-hero` 64, `--text-display` 48, `--text-number` 40, `--text-question` 34
  - 모서리: `--radius-button`(알약 999), `--radius-card` 28, `--radius-box` 24, `--radius-sheet` 32
- 글꼴은 Wooridaum(우리다움). 굵기는 `design/` 파일에 적힌 값을 그대로 쓰고, 300 · 400 · 700만 써요(자세한 기준은 `design/README.md`).
- 버튼·카드·배너·차트는 `src/components.tsx`의 공통 컴포넌트를 먼저 찾아 재사용하고, 없으면 거기에 추가해요.
- 버튼 위계:
  1. AI 제안: 연한 하늘색(또는 흰색) 알약 배너 + 블루 화살표 원
  2. 주요 행동: 블루로 꽉 채운 버튼. **화면당 하나만**
  3. 보조: 회색·흰색 원이나 알약 버튼
  4. 정보: 버튼 모양을 쓰지 않아요. 비율은 도넛 차트나 얇은 막대 + 글자로 보여줘요.
- 화면 배경: 홈·확정 완료는 위 블루 + 아래 흰 시트, 설문·결과·추천·계획 확정은 전체 연한 하늘색 + 흰 카드, 가입·연결(스플래시·마이데이터 연결·가구 분석·자녀 등록)과 대시보드는 흰 배경.
- 터치 영역은 44px 이상. 흰 글자는 블루(`--color-primary`) 이상 진한 바탕 위에만 써요.

## 문구 규칙

- 해요체, 짧고 쉬운 말.
- 모의 기능에는 "모의" 또는 "시연용"을 표시하고, 실제 가입·납입·거래가 일어나지 않는다는 점을 숨기지 않아요.
- AI는 설명과 제안만 해요. 금액 계산과 상품 조건 확인은 서버(또는 기존 계산 함수)가 하고, 보호자가 확정하기 전에는 아무것도 실행되지 않아요.
- "공동 승인", "두 분 모두 승인", "엄마·아빠가 함께 결정" 같은 표현은 쓰지 않아요. 대신 "확정", "가족과 함께 보기", "가족 공유"를 써요.

## 계획 확정과 가족 공유 (확정된 화면 규칙)

- 계획은 **보호자 한 명이 확정**하면 확정돼요. 두 명이 함께 결정해도 되고, 한 명만 해도 돼요.
- 한 명이 확정하면 다른 보호자는 **같은 계획을 언제든 볼 수 있고**, "엄마가 계획을 확정했어요" 같은 **알림을 받아요**.
- 확정 전에 배우자에게 **"같이 보자고 요청하기"**를 보낼 수 있어요. 선택 기능이라 보내지 않고 바로 확정해도 돼요.
- 설문은 한 명만 응답해도 되고, 두 명이 응답하면 함께 반영해요.
- 승인 화면(`approval`)에서는 엄마/아빠 승인 카드(`ApprovalCard`)와 부모 전환(`Switcher`)으로 2/2 승인을 받는 구조를 쓰지 않아요. "가족과 함께 보기" 카드 + "계획 확정하기" 버튼 하나로 구성해요.
- 기존 코드의 "공동 승인 방식은 검토 중" 안내 문구는 화면을 옮길 때 지우고, "실제 가입·거래는 이루어지지 않아요"만 남겨요.
- 이 규칙이 `docs/`의 BE4 "공동 확인" 등 공통 설계와 다르면, 화면을 바꾸기 전에 담당자와 확인해요.

## 주요 화면과 파일

- `src/App.tsx`: 화면 전환(`screen` 상태), 헤더, 공통 레이아웃
- `src/model.ts`: `Screen` 타입과 상태 정의
- `src/Home.tsx`: 홈 (`home`)
- `src/SurveyFlow.tsx`: 설문 시작·설문·투자유형 결과 (`survey-intro`, `survey`, `survey-result`)
- `src/RecommendedPortfolio.tsx`: 추천·계획 확정 (`portfolio`)
- `src/PlanFlow.tsx`: 계획 확정·대시보드 (`approval`, `dashboard`)
- `src/ReplanFlow.tsx`: 잉여자금 제안·재설계 (`surplus-proposal` 등)
- `src/Onboarding.tsx`, `src/Registration.tsx`: 가족·자녀 등록
- 계산 로직: `planning.ts`, `plan-calculations.ts`, `investment-policy.ts`, `replan.ts` (디자인 작업 중에는 수정하지 않아요)
- 스타일: `src/index.css`(Tailwind import, `@font-face`, `:root` 토큰), `src/design-system.css`(화면 공통 표현 규칙)

## Styling

Tailwind CSS v4를 `@tailwindcss/vite` 플러그인으로 써요. `src/index.css`는 `@import "tailwindcss";`로 시작하고, `@import` 다음에 `@font-face`와 글꼴 기본값을 둬요. 레이어 밖의 CSS는 모든 레이어보다 우선하므로, `body`·제목·`button`·`input` 같은 전역 요소 기본값은 `@layer base { ... }` 안에 둬요.

## 실행과 검증

- `frontend/`에서 `npm run dev`로 실행해요. 주소는 http://localhost:5173 이에요.
- 작업이 끝나면 `npm run typecheck`, `npm run lint`, `npm run build`를 실행해 오류가 없는지 확인해요.
- 화면을 직접 눌러 버튼·입력이 그대로 동작하는지 확인해요.
