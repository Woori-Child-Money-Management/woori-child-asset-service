import { useEffect, useMemo, useRef, useState, type FormEvent, type KeyboardEvent } from "react";
import App from "./App";
import { AuthError, createFamily, onSessionExpired, readAccount, restoreAccount, signIn, signOut, type Account } from "./authApi";
import { DemoBankHome, DemoBankLaunch, DemoBankMenu, readBankView, type BankView } from "./DemoBanking";
import { financeApi, type DashboardSummary, type ServerFamily } from "./be2FinanceApi";
import { loadSavedFamilyPlan } from "./saved-family-plan";
import { Button, Field, Icon, Notice } from "./components";
import { ReceivedFamilyInvitations } from "./ServerOnboarding";
import "./login.css";

function errorText(error: unknown, fallback: string) {
  return error instanceof AuthError ? error.message : fallback;
}

export default function AuthenticatedApp() {
  const [bankView, setBankView] = useState(readBankView);
  const [contentView, setContentView] = useState<Exclude<BankView, "menu">>(() => {
    const view = readBankView();
    return view === "menu" ? "home" : view;
  });
  const [animateHome, setAnimateHome] = useState(false);
  const [showLogin, setShowLogin] = useState(false);
  const [account, setAccount] = useState<Account>();
  const [restoreAttempt, setRestoreAttempt] = useState(0);
  const [loading, setLoading] = useState(true);
  const [restoreError, setRestoreError] = useState("");
  const [logoutError, setLogoutError] = useState("");
  const [ending, setEnding] = useState(false);

  useEffect(() => {
    function syncBankView() {
      const view = readBankView();
      setBankView(view);
      if (view !== "menu") setContentView(view);
      if (view !== "home") setAnimateHome(false);
      window.scrollTo(0, 0);
    }
    window.addEventListener("hashchange", syncBankView);
    return () => window.removeEventListener("hashchange", syncBankView);
  }, []);

  useEffect(() => onSessionExpired(() => {
    setAccount(undefined);
    setLogoutError("");
  }), []);

  useEffect(() => {
    let current = true;
    void restoreAccount()
      .then((value) => { if (current) setAccount(value); })
      .catch((reason: unknown) => {
        if (current && (!(reason instanceof AuthError) || reason.status !== 401)) {
          setRestoreError(errorText(reason, "서버에 연결하지 못했어요. 다시 시도해 주세요."));
        }
      })
      .finally(() => { if (current) setLoading(false); });
    return () => { current = false; };
  }, [restoreAttempt]);

  const guardianId = account?.guardianId;
  const familyId = account?.families.find((family) => family.membershipStatus === "ACTIVE")?.familyId;
  const family = useMemo(() => guardianId && familyId ? { guardianId, familyId } : undefined, [guardianId, familyId]);

  function navigate(view: BankView) {
    setBankView(view);
    if (view !== "menu") setContentView(view);
    if (view !== "home") setAnimateHome(false);
    window.location.hash = view;
    window.scrollTo(0, 0);
  }

  async function logout() {
    setEnding(true);
    setLogoutError("");
    try {
      await signOut();
      setShowLogin(true);
      navigate("home");
      setAccount(undefined);
    } catch (error) {
      setLogoutError(errorText(error, "로그아웃하지 못했어요. 다시 시도해 주세요."));
    } finally {
      setEnding(false);
    }
  }

  if (loading || restoreError) {
    return <AuthPanel title="로그인 확인">
      {loading ? <p role="status">로그인 상태를 확인하고 있어요.</p> : <>
        <Notice warning>{restoreError}</Notice>
        <Button onClick={() => {
          setRestoreError("");
          setLoading(true);
          setRestoreAttempt((attempt) => attempt + 1);
        }}>다시 시도하기</Button>
      </>}
    </AuthPanel>;
  }
  if (!account) {
    return showLogin
      ? <LoginForm onBack={() => setShowLogin(false)} onSuccess={(value) => {
        navigate("home");
        setAnimateHome(true);
        setAccount(value);
      }} />
      : <DemoBankLaunch onLogin={() => setShowLogin(true)} />;
  }

  const openFamilyService = () => navigate("family-service");

  return <>
    <div className="bank-view-content" hidden={bankView === "menu"}>
    {contentView === "home" ? <DemoBankHome name={account.displayName} animate={animateHome}
      onMenu={() => navigate("menu")} onService={openFamilyService} /> : <div className="auth-session">
    <header className="auth-account-bar won-service-bar">
      <button type="button" className="won-service-menu" aria-label="전체 메뉴" onClick={() => navigate("menu")}>
        <Icon name="menu" />
      </button>
      <strong className="won-service-name">우리 아이 첫 WON</strong>
      <Button variant="text" disabled={ending} onClick={() => void logout()}>
        {ending ? "로그아웃 중…" : "로그아웃"}
      </Button>
    </header>
    {logoutError && <div className="auth-account-error"><Notice warning>{logoutError}</Notice></div>}
    {contentView === "family-service" && <FamilyServiceEntry
      key={`${account.guardianId}:${familyId ?? "none"}`} guardianId={account.guardianId} family={family}
      onStart={() => navigate("family-plan")} onInvite={() => navigate("family-invitation")}
      onJoined={async () => {
        setAccount(await readAccount());
        navigate("family-plan");
      }} />}
    {contentView === "family-plan" && (family
      ? <App key={`${family.guardianId}:${family.familyId}`} serverFamily={family} startAtRegistration />
      : <NoFamily key={account.guardianId} account={account} onAccount={setAccount} />)}
    {contentView === "family-invitation" && <NoFamily key={`${account.guardianId}:invitation`}
      account={account} invitationOnly onAccount={(value) => {
        setAccount(value);
        navigate("family-plan");
      }} />}
    </div>}
    </div>
    {bankView === "menu" && <DemoBankMenu name={account.displayName} ending={ending} error={logoutError}
      onBack={() => navigate(contentView)} onService={openFamilyService} onLogout={() => void logout()} />}
  </>;
}

