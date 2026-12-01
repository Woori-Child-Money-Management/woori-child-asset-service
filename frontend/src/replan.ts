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
  acknowledged: boolean;
  mode: "increase" | "new";
};
export type ChangeRecord = {
  eventId: string;
  at: string;
  before: SavedPlan;
  after: SavedPlan;
  kind: "increase" | "new";
};
export function mockSurplusEvent(s: State): SurplusEvent {
  // 직전 확정 분석의 월 가용금액을 기준으로 새 분석 결과와 비교해요.
  const baseline = analysisBasis(s).surplus;
  return {
    id: "mock-surplus-three-months-v1",
    baseline,
    months: [
      { label: "최근 3개월 전", amount: baseline + 220000 },
      { label: "최근 2개월 전", amount: baseline + 250000 },
      { label: "최근 1개월", amount: baseline + 240000 },
    ],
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
export function finishReplan(s: State, saved: SavedPlan, kind: "increase" | "new"): State {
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
