import { useEffect, useMemo, useState, type FormEvent } from "react";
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
      : <DemoBankLaunch onOpen={() => setShowLogin(true)} />;
  }

  const openFamilyService = () => navigate("family-service");

  return <>
    <div className="bank-view-content" hidden={bankView === "menu"}>
    {contentView === "home" ? <DemoBankHome name={account.displayName} animate={animateHome}
      onMenu={() => navigate("menu")} onService={openFamilyService} /> : <div className="auth-session">
    <header className="auth-account-bar">
      <Button variant="text" onClick={() => navigate("menu")}>전체 메뉴</Button>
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
  if (savedPlan && family) return <App serverFamily={family} initialDashboard={savedPlan} />;
  return <main className="app-shell splash-screen family-service-intro">
    <div className="splash-body">
      <h1 className="splash-title">우리 아이<br /><span>WON해</span></h1>
      <p className="splash-lead">엄마 아빠가 함께 준비하는<br />우리 아이의 내일</p>
      <ReceivedFamilyInvitations family={{ guardianId, familyId: family?.familyId ?? "" }} onJoined={onJoined} />
    </div>
    <div className="splash-actions">
      <Button onClick={onStart}>우리 아이 계획 시작하기</Button>
      <Button variant="secondary" onClick={onInvite}>초대 코드로 참여하기</Button>
    </div>
  </main>;
}

function AuthPanel({ title, children, onBack, busy }: {
  title: string;
  children: React.ReactNode;
  onBack?: () => void;
  busy?: boolean;
}) {
  return <main className={onBack ? "auth-page demo-bank-login" : "auth-page"}>
    {onBack && <button type="button" className="demo-bank-icon-button" aria-label="앱 시작으로 돌아가기" disabled={busy} onClick={onBack}>
      <Icon name="back" size={22} />
    </button>}
    {!onBack && <div className="auth-brand"><span className="brand-mark"><Icon name="spark" size={18} /></span>우리 아이 WON해</div>}
    <section className="auth-card" aria-labelledby="auth-title">
      <h1 id="auth-title">{title}</h1>
      {children}
    </section>
  </main>;
}

function LoginForm({ onSuccess, onBack }: { onSuccess: (account: Account) => void; onBack: () => void }) {
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (busy) return;
    setBusy(true);
    setError("");
    try {
      onSuccess(await signIn(email.trim(), password));
    } catch (reason) {
      setError(errorText(reason, "서버에 연결하지 못했어요. 다시 시도해 주세요."));
    } finally {
      setBusy(false);
    }
  }

  return <AuthPanel title="로그인" onBack={onBack} busy={busy}>
    <form className="auth-form" onSubmit={(event) => void submit(event)}>
      <Field label="이메일" name="email" type="email" autoComplete="username"
        placeholder="보호자 이메일" required value={email} onChange={(event) => setEmail(event.target.value)} />
      <Field label="비밀번호" name="password" type="password" autoComplete="current-password"
        placeholder="시연용 비밀번호" required value={password} onChange={(event) => setPassword(event.target.value)} />
      {error && <div role="alert"><Notice warning>{error}</Notice></div>}
      <Button type="submit" disabled={busy}>{busy ? "로그인 중…" : "로그인"}</Button>
    </form>
  </AuthPanel>;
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
