import { categories, products, type Portfolio, type State } from "./model";
import { DESIGN_ASSUMPTIONS, DIRECT_POLICY, directCatalog } from "./plan-catalog";
import { analysisBasis, availableMonthly, canAnalyzeParent, committedMonthly } from "./plan-household";
import type { CashProjection, DirectProduct, DirectTerms, PlanDesign } from "./plan-types";

export const wonAmount = (value: number) => `${Math.round(value).toLocaleString("ko-KR")}원`;
export function defaultDirectTerms(product: DirectProduct, goalMonths: number): DirectTerms {
  return {
    selected: false,
    monthly: product.minMonthly,
    months: product.terms.reduce(
      (best, n) => (Math.abs(n - goalMonths) < Math.abs(best - goalMonths) ? n : best),
      product.terms[0],
    ),
  };
}
export function designFromPortfolio(p: Portfolio): PlanDesign {
  const terms: Record<string, DirectTerms> = {};
  if (p.design)
    for (const line of p.design.lines)
      terms[line.productId] = { selected: true, monthly: line.monthly, months: line.months };
  else
    for (const category of categories)
      if (p.amounts[category] > 0) {
        const product = directCatalog.find((item) => item.id === p.productIds[category]);
        if (product)
          terms[product.id] = {
            selected: true,
            monthly: p.amounts[category],
            months: products.find((item) => item.id === product.id)?.months ?? product.terms[0],
          };
      }
  return {
    budgetInput: String(p.design?.budget ?? p.monthly),
    acknowledgedSurplus: null,
    terms,
    group: "예·적금",
    filterMonthly: 0,
    filterMonths: 0,
    fundRate: p.design?.fundRate ?? DIRECT_POLICY.defaultFundRate,
  };
}
export function currentDesign(s: State): PlanDesign {
  if (s.planDesign) return s.planDesign;
  const previous = s.draftPortfolio ?? s.savedPlan?.portfolio;
  return previous
    ? designFromPortfolio(previous)
    : {
        budgetInput: "",
        acknowledgedSurplus: null,
        terms: {},
        group: "예·적금",
        filterMonthly: 0,
        filterMonths: 0,
        fundRate: DIRECT_POLICY.defaultFundRate,
      };
}
export function budgetValue(input: string): number {
  return /^\d+$/.test(input) && Number.isSafeInteger(Number(input)) && Number(input) > 0
    ? Number(input)
    : 0;
}
export function budgetConfirmation(s: State, design = currentDesign(s)) {
  const f = analysisBasis(s);
  return JSON.stringify({
    actor: s.parent,
    scope: f.included,
    income: f.income,
    expenses: f.expenses,
    committed: committedMonthly(s),
    budget: budgetValue(design.budgetInput),
  });
}
export function budgetIssue(s: State, design = currentDesign(s)) {
  const budget = budgetValue(design.budgetInput);
  if (!budget) return "월 납입 예산을 0원보다 큰 원 단위 정수로 입력해 주세요.";
  if (!canAnalyzeParent(s, s.parent))
    return "본인의 모의 금융정보 연결과 분석 동의를 먼저 확인해 주세요.";
  if (
    budget > availableMonthly(s) &&
    design.acknowledgedSurplus !== budgetConfirmation(s, design)
  )
    return "월 납입액이 남은 가용금액을 초과해요. 경고 내용을 확인하고 직접 확인란에 체크해 주세요.";
  return "";
}
export function directTermsIssue(product: DirectProduct, terms: DirectTerms) {
  if (
    !Number.isSafeInteger(terms.monthly) ||
    terms.monthly < product.minMonthly ||
    terms.monthly > product.maxMonthly
  )
    return `월 금액은 ${wonAmount(product.minMonthly)}~${wonAmount(product.maxMonthly)}의 정수로 입력해 주세요.`;
  if (!product.terms.includes(terms.months))
    return `납입기간은 ${product.terms.join("·")}개월 중에서 선택해 주세요.`;
  return "";
}
export const directMonthly = (d: PlanDesign) =>
  directCatalog.reduce((sum, p) => sum + (d.terms[p.id]?.selected ? d.terms[p.id].monthly : 0), 0);
