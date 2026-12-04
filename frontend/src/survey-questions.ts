// v5.3 STEP 03・04: wording only. Keep W/C/I/E/K, scores 0..4,
// six comparison pairs, and a/b/equal/unknown response values unchanged.
// The policy defines evaluation criteria, not an official questionnaire.
export const QUESTIONS_DRAFT = true;

export type RiskKey = "W" | "C" | "I" | "E" | "K";
export type Factor = "S" | "F" | "R" | "L";

export type RiskQuestion = {
  key: RiskKey;
  /** 평가 항목 이름 (정책서 용어) */
  item: string;
  question: string;
  /** 화면용 고지. 응답값·점수·서버 필드에 포함하지 않아요. */
  guidance?: string;
  /** 0점부터 4점까지 순서대로 5개 */
  options: [string, string, string, string, string];
};

export const riskQuestions: RiskQuestion[] = [
  {
    key: "W",
    item: "손실 감내 의사",
    // Display ranges approved by the user on 2026-12-03; not policy/product loss limits.
    guidance: "높은 수익을 기대할수록 손실 위험도 커질 수 있어요. 수익·원금은 보장되지 않아요.",
    question: "원금 손실은\n최대 몇 %까지 괜찮으세요?",
    options: [
      "0% · 손실은 원치 않아요",
      "0% 초과~5% 이하",
      "5% 초과~10% 이하",
      "10% 초과~20% 이하",
      "20% 초과",
    ],
  },
  {
    key: "C",
    item: "재무 감내 능력",
    question: "손실이 나면\n가계에 어떤 영향이 있나요?",
    options: [
      "생활비·교육비가 부족해져요",
      "다른 저축을 크게 줄여야 해요",
      "일부 계획을 조정하면 돼요",
      "필수 자금에는 영향이 없어요",
      "여유자금으로 충분히 감당해요",
    ],
  },
  {
    key: "I",
    item: "소득 안정성",
    question: "앞으로 몇 년간\n소득은 안정적일까요?",
    options: [
      "소득 중단 예정이에요 (휴직·퇴직 등)",
      "크게 줄어들 가능성이 높아요",
      "변동이 있는 편이에요",
      "대체로 안정적이에요",
      "매우 안정적이에요",
    ],
  },
  {
    key: "E",
    item: "투자 경험",
    question: "주식·펀드·ETF 등에\n직접 투자해 본 적이 있나요?",
    options: [
      "예·적금만 이용했어요",
      "투자를 이제 시작했어요",
      "한 종류를 직접 운용했어요",
      "여러 종류를 직접 운용했어요",
      "여러 상품을 꾸준히 비교·운용해요",
    ],
  },
  {
    key: "K",
    item: "금융 이해도",
    question: "투자상품을\n얼마나 이해하고 있나요?",
    options: [
      "예·적금 외에는 잘 몰라요",
      "원금 손실 가능성은 알아요",
      "수익·손실 구조를 대략 알아요",
      "수수료·보수까지 비교해요",
      "상품 구조·위험을 분석해요",
    ],
  },
];

export const factorLabels: Record<Factor, { title: string; description: string }> = {
  S: { title: "안정성", description: "원금 손실 위험 낮추기" },
  F: { title: "납입 유연성", description: "납입액 변경·잠시 쉬기" },
  R: { title: "수익성", description: "비용을 뺀 수익" },
  L: { title: "유동성", description: "넣어둔 돈 꺼내 쓰기" },
};

export type PairQuestion = {
  a: Factor; b: Factor; question: string;
  /** Display-only text; never included in survey responses. */
  context: string;
  options: Record<"a" | "b" | "equal" | "unknown", { title: string; description?: string }>;
};

