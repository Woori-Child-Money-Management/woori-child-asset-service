import { useEffect, useMemo, useState } from "react";
import { Button, ConsentGroup, ConsentRow, Icon, Notice, SignupField } from "./components";
import { financeApi, type ServerConnection, type ServerConsent, type GuardianRelationship, type ServerFamily, type ServerFamilyDetail } from "./be2FinanceApi";
import type { FlowProps } from "./Registration";
import { saveConsentSelection } from "./server-consents";

type Props = FlowProps & { family: ServerFamily; joinInvitation?: boolean };
type Api = ReturnType<typeof financeApi>;
const message = (error: unknown) => error instanceof Error ? error.message : "서버 정보를 확인할 수 없어요.";

function openJoinedFamily(guardianId: string, familyId: string) {
  const query = new URLSearchParams({ be2: "live", guardian: guardianId, family: familyId, joined: "1" });
  window.location.assign(`${window.location.pathname}?${query}`);
}

export function ReceivedFamilyInvitations({ family }: { family: ServerFamily }) {
  const { guardianId, familyId } = family;
  const api = useMemo(() => financeApi(guardianId, familyId), [guardianId, familyId]);
  const [invitations, setInvitations] = useState<Awaited<ReturnType<Api["receivedInvitations"]>>>([]);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  useEffect(() => {
    const controller = new AbortController();
    let timer: ReturnType<typeof setTimeout>;
    async function refresh() {
      try {
        const received = await api.receivedInvitations(controller.signal);
        if (!controller.signal.aborted) setInvitations(received);
      } catch {
        // Retry on the next poll when the server is temporarily unavailable.
      } finally {
        if (!controller.signal.aborted) timer = setTimeout(() => void refresh(), 3000);
      }
    }
    void refresh();
    return () => { controller.abort(); clearTimeout(timer); };
  }, [api]);

  async function accept(invitationId: string) {
    setBusy(true);
    setError("");
    try {
      const joined = await api.acceptReceivedInvitation(invitationId);
      openJoinedFamily(guardianId, joined.familyId);
    } catch (reason) {
      setError(message(reason));
      setBusy(false);
    }
  }

  return <>
    <div aria-live="polite" style={{ display: "contents" }}>
      {invitations.map(({ invitationId, expiresAt }) => (
        <section className="invite-response" key={invitationId}>
          <strong>가족 초대가 도착했어요.</strong>
          <p>만료 {new Date(expiresAt).toLocaleString("ko-KR")}</p>
          <Button disabled={busy} onClick={() => void accept(invitationId)}>수락하기</Button>
        </section>
      ))}
    </div>
    {error && <Notice warning>{error}</Notice>}
  </>;
}

export default function ServerOnboarding(props: Props) {
  const api = useMemo(() => financeApi(props.family.guardianId, props.family.familyId),
    [props.family.guardianId, props.family.familyId]);
  if (props.joinInvitation) return <ServerInvitationAccept {...props} api={api} />;
  if (props.s.screen === "connect") return <ServerConsents {...props} api={api} />;
  return <ServerFamilyStep key={props.s.screen} {...props} api={api} />;
}

function ServerInvitationAccept({ api, footer, family }: Props & { api: Api }) {
  const [token, setToken] = useState(() => new URLSearchParams(window.location.search).get("invite") ?? "");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  async function accept() {
    if (!token.trim() || busy) return;
    setBusy(true); setError("");
    try {
      const result = await api.acceptInvitation(token.trim());
      openJoinedFamily(family.guardianId, result.familyId);
    } catch (reason) { setError(message(reason)); setBusy(false); }
  }
  return <>
    <h1 className="signup-title">가족 초대를<br /><span>확인해 주세요</span></h1>
    <p className="signup-lead">초대받은 보호자의 개발용 계정으로 참여해요.</p>
    <section className="invite-response">
      <strong>가족 초대가 도착했어요.</strong>
      <p>수락은 가족 연결에만 해당하며 금융정보 공유 동의는 별도로 받아요.</p>
      <SignupField label="초대 토큰" value={token} onChange={(event) => setToken(event.target.value)} />
    </section>
    {error && <Notice warning>{error}</Notice>}
    {footer(busy ? "초대 확인 중…" : "가족 초대 수락하기", () => void accept(), busy || !token.trim())}
  </>;
}

