import { accountFetch } from "./authApi";
import type { ServerFamily } from "./be2FinanceApi";
export type ReviewComparison = {
  targetDate: string; beforeMonthlyKrw: number; afterMonthlyKrw: number; remainingCutKrw: number;
  beforeExpectedAmountKrw: number | null; afterExpectedAmountKrw: number | null;
  beforeShortfallKrw: number | null; afterShortfallKrw: number | null;
  changes: { planItemId: string; productName?: string | null; beforeMonthlyKrw: number; afterMonthlyKrw: number }[];
  violations: string[]; explanation: string;
};
export type ReviewOption = { optionId: string; canConfirm: boolean; comparison: ReviewComparison };
export type ReviewEvent = {
  eventId: string; familyId: string; direction: "INCREASE" | "DECREASE"; status: string;
  streakStartMonth: string; detectedMonth: string; summary: string;
  availabilityTrend?: { baselineAvailableKrw: number; months: { month: string; availableKrw: number }[] } | null;
  review: null | { reviewId: string; childId: string; planId: string; baseRevisionNo: number;
    proposalStatus: string; revisedMonthlyBudgetKrw: number | null; options: ReviewOption[]; approvalStatus: string | null; expiresAt: string | null };
};
export type ReviewDecision = { approvalStatus: string; planId: string | null; revisionNo: number | null; changeId: string | null };
export type ChangeHistory = { items: { changeId: string; appliedAt: string; baseRevisionNo: number; revisionNo: number;
  comparison: { current: { monthlyKrw: number; expectedKrw: number }; proposed: { monthlyKrw: number; expectedKrw: number } } }[]; nextCursor: string | null };
export function reviewApi(family: ServerFamily) {
  async function request<T>(path: string, body?: object, key?: string, signal?: AbortSignal): Promise<T> {
    const response = await accountFetch(`/api/v1${path}`, { method: body ? "POST" : "GET", signal,
      headers: { "X-Demo-Guardian-Id": family.guardianId, ...(body ? { "Content-Type": "application/json" } : {}), ...(key ? { "Idempotency-Key": key } : {}) },
      body: body ? JSON.stringify(body) : undefined });
    const payload = await response.json().catch(() => ({}));
    if (!response.ok) throw new Error(payload.message || payload.detail || `요청을 처리하지 못했어요 (${response.status})`);
    return ("data" in payload ? payload.data : payload) as T;
  }
  return {
    detail: (event: string, child?: string, signal?: AbortSignal) => request<ReviewEvent>(`/review-events/${encodeURIComponent(event)}${child ? `?childId=${encodeURIComponent(child)}` : ""}`, undefined, undefined, signal),
    calculate: (event: string, childId: string, amount: number) => request(`/review-events/${event}/calculate`, { childId, revisedMonthlyBudgetKrw: amount }),
    preview: (event: string, reviewId: string, allocations: Record<string, number>) => request<{ optionId: string }>(`/review-events/${event}/options/preview`, { reviewId, allocations }),
    apply: (event: string, optionId: string, key: string) => request<ReviewDecision>(`/review-events/${event}/apply`, { optionId }, key),
    keep: (event: string) => request(`/review-events/${event}/keep`, {}),
    history: (goal: string, cursor?: string, signal?: AbortSignal) => request<ChangeHistory>(`/goals/${goal}/plan-changes?limit=10${cursor ? `&cursor=${encodeURIComponent(cursor)}` : ""}`, undefined, undefined, signal),
  };
}
