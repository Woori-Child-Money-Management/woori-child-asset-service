// 추천 정책 엔진 (아이 자금 마련 포트폴리오 정책 정의서 v5.0)
// ─────────────────────────────────────────────────────────────
// 서버가 붙기 전까지 프론트에서 계산하는 모의 엔진이에요.
// 수치는 정책서의 표를 그대로 옮겼어요. 정책이 바뀌면 아래 표만 고치면 돼요.
// 서버 연동 시 recommendAllocation()을 API 호출로 바꾸면 돼요.
import { pairQuestions, type Factor } from "./survey-questions";

export type TypeRank = 0 | 1 | 2 | 3 | 4;
export type PolicyCode = Factor | "B";
export type PairAnswer = "a" | "b" | "equal" | "unknown";

export const investmentTypes = [
  { code: "CONSERVATIVE", name: "안정형", description: "원금을 지키는 것을 가장 중요하게 생각해요." },
  {
    code: "MODERATE_CONSERVATIVE",
    name: "안정추구형",
    description: "작은 변동은 괜찮지만 위험은 제한적으로만 감수하고 싶어요.",
  },
  { code: "BALANCED_RISK", name: "위험중립형", description: "안정성과 성장의 균형을 원해요." },
  { code: "GROWTH", name: "적극투자형", description: "긴 기간 동안 자산이 커지는 것을 중시해요." },
  { code: "AGGRESSIVE", name: "공격투자형", description: "높은 변동을 감수하고 큰 성장을 추구해요." },
] as const;

export const policies: Record<PolicyCode, { code: string; name: string; description: string }> = {
  S: { code: "STABILITY_FIRST", name: "안정성 우선", description: "원금이 안전한 상품을 먼저 골라요." },
  F: {
    code: "FLEXIBILITY_FIRST",
    name: "납입 유연성 우선",
    description: "납입액을 바꾸거나 쉬어갈 수 있는 상품을 먼저 골라요.",
  },
  R: { code: "RETURN_FIRST", name: "수익성 우선", description: "비용을 뺀 수익이 높은 상품을 먼저 골라요." },
  L: {
    code: "LIQUIDITY_FIRST",
    name: "유동성 우선",
    description: "필요할 때 꺼내 쓰기 쉬운 상품을 먼저 골라요.",
  },
  B: { code: "BALANCED", name: "균형형", description: "네 가지 조건을 고르게 비교해요." },
};

/** 상품군 순서: 수시입출금 / 정기 예·적금 / 채권형 / 주식형 / 저축성 보험 */
export const assetClasses = ["수시입출금", "정기 예·적금", "채권형", "주식형", "저축성 보험"] as const;
export type Weights = [number, number, number, number, number];
const CASH = 0,
  DEPOSIT = 1,
  BOND = 2,
  EQUITY = 3,
  INSURANCE = 4;

// STEP 05 · 25개 유형별 배분표 (보험 편입 조건 충족 가정)
export const allocationTable: Record<TypeRank, Record<PolicyCode, Weights>> = {
  0: { S: [20, 80, 0, 0, 0], F: [20, 80, 0, 0, 0], R: [20, 80, 0, 0, 0], L: [35, 65, 0, 0, 0], B: [20, 80, 0, 0, 0] },
  1: { S: [20, 75, 5, 0, 0], F: [20, 65, 15, 0, 0], R: [20, 60, 15, 0, 5], L: [35, 50, 15, 0, 0], B: [20, 60, 15, 0, 5] },
  2: { S: [20, 55, 20, 5, 0], F: [20, 45, 20, 15, 0], R: [20, 35, 20, 15, 10], L: [35, 30, 20, 15, 0], B: [20, 35, 20, 15, 10] },
  3: { S: [15, 40, 25, 20, 0], F: [15, 30, 25, 30, 0], R: [15, 20, 25, 30, 10], L: [30, 15, 25, 30, 0], B: [15, 20, 25, 30, 10] },
  4: { S: [10, 30, 20, 40, 0], F: [10, 20, 20, 50, 0], R: [10, 5, 20, 60, 5], L: [25, 5, 20, 50, 0], B: [10, 15, 20, 50, 5] },
};

// STEP 02-2 · 투자유형별 상한 (%). 금융투자 = 채권+주식, 통합 = 채권+주식+보험
const typeCaps = {
  investment: [0, 20, 45, 65, 85],
  equity: [0, 0, 25, 45, 70],
  insurance: [0, 5, 10, 10, 5],
  combined: [0, 20, 45, 65, 85],
};
const INSURANCE_MIN_MONTHS = 120;
const INSURANCE_MIN_INCOME_SCORE = 3;