function ServerFamilyStep({ s, family, api, go, footer }: Props & { api: Api }) {
  const [detail, setDetail] = useState<ServerFamilyDetail>();
  const [error, setError] = useState("");
  const [relationshipDraft, setRelationshipDraft] = useState<GuardianRelationship>();
  const [email, setEmail] = useState("");
  const [invitation, setInvitation] = useState<{ inviteToken: string; expiresAt: string }>();
  const [busy, setBusy] = useState(false);
  const [retry, setRetry] = useState(0);
  useEffect(() => {
    const controller = new AbortController();
    let timer: ReturnType<typeof setTimeout>;
    async function refresh(initial: boolean) {
      let waitingForPartner = s.screen === "invite";
      try {
        const value = await api.family(controller.signal);
        if (controller.signal.aborted) return;
        setDetail(value);
        if (initial) setError("");
        waitingForPartner &&= !value.members.some((member) => member.guardianId !== family.guardianId);
      } catch (reason) {
        if (!controller.signal.aborted && initial) setError(message(reason));
      } finally {
        if (waitingForPartner && !controller.signal.aborted) timer = setTimeout(() => void refresh(false), 3000);
      }
    }
    void refresh(true);
    return () => { controller.abort(); clearTimeout(timer); };
  }, [api, family.guardianId, retry, s.screen]);
  const me = detail?.members.find((member) => member.guardianId === family.guardianId);
  const partner = detail?.members.find((member) => member.guardianId !== family.guardianId);
  const relationship = relationshipDraft ?? me?.relationship;
  async function saveRelationship() {
    if (!detail || !relationship || busy) return;
    setBusy(true);
    setError("");
    try {
      await api.saveRelationship(relationship);
      go("invite");
    } catch (reason) {
      setError(message(reason));
    } finally {
      setBusy(false);
    }
  }

  async function invite() {
    if (busy || !email.trim()) return;
    setBusy(true); setError("");
    try {
      const issued = await api.invite(email.trim());
      setInvitation(issued);
      setRetry((value) => value + 1);
    }
    catch (reason) { setError(message(reason)); }
    finally { setBusy(false); }
  }

  return <>
    <h1 className="signup-title">{s.screen === "start" ? <>먼저 보호자님을<br /><span>알려주세요</span></>
      : <>아이의 내일을<br /><span>함께 볼 가족을</span><br />초대해요</>}</h1>
    <p className="signup-lead">{s.screen === "start"
      ? "다음 단계에서 배우자를 초대해 함께 준비할 수 있어요."
      : "초대를 수락하면 같은 계획과 알림을 함께 받아요."}</p>
    {!detail && !error && <p role="status">가족 정보를 불러오고 있어요.</p>}
    {error && <Notice warning>{error}</Notice>}
    {!detail && error && <Button variant="secondary" onClick={() => setRetry(retry + 1)}>다시 조회하기</Button>}
    {detail && s.screen === "start" && <div className="signup-fields">
      <div className="signup-choice">
        <span className="signup-field-label">아이와의 관계</span>
        <div className="goal-chips" role="radiogroup" aria-label="아이와의 관계">
          {(["MOTHER", "FATHER"] as const).map((option) => (
            <button key={option} type="button" role="radio" aria-checked={relationship === option}
              className={relationship === option ? "active" : ""} disabled={busy}
              onClick={() => setRelationshipDraft(option)}>
              {option === "MOTHER" ? "엄마" : "아빠"}
            </button>
          ))}
        </div>
      </div>
    </div>}
    {s.screen === "invite" && detail && <>
      <section className="invite-code-card" aria-label="배우자 초대 정보">
        <span className="invite-code-label">가족 초대 링크</span>
        <p className="invite-code-value invite-status-message" role="status">{partner
          ? detail.myRole === "OWNER"
            ? "배우자가 초대를 수락했어요. 가족 연결이 완료됐어요."
            : "초대를 수락했어요. 가족에 참여했어요."
          : detail.pendingInvitation?.status === "PENDING"
            ? "초대 수락을 기다리고 있어요" : "아직 초대하지 않았어요"}</p>
        {!partner && <>
          <SignupField label="초대할 보호자의 시연 계정 이메일" value={email} type="email"
            onChange={(event) => setEmail(event.target.value)} placeholder="등록된 시연 계정 이메일" />
          <div className="invite-code-actions">
            <button type="button" disabled={busy || !email.trim()} onClick={() => void invite()}>
              {busy ? "초대 발급 중…" : "초대 링크 발급하기"}
            </button>
          </div>
          {invitation && <>
            <label className="invite-link">
              <span>초대 링크</span>
              <input readOnly value={`${window.location.origin}/?be2=live&invite=${encodeURIComponent(invitation.inviteToken)}`}
                onFocus={(event) => event.currentTarget.select()} />
            </label>
            <p className="signup-note">만료 {new Date(invitation.expiresAt).toLocaleString("ko-KR")}</p>
          </>}
        </>}
      </section>
      {!partner && <button type="button" className="invite-later" onClick={() => go("connect")}>나중에 초대할게요</button>}
    </>}
    {s.screen === "invite" && partner && (
      <p className="small muted">
        <a href={`/?be2=live&family=${encodeURIComponent(family.familyId)}&guardian=${encodeURIComponent(partner.guardianId)}`}>
          {partner.displayName} 계정으로 시연하기
        </a>
      </p>
    )}
    {s.screen === "start" && me?.relationship && <Button variant="text" onClick={() => go("household-analysis")}>저장된 분석부터 이어보기</Button>}
    {s.screen === "start"
      ? footer(busy ? "저장 중…" : "다음", () => void saveRelationship(), !detail || !relationship || busy)
      : footer("다음 · 마이데이터 연결", () => go("connect"), !detail || busy)}
  </>;

}