function FamilyServiceEntry({ guardianId, family, onStart, onInvite, onJoined }: {
  guardianId: string;
  family?: ServerFamily;
  onStart: () => void;
  onInvite: () => void;
  onJoined: () => Promise<void>;
}) {
  const [savedPlan, setSavedPlan] = useState<DashboardSummary | null | undefined>(() => family ? undefined : null);
  const [error, setError] = useState("");
  const [attempt, setAttempt] = useState(0);
  // Every entry starts at the service's own first page; a saved plan opens from there.
  const [showIntro, setShowIntro] = useState(true);
  useEffect(() => {
    if (!family) return;
    const controller = new AbortController();
    void loadSavedFamilyPlan(financeApi(family.guardianId, family.familyId), controller.signal)
      .then((dashboard) => { if (!controller.signal.aborted) setSavedPlan(dashboard); })
      .catch(() => {
        if (!controller.signal.aborted) setError("저장된 계획을 확인하지 못했어요. 다시 확인해 주세요.");
      });
    return () => controller.abort();
  }, [family, attempt]);

  if (error || savedPlan === undefined) {
    return <AuthPanel title="저장된 계획 확인">
      {error ? <>
        <Notice warning>{error}</Notice>
        <Button onClick={() => { setError(""); setAttempt((value) => value + 1); }}>다시 확인하기</Button>
      </> : <p role="status">저장된 계획을 확인하고 있어요.</p>}
    </AuthPanel>;
  }
  if (savedPlan && family && !showIntro) return <App serverFamily={family} initialDashboard={savedPlan} />;
  return <main className="app-shell splash-screen family-service-intro">
    <div className="splash-body">
      <h1 className="splash-title">우리 아이<br /><span>첫 WON</span></h1>
      <p className="splash-lead">엄마 아빠가 함께 준비하는<br />우리 아이의 내일</p>
      <ReceivedFamilyInvitations family={{ guardianId, familyId: family?.familyId ?? "" }} onJoined={onJoined} />
    </div>
    <div className="splash-actions">
      {savedPlan
        ? <Button onClick={() => setShowIntro(false)}>우리 아이 계획 이어보기</Button>
        : <Button onClick={onStart}>우리 아이 계획 시작하기</Button>}
      <Button variant="secondary" onClick={onInvite}>초대 코드로 참여하기</Button>
    </div>
  </main>;
}

function AuthPanel({ title, children }: { title: string; children: React.ReactNode }) {
  return <main className="auth-page">
    <div className="auth-brand"><span className="brand-mark"><Icon name="spark" size={18} /></span>우리 아이 첫 WON</div>
    <section className="auth-card" aria-labelledby="auth-title">
      <h1 id="auth-title">{title}</h1>
      {children}
    </section>
  </main>;
}

const REMEMBERED_EMAIL_KEY = "demo-bank:remembered-email";

function readRememberedEmail() {
  try {
    return window.localStorage.getItem(REMEMBERED_EMAIL_KEY) ?? "";
  } catch {
    return "";
  }
}

function writeRememberedEmail(email: string | null) {
  try {
    if (email) window.localStorage.setItem(REMEMBERED_EMAIL_KEY, email);
    else window.localStorage.removeItem(REMEMBERED_EMAIL_KEY);
  } catch {
    // Storage can be unavailable (private mode); remembering is optional.
  }
}

