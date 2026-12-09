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
    "question": "같은 돈을 모으는 두 계획 중,\n어느 쪽을 오래 유지할 수 있나요?",
    "context": "목표 기간과 월 예산은 같아요.",
    "options": {
      "a": {
        "title": "적게 불어나도 원금 변동을 줄이는 계획"
      },
      "b": {
        "title": "허용한 손실 안에서 더 불릴 기회를 찾는 계획"
      },
      "equal": {
        "title": "손실을 줄이는 것만큼 성장 기회도 챙겨요"
      },
      "unknown": {
        "title": "두 계획의 차이를 아직 이해하지 못했어요"
      }
    }
  },
  {
    "a": "S",
    "b": "F",
    "question": "아이 돈을 모으던 중,\n어떤 때 다른 상품을 찾아볼까요?",
    "context": "지금 생활비가 부족한 상황은 아니에요.",
    "options": {
      "a": {
        "title": "원금이 줄어들 위험이 커지면 찾아봐요"
      },
      "b": {
        "title": "납입을 줄이거나 쉴 수 없으면 찾아봐요"
      },
      "equal": {
        "title": "원금 위험도, 납입 조절도 똑같이 챙겨요"
      },
      "unknown": {
        "title": "납입을 바꾸거나 쉬는 조건이 아직 낯설어요"
      }
    }
  },
  {
    "a": "S",
    "b": "L",
    "question": "아이 돈을 맡겨두었어요.\n어떤 때 계획을 다시 짜고 싶나요?",
    "context": "급하게 돈을 써야 하는 상황은 아니에요.",
    "options": {
      "a": {
        "title": "원금이 줄어들 위험이 커졌을 때 바꿔요"
      },
      "b": {
        "title": "필요할 때 돈을 찾기 어려워졌을 때 바꿔요"
      },
      "equal": {
        "title": "원금 변동만큼 꺼내 쓸 조건도 살펴요"
      },
      "unknown": {
        "title": "돈을 찾는 조건을 몰라 아직 고르지 못해요"
      }
    }
  },
  {
    "a": "F",
    "b": "R",
    "question": "매달 아이 돈을 모을 때,\n어느 쪽을 이어가고 싶나요?",
    "context": "두 계획 모두 가계에 무리 없는 금액이에요.",
    "options": {
      "a": {
        "title": "덜 불어나도 납입액을 조절하며 모아요"
      },
      "b": {
        "title": "납입액을 유지하며 더 불릴 기회를 찾아요"
      },
      "equal": {
        "title": "납입 조절도 순수익도 같은 비중으로 봐요"
      },
      "unknown": {
        "title": "납입 방식에 따른 수익 차이를 아직 모르겠어요"
      }
    }
  },
  {
    "a": "F",
    "b": "L",
    "question": "예상 밖의 지출에 대비해\n아이 돈 계획에 어떤 여지를 둘까요?",
    "context": "두 방법 모두 생활비를 지킬 수 있어요.",
    "options": {
      "a": {
        "title": "모은 돈은 두고 앞으로 넣을 금액을 줄여요"
      },
      "b": {
        "title": "납입은 이어가고 모은 돈 일부를 꺼내 써요"
      },
      "equal": {
        "title": "납입 조절과 일부 인출을 같은 정도로 준비해요"
      },
      "unknown": {
        "title": "목돈 쓸 때 무엇을 조정할지 생각해 본 적 없어요"
      }
    }
  },
  {
    "a": "R",
    "b": "L",
    "question": "같은 돈을 맡겨둔다면,\n어느 쪽 계획을 택하시겠어요?",
    "context": "비교를 위한 두 계획이에요. 다른 조건은 같아요.",
    "options": {
      "a": {
        "title": "바로 찾기는 어려워도 더 불릴 기회를 찾아요"
      },
      "b": {
        "title": "덜 불어나도 필요할 때 꺼내 쓸 수 있게 해둬요"
      },
      "equal": {
        "title": "수익을 챙기는 만큼 꺼내 쓰기 편한지도 따져요"
      },
      "unknown": {
        "title": "인출 조건과 수익 차이를 아직 모르겠어요"
      }
    }
  }
];

export const TOTAL_QUESTIONS = riskQuestions.length + pairQuestions.length;