function ServerConsents({ family, api, go, footer }: Props & { api: Api }) {
  const [loaded, setLoaded] = useState(false);
  const [consents, setConsents] = useState<ServerConsent[]>([]);
  const [sources, setSources] = useState<ServerConnection[]>([]);
  const [partnerId, setPartnerId] = useState<string>();
  const [selected, setSelected] = useState({ collection: false, analysis: false, share: false });
  const [level, setLevel] = useState<"SUMMARY" | "DETAIL">("SUMMARY");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [retry, setRetry] = useState(0);
  useEffect(() => {
    const controller = new AbortController();
    Promise.all([api.family(controller.signal), api.consents(controller.signal), api.connections(controller.signal)])
      .then(([detail, saved, connections]) => {
        if (controller.signal.aborted) return;
        const partner = detail.members.find((member) => member.guardianId !== family.guardianId)?.guardianId;
        const active = saved.items.filter((consent) => consent.status === "ACTIVE");
        const sharing = active.find((consent) => consent.consentType === "FAMILY_SHARE"
          && consent.scope.recipientGuardianId === partner);
        setConsents(saved.items); setSources(connections.items); setPartnerId(partner);
        setSelected({ collection: active.some((c) => c.consentType === "MYDATA_CONNECTION"),
          analysis: active.some((c) => c.consentType === "ANALYSIS"), share: Boolean(sharing) });
        setLevel(sharing?.scope.level ?? "SUMMARY"); setLoaded(true); setError("");
      }).catch((reason: unknown) => { if (!controller.signal.aborted) setError(message(reason)); });
    return () => controller.abort();
  }, [api, family.guardianId, retry]);

  async function save() {
    if (busy || !loaded) return;
    setBusy(true); setError("");
    try {
      setConsents(await saveConsentSelection(api, selected, sources, partnerId, level));
      if (selected.collection && selected.analysis) go("household-analysis");
      else setError("선택한 동의 상태를 저장했어요. 분석하려면 수집과 분석 동의가 필요해요.");
    } catch (reason) { setError(message(reason)); }
    finally { setBusy(false); }
  }

  return <>
    <h1 className="connect-title"><span className="connect-edited-emphasis">마이데이터 동의</span>와<br />
      <span>공유 범위<span className="connect-edited-particle">를</span></span><br />확인해 주세요</h1>
    {!loaded && !error && <p role="status">서버의 연결·동의 상태를 불러오고 있어요.</p>}
    {error && <Notice warning>{error}</Notice>}
    {!loaded && error && <Button variant="secondary" onClick={() => setRetry(retry + 1)}>다시 조회하기</Button>}
    {loaded && <>
      <section className="connect-card preview-hidden">
        <span className="connect-card-icon"><Icon name="wallet" size={20} /></span>
        <span className="connect-card-text"><strong>내 금융정보</strong><small>은행 거래 · 카드 청구내역</small></span>
        <span className={`connect-status ${sources.some((source) => source.status === "CONNECTED") ? "is-on" : ""}`}>
          {sources.some((source) => source.status === "CONNECTED") ? "연결 완료" : "연결 가능"}
        </span>
      </section>
      <ConsentGroup>
        <ConsentRow all title={<span className="connect-edited-consent">전체 동의</span>}
          checked={selected.collection && selected.analysis && (!partnerId || selected.share)} disabled={busy}
          onChange={(checked) => setSelected({ collection: checked, analysis: checked, share: checked && Boolean(partnerId) })} />
        <ConsentRow title="[필수] 은행·카드 금융정보 수집" checked={selected.collection} disabled={busy}
          description="동의한 은행 거래와 카드 청구내역을 불러와요."
          onChange={(collection) => setSelected({ ...selected, collection })} />
        <ConsentRow title="[필수] 내 금융정보 분석" checked={selected.analysis} disabled={busy}
          description="수집한 자료로 월 소득·지출과 자녀자금 적립 여력을 계산해요."
          onChange={(analysis) => setSelected({ ...selected, analysis })} />
        <ConsentRow title="[선택] 가족에게 금융정보 공유" checked={selected.share} disabled={busy || !partnerId}
          description={partnerId ? "연결된 보호자에게 선택한 범위로 공유해요." : "가족 초대 수락 후 공유할 수 있어요."}
          onChange={(share) => setSelected({ ...selected, share })} />
      </ConsentGroup>
      {selected.share && <label className="direct-select-label">가족 공유 범위
        <select value={level} disabled={busy} onChange={(event) => setLevel(event.target.value as "SUMMARY" | "DETAIL")}>
          <option value="SUMMARY">분석 요약만 공유</option><option value="DETAIL">분석 요약과 거래 상세 공유</option>
        </select>
      </label>}
      <section className="connect-scope" aria-label="공유 범위">
        <div><strong>배우자에게 보여요</strong><p>{!selected.share ? "공유 동의 후 표시돼요"
          : level === "DETAIL" ? <>분석 결과 요약<br />거래 상세</> : <>월 적립 여력<br />분석 결과 요약</>}</p></div>
        <div><strong className="is-muted">보이지 않아요</strong><p>{selected.share && level === "DETAIL" ? "동의하지 않은 금융정보"
          : <>계좌 상세<br />거래내역</>}</p></div>
      </section>
      <details className="demo-options"><summary>연결 기관과 동의 확인</summary>
        {sources.map((source) => <p key={source.connectionId}>{source.institutionName || source.institutionCode} · {source.status === "CONNECTED" ? "연결 완료" : "연결 가능"}</p>)}
        {!sources.length && <p>조회 가능한 연결이 없어요.</p>}
        <p>현재 유효 동의 {consents.filter((c) => c.status === "ACTIVE").length}개</p>
        <p>선택한 내용은 본인의 동의에만 적용돼요. 금융자료는 DB에 저장된 시연용 자료이며 실제 은행에 접속하지 않아요.</p>
      </details>
    </>}
    {footer(busy ? "서버에 저장 중…" : "마이데이터 연결하기", () => void save(), busy || !loaded)}
  </>;
}
