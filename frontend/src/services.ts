import type { Parent } from "./model";

// Analysis and plan saving remain in the standalone frontend demo.
export type AnalysisMode = "success" | "empty" | "failure";
export const mockApi = {
  async connectFinancials(mode: AnalysisMode): Promise<{ connected: true }> {
    await new Promise((resolve) => setTimeout(resolve, 650));
    if (mode === "failure")
      throw new Error("모의 정보 연결에 실패했어요. 입력과 선택은 유지했으니 다시 시도해 주세요.");
    if (mode === "empty")
      throw new Error("조회된 모의 정보가 없어요. 연결 응답 설정을 확인하고 다시 시도해 주세요.");
    return { connected: true };
  },
  async analyze(mode: AnalysisMode): Promise<{ plans: string[] }> {
    await new Promise((resolve) => setTimeout(resolve, 2400));
    if (mode === "failure")
      throw new Error("모의 분석에 실패했어요. 입력한 정보는 안전하게 남아 있어요.");
    return { plans: mode === "empty" ? [] : ["base", "mix", "protect"] };
  },
  async save(): Promise<{ mock: true }> {
    await new Promise((resolve) => setTimeout(resolve, 700));
    return { mock: true };
  },
};

const guardians = {
  A: { id: "b1000000-0000-4000-8000-00000000000a", email: "guardian-a@demo.woori.test" },
  B: { id: "b1000000-0000-4000-8000-00000000000b", email: "guardian-b@demo.woori.test" },
} as const;

export const be1Enabled = () =>
  import.meta.env.DEV &&
  import.meta.env.VITE_BE1_MODE !== "mock" &&
  typeof window !== "undefined" &&
  ["localhost", "127.0.0.1", "[::1]"].includes(window.location.hostname);

export type Be1Family = {
  familyId: string;
  myRole: "OWNER" | "INVITED_GUARDIAN";
  members: { guardianId: string; displayName: string; role: "OWNER" | "INVITED_GUARDIAN"; membershipStatus: string }[];
  pendingInvitation: { invitationId: string; status: "PENDING" | "EXPIRED" } | null;
};

export type Be1Connection = {
  connectionId: string;
  institutionCode: string;
  institutionName: string;
  sector: "BANK" | "CARD";
  dataTypes: string[];
  status: string;
};

export type ShareLevel = "NONE" | "SUMMARY" | "DETAIL";
type ConsentType = "MYDATA_CONNECTION" | "ANALYSIS" | "FAMILY_SHARE";
export type Be1Consent = {
  consentId: string;
  consentType: ConsentType;
  status: "ACTIVE" | "REVOKED" | "EXPIRED";
  scope: { level?: ShareLevel; recipientGuardianId?: string };
};

export type Be1Snapshot = {
  family: Be1Family;
  connections: Be1Connection[];
  consents: Be1Consent[];
};

const consentVersions = {
  MYDATA_CONNECTION: "mydata-2026.12",
  ANALYSIS: "analysis-2026.12",
  FAMILY_SHARE: "share-2026.12",
} satisfies Record<ConsentType, string>;

export class Be1ApiError extends Error {
  readonly code: string;

  constructor(code: string, message: string) {
    super(message);
    this.code = code;
  }
}

export async function request<T>(
  parent: Parent, path: string, body?: unknown, signal?: AbortSignal,
  write?: { method: "POST" | "PATCH"; key?: string },
): Promise<T> {
  if (!be1Enabled()) throw new Be1ApiError("LOCAL_ONLY", "로컬 BE1 연동 환경에서 실행해 주세요.");
  const headers = new Headers({ "X-Demo-Guardian-Id": guardians[parent].id });
  if (body !== undefined) headers.set("Content-Type", "application/json");
  if (write?.key) headers.set("Idempotency-Key", write.key);
  let response: Response;
  try {
    response = await fetch(`/api/v1${path}`, {
      method: write?.method ?? (body === undefined ? "GET" : "POST"),
      headers,
      body: body === undefined ? undefined : JSON.stringify(body),
      signal,
      referrerPolicy: "no-referrer",
    });
  } catch (error) {
    if (signal?.aborted) throw error;
    throw new Be1ApiError("NETWORK_ERROR", "백엔드에 연결할 수 없어요. 로컬 서버를 확인해 주세요.");
  }
  const payload = await response.json().catch(() => null);
  if (!response.ok || payload?.data === undefined) {
    const fallback = response.status >= 500
      ? "백엔드에 연결할 수 없어요. 로컬 서버를 확인해 주세요."
      : "가족·금융정보 요청을 처리하지 못했어요.";
    throw new Be1ApiError(payload?.code ?? String(response.status), payload?.message ?? fallback);
  }
  return payload.data as T;
}

export const be1GuardianId = (parent: Parent) => guardians[parent].id;
const familyPath = (familyId: string) => `/families/${encodeURIComponent(familyId)}`;

export const be1Api = {
  createFamily: (parent: Parent) => request<Be1Family>(parent, "/families", {}),
  invite: (parent: Parent, familyId: string, invitee: Parent) =>
    request<{ inviteToken: string }>(parent, `${familyPath(familyId)}/invitations`, {
      inviteeEmail: guardians[invitee].email,
    }),
  acceptInvitation: (parent: Parent, token: string) =>
    request<{ familyId: string }>(parent, "/family-invitations/accept", { token }),
  family: (parent: Parent, familyId: string, signal?: AbortSignal) =>
    request<Be1Family>(parent, familyPath(familyId), undefined, signal),
  async snapshot(parent: Parent, familyId: string, signal?: AbortSignal): Promise<Be1Snapshot> {
    const [family, connections, consents] = await Promise.all([
      be1Api.family(parent, familyId, signal),
      request<{ items: Be1Connection[] }>(parent, "/finance-connections/me", undefined, signal),
      request<{ items: Be1Consent[] }>(parent, `${familyPath(familyId)}/finance-consents/me`, undefined, signal),
    ]);
    return { family, connections: connections.items, consents: consents.items };
  },
  saveConsent: (parent: Parent, familyId: string, consentType: ConsentType, scope: object) =>
    request<Be1Consent>(parent, `${familyPath(familyId)}/finance-consents`, {
      consentType, policyVersion: consentVersions[consentType], scope,
    }),
  revokeConsent: (parent: Parent, familyId: string, consentId: string) =>
    request<Be1Consent>(parent, `${familyPath(familyId)}/finance-consents/${encodeURIComponent(consentId)}/revoke`, {}),
};
