import { products } from "./model";
import type { DirectProduct, ProductGroup } from "./plan-types";

export const DIRECT_POLICY = {
  savingsTax: 0.154,
  applyBonus: false,
  earlySavingsFactor: 0.25,
  defaultFundRate: 0.04,
  minFundRate: -0.5,
  maxFundRate: 0.3,
  fundTax: 0,
  fundFee: 0,
};
export const groups: ProductGroup[] = ["예·적금", "보험", "펀드"];
export const groupColors = {
  예·적금: "var(--color-chart-1)",
  보험: "var(--color-chart-4)",
  펀드: "var(--color-chart-2)",
  미사용: "var(--color-chart-empty)",
};
export const directCatalog: DirectProduct[] = [
  ...products.map((p) => ({
    id: p.id,
    name: p.name,
    category: p.category,
    group: (p.category === "예금" || p.category === "적금"
      ? "예·적금"
      : p.category) as ProductGroup,
    minMonthly: p.category === "보험" ? 5000 : 1000,
    maxMonthly: p.limit,
    terms:
      p.category === "펀드"
        ? [12, 24, 36, 60, 120, 180, 240, 360]
        : p.category === "보험"
          ? [60, 120, 180]
          : [...new Set([12, 24, 36, p.months])].sort((a, b) => a - b),
    annualRate: p.rate / 100,
    method:
      p.category === "보험"
        ? "매월 정액 보험료 · 순수 보장성"
        : p.category === "펀드"
          ? "매월 말 적립 투자 · 월 복리 예시"
          : p.category === "예금"
            ? "매월 말 분할 예치 · 통합 만기 · 단리 (모의 방식)"
            : "매월 말 정액 적립 · 단리",
    description: p.subtitle,
    ...(p.category === "보험" ? { refundTable: [{ month: 0, ratio: 0 }], coverage: 30000000 } : {}),
  })),
  {
    id: "insurance-refund",
    name: "WON 미래준비 환급보험",
    category: "보험",
    group: "보험",
    minMonthly: 10000,
    maxMonthly: 150000,
    terms: [60, 120, 180],
    method: "매월 정액 보험료 · 모의 기간별 환급률",
    description: "명시된 환급 기준으로 목표시점 금액을 비교해요.",
    coverage: 50000000,
    refundTable: [
      { month: 0, ratio: 0 },
      { month: 12, ratio: 0.2 },
      { month: 36, ratio: 0.65 },
      { month: 60, ratio: 0.85 },
      { month: 120, ratio: 1.02 },
      { month: 180, ratio: 1.08 },
    ],
  },
  {
    id: "fund-world",
    name: "WON 넓은세상 펀드",
    category: "펀드",
    group: "펀드",
    minMonthly: 10000,
    maxMonthly: 500000,
    terms: [36, 60, 120, 180, 240],
    method: "매월 말 적립 투자 · 월 복리 예시",
    description: "분산 투자의 모의 결과를 살펴봐요.",
  },
  // v5.0 추천 상품군용 모의 상품 (수시입출금 · 채권형 · 저축성 보험)
  {
    id: "cash-account",
    name: "WON 아이 꿈통장",
    category: "예금",
    group: "예·적금",
    minMonthly: 1000,
    maxMonthly: 3000000,
    terms: [12, 24, 36, 60, 120, 180, 240],
    annualRate: 0.001,
    method: "수시입출금 · 언제든 인출 · 매월 말 입금 · 단리 (모의)",
    description: "필요할 때 바로 꺼낼 수 있는 아이 전용 통장이에요.",
  },
  {
    id: "fund-bond",
    name: "WON 든든 채권펀드",
    category: "펀드",
    group: "펀드",
    minMonthly: 10000,
    maxMonthly: 1000000,
    terms: [12, 24, 36, 60, 120, 180, 240],
    method: "매월 말 적립 투자 · 채권형 · 월 복리 예시",
    description: "주식형보다 변동이 작은 채권 중심 펀드예요. 원금 손실이 날 수 있어요.",
  },
  {
    id: "insurance-savings",
    name: "WON 아이 미래 저축보험",
    category: "보험",
    group: "보험",
    minMonthly: 20000,
    maxMonthly: 500000,
    terms: [120, 180, 240],
    method: "비변액 · 원화 · 월납 저축성 보험 · 목표일 일시금 수령 (모의)",
    description: "10년 이상 유지하면 낸 보험료보다 많이 돌려받는 구조예요. 일찍 해지하면 손실이 나요.",
    refundTable: [
      { month: 0, ratio: 0 },
      { month: 12, ratio: 0.55 },
      { month: 36, ratio: 0.65 },
      { month: 60, ratio: 0.8 },
      { month: 120, ratio: 1.05 },
      { month: 180, ratio: 1.12 },
      { month: 240, ratio: 1.18 },
    ],
  },
  {
    id: "fund-step",
    name: "WON 한걸음 투자펀드",
    category: "펀드",
    group: "펀드",
    minMonthly: 5000,
    maxMonthly: 300000,
    terms: [12, 24, 36, 60, 120],
    method: "매월 말 적립 투자 · 월 복리 예시",
    description: "작은 금액으로 적립 투자 결과를 비교해요.",
  },
];
/** 추천 상품군(수시 / 예·적금 / 채권 / 주식 / 보험)별 대표 모의 상품 */
export const recommendedProductIds = [
  "cash-account",
  "saving",
  "fund-bond",
  "fund",
  "insurance-savings",
] as const;
export const DESIGN_ASSUMPTIONS = [
  "신규 적립금 기준이에요. 기존 자녀 자금과 부부 전체 금융자산은 합산하지 않아요.",
  "모든 상품은 지금 월말 납입을 시작하며, 상품별 납입기간이 끝나면 납입도 끝나요.",
  "상품 만기·선택 운용기간이 목표일보다 빠르면 수령·매도 후 수익 없이 보관해요. 자동 재가입·재투자는 가정하지 않아요.",
  "상품 만기보다 목표일이 빠르면 목표일에 해지·매도해 수령하는 모의 가정이에요. 예·적금은 약정금리의 25%, 보험은 해당 시점의 모의 해지환급률을 적용해요.",
  "예·적금은 이자에 15.4% 세율을 적용하고 우대금리는 적용하지 않아요. 펀드는 세금·보수 미반영 가정이에요.",
];
