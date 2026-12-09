import { devAuthCookieName } from "./dev-auth-cookies";

export const authEnabled = import.meta.env.VITE_AUTH_ENABLED === "true";

export type Account = {
  guardianId: string;
  displayName: string;
  families: { familyId: string; role: "OWNER" | "INVITED_GUARDIAN"; membershipStatus: "ACTIVE" | "LEFT" }[];
};

export class AuthError extends Error {
  readonly status: number;

  constructor(status: number, message: string) {
    super(message);
    this.status = status;
  }
}

let accessToken: string | undefined;
let activeGuardianId: string | undefined;
let refreshInFlight: Promise<void> | undefined;
let sessionVersion = 0;
let signingOut = false;
const expiredListeners = new Set<() => void>();

export function onSessionExpired(listener: () => void) {
  expiredListeners.add(listener);
  return () => { expiredListeners.delete(listener); };
}

function endSession() {
  accessToken = undefined;
  activeGuardianId = undefined;
  sessionVersion++;
  expiredListeners.forEach((listener) => listener());
}

async function authData<T>(response: Response): Promise<T> {
  const envelope = await response.json().catch(() => null);
  if (!response.ok || !envelope || typeof envelope !== "object" || !("data" in envelope)) {
    throw new AuthError(response.status, envelope?.message ?? "요청을 처리하지 못했어요. 다시 시도해 주세요.");
  }
  return envelope.data as T;
}

async function authPost(path: string, body?: object) {
  const csrf = await fetch("/api/v1/auth/csrf", { cache: "no-store", credentials: "same-origin" });
  if (!csrf.ok) {
    throw new AuthError(csrf.status, "로그인 요청을 준비하지 못했어요. 다시 시도해 주세요.");
  }
  // Vite's proxy scopes cookies by port on every host, including LAN phone access.
  const cookieName = import.meta.env.DEV
    ? devAuthCookieName("XSRF-TOKEN", window.location.port) : "XSRF-TOKEN";
  const cookie = document.cookie.split("; ").find((entry) => entry.startsWith(`${cookieName}=`));
  if (!cookie) throw new AuthError(403, "브라우저에서 쿠키를 허용한 뒤 다시 시도해 주세요.");
  const headers = new Headers({ "X-XSRF-TOKEN": decodeURIComponent(cookie.slice(cookieName.length + 1)) });
  if (body) headers.set("Content-Type", "application/json");
  return fetch(`/api/v1/auth/${path}`, {
    method: "POST", cache: "no-store", credentials: "same-origin", headers,
    body: body ? JSON.stringify(body) : undefined,
  });
}

function refreshAccess() {
  if (refreshInFlight) return refreshInFlight;
  const version = sessionVersion;
  refreshInFlight = (async () => {
    const response = await authPost("refresh");
    if (response.status === 401 && version === sessionVersion) endSession();
    const result = await authData<{ accessToken: string; guardianId: string }>(response);
    if (version === sessionVersion) {
      if (activeGuardianId && activeGuardianId !== result.guardianId) {
        endSession();
        throw new AuthError(401, "로그인한 보호자가 변경됐어요. 다시 로그인해 주세요.");
      }
      accessToken = result.accessToken;
      activeGuardianId = result.guardianId;
    }
  })().finally(() => { refreshInFlight = undefined; });
  return refreshInFlight;
}

export async function accountFetch(path: string, init: RequestInit = {}) {
  if (!authEnabled) return fetch(path, init);
  const version = sessionVersion;
  const token = accessToken;
  if (!token || signingOut) throw new AuthError(401, "다시 로그인해 주세요.");

  function request(bearer: string) {
    const headers = new Headers(init.headers);
    headers.delete("X-Demo-Guardian-Id");
    headers.set("Authorization", `Bearer ${bearer}`);
    return fetch(path, { ...init, headers, credentials: "same-origin" });
  }

  function checkSession() {
    if (version !== sessionVersion || signingOut) throw new DOMException("Session ended", "AbortError");
    init.signal?.throwIfAborted();
  }

  const response = await request(token);
  checkSession();
  if (response.status !== 401) return response;

  if (token === accessToken) await refreshAccess();
  checkSession();
  // Only automatically retry reads. A write can be repeated by the user after checking its status.
  const method = (init.method ?? "GET").toUpperCase();
  if (method !== "GET" && method !== "HEAD") {
    throw new AuthError(401, "로그인을 갱신했어요. 처리 상태를 확인한 뒤 다시 시도해 주세요.");
  }
  if (!accessToken) return response;
  const retry = await request(accessToken);
  checkSession();
  if (retry.status === 401) endSession();
  return retry;
}

export async function readAccount() {
  return authData<Account>(await accountFetch("/api/v1/me", { cache: "no-store" }));
}

export async function restoreAccount() {
  if (!accessToken) await refreshAccess();
  return readAccount();
}

export async function signIn(email: string, password: string) {
  const response = await authPost("login", { email, password });
  if (response.status === 401) throw new AuthError(401, "이메일과 비밀번호를 확인해 주세요.");
  const result = await authData<{ accessToken: string; guardianId: string }>(response);
  sessionVersion++;
  accessToken = result.accessToken;
  activeGuardianId = result.guardianId;
  return readAccount();
}

export async function signOut() {
  signingOut = true;
  try {
    await refreshInFlight?.catch(() => undefined);
    const response = await authPost("logout");
    if (!response.ok) await authData<never>(response);
    endSession();
  } finally {
    signingOut = false;
  }
}

export async function createFamily() {
  return authData<{ familyId: string }>(await accountFetch("/api/v1/families", {
    method: "POST", headers: { "Content-Type": "application/json" }, body: "{}",
  }));
}