function LoginForm({ onSuccess, onBack }: { onSuccess: (account: Account) => void; onBack: () => void }) {
  const [remembered] = useState(readRememberedEmail);
  const [email, setEmail] = useState(remembered);
  const [password, setPassword] = useState("");
  const [remember, setRemember] = useState(Boolean(remembered));
  const [showPassword, setShowPassword] = useState(false);
  const [capsLock, setCapsLock] = useState(false);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const emailInput = useRef<HTMLInputElement>(null);
  const passwordInput = useRef<HTMLInputElement>(null);
  const canSubmit = email.trim().length > 0 && password.length > 0;

  useEffect(() => {
    (remembered ? passwordInput : emailInput).current?.focus({ preventScroll: true });
  }, [remembered]);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (busy) return;
    if (!email.trim()) return emailInput.current?.focus();
    if (!password) return passwordInput.current?.focus();
    setBusy(true);
    setError("");
    try {
      const account = await signIn(email.trim(), password);
      writeRememberedEmail(remember ? email.trim() : null);
      onSuccess(account);
    } catch (reason) {
      setError(errorText(reason, "서버에 연결하지 못했어요. 다시 시도해 주세요."));
      setPassword("");
      passwordInput.current?.focus();
    } finally {
      setBusy(false);
    }
  }

  function trackCapsLock(event: KeyboardEvent<HTMLInputElement>) {
    setCapsLock(event.getModifierState?.("CapsLock") ?? false);
  }

  return <main className="auth-page bank-login" aria-labelledby="bank-login-title">
    <header className="bank-login-nav">
      <button type="button" className="bank-login-back" aria-label="앱 시작으로 돌아가기" disabled={busy} onClick={onBack}>
        <svg viewBox="0 0 24 24" width="24" height="24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d="m15 5-7 7 7 7" /></svg>
      </button>
      <h1 id="bank-login-title">로그인</h1>
    </header>

    <form className="bank-login-form" noValidate onSubmit={(event) => void submit(event)}>
      <div className="bank-login-intro">
        <span className="bank-login-badge" aria-hidden="true"><i /><b /></span>
        <h2>이메일 로그인</h2>
        <p>보호자 계정의 이메일과 비밀번호를 입력해 주세요.</p>
      </div>

      <div className="bank-login-fields">
        <label className={`bank-login-field${error ? " has-error" : ""}`}>
          <span>이메일</span>
          <span className="bank-login-input">
            <input ref={emailInput} name="email" type="email" inputMode="email" autoComplete="username"
              autoCapitalize="none" autoCorrect="off" spellCheck={false} enterKeyHint="next"
              placeholder="example@email.com" value={email} disabled={busy} aria-invalid={Boolean(error) || undefined}
              onChange={(event) => { setEmail(event.target.value); setError(""); }}
              onKeyDown={(event) => {
                if (event.key === "Enter" && !event.nativeEvent.isComposing) {
                  event.preventDefault();
                  passwordInput.current?.focus();
                }
              }} />
            {email && !busy && <button type="button" className="bank-login-clear" aria-label="이메일 지우기"
              onClick={() => { setEmail(""); setError(""); emailInput.current?.focus(); }}>
              <ClearIcon />
            </button>}
          </span>
        </label>

        <label className={`bank-login-field${error ? " has-error" : ""}`}>
          <span>비밀번호</span>
          <span className="bank-login-input">
            <input ref={passwordInput} name="password" type={showPassword ? "text" : "password"} autoComplete="current-password"
              autoCapitalize="none" autoCorrect="off" spellCheck={false} enterKeyHint="go"
              placeholder="비밀번호 입력" value={password} disabled={busy} aria-invalid={Boolean(error) || undefined}
              aria-describedby={capsLock ? "bank-login-caps" : undefined}
              onChange={(event) => { setPassword(event.target.value); setError(""); }}
              onKeyDown={trackCapsLock} onKeyUp={trackCapsLock} onBlur={() => setCapsLock(false)} />
            {password && !busy && <button type="button" className="bank-login-clear" aria-label="비밀번호 지우기"
              onClick={() => { setPassword(""); setError(""); passwordInput.current?.focus(); }}>
              <ClearIcon />
            </button>}
            <button type="button" className="bank-login-eye" aria-label={showPassword ? "비밀번호 숨기기" : "비밀번호 보기"}
              aria-pressed={showPassword} disabled={busy} onClick={() => setShowPassword(!showPassword)}>
              <EyeIcon open={showPassword} />
            </button>
          </span>
        </label>
        {capsLock && <p id="bank-login-caps" className="bank-login-caps">Caps Lock이 켜져 있어요.</p>}
      </div>

      <label className="bank-login-remember">
        <input type="checkbox" checked={remember} disabled={busy} onChange={(event) => setRemember(event.target.checked)} />
        <span className="bank-login-check" aria-hidden="true"><svg viewBox="0 0 24 24" width="14" height="14" fill="none" stroke="currentColor" strokeWidth="3" strokeLinecap="round" strokeLinejoin="round"><path d="m5 12 4.5 4.5L19 7" /></svg></span>
        이메일 저장
      </label>

      {error && <p role="alert" className="bank-login-error">
        <svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" aria-hidden="true"><circle cx="12" cy="12" r="9" /><path d="M12 7.5v5.5M12 16.5h.01" /></svg>
        {error}
      </p>}

      <div className="bank-login-actions">
        <p className="bank-login-tip"><Icon name="lock" size={15} />공용 기기에서는 사용 후 꼭 로그아웃해 주세요.</p>
        <button type="submit" className="bank-login-submit" disabled={busy || !canSubmit} aria-busy={busy}>
          {busy ? <><span className="bank-login-spinner" aria-hidden="true" />로그인 중</> : "로그인"}
        </button>
      </div>
    </form>
  </main>;
}

