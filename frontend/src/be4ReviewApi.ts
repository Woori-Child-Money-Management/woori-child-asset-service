import { accountFetch } from "./authApi";
import type { ServerFamily } from "./be2FinanceApi";
export type ReviewComparison = {
  targetDate: string; beforeMonthlyKrw: number; afterMonthlyKrw: number; remainingCutKrw: number;
  beforeExpectedAmountKrw: number | null; afterExpectedAmountKrw: number | null;
  beforeShortfallKrw: number | null; afterShortfallKrw: number | null;
  changes: { planItemId: string; productName?: string | null; beforeMonthlyKrw: number; afterMonthlyKrw: number }[];
  violations: string[]; explanation: string;
  /** 금액이 그대로인 상품(예: '펀드는 그대로' 조건) */
  kept?: { planItemId: string; productName?: string | null; beforeMonthlyKrw: number; afterMonthlyKrw: number }[];
};
export type ReviewOption = { optionId: string; canConfirm: boolean; comparison: ReviewComparison;
  /** KEEP_RATIO(비율 유지안) | RETURN_SUPPORT(수익 보완안) | DIRECT(보호자 직접) */
  strategy?: string | null };
/** 채팅 한 번의 응답. 대화 내용은 서버에 저장하지 않아요. */
export type ReviewChatReply = {
  action: "REDUCE" | "KEEP" | "QUESTION"; monthlyBudgetKrw: number | null;
  preference: "NONE" | "KEEP_RATIO" | "RETURN_SUPPORT"; reply: string; interpretedBy: "MODEL" | "RULES";
  /** 이번 답변에서 상담 에이전트가 스스로 골라 호출한 도구(순서대로) */
  tools: string[];
};
export type ReviewEvent = {
  eventId: string; familyId: string; direction: "INCREASE" | "DECREASE"; status: string;
  streakStartMonth: string; detectedMonth: string; summary: string;
  availabilityTrend?: { baselineAvailableKrw: number; months: { month: string; availableKrw: number }[] } | null;
  review: null | { reviewId: string; childId: string; planId: string; baseRevisionNo: number;
    proposalStatus: string; revisedMonthlyBudgetKrw: number | null; options: ReviewOption[]; approvalStatus: string | null; expiresAt: string | null;
    /** 맞춤안을 만들 수 없을 때(NO_OPTIONS) 어떤 조건을 조정하면 되는지 안내 */
    guidance?: string | null };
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
    /** history: 최근 대화는 이번 답변에만 전달하며 서버에 저장하지 않아요. */
    chat: async (event: string, childId: string, message: string, history: { role: "user" | "agent"; text: string }[] = []) => {
      const controller = new AbortController();
      // Local tool-calling models may need several turns for a valid proposal.
      const timer = setTimeout(() => controller.abort(), 240_000);
      try {
        return await request<ReviewChatReply>(`/review-events/${encodeURIComponent(event)}/chat`, { childId, message, history }, undefined, controller.signal);
      } catch (reason) {
        if (controller.signal.aborted) {
          throw new Error("상담 응답이 지연되고 있어요. 계산이 진행 중일 수 있으니, 홈에서 계획 상태를 확인한 뒤 다시 시도해 주세요.");
        }
        throw reason;
      } finally {
        clearTimeout(timer);
      }
    },
    keep: (event: string) => request(`/review-events/${event}/keep`, {}),
    history: (goal: string, cursor?: string, signal?: AbortSignal) => request<ChangeHistory>(`/goals/${goal}/plan-changes?limit=10${cursor ? `&cursor=${encodeURIComponent(cursor)}` : ""}`, undefined, undefined, signal),
  };
}
