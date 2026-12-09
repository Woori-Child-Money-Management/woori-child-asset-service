import {
  categories,
  neededMonthly,
  neededMonths,
  products,
  sharedCapacity,
  type Portfolio,
  type SavedPlan,
  type State,
} from "./model";
import { portfolioTemplates } from "./portfolio-data";
import { directPlanIssue, buildDirectPortfolio } from "./plan-calculations";

export const BASIC_ASSUMPTION =
  "이자·세금·투자수익을 제외한 단순 적립 예시예요. 현재 준비 자금 + 월 적립·투자액 × 목표 개월로 계산하며, 보험료는 목표자산에 포함하지 않아요. 상품 만기 후에도 원금 적립을 이어가는 가정이며, 같은 금리의 재가입을 가정하지 않아요.";
export function calculatePortfolios(s: State): Portfolio[] {
  return portfolioTemplates.map((template) => {
    const investment =
      s.scenario === "date"
        ? neededMonthly(s.goal.amount, s.goal.current, s.compareMonths)
        : Math.max(0, s.monthly - template.premium);
    const months =
      s.scenario === "date"
        ? s.compareMonths
        : neededMonths(s.goal.amount, s.goal.current, investment);
    const deposit = Math.round(investment * template.weights.예금);
    const saving = Math.round(investment * template.weights.적금);
    const amounts = {
      예금: deposit,
      적금: saving,
      펀드: investment - deposit - saving,
      보험: template.premium,
    };
    return {
      id: template.id,
      name: template.name,
      description: template.description,
      reason: template.reason,
      amounts,
      productIds: {
        예금: "deposit",
        적금: template.savingProduct,
        펀드: "fund",
        보험: "insurance",
      },
      months,
      investment,
      premium: template.premium,
      monthly: investment + template.premium,
      result: s.goal.current + investment * months,
    };
  });
}
export const portfolioShare = (p: Portfolio, category: keyof Portfolio["amounts"]) =>
  p.monthly ? Math.round((p.amounts[category] / p.monthly) * 1000) / 10 : 0;
export function validPortfolio(s: State, p: Portfolio) {
  if (p.design) {
    return !directPlanIssue(s) && JSON.stringify(buildDirectPortfolio(s)) === JSON.stringify(p);
  }
  return (
    Number.isFinite(p.monthly) &&
    p.investment >= 0 &&
    Number.isInteger(p.months) &&
    p.months > 0 &&
    p.months <= 600 &&
    categories.every(
      (category) =>
        Number.isFinite(p.amounts[category]) &&
        p.amounts[category] >= 0 &&
        p.amounts[category] <=
          products.find((product) => product.id === p.productIds[category])!.limit,
    ) &&
    (s.scenario !== "budget" || s.monthly > p.premium) &&
    (p.months === s.goal.months || s.goal.allowExtension)
  );
}
export function planFingerprint(s: State, p: Portfolio) {
  return JSON.stringify({
    child: s.child,
    goal: { ...s.goal, months: p.months, ...(p.design ? { current: 0 } : {}) },
    portfolio: p,
  });
}
export function createSavedPlan(s: State, p: Portfolio, now = new Date().toISOString()): SavedPlan {
  const fingerprint = planFingerprint(s, p);
  if (s.savedPlan?.fingerprint === fingerprint) return structuredClone(s.savedPlan);
  return {
    id: "family-plan",
    fingerprint,
    savedAt: now,
    child: structuredClone(s.child),
    goal: { ...s.goal, months: p.months, ...(p.design ? { current: 0 } : {}) },
    portfolio: structuredClone(p),
    approvalStatus: "undecided",
    executionStatus: "not-executed",
  };
}
export function applyDraftPatch(s: State, patch: Partial<State>, affectsPlan = false): State {
  return {
    ...s,
    ...patch,
    ...(patch.goal && patch.goal.months !== s.goal.months && patch.compareMonths === undefined
      ? { compareMonths: patch.goal.months }
      : {}),
    ...(affectsPlan
      ? {
          version: s.version + 1,
          approvals: { A: null, B: null },
          draftPortfolio: patch.draftPortfolio ?? null,
        }
      : {}),
  };
}
export const portfolioOverCapacity = (s: State, p: Portfolio) =>
  Math.max(0, p.monthly - sharedCapacity(s));
export const sumPortfolio = (p: Portfolio) =>
  categories.reduce((sum, category) => sum + p.amounts[category], 0);