function ClearIcon() {
  return <svg viewBox="0 0 24 24" width="20" height="20" aria-hidden="true">
    <circle cx="12" cy="12" r="9" fill="currentColor" />
    <path d="m9 9 6 6m0-6-6 6" stroke="#fff" strokeWidth="1.8" strokeLinecap="round" />
  </svg>;
}

function EyeIcon({ open }: { open: boolean }) {
  return <svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
    <path d="M2.5 12S6 5.5 12 5.5 21.5 12 21.5 12 18 18.5 12 18.5 2.5 12 2.5 12Z" />
    <circle cx="12" cy="12" r="3" />
    {!open && <path d="M4 20 20 4" />}
  </svg>;
}

function NoFamily({ account, onAccount, invitationOnly = false }: {
  account: Account;
  onAccount: (account: Account) => void;
  invitationOnly?: boolean;
}) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const query = new URLSearchParams(window.location.search);
  const linkedToken = query.get("invite");
  const [token, setToken] = useState(linkedToken ?? "");
  const invitationId = query.get("invitationId");

  async function startFamily() {
    if (busy) return;
    setBusy(true);
    setError("");
    try {
      const latest = await readAccount();
      if (latest.families.some((family) => family.membershipStatus === "ACTIVE")) {
        onAccount(latest);
        return;
      }
      await createFamily();
      onAccount(await readAccount());
    } catch (reason) {
      setError(errorText(reason, "가족을 만들지 못했어요. 다시 시도해 주세요."));
    } finally {
      setBusy(false);
    }
  }

  async function acceptToken(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (busy || !token.trim()) return;
    setBusy(true);
    setError("");
    try {
      await financeApi(account.guardianId, "").acceptInvitation(token.trim());
      onAccount(await readAccount());
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : "초대를 수락하지 못했어요.");
    } finally {
      setBusy(false);
    }
  }

  const linkedInvitation = linkedToken && invitationId ? { token: linkedToken, invitationId } : undefined;
  return <AuthPanel title={invitationOnly ? "초대 코드로 참여하기" : "가족 연결"}>
    <p className="auth-description">{invitationOnly
      ? "받은 초대를 수락하거나 초대 코드를 입력해 주세요."
      : "아직 연결된 가족이 없어요. 받은 초대를 수락하거나 새 가족을 만들어 주세요."}</p>
    <ReceivedFamilyInvitations family={{ guardianId: account.guardianId, familyId: "" }} linkedInvitation={linkedInvitation}
      onJoined={invitationOnly ? async () => onAccount(await readAccount()) : undefined} />
    {!linkedInvitation && (invitationOnly || linkedToken) && <form className="auth-form" onSubmit={(event) => void acceptToken(event)}>
      {invitationOnly && <Field label="초대 코드" value={token} onChange={(event) => setToken(event.target.value)} required />}
      <Button variant="secondary" type="submit" disabled={busy || !token.trim()}>
        {busy ? "초대 확인 중…" : "가족 초대 수락하기"}
      </Button>
    </form>}
    {error && <div role="alert"><Notice warning>{error}</Notice></div>}
    {!invitationOnly && <Button disabled={busy} onClick={() => void startFamily()}>{busy ? "가족 확인 중…" : "가족 만들기"}</Button>}
  </AuthPanel>;
}
