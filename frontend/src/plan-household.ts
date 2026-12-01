import { financialReady, isMember, type Parent, type SavedPlan, type State } from "./model";

export type MockCashEntry = {
  id: string;
  kind: "income" | "expense" | "internal";
  direction: "in" | "out";
  amount: number;
  transferId?: string;
};
export type MockParentFinance = { assets: number; entries: MockCashEntry[] };
// These are source records, not recommended budgets. Internal transfer legs never count as income/expense.
export const parentFinances: Record<Parent, MockParentFinance> = {
  A: {
    assets: 52000000,
    entries: [
      { id: "a-salary", kind: "income", direction: "in", amount: 3200000 },
      { id: "a-living", kind: "expense", direction: "out", amount: 2300000 },
      {
        id: "a-b-out",
        kind: "internal",
        direction: "out",
        amount: 500000,
        transferId: "couple-transfer",
      },
      { id: "a-own-out", kind: "internal", direction: "out", amount: 200000, transferId: "a-own" },
      { id: "a-own-in", kind: "internal", direction: "in", amount: 200000, transferId: "a-own" },
    ],
  },
  B: {
    assets: 38000000,
    entries: [
      { id: "b-salary", kind: "income", direction: "in", amount: 2800000 },
      { id: "b-living", kind: "expense", direction: "out", amount: 2500000 },
      {
        id: "b-a-in",
        kind: "internal",
        direction: "in",
        amount: 500000,
        transferId: "couple-transfer",
      },
    ],
  },
};
export function canAnalyzeParent(s: State, p: Parent) {
  if (p === s.parent) return isMember(s, p) && s.family[p].connected && s.family[p].analysis;
  return (
    s.invitation.status === "accepted" && financialReady(s, p) && s.family[p].shareDetails === true
  );
}
export function summarizeFinance(records: MockParentFinance[]) {
  const rows = records.flatMap((r) => r.entries);
  const unique = [...new Map(rows.map((row) => [row.id, row])).values()];
  const income = unique
    .filter((row) => row.kind === "income" && row.direction === "in")
    .reduce((sum, row) => sum + row.amount, 0);
  const expenses = unique
    .filter((row) => row.kind === "expense" && row.direction === "out")
    .reduce((sum, row) => sum + row.amount, 0);
  const transfers = [
    ...new Map(
      unique
        .filter((row) => row.kind === "internal" && row.direction === "out")
        .map((row) => [row.transferId ?? row.id, row]),
    ).values(),
  ];
  return {
    assets: records.reduce((sum, r) => sum + r.assets, 0),
    income,
    expenses,
    surplus: income - expenses,
    excludedTransfers: transfers.reduce((sum, row) => sum + row.amount, 0),
  };
}
export function householdAnalysis(s: State) {
  const included = (["A", "B"] as Parent[]).filter((p) => canAnalyzeParent(s, p));
  return {
    ...summarizeFinance(included.map((p) => parentFinances[p])),
    included,
    complete: included.length === 2,
  };
}

/** 확정 분석이 있으면 그 값을, 없으면 지금 분석 값을 계산 기준으로 써요. */
export function analysisBasis(s: State) {
  return s.confirmedAnalysis ?? householdAnalysis(s);
}

export const plansOf = (s: State): SavedPlan[] =>
  s.plans?.length ? s.plans : s.savedPlan ? [s.savedPlan] : [];

/** 계획 대상 자녀 id (선택 전이면 첫째) */
export const targetChildId = (s: State) => s.planOptions.childId || s.children[0]?.id || "";

export const planForChild = (s: State, childId: string) =>
  plansOf(s).find((p) => (p.childId ?? s.children[0]?.id) === childId) ?? null;

/** 다른 자녀 계획들의 월 납입액 합계 (05 '기존 납입액') */
export function committedMonthly(s: State, exceptChildId = targetChildId(s)) {
  return plansOf(s)
    .filter((p) => (p.childId ?? s.children[0]?.id) !== exceptChildId)
    .reduce((sum, p) => sum + p.portfolio.monthly, 0);
}

/** 이번 자녀에게 쓸 수 있는 월 가용금액 = 확정 잉여액 − 다른 자녀 계획 납입액 */
export const availableMonthly = (s: State) => analysisBasis(s).surplus - committedMonthly(s);

