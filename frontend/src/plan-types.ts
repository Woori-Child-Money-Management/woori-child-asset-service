import type { Category } from "./model";

export type ProductGroup = "예·적금" | "보험" | "펀드";
export type DirectProduct = {
  id: string;
  name: string;
  category: Category;
  group: ProductGroup;
  minMonthly: number;
  maxMonthly: number;
  terms: number[];
  annualRate?: number;
  method: string;
  description: string;
  refundTable?: { month: number; ratio: number }[];
  coverage?: number;
};
export type DirectTerms = { selected: boolean; monthly: number; months: number };
export type PlanDesign = {
  budgetInput: string;
  acknowledgedSurplus: string | null;
  terms: Record<string, DirectTerms>;
  group: ProductGroup;
  filterMonthly: number;
  filterMonths: number;
  fundRate: number;
};
export type CashProjection = {
  paid: number;
  gain: number;
  tax: number;
  receipt: number;
  evaluatedMonths: number;
  timing: string;
  assumption: string;
};
export type DesignLine = DirectTerms & CashProjection & { productId: string };
export type DesignSnapshot = {
  budget: number;
  lines: DesignLine[];
  fundRate: number;
  startingCapital: 0;
  assumptions: string[];
};
