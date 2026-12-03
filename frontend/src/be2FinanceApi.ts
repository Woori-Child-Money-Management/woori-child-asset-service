export type ReviewGroup = {
  groupId: string;
  label: string;
  category: "INCOME" | "FIXED_EXPENSE";
  classification: "INCLUDED" | "EXCLUDED" | "REVIEW_REQUIRED";
  decisionMode: "INCLUDE_OR_EXCLUDE" | "EXCLUDE_ONLY" | "LOCKED" | "RELEASE_TRANSFER";
  itemCount: number;
  totalKrw: number | null;
  transferId: string | null;
};

export type AnalysisDraft = {
  analysisId: string;
  status: "DRAFT";
  draftVersion: number;
  analysisMonths: string[];
  reviewGroups: ReviewGroup[];
  warnings: string[];
};

export type ConfirmedAnalysis = {
  analysisId: string;
  analysisMonths: string[];
  monthlyAvgIncomeKrw: number;
  monthlyAvgFixedExpenseKrw: number;
  monthlyAvailableKrw: number;
  confirmedAt: string;
};

type Unavailable = {
  availabilityCode: "UNAVAILABLE";
  reasonCode: "NO_CONSENT" | "FETCH_FAILED" | "INCOMPLETE_DATA" | "INSUFFICIENT_PERIOD";
};
export type Selection = { groupId: string; action: "INCLUDE" | "EXCLUDE" };
type ReviewTransaction = {
  itemId: string;
  transactionDate: string | null;
  label: string | null;
  amountKrw: number | null;
};
export type Transactions = { items: ReviewTransaction[]; nextCursor: string | null };
export type RegisteredChild = { childId: string; displayName: string; birthDate: string };
export type ServerFamily = { guardianId: string; familyId: string };

export class FinanceApiError extends Error {
  readonly code: string;

  constructor(code: string, message: string) {
    super(message);
    this.code = code;
  }
}

export function financeApi(guardianId: string, familyId: string) {
  const familyPath = `/api/v1/families/${encodeURIComponent(familyId)}`;
  const analysisPath = familyPath + "/finance-analyses";
  async function request<T>(path: string, params: {
    body?: object;
    key?: string;
    signal?: AbortSignal;
  } = {}): Promise<T> {
    const headers = new Headers({ "X-Demo-Guardian-Id": guardianId });
    if (params.body) headers.set("Content-Type", "application/json");
    if (params.key) headers.set("Idempotency-Key", params.key);
    const result = await fetch(path, {
      method: params.body ? "POST" : "GET",
      headers,
      body: params.body ? JSON.stringify(params.body) : undefined,
      signal: params.signal,
      cache: "no-store",
    });
    const envelope = await result.json().catch(() => null);
    if (!result.ok || !envelope || typeof envelope !== "object" || !("data" in envelope)) {
      throw new FinanceApiError(envelope?.code || "UPSTREAM_UNAVAILABLE",
        envelope?.message || "재무 분석 서버에 연결할 수 없어요. 잠시 후 다시 시도해 주세요.");
    }
    return envelope.data as T;
  }

  return {
    latest: (signal?: AbortSignal) => request<{ analysis: ConfirmedAnalysis | null }>(analysisPath + "/latest-confirmed", { signal }),
    children: () => request<{ items: RegisteredChild[] }>(familyPath + "/children"),
    start: (key: string) => request<AnalysisDraft | Unavailable>(analysisPath, { body: {}, key }),
    transactions: (id: string, group: string, cursor?: string | null) => request<Transactions>(
      `${analysisPath}/${encodeURIComponent(id)}/review-groups/${encodeURIComponent(group)}/transactions`
      + (cursor ? `?cursor=${encodeURIComponent(cursor)}` : "")),
    release: (draft: AnalysisDraft, transfer: string) =>
      request<AnalysisDraft>(`${analysisPath}/${encodeURIComponent(draft.analysisId)}/internal-transfers/${encodeURIComponent(transfer)}/release`,
        { body: { expectedDraftVersion: draft.draftVersion } }),
    confirm: (id: string, key: string, body: {
      expectedDraftVersion: number;
      decisions: Selection[];
      excludeRemainingReviewRequired: boolean;
    }) => request<ConfirmedAnalysis>(`${analysisPath}/${encodeURIComponent(id)}/confirm`, { body, key }),
  };
}
