import { type SavedPlan, type State } from "./model";
import { directCatalog } from "./plan-catalog";
import {
  budgetConfirmation,
  buildDirectPortfolio,
  designFromPortfolio,
  directPlanIssue,
  directTermsIssue,
} from "./plan-calculations";
import { analysisBasis, plansOf } from "./plan-household";
import { createSavedPlan } from "./planning";

export type SurplusEvent = {
  id: string;
  baseline: number;
  months: { label: string; amount: number }[];
};
export type ReplanDraft = {
  eventId: string;
  baseFingerprint: string;
  productId: string;
  extra: string;
  revisedMonthlyBudgetKrw?: string;
  acknowledged: boolean;
  mode: "decrease" | "increase" | "new";
};
export type ChangeRecord = {
  eventId: string;
  at: string;
  before: SavedPlan;
  after: SavedPlan;
  kind: "decrease" | "increase" | "new";
};
export function mockSurplusEvent(s: State): SurplusEvent {
  // Frontend-only decline fixture. Keep an existing event's original baseline frozen.
  const baseline = s.surplusEvent?.baseline ?? analysisBasis(s).surplus;
  return {
    id: "mock-surplus-decrease-three-months-v2",
    baseline,
    months: [
      { label: "3개월 전", amount: baseline - 200000 },
      { label: "2개월 전", amount: baseline - 250000 },
      { label: "최근 완료월", amount: baseline - 300000 },
    ],
  };
}
export function eventDecrease(e: SurplusEvent) {
  return Math.max(0, e.baseline - (e.months.at(-1)?.amount ?? e.baseline));
}
export function isLegacyIncreaseFixture(event: SurplusEvent) {
  return event.id === "mock-surplus-three-months-v1" ||
    // Earlier exports changed the ID but retained this exact frontend fixture.
    (event.months.length === 3 && [220000, 250000, 240000].every(
      (difference, index) => event.months[index].amount - event.baseline === difference,
    ));
}
export function currentSurplusEvent(s: State): SurplusEvent {
  return !s.surplusEvent || isLegacyIncreaseFixture(s.surplusEvent)
    ? mockSurplusEvent(s)
    : s.surplusEvent;
}
export function hasDecreaseSignal(e: SurplusEvent) {
  return Number.isSafeInteger(e.baseline) &&
    e.months.length === 3 && e.months.every((m) =>
      Number.isSafeInteger(m.amount) && e.baseline - m.amount >= 50000,
    );
}
// Explicit fictional contract fixtures, not catalog enrollment limits or BE3 A08 results.
// Savings with fixed payments and insurance have no reduction fixture and stay unchanged.
const MOCK_REDUCTION_MINIMUMS: Readonly<Record<string, number>> = {
  "cash-account": 1000,
  fund: 1000,
  "fund-world": 10000,
  "fund-bond": 10000,
  "fund-step": 5000,
};
/** Frontend mock conditions only; replace with contract snapshots from BE3 when integrating. */
export function eligibleDecreases(plan: SavedPlan) {
  const d = designFromPortfolio(plan.portfolio);
  return directCatalog
    .filter((p) => MOCK_REDUCTION_MINIMUMS[p.id] !== undefined && d.terms[p.id]?.selected &&
      !directTermsIssue(p, d.terms[p.id]) && d.terms[p.id].monthly > MOCK_REDUCTION_MINIMUMS[p.id])
    .map((p) => ({
      product: p,
      current: d.terms[p.id].monthly,
      limit: d.terms[p.id].monthly - MOCK_REDUCTION_MINIMUMS[p.id],
    }));
}
export function createDecreaseDraft(plan: SavedPlan, event: SurplusEvent): ReplanDraft {
  const target = eligibleDecreases(plan)[0];
  return {
    eventId: event.id,
    baseFingerprint: plan.fingerprint,
    productId: target?.product.id ?? "",
    // An editable frontend demo input, not a recommended or server-calculated reduction.
    extra: "",
    revisedMonthlyBudgetKrw: target ? String(plan.portfolio.monthly - Math.min(10000, target.limit)) : "",
    acknowledged: false,
    mode: "decrease",
  };
}
export function revisedMonthlyInput(draft: ReplanDraft, plan: SavedPlan): string {
  if (draft.revisedMonthlyBudgetKrw !== undefined) return draft.revisedMonthlyBudgetKrw;
  // Read old saved reduction inputs without changing their intended total.
  return /^\d+$/.test(draft.extra) && Number.isSafeInteger(Number(draft.extra))
    ? String(plan.portfolio.monthly - Number(draft.extra))
    : "";
}
export function decreasePreview(s: State) {
  const saved = s.savedPlan, draft = s.replanDraft, event = s.surplusEvent;
  if (!saved || !draft || !event || draft.mode !== "decrease")
    return { error: "저장한 계획과 감액 제안을 먼저 확인해 주세요." };
  if (draft.eventId !== event.id || !hasDecreaseSignal(event))
    return { error: "3개월 연속 감소한 시연 제안을 다시 확인해 주세요." };
  if (s.resolvedSurplusEvents?.includes(event.id))
    return { error: "이미 처리한 제안이에요. 홈에서 저장된 계획을 확인해 주세요." };
  if (saved.fingerprint !== draft.baseFingerprint)
    return { error: "기준 계획이 변경됐어요. 홈에서 제안을 다시 열어 주세요." };
  const target = eligibleDecreases(saved).find((t) => t.product.id === draft.productId);
  if (!target) return { error: "감액 조건을 확인할 모의 상품을 선택해 주세요." };
  const input = revisedMonthlyInput(draft, saved);
  if (!/^\d+$/.test(input) || !Number.isSafeInteger(Number(input)) || Number(input) < 0 ||
    Number(input) >= saved.portfolio.monthly)
    return { error: "변경 후 월 납입 총액은 현재 총액보다 작은 0원 이상의 정수로 입력해 주세요." };
  const revisedMonthlyBudgetKrw = Number(input);
  const reduction = saved.portfolio.monthly - revisedMonthlyBudgetKrw;
  if (reduction > target.limit)
    return { error: `이 모의 상품으로 맞출 수 있는 월 총액은 ${(saved.portfolio.monthly - target.limit).toLocaleString("ko-KR")}원 이상이에요. 조건에 맞는 감액안이 없어요.` };
  const d = designFromPortfolio(saved.portfolio);
  const beforePortfolio = buildDirectPortfolio({ ...s, goal: { ...saved.goal }, planDesign: d });
  d.terms[target.product.id].monthly -= reduction;
  d.budgetInput = String(revisedMonthlyBudgetKrw);
  const prepared = { ...s, goal: { ...saved.goal }, planDesign: d };
  if (draft.acknowledged) d.acknowledgedSurplus = budgetConfirmation(prepared, d);
  const portfolio = buildDirectPortfolio(prepared);
  const otherMonthly = plansOf(s)
    .filter((p) => p.childId !== saved.childId)
    .reduce((sum, p) => sum + p.portfolio.monthly, 0);
  const latestSurplus = event.months.at(-1)!.amount;
  const capacityExceeded = portfolio.monthly + otherMonthly > latestSurplus;
  return {
    error: "", prepared, portfolio, beforePortfolio, reduction, otherMonthly, latestSurplus, capacityExceeded,
    // R04 input shape (DEC-BE4-001). This prototype does not issue an HTTP request.
    request: { childId: saved.childId, revisedMonthlyBudgetKrw },
    validation: capacityExceeded && !draft.acknowledged
      ? "변경 후 가구 전체 납입액도 최근 월 가용금액을 넘어요. 초과 금액을 확인해 주세요."
      : directPlanIssue(prepared),
    snapshot: createSavedPlan(prepared, portfolio),
  };
}
export function eventIncrease(e: SurplusEvent) {
  return Math.max(0, Math.min(...e.months.map((m) => m.amount - e.baseline)));
}
export function eligibleIncreases(plan: SavedPlan, event: SurplusEvent) {
  const d = designFromPortfolio(plan.portfolio);
  return directCatalog
    .filter(
      (p) =>
        p.group !== "보험" &&
        d.terms[p.id]?.selected &&
        !directTermsIssue(p, d.terms[p.id]) &&
        d.terms[p.id].monthly < p.maxMonthly,
    )
    .map((p) => ({
      product: p,
      current: d.terms[p.id].monthly,
      limit: Math.min(p.maxMonthly - d.terms[p.id].monthly, eventIncrease(event)),
    }));
}
export function increasePreview(s: State) {
  const saved = s.savedPlan,
    draft = s.replanDraft,
    event = s.surplusEvent;
  if (!saved || !draft || !event) return { error: "저장한 계획과 제안을 먼저 확인해 주세요." };
  if (s.resolvedSurplusEvents?.includes(event.id))
    return { error: "이미 처리한 제안이에요. 홈에서 저장된 계획을 확인해 주세요." };
  if (saved.fingerprint !== draft.baseFingerprint)
    return { error: "기준 계획이 변경됐어요. 홈에서 제안을 다시 열어 주세요." };
  const target = eligibleIncreases(saved, event).find((t) => t.product.id === draft.productId);
  if (!target) return { error: "증액할 수 있는 상품을 선택해 주세요." };
  if (
    !/^\d+$/.test(draft.extra) ||
    !Number.isSafeInteger(Number(draft.extra)) ||
    Number(draft.extra) <= 0
  )
    return { error: "추가 월 납입액을 원 단위의 양의 정수로 입력해 주세요." };
  const extra = Number(draft.extra);
  if (extra > target.limit)
    return { error: `추가 가능 한도는 ${target.limit.toLocaleString("ko-KR")}원이에요.` };
  const d = designFromPortfolio(saved.portfolio);
  const previousBudget = Number(d.budgetInput);
  d.terms[target.product.id].monthly += extra;
  d.budgetInput = String(Math.max(Number(d.budgetInput), saved.portfolio.monthly + extra));
  const prepared = { ...s, goal: { ...saved.goal }, planDesign: d };
  if (draft.acknowledged) d.acknowledgedSurplus = budgetConfirmation(prepared, d);
  const portfolio = buildDirectPortfolio(prepared);
  const budgetIncreased = Number(d.budgetInput) > previousBudget;
  return {
    error: "",
    prepared,
    portfolio,
    budgetIncreased,
    validation:
      budgetIncreased && !draft.acknowledged
        ? "추가 납입으로 월 예산도 늘어나요. 변경된 예산을 직접 확인해 주세요."
        : directPlanIssue(prepared),
    snapshot: createSavedPlan(prepared, portfolio),
  };
}
export function finishReplan(s: State, saved: SavedPlan, kind: ChangeRecord["kind"]): State {
  const eventId = s.replanDraft?.eventId;
  // 변경한 계획은 원래 자녀의 계획 자리에 다시 저장해요.
  const childId = s.savedPlan?.childId ?? saved.childId;
  const snapshot: SavedPlan = { ...saved, childId, id: childId ? `plan-${childId}` : saved.id };
  const plans = [...plansOf(s).filter((p) => p.childId !== childId), snapshot];
  if (!eventId || !s.savedPlan) return { ...s, savedPlan: snapshot, plans };
  const history = s.changeHistory ?? [];
  return {
    ...s,
    savedPlan: snapshot,
    plans,
    seenSurplusEvents: [...new Set([...(s.seenSurplusEvents ?? []), eventId])],
    resolvedSurplusEvents: [...new Set([...(s.resolvedSurplusEvents ?? []), eventId])],
    changeHistory: history.some((h) => h.eventId === eventId)
      ? history
      : [
          {
            eventId,
            at: new Date().toISOString(),
            before: structuredClone(s.savedPlan),
            after: structuredClone(snapshot),
            kind,
          },
          ...history,
        ],
    screen: "replan-complete",
  };
}
