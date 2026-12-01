// 투자성향 설문 문항 (정책 정의서 v5.0 STEP 03·04 구조)
// ─────────────────────────────────────────────────────────────
// 문항 문구와 선택지는 담당 조원이 확정할 예정이에요.
// 확정되면 이 파일의 글자만 바꾸면 되고, 화면·판정 로직은 수정할 필요가 없어요.
// 점수(0~4)와 비교쌍 구조는 정책서 기준이므로 바꾸지 마세요.

/** 문구가 확정되면 false로 바꾸면 화면의 '문항 준비 중' 표시가 사라져요. */
export const QUESTIONS_DRAFT = true;

export type RiskKey = "W" | "C" | "I" | "E" | "K";
export type Factor = "S" | "F" | "R" | "L";

export type RiskQuestion = {
  key: RiskKey;
  /** 평가 항목 이름 (정책서 용어) */
  item: string;
  question: string;
  /** 0점부터 4점까지 순서대로 5개 */
  options: [string, string, string, string, string];
};

export const riskQuestions: RiskQuestion[] = [
  {
    key: "W",
    item: "손실 감내 의사",
    question: "아이를 위해 모은 돈에서\n어느 정도 손실까지 괜찮으세요?",
    options: [
      "원금 손실은 원하지 않아요",
      "약간의 손실은 괜찮아요",
      "어느 정도 손실은 감수할 수 있어요",
      "꽤 큰 손실도 감수할 수 있어요",
      "큰 손실도 감수할 수 있어요",
    ],
  },
  {
    key: "C",
    item: "재무 감내 능력",
    question: "아이 자금에서 손실이 나면\n가계에 어떤 영향이 있나요?",
    options: [
      "필수 생활비·교육비에 차질이 생겨요",
      "다른 저축 계획을 크게 바꿔야 해요",
      "일부 계획만 조정하면 돼요",
      "필수 자금에는 영향이 없어요",
      "여유자금이라 충분히 감당할 수 있어요",
    ],
  },
  {
    key: "I",
    item: "소득 안정성",
    question: "앞으로 몇 년 동안\n가계 소득은 어떨 것 같나요?",
    options: [
      "소득이 중단될 예정이에요 (휴직·퇴직 등)",
      "크게 줄어들 가능성이 높아요",
      "변동이 있는 편이에요",
      "대체로 안정적이에요",
      "매우 안정적이에요",
    ],
  },
  {
    key: "E",
    item: "투자 경험",
    question: "펀드·주식 같은 투자상품을\n이용해 본 적이 있나요?",
    options: [
      "예·적금만 이용해 봤어요",
      "원금보장 상품 위주로 이용해 봤어요",
      "채권형 펀드 등에 투자해 봤어요",
      "혼합형 펀드·주식형 ETF에 투자해 봤어요",
      "주식 등 다양한 투자를 충분히 해봤어요",
    ],
  },
  {
    key: "K",
    item: "금융 이해도",
    question: "투자상품의 수익과 손실 구조를\n얼마나 알고 계세요?",
    options: [
      "예·적금 외에는 잘 몰라요",
      "원금 손실이 날 수 있다는 정도만 알아요",
      "수익과 손실이 생기는 구조를 대략 알아요",
      "수수료·보수 같은 비용까지 비교할 수 있어요",
      "상품 구조와 위험을 스스로 분석할 수 있어요",
    ],
  },
];

export const factorLabels: Record<Factor, { title: string; description: string }> = {
  S: { title: "안정성", description: "원금이 줄어들지 않는 것" },
  F: { title: "납입 유연성", description: "납입액을 바꾸거나 쉬어갈 수 있는 것" },
  R: { title: "수익성", description: "비용을 빼고 더 많이 불어나는 것" },
  L: { title: "유동성", description: "필요할 때 바로 꺼낼 수 있는 것" },
};

export type PairQuestion = { a: Factor; b: Factor; question: string };

/** 6개 비교에서 각 지표가 정확히 3번씩 나와요 (정책서 4-1). 순서·조합은 바꾸지 마세요. */
export const pairQuestions: PairQuestion[] = [
  { a: "S", b: "R", question: "아이 자금 상품을 고를 때\n더 중요한 쪽은?" },
  { a: "S", b: "F", question: "아이 자금 상품을 고를 때\n더 중요한 쪽은?" },
  { a: "S", b: "L", question: "아이 자금 상품을 고를 때\n더 중요한 쪽은?" },
  { a: "F", b: "R", question: "아이 자금 상품을 고를 때\n더 중요한 쪽은?" },
  { a: "F", b: "L", question: "아이 자금 상품을 고를 때\n더 중요한 쪽은?" },
  { a: "R", b: "L", question: "아이 자금 상품을 고를 때\n더 중요한 쪽은?" },
];

export const TOTAL_QUESTIONS = riskQuestions.length + pairQuestions.length;