export function editDirectMonthly(d: PlanDesign, id: string, monthly: number, goalMonths: number) {
  const product = directCatalog.find((p) => p.id === id)!;
  const old = d.terms[id] ?? defaultDirectTerms(product, goalMonths);
  if (!Number.isSafeInteger(monthly) || monthly < 0)
    return { design: d, error: "원 단위의 0 이상 정수로 입력해 주세요." };
  const available = Math.max(
    0,
    budgetValue(d.budgetInput) - directMonthly(d) + (old.selected ? old.monthly : 0),
  );
  if (old.selected && monthly > available && monthly > old.monthly)
    return {
      design: d,
      error: `이 상품에 배분할 수 있는 금액은 최대 ${wonAmount(available)}이에요. 기존 ${wonAmount(old.monthly)}은 유지했어요.`,
    };
  return { design: { ...d, terms: { ...d.terms, [id]: { ...old, monthly } } }, error: "" };
}
export function toggleDirectProduct(d: PlanDesign, id: string, goalMonths: number) {
  const product = directCatalog.find((p) => p.id === id)!;
  const old = d.terms[id] ?? defaultDirectTerms(product, goalMonths);
  if (old.selected)
    return {
      design: { ...d, terms: { ...d.terms, [id]: { ...old, selected: false } } },
      error: "",
    };
  const issue = directTermsIssue(product, old);
  if (issue) return { design: d, error: issue };
  const remaining = Math.max(0, budgetValue(d.budgetInput) - directMonthly(d));
  if (old.monthly > remaining)
    return {
      design: d,
      error: `잔여 예산 ${wonAmount(remaining)}보다 필요한 금액이 ${wonAmount(old.monthly - remaining)} 많아요. 다른 배분액을 줄이거나 이 상품의 금액을 조정해 주세요.`,
    };
  return { design: { ...d, terms: { ...d.terms, [id]: { ...old, selected: true } } }, error: "" };
}
export function directProjection(
  product: DirectProduct,
  terms: DirectTerms,
  goalMonths: number,
  fundRate: number,
): CashProjection {
  const n = Math.max(0, Math.min(terms.months, goalMonths));
  const paid = terms.monthly * n,
    matured = terms.months <= goalMonths;
  const timing = matured
    ? "상품 만기·운용 종료 후 목표일까지 무수익 보관 · 자동 재투자 없음"
    : "상품 만기 전 목표일에 해지·매도하는 시연 가정";
  if (product.group === "보험") {
    const ratio =
      [...(product.refundTable ?? [])].reverse().find((row) => n >= row.month)?.ratio ?? 0;
    const receipt = Math.round(paid * ratio);
    return {
      paid,
      gain: receipt - paid,
      tax: 0,
      receipt,
      evaluatedMonths: n,
      timing,
      assumption: `평가기간 ${n}개월 · 납입 보험료에 모의 환급률 ${Math.round(ratio * 100)}% 적용. 기간 사이 보간 없음. 조건부 보장금액은 합산하지 않아요.`,
    };
  }
  if (product.group === "펀드") {
    const r = Math.pow(1 + fundRate, 1 / 12) - 1;
    const receipt = Math.max(
      0,
      Math.round(Math.abs(r) < 1e-10 ? paid : (terms.monthly * Math.expm1(n * Math.log1p(r))) / r),
    );
    return {
      paid,
      gain: receipt - paid,
      tax: 0,
      receipt,
      evaluatedMonths: n,
      timing,
      assumption: `연 ${(fundRate * 100).toFixed(1)}% 일정 수익률 · 매월 말 납입 · 세금·보수 미반영. 가정 수익률이며 원금 손실이 가능해요.`,
    };
  }
  const rate = (product.annualRate ?? 0) * (matured ? 1 : DIRECT_POLICY.earlySavingsFactor);
  const gain = Math.round((((terms.monthly * n * (n - 1)) / 2) * rate) / 12),
    tax = Math.round(gain * DIRECT_POLICY.savingsTax);
  return {
    paid,
    gain,
    tax,
    receipt: paid + gain - tax,
    evaluatedMonths: n,
    timing,
    assumption: `적용 연 ${(rate * 100).toFixed(2)}% · 매월 말 납입 · 단리 · 이자세율 15.4% · 우대금리 미적용.${matured ? "" : " 중도해지는 약정금리의 25% 적용."}`,
  };
}
export function directSummary(s: State, d = currentDesign(s)) {
  const amounts = { 예금: 0, 적금: 0, 펀드: 0, 보험: 0 },
    invalid: string[] = [];
  const lines = [];
  for (const p of directCatalog) {
    const t = d.terms[p.id];
    if (!t?.selected) continue;
    amounts[p.category] += t.monthly;
    const issue = directTermsIssue(p, t);
    if (issue) {
      invalid.push(`${p.name}: ${issue}`);
      continue;
    }
    lines.push({ ...t, ...directProjection(p, t, s.goal.months, d.fundRate), productId: p.id });
  }
  const monthly = directMonthly(d),
    budget = budgetValue(d.budgetInput),
    result = lines.reduce((sum, line) => sum + line.receipt, 0);
  const ratio = s.goal.amount > 0 ? (result / s.goal.amount) * 100 : 0;
  return {
    amounts,
    invalid,
    lines,
    monthly,
    budget,
    result,
    ratio,
    fill: Math.min(100, Math.max(0, ratio)),
    remaining: Math.max(0, budget - monthly),
    over: Math.max(0, monthly - budget),
    shortfall: Math.max(0, s.goal.amount - result),
    excess: Math.max(0, result - s.goal.amount),
    premium: amounts.보험,
    investment: monthly - amounts.보험,
  };
}
export function buildDirectPortfolio(s: State): Portfolio {
  const d = currentDesign(s),
    r = directSummary(s, d);
  const ids = { ...s.selected };
  for (const line of r.lines)
    ids[directCatalog.find((p) => p.id === line.productId)!.category] = line.productId;
  return {
    id: "direct-design",
    name: "직접 설계한 목표자금",
    description: "입력한 예산 안에서 직접 선택한 상품 구성이에요.",
    reason: "신규 적립금 기준의 시연 계산이에요.",
    amounts: r.amounts,
    productIds: ids,
    months: s.goal.months,
    result: r.result,
    monthly: r.monthly,
    investment: r.investment,
    premium: r.premium,
    design: {
      budget: r.budget,
      lines: r.lines,
      fundRate: d.fundRate,
      startingCapital: 0,
      assumptions: [...DESIGN_ASSUMPTIONS],
    },
  };
}
export function directPlanIssue(s: State) {
  if (!s.registrationCompleted || !s.child.saved) return "자녀 정보를 먼저 저장해 주세요.";
  if (
    !s.goal.name.trim() ||
    !Number.isSafeInteger(s.goal.amount) ||
    s.goal.amount <= 0 ||
    !Number.isInteger(s.goal.months) ||
    s.goal.months <= 0 ||
    s.goal.months > 600
  )
    return "목표금액·목적·기간을 다시 확인해 주세요.";
  const d = currentDesign(s),
    r = directSummary(s, d);
  if (
    !Number.isFinite(d.fundRate) ||
    d.fundRate < DIRECT_POLICY.minFundRate ||
    d.fundRate > DIRECT_POLICY.maxFundRate
  )
    return "펀드 가정 수익률은 연 -50%~30%로 확인해 주세요.";
  const issue = budgetIssue(s, d);
  if (issue) return issue;
  if (!r.lines.length && !r.invalid.length)
    return "상품을 한 개 이상 선택해 주세요. 예산을 전부 사용할 필요는 없어요.";
  if (r.invalid.length) return r.invalid[0];
  if (r.over)
    return `배분액이 설정 예산을 ${wonAmount(r.over)} 초과해요. 금액을 줄이거나 상품 선택을 해제해 주세요.`;
  return "";
}