/** 6개 비교에서 각 지표가 정확히 3번씩 나와요 (정책서 4-1). 순서·조합은 바꾸지 마세요. */
export const pairQuestions: PairQuestion[] = [
  {
    "a": "S",
    "b": "R",
    "question": "아이 돈을 처음 넣는다면,\n어떻게 시작할까요?",
    "context": "같은 금액·기간으로 고르는 가상 상황이에요.",
    "options": {
      "a": {
        "title": "덜 벌어도 손실 위험이 낮은 상품에 넣어요"
      },
      "b": {
        "title": "손실 가능성을 감수하고 기대수익이 높은 상품에 넣어요"
      },
      "equal": {
        "title": "손실 위험과 기대수익을 같은 비중으로 비교해요"
      },
      "unknown": {
        "title": "수익·손실 예시를 먼저 보고 고를래요"
      }
    }
  },
  {
    "a": "S",
    "b": "F",
    "question": "아이 돈을 매달 넣을 때,\n어떤 조건으로 가입할까요?",
    "context": "수익과 돈을 찾는 조건은 같다고 가정해요.",
    "options": {
      "a": {
        "title": "같은 금액을 꾸준히 넣더라도 손실 위험을 낮춰요"
      },
      "b": {
        "title": "손실 가능성이 있어도 납입액을 바꾸거나 쉴 수 있게 해요"
      },
      "equal": {
        "title": "손실 위험과 납입 조절 조건을 비슷하게 따져요"
      },
      "unknown": {
        "title": "납입을 바꾸거나 쉬는 조건부터 알아볼래요"
      }
    }
  },
  {
    "a": "S",
    "b": "L",
    "question": "모아둔 아이 돈을 맡길 때,\n어떻게 보관하고 싶나요?",
    "context": "당장 쓸 돈은 아니에요. 수익과 납입 조건은 같아요.",
    "options": {
      "a": {
        "title": "바로 찾기 어려워도 손실 위험이 낮은 곳에 둬요"
      },
      "b": {
        "title": "손실 가능성은 감수하고 필요할 때 찾기 쉽게 둬요"
      },
      "equal": {
        "title": "원금 안정성과 인출 조건을 같은 비중으로 살펴요"
      },
      "unknown": {
        "title": "중간에 돈을 찾을 때의 조건을 더 알아볼래요"
      }
    }
  },
  {
    "a": "F",
    "b": "R",
    "question": "매달 아이 돈을 모으려면,\n어느 방식으로 이어갈까요?",
    "context": "손실 위험과 인출 조건이 같은 가상의 두 방식이에요.",
    "options": {
      "a": {
        "title": "덜 벌어도 형편에 따라 납입액을 줄이거나 쉬어요"
      },
      "b": {
        "title": "같은 금액을 계속 넣고 더 높은 수익을 기대해요"
      },
      "equal": {
        "title": "납입 조절과 기대수익을 비슷한 비중으로 봐요"
      },
      "unknown": {
        "title": "납입을 쉬면 수익이 어떻게 달라지는지 확인할래요"
      }
    }
  },
  {
    "a": "F",
    "b": "L",
    "question": "갑자기 큰 지출이 생기면,\n아이 돈은 어떻게 조정할까요?",
    "context": "어느 방법이든 필요한 돈을 마련할 수 있다고 가정해요.",
    "options": {
      "a": {
        "title": "모아둔 돈은 두고 앞으로 넣을 금액을 줄여요"
      },
      "b": {
        "title": "납입은 이어가고 모아둔 돈 일부를 꺼내요"
      },
      "equal": {
        "title": "납입 조절과 일부 인출을 비슷한 비중으로 함께 써요"
      },
      "unknown": {
        "title": "납입 조절과 인출이 각각 어떤 뜻인지 더 알아볼래요"
      }
    }
  },
  {
    "a": "R",
    "b": "L",
    "question": "몇 년간 모을 아이 돈,\n어떤 상품에 맡길까요?",
    "context": "손실 위험과 매달 넣는 조건은 같다고 가정해요.",
    "options": {
      "a": {
        "title": "돈을 찾는 데 시간이 걸려도 기대수익이 높은 쪽에 넣어요"
      },
      "b": {
        "title": "기대수익이 낮아도 필요할 때 바로 찾는 쪽에 넣어요"
      },
      "equal": {
        "title": "기대수익과 인출 편의를 같은 비중으로 따져요"
      },
      "unknown": {
        "title": "돈을 찾는 데 걸리는 시간을 더 확인하고 고를래요"
      }
    }
  }
];

export const TOTAL_QUESTIONS = riskQuestions.length + pairQuestions.length;
