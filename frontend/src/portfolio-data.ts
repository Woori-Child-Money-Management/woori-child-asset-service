import type { Category } from "./model";

export type PortfolioTemplate = {
  id: string;
  name: string;
  description: string;
  reason: string;
  weights: Record<Exclude<Category, "보험">, number>;
  premium: number;
  savingProduct: string;
};
// Planning rules are provisional. Replace these templates independently of UI/calculation code.
export const portfolioTemplates: PortfolioTemplate[] = [
  {
    id: "base",
    name: "기본 적립·투자안",
    description: "예·적금 70%, 펀드 30%로 적립·투자해요.",
    reason: "적립·투자액을 예·적금과 펀드로 나누어 준비하는 예시예요.",
    weights: { 예금: 0.2, 적금: 0.5, 펀드: 0.3 },
    premium: 0,
    savingProduct: "saving",
  },
  {
    id: "mix",
    name: "펀드 비중 확대안",
    description: "기본안보다 펀드 비중을 조금 높여요.",
    reason: "펀드 비중이 높아 가격 변동과 원금 손실 가능성을 더 살펴봐야 하는 대안이에요.",
    weights: { 예금: 0.15, 적금: 0.4, 펀드: 0.45 },
    premium: 0,
    savingProduct: "saving2",
  },
  {
    id: "protect",
    name: "보장 함께 준비안",
    description: "적립·투자와 보장성 보험을 나누어 준비해요.",
    reason: "예·적금·펀드 구성에 목표자산으로 쌓이지 않는 보험료를 별도로 더했어요.",
    weights: { 예금: 0.2, 적금: 0.45, 펀드: 0.35 },
    premium: 10000,
    savingProduct: "saving",
  },
];

export const mockChildAssets = [
  {
    id: "asset-a-saving",
    owner: "A" as const,
    name: "아이 꿈모아 적금",
    amount: 1500000,
    source: "mock" as const,
  },
  {
    id: "asset-a-deposit",
    owner: "A" as const,
    name: "아이 미래 예금",
    amount: 500000,
    source: "mock" as const,
  },
  {
    id: "asset-b-saving",
    owner: "B" as const,
    name: "아이 한걸음 적금",
    amount: 1000000,
    source: "mock" as const,
  },
];