/* ───────── STEP 03 · 투자유형 진단 ───────── */
export type TypeResult = {
  rank: TypeRank;
  baseRank: TypeRank;
  total: number;
  /** 총점 유형보다 낮춘 사유 (없으면 빈 배열) */
  limitedBy: string[];
};
export function judgeInvestmentType(scores: (number | null)[]): TypeResult | null {
  if (scores.length !== 5 || scores.some((v) => v == null || !Number.isInteger(v) || v < 0 || v > 4))
    return null;
  const [W, C, I, E, K] = scores as number[];
  const total = W + C + I + E + K;
  const baseRank = (total <= 4 ? 0 : total <= 8 ? 1 : total <= 12 ? 2 : total <= 16 ? 3 : 4) as TypeRank;
  const caps = [
    { reason: "손실을 감수할 의사", rank: W },
    { reason: "손실이 가계에 주는 영향", rank: C },
    ...(I === 0 ? [{ reason: "소득이 줄거나 중단될 가능성", rank: 1 }] : []),
    ...(E <= 1 && K <= 1 ? [{ reason: "투자 경험과 금융 이해도", rank: 1 }] : []),
  ];
  const rank = Math.min(baseRank, ...caps.map((c) => c.rank)) as TypeRank;
  return {
    rank,
    baseRank,
    total,
    limitedBy: rank < baseRank ? caps.filter((c) => c.rank === rank).map((c) => c.reason) : [],
  };
}

/* ───────── STEP 04 · 내부 선호도 ───────── */
export type PreferenceResult = {
  code: PolicyCode;
  scores: Record<Factor, number>;
  /** confirmed: 우선 정책 확정 · balanced: 균형형 확정 · provisional: 정보 부족(잠정 균형형) */
  status: "confirmed" | "balanced" | "provisional";
};
function pairScores(answers: (PairAnswer | null)[]) {
  const scores: Record<Factor, number> = { S: 0, F: 0, R: 0, L: 0 };
  pairQuestions.forEach(({ a, b }, i) => {
    if (answers[i] === "a") scores[a] += 2;
    else if (answers[i] === "b") scores[b] += 2;
    else if (answers[i] === "equal") {
      scores[a] += 1;
      scores[b] += 1;
    }
  });
  return scores;
}
function decide(scores: Record<Factor, number>): PolicyCode {
  const [first, second] = (Object.entries(scores) as [Factor, number][]).sort((x, y) => y[1] - x[1]);
  return first[1] >= 5 && first[1] - second[1] >= 1 ? first[0] : "B";
}
export function judgePreference(answers: (PairAnswer | null)[]): PreferenceResult | null {
  if (answers.length !== pairQuestions.length || answers.some((v) => v == null)) return null;
  const scores = pairScores(answers);
  const unknown = answers.filter((v) => v === "unknown").length;
  if (unknown === 0) {
    const code = decide(scores);
    return { code, scores, status: code === "B" ? "balanced" : "confirmed" };
  }
  if (unknown === 1) {
    const i = answers.indexOf("unknown");
    const outcomes = (["a", "b", "equal"] as PairAnswer[]).map((v) =>
      decide(pairScores(answers.map((x, j) => (j === i ? v : x)))),
    );
    if (outcomes.every((o) => o === outcomes[0]) && outcomes[0] !== "B")
      return { code: outcomes[0], scores, status: "confirmed" };
  }
  return { code: "B", scores, status: "provisional" };
}

/* ───────── STEP 05~06 · 배분 ───────── */
export type AllocationInput = {
  rank: TypeRank;
  policy: PolicyCode;
  /** null이면 기간 미정 */
  months: number | null;
  essential: boolean;
  incomeScore: number;
  liquidityReady: boolean;
  insuranceConsent: boolean;
};
export type InsuranceCheck = { code: string; label: string; ok: boolean };
export type AllocationStep = { label: string; weights: Weights };

export function insuranceChecks(input: AllocationInput): InsuranceCheck[] {
  return [
    { code: "INS_TERM", label: "목표까지 10년 이상", ok: input.months != null && input.months >= INSURANCE_MIN_MONTHS },
    { code: "INS_CASHFLOW", label: "소득이 안정적 (소득 안정성 3점 이상)", ok: input.incomeScore >= INSURANCE_MIN_INCOME_SCORE },
    { code: "INS_CASHFLOW", label: "비상자금을 이미 확보", ok: input.liquidityReady },
    { code: "INS_PROTECTION", label: "꼭 필요한 자금(필수 목표)이 아님", ok: !input.essential },
    { code: "INS_PROTECTION", label: "저축성 보험 편입에 동의", ok: input.insuranceConsent },
  ];
}

