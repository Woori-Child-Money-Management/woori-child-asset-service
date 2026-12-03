// 가구 분석 확정과 자녀별 계획을 다루는 도우미
// (서버 연동 전까지 프론트 상태로 관리하는 모의 구현)
import { initialState, type ConfirmedAnalysis, type SavedPlan, type State } from "./model";
import { householdAnalysis, planForChild } from "./plan-household";
import { designFromPortfolio } from "./plan-calculations";
import { DIRECT_POLICY } from "./plan-catalog";

/** 03 가구 재무 분석이 확정됐는지 */
export const analysisConfirmed = (s: State) => s.confirmedAnalysis?.status === "CONFIRMED";

/** 지금 동의 범위로 분석한 결과를 확정 스냅샷으로 만들어요. */
export function confirmAnalysis(s: State, now = new Date().toISOString()): ConfirmedAnalysis {
  const a = householdAnalysis(s);
  return {
    status: "CONFIRMED",
    confirmedAt: now,
    version: (s.confirmedAnalysis?.version ?? 0) + 1,
    included: a.included,
    assets: a.assets,
    income: a.income,
    expenses: a.expenses,
    surplus: a.surplus,
  };
}

export function upsertPlan(plans: SavedPlan[], plan: SavedPlan) {
  return [...plans.filter((p) => p.childId !== plan.childId), plan];
}

/** 자녀 한 명의 목표 설정을 시작할 때 바꿀 상태. 계획이 있으면 그 내용을, 없으면 빈 값으로 시작해요. */
export function startPlanFor(s: State, childId: string): Partial<State> {
  const child = s.children.find((c) => c.id === childId) ?? s.children[0];
  const existing = child ? planForChild(s, child.id) : null;
  return {
    planOptions: { ...s.planOptions, childId: child?.id ?? "", essential: false, periodUndecided: false },
    child: child ? { name: child.name, birth: child.birth, saved: true } : s.child,
    goal: existing ? { ...existing.goal } : { ...initialState.goal },
    planDesign: existing
      ? designFromPortfolio(existing.portfolio)
      : {
          budgetInput: "",
          acknowledgedSurplus: null,
          terms: {},
          group: "예·적금",
          filterMonthly: 0,
          filterMonths: 0,
          fundRate: DIRECT_POLICY.defaultFundRate,
        },
    draftPortfolio: null,
    savedPlan: existing,
  };
}

export {
  analysisBasis,
  availableMonthly,
  committedMonthly,
  planForChild,
  plansOf,
  targetChildId,
} from "./plan-household";
