import { accountFetch } from "./authApi";
export type ReviewGroup = {
  groupId: string;
  label: string;
  category: "INCOME" | "FIXED_EXPENSE";
  classification: "INCLUDED" | "EXCLUDED" | "REVIEW_REQUIRED";
  decisionMode: "INCLUDE_OR_EXCLUDE" | "EXCLUDE_ONLY" | "LOCKED" | "RELEASE_TRANSFER";
  reasonCodes: string[];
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
  preview: {
    autoIncomeTotalKrw: number;
    autoFixedExpenseTotalKrw: number;
    summaryOnly: boolean;
  };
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
export type AnalysisTotals = Pick<ConfirmedAnalysis,
  "analysisMonths" | "monthlyAvgIncomeKrw" | "monthlyAvgFixedExpenseKrw" | "monthlyAvailableKrw">;

export function reviewSelection(group: ReviewGroup): Selection["action"] | undefined {
  if (group.classification === "INCLUDED") return "INCLUDE";
  if (group.classification === "EXCLUDED") return "EXCLUDE";
}

export function previewTotals(draft: AnalysisDraft, choices: Record<string, Selection["action"]>): AnalysisTotals {
  const monthlyAverage = (category: ReviewGroup["category"]) => {
    const baseline = category === "INCOME" ? draft.preview.autoIncomeTotalKrw : draft.preview.autoFixedExpenseTotalKrw;
    const total = draft.reviewGroups.reduce((sum, group) => {
      const choice = choices[group.groupId];
      if (group.category !== category || group.totalKrw === null || !choice || choice === reviewSelection(group)) {
        return sum;
      }
      if (choice === "INCLUDE") return sum + group.totalKrw;
      return reviewSelection(group) === "INCLUDE" ? sum - group.totalKrw : sum;
    }, baseline);
    return Math.sign(total) * Math.round(Math.abs(total) / draft.analysisMonths.length);
  };
  const monthlyAvgIncomeKrw = monthlyAverage("INCOME");
  const monthlyAvgFixedExpenseKrw = monthlyAverage("FIXED_EXPENSE");
  return { analysisMonths: draft.analysisMonths, monthlyAvgIncomeKrw, monthlyAvgFixedExpenseKrw,
    monthlyAvailableKrw: monthlyAvgIncomeKrw - monthlyAvgFixedExpenseKrw };
}

type ReviewTransaction = {
  itemId: string;
  transactionDate: string | null;
  label: string | null;
  amountKrw: number | null;
};
export type Transactions = { items: ReviewTransaction[]; nextCursor: string | null };
export type RegisteredChild = { childId: string; displayName: string; birthDate: string };
export type ServerIssuedInvitation = {
  invitationId: string;
  inviteToken: string;
  expiresAt: string;
  demoInviteeGuardianId?: string;
};

export type ServerFamily = { guardianId: string; familyId: string };
export type GuardianRelationship = "MOTHER" | "FATHER";
export type ServerFamilyDetail = {
  familyId: string;
  myRole: "OWNER" | "GUARDIAN";
  members: { guardianId: string; displayName: string; role: string; membershipStatus: string; relationship: GuardianRelationship | null }[];
  pendingInvitation: { invitationId: string; status: string; expiresAt: string } | null;
};
export type AnalysisReadiness = { owner: boolean; guardianCount: number; readyGuardianCount: number };
export type ServerConsent = {
  consentId: string;
  consentType: "MYDATA_CONNECTION" | "ANALYSIS" | "FAMILY_SHARE";
  policyVersion: string;
  status: "ACTIVE" | "EXPIRED" | "REVOKED";
  scope: { sources?: { institutionCode: string; sector: string; dataTypes: string[] }[];
    level?: "SUMMARY" | "DETAIL"; recipientGuardianId?: string };
};
export type ServerConnection = {
  connectionId: string; institutionCode: string; institutionName: string;
  sector: string; status: string; dataTypes: string[]; defaultForAnalysis?: boolean;
};
export type SupportedInstitution = {
  institutionCode: string; institutionName: string; sector: "BANK" | "CARD";
};
export type InstitutionGroup = {
  label: string;
  institutions: { institutionName: string; institutionCode: string | null; sector: "BANK" | "CARD" | null }[];
};
export type DiscoveredInstitution = {
  institution: SupportedInstitution; assets: string[];
};
export type GoalTarget = { goalName: string; targetAmountKrw: number; durationMonths: number; monthlyBudgetKrw: number };
export type GoalDraft = {
  compositionRef: string;
  draftVersion: number;
  status: string;
  targetDate: string;
  goal: GoalTarget;
  budget: { monthlyAvailableKrw: number; householdMonthlyContributionKrw: number; remainingKrw: number; overBudget: boolean };
};
export type ProductAssetClass = "CASH" | "SAVINGS" | "BOND_FUND" | "EQUITY_FUND" | "INSURANCE";

export type ServerProductOption = {
  optionCode: string;
  paymentMode: string | null;
  termMonths: number | null;
  paymentTermMonths: number | null;
  minMonthlyKrw: number | null;
  demoEffective?: { minMonthlyKrw?: number; minMonthlyAssumed?: boolean; maxMonthlyKrw?: number; maxTotalKrw?: number } | null;
  maxMonthlyKrw: number | null;
  maxTotalKrw: number | null;
  baseAnnualRate: number | null;
  rules: Record<string, unknown>;
  fieldProvenance: Record<string, { status: string }>;
  active: boolean;
};

export type ServerProductSummary = {
  productId: string;
  productCode: string;
  productName: string;
  providerName: string;
  assetClass: ProductAssetClass;
  sourceVerified: boolean;
};

export type ServerProductDetail = {
  summary: ServerProductSummary & { options: ServerProductOption[]; saleStatus: string };
  terms: Record<string, unknown>;
  sourceAttributeStatus: Record<string, string>;
  sourceVerified: boolean;
};

export type ServerProductPage = {
  items: ServerProductSummary[];
  page: number;
  size: number;
  totalElements: number;
};

export type DraftForecastItem = {
  productId: string; catalogKey: string; optionCode: string; monthlyAmountKrw: number; paymentMonths: number;
  assetClass?: ProductAssetClass;
  principalKrw?: number;
  expectedReceiptKrw?: number;
  receiptDate?: string;
  scenarios?: { pessimistic: number };
};

export type DraftCandidate = {
  candidateId: string;
  rank: number;
  expectedAmountKrw: number;
  canApply: boolean;
  recommendationReasons?: {
    allocationReasonCodes: string[];
    productReasonCodes: string[];
    rankingReasonCodes: string[];
  };
  items: DraftForecastItem[];
};
export type DraftCandidateDesign = Pick<DraftCandidate, "candidateId" | "rank"> & {
  items: (DraftForecastItem & { selected?: boolean })[];
};
export type DraftRecommendation = {
  runId: string;
  monthlyBudgetKrw: number;
  topPortfolios: DraftCandidate[];
};
export type DraftPreview = {
  simulationId: string;
  canConfirm: boolean;
  allocatedKrw: number;
  items?: DraftForecastItem[];
  expectedAmountKrw: number | null;
  shortfallKrw: number | null;
  violations: { code: string; message: string; productId?: string | null }[];
  warnings: string[];
  expiresAt: string;
};
export type InvestmentProfile = {
  investmentType: string; preferenceType: string; incomeStabilityScore: number | null;
  preferenceAssessment: string; profileVersion: number;
};
export type AppliedInitialPlan = {
  approvalStatus: "APPLIED";
  childId: string;
  goalId: string;
  planId: string;
  revision: number;
};
export type DashboardChild = {
  childId: string;
  displayName: string;
  goal: { goalId: string; goalName: string; targetAmountKrw: number; targetDate: string; monthlyBudgetKrw: number } | null;
  planId: string | null;
  revision: number | null;
  confirmedMonthlyContributionKrw: number | null;
  forecast: { expectedAmountKrw: number | null; shortfallKrw: number | null } | null;
};
export type DashboardSummary = {
  financeSummary: ConfirmedAnalysis;
  householdMonthlyContributionKrw: number;
  remainingKrw: number;
  overBudget: boolean;
  children: DashboardChild[];
  activeReviewEvent: { eventId: string; status: string; direction: "INCREASE" | "DECREASE"; detectedMonth: string } | null;
};
export type FollowUpDemoResult =
  | { status: "COMPLETED"; analysisId: string; eventId: string | null }
  | { status: "REVIEW_REQUIRED"; analysisId: string }
  | { status: "UNAVAILABLE"; reasonCode: Unavailable["reasonCode"] | "INCOMPLETE_PERIOD" };

export type DashboardDetail = DashboardChild & {
  items: { productId: string; productName: string; providerName: string; assetClass: ProductAssetClass; monthlyAmountKrw: number;
    allocationPercent: number; termMonths: number | null }[];
};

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
    method?: "POST" | "PATCH" | "DELETE" | "PUT";
  } = {}): Promise<T> {
    const headers = new Headers({ "X-Demo-Guardian-Id": guardianId });
    if (params.body) headers.set("Content-Type", "application/json");
    if (params.key) headers.set("Idempotency-Key", params.key);
    const result = await accountFetch(path, {
      method: params.method ?? (params.body ? "POST" : "GET"),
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
    family: (signal?: AbortSignal) => request<ServerFamilyDetail>(familyPath, { signal }),
    saveRelationship: (relationship: GuardianRelationship) =>
      request<ServerFamilyDetail>(familyPath + "/members/me/relationship", { method: "PUT", body: { relationship } }),
    invite: (inviteeEmail: string) => request<ServerIssuedInvitation>(
      familyPath + "/invitations", { body: { inviteeEmail } }),
    acceptInvitation: (token: string) => request<{ familyId: string }>("/api/v1/family-invitations/accept", { body: { token } }),
    receivedInvitations: (signal?: AbortSignal) =>
      request<{ invitationId: string; expiresAt: string }[]>("/api/v1/family-invitations/received", { signal }),
    acceptReceivedInvitation: (invitationId: string) =>
      request<{ familyId: string }>(`/api/v1/family-invitations/${encodeURIComponent(invitationId)}/accept`, { body: {} }),
    analysisReadiness: (signal?: AbortSignal) => request<AnalysisReadiness>(familyPath + "/finance-consents/analysis-readiness", { signal }),
    consents: (signal?: AbortSignal) => request<{ items: ServerConsent[] }>(familyPath + "/finance-consents/me", { signal }),
    connections: (signal?: AbortSignal) => request<{ items: ServerConnection[] }>("/api/v1/finance-connections/me", { signal }),
    institutions: (signal?: AbortSignal) =>
      request<InstitutionGroup[]>("/api/v1/finance-connections/institutions", { signal }),
    discoverAssets: (institutionCodes: string[]) =>
      request<DiscoveredInstitution[]>(familyPath + "/finance-connections/me/assets", { body: { institutionCodes } }),
    registerConsent: (body: { consentType: ServerConsent["consentType"]; policyVersion: string;
      scope: ServerConsent["scope"]; renew?: boolean }) => request<ServerConsent>(familyPath + "/finance-consents", { body }),
    revokeConsent: (consentId: string) => request<ServerConsent>(
      familyPath + "/finance-consents/" + encodeURIComponent(consentId) + "/revoke", { body: {} }),
    profile: () => request<{ profile: InvestmentProfile | null }>("/api/v1/me/investment-profile"),
    saveProfile: (body: Omit<InvestmentProfile, "profileVersion">) =>
      request<InvestmentProfile>("/api/v1/me/investment-profile", { method: "PUT", body }),
    products: (assetClass: ProductAssetClass | "", page: number, signal?: AbortSignal) => {
      const query = new URLSearchParams({ page: String(page), size: "10" });
      if (assetClass) query.set("assetClass", assetClass);
      return request<ServerProductPage>(`/api/v1/products?${query}`, { signal });
    },
    productDetail: (productId: string, signal?: AbortSignal) =>
      request<ServerProductDetail>(`/api/v1/products/${encodeURIComponent(productId)}`, { signal }),
    latest: (signal?: AbortSignal) => request<{ analysis: ConfirmedAnalysis | null }>(analysisPath + "/latest-confirmed", { signal }),
    children: () => request<{ items: RegisteredChild[] }>(familyPath + "/children"),
    dashboard: (signal?: AbortSignal) => request<DashboardSummary>(familyPath + "/dashboard", { signal }),
    dashboardChild: (childId: string, signal?: AbortSignal) => request<DashboardDetail>(
      `${familyPath}/dashboard/children/${encodeURIComponent(childId)}`, { signal }),
    createGoal: (body: { existingChildId?: string; child?: { displayName: string; birthDate: string }; goal: GoalTarget }, key: string) =>
      request<GoalDraft>(familyPath + "/initial-plans", { body, key }),
    readGoal: (ref: string) => request<GoalDraft>(`${familyPath}/initial-plans/${encodeURIComponent(ref)}`),
    editGoal: (draft: GoalDraft, goal: GoalTarget) =>
      request<GoalDraft>(`${familyPath}/initial-plans/${encodeURIComponent(draft.compositionRef)}`, {
        method: "PATCH", body: { expectedDraftVersion: draft.draftVersion, goal },
      }),
    recommendDraft: (draft: GoalDraft) => request<DraftRecommendation>(
      `${familyPath}/initial-plans/${encodeURIComponent(draft.compositionRef)}/recommendations`,
      { body: { expectedDraftVersion: draft.draftVersion } }),
    previewDraft: (draft: GoalDraft, run: DraftRecommendation, candidate: DraftCandidateDesign) => request<DraftPreview>(
      `${familyPath}/initial-plans/${encodeURIComponent(draft.compositionRef)}/simulations`, {
        body: {
          expectedDraftVersion: draft.draftVersion,
          preview: {
            runId: run.runId,
            sourceCandidateId: candidate.candidateId,
            monthlyBudgetKrw: run.monthlyBudgetKrw,
            items: candidate.items.map(({ productId, optionCode, monthlyAmountKrw, paymentMonths, selected = true }) =>
              ({ productId, optionCode, monthlyAmountKrw, paymentMonths, selected })),
          },
        },
      }),
    confirmDraft: (draft: GoalDraft, simulationId: string, key: string) => request<AppliedInitialPlan>(
      `${familyPath}/initial-plans/${encodeURIComponent(draft.compositionRef)}/confirmations`,
      { body: { simulationId, expectedDraftVersion: draft.draftVersion }, key }),
    runFollowUpDemo: (key: string, signal?: AbortSignal) => request<FollowUpDemoResult>(
      familyPath + "/demo-finance-analyses?mode=be4-follow-up", { method: "POST", key, signal }),
    readAnalysisDraft: (id: string, signal?: AbortSignal) => request<AnalysisDraft>(
      `${analysisPath}/${encodeURIComponent(id)}`, { signal }),
    startPeriod: (key: string, period: "BASELINE" | "FOLLOW_UP") => request<AnalysisDraft | Unavailable>(familyPath + "/demo-finance-analyses", { body: { period }, key }),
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