function periodCaps(months: number, rank: TypeRank) {
  if (months <= 36) return { label: "3년 이하", investment: 0, equity: 0, insurance: 0, combined: 0 };
  if (months < 60) return { label: "3년 초과~5년 미만", investment: 20, equity: 10, insurance: 0, combined: 20 };
  if (months < 120) return { label: "5년 이상~10년 미만", investment: 50, equity: 30, insurance: 0, combined: 50 };
  return {
    label: "10년 이상",
    investment: typeCaps.investment[rank],
    equity: typeCaps.equity[rank],
    insurance: typeCaps.insurance[rank],
    combined: typeCaps.combined[rank],
  };
}

export function recommendAllocation(input: AllocationInput) {
  const { rank, policy } = input;
  const base = allocationTable[rank][policy];
  const w = [...base] as Weights;
  const steps: AllocationStep[] = [
    { label: `${investmentTypes[rank].name} · ${policies[policy].name} 기본 배분`, weights: [...w] as Weights },
  ];
  const checks = insuranceChecks(input);
  if (input.months == null) {
    steps.push({ label: "목표 기간이 정해지지 않아 수시입출금 100%로 잠정 추천", weights: [100, 0, 0, 0, 0] });
    return { weights: [100, 0, 0, 0, 0] as Weights, steps, checks };
  }
  if (input.essential) {
    // 6-3 ②: 보호분은 수시·예적금으로만, 기본 정책의 수시 비율 적용 (보호금액 = 목표 전액)
    const protectedWeights: Weights = [base[CASH], 100 - base[CASH], 0, 0, 0];
    steps.push({
      label: `꼭 필요한 자금이라 원금이 안전한 수시입출금·예·적금으로만 구성`,
      weights: protectedWeights,
    });
    return { weights: protectedWeights, steps, checks };
  }
  const moveToDeposit = (i: number, amount: number) => {
    const d = Math.min(amount, w[i]);
    w[i] -= d;
    w[DEPOSIT] += d;
    return d;
  };
  if (w[INSURANCE] > 0 && !checks.every((c) => c.ok)) {
    const moved = moveToDeposit(INSURANCE, w[INSURANCE]);
    steps.push({ label: `저축성 보험 조건을 충족하지 않아 보험 ${moved}%p를 예·적금으로`, weights: [...w] as Weights });
  }
  const cap = periodCaps(input.months, rank);
  let moved = 0;
  // 보험·주식 개별 상한 → 통합 상한(주식→채권→보험 순 축소) → 금융투자 합계 상한
  moved += moveToDeposit(INSURANCE, Math.max(0, w[INSURANCE] - cap.insurance));
  moved += moveToDeposit(EQUITY, Math.max(0, w[EQUITY] - cap.equity));
  for (const i of [EQUITY, BOND, INSURANCE])
    moved += moveToDeposit(i, Math.max(0, w[BOND] + w[EQUITY] + w[INSURANCE] - cap.combined));
  for (const i of [EQUITY, BOND])
    moved += moveToDeposit(i, Math.max(0, w[BOND] + w[EQUITY] - cap.investment));
  steps.push({
    label:
      `목표 기간 ${cap.label} 상한 (금융투자 ${cap.investment}% · 주식 ${cap.equity}% · 보험 ${cap.insurance}%)` +
      (moved ? ` → ${moved}%p를 예·적금으로` : " → 변경 없음"),
    weights: [...w] as Weights,
  });
  return { weights: w, steps, checks };
}

/** 월 예산을 원 단위로 나눠요. 위험 상품은 내림하고, 최소 가입금액 미달분과 남은 원은 예·적금으로 보내요. */
export function toMonthlyAmounts(weights: Weights, budget: number, minimums: number[]) {
  const amounts = weights.map((w) => Math.floor((budget * w) / 100)) as Weights;
  const notes: string[] = [];
  for (const i of [BOND, EQUITY, INSURANCE])
    if (amounts[i] > 0 && amounts[i] < minimums[i]) {
      notes.push(
        `${assetClasses[i]} 배정액 ${amounts[i].toLocaleString("ko-KR")}원이 최소 가입금액 ${minimums[i].toLocaleString("ko-KR")}원보다 적어 예·적금으로 옮겼어요.`,
      );
      amounts[DEPOSIT] += amounts[i];
      amounts[i] = 0;
    }
  amounts[DEPOSIT] += budget - amounts.reduce((a, b) => a + b, 0);
  return { amounts, notes };
}

/** 저장된 설문 응답으로 진단 결과를 계산해요. 응답이 덜 끝났으면 null */
export function diagnose(survey: { risk: (number | null)[]; pairs: (PairAnswer | null)[] }) {
  const type = judgeInvestmentType(survey.risk);
  const preference = judgePreference(survey.pairs);
  return type && preference ? { type, preference } : null;
}
