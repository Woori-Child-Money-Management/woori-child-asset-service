import { useEffect, useMemo, useState } from "react";
import { Button, ConsentGroup, ConsentRow, Notice, SignupField } from "./components";
import { financeApi, type DiscoveredInstitution, type InstitutionGroup, type ServerConnection, type GuardianRelationship, type ServerFamily, type ServerFamilyDetail, type ServerIssuedInvitation } from "./be2FinanceApi";
import type { FlowProps } from "./Registration";
import { saveConsentSelection } from "./server-consents";

type Props = FlowProps & { family: ServerFamily; joinInvitation?: boolean };
type Api = ReturnType<typeof financeApi>;
const message = (error: unknown) => error instanceof Error ? error.message : "서버 정보를 확인할 수 없어요.";

function invitationLink(invitation: ServerIssuedInvitation, familyId: string) {
  const query = new URLSearchParams({
    be2: "live", invite: invitation.inviteToken, invitationId: invitation.invitationId, family: familyId,
  });
  if (invitation.demoInviteeGuardianId) query.set("guardian", invitation.demoInviteeGuardianId);
  return `${window.location.origin}${window.location.pathname}?${query}`;
}

function openJoinedFamily(guardianId: string, familyId: string) {
  const query = new URLSearchParams({ be2: "live", guardian: guardianId, family: familyId, joined: "1" });
  window.location.assign(`${window.location.pathname}?${query}`);
}

export function ReceivedFamilyInvitations({ family, linkedInvitation }: {
  family: ServerFamily;
  linkedInvitation?: { invitationId: string; token: string };
}) {
  const { guardianId, familyId } = family;
  const api = useMemo(() => financeApi(guardianId, familyId), [guardianId, familyId]);
  const [invitations, setInvitations] = useState<Awaited<ReturnType<Api["receivedInvitations"]>>>();
  const visibleInvitations = invitations?.filter(({ invitationId }) =>
    !linkedInvitation || invitationId === linkedInvitation.invitationId) ?? [];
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
      const joined = linkedInvitation ? await api.acceptInvitation(linkedInvitation.token)
        : await api.acceptReceivedInvitation(invitationId);
      openJoinedFamily(guardianId, joined.familyId);
    } catch (reason) {
      setError(message(reason));
      setBusy(false);
    }
  }

  return <>
    <div aria-live="polite" style={{ display: "contents" }}>
      {linkedInvitation && invitations === undefined && <p role="status">초대를 확인하고 있어요.</p>}
      {linkedInvitation && invitations && !visibleInvitations.length && !busy &&
        <Notice warning>수락할 수 있는 초대가 없어요. 모임장에게 새 링크를 요청해 주세요.</Notice>}
      {visibleInvitations.map(({ invitationId, expiresAt }) => (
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
  const [email] = useState(
    import.meta.env.DEV ? (import.meta.env.VITE_BE2_DEMO_INVITEE_EMAIL ?? "") : "",
  );
  const [invitation, setInvitation] = useState<ServerIssuedInvitation>();
  const [shareNotice, setShareNotice] = useState("");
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
      go(s.screen === "start" ? "connect" : "invite");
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

  async function copyInvitationLink() {
    if (!invitation) return;
    const link = invitationLink(invitation, family.familyId);
    try {
      await navigator.clipboard.writeText(link);
      setError("");
      setShareNotice("지금 초대하지 않아도 괜찮아요.");
    } catch {
      setError("링크를 자동으로 복사할 수 없어요. 아래 링크를 길게 눌러 복사해 주세요.");
    }
  }

  function shareInvitationLink() {
    if (!invitation) return;
    setShareNotice("지금 초대하지 않아도 괜찮아요.");
  }

  return <>
    <h1 className="signup-title">{s.screen === "start" ? <>보호자님과 아이의<br /><span>관계를 알려주세요</span></>
      : <>아이의 내일을<br /><span>함께 볼 가족을</span><br />초대해요</>}</h1>
    <p className="signup-lead">{s.screen === "start"
      ? detail && detail.myRole !== "OWNER" ? "아이와의 관계를 선택하면 금융기관 연결을 시작할 수 있어요."
        : "다음 단계에서 배우자를 초대해 함께 준비할 수 있어요."
      : "초대를 수락하면 같은 계획과 알림을 함께 받아요."}</p>
    {!detail && !error && <p role="status">가족 정보를 불러오고 있어요.</p>}
    {error && <Notice warning>{error}</Notice>}
    {!detail && error && <Button variant="secondary" onClick={() => setRetry(retry + 1)}>다시 조회하기</Button>}
    {detail && s.screen === "start" && <>
      <div className={`signup-fields guardian-relationship-fields${relationshipDraft ? " has-selection" : ""}`}>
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
      </div>
      {relationshipDraft && <section className="inline-invite-panel" aria-label="가족 초대">
        <h2>아이의 내일을<br /><span>함께 볼 배우자를 초대해요</span></h2>
        <p>초대를 수락하면 같은 계획과 알림을 함께 받아요.</p>
        <div className="invite-code-card">
          <span className="invite-code-label">가족 초대 링크</span>
          <p className="invite-code-value invite-status-message">{invitation ? "배우자에게 전달할 링크가 준비됐어요" : "배우자에게 보낼 초대 링크를 발급해 주세요"}</p>
          {!invitation && <div className="invite-code-actions">
            <button type="button" disabled={busy || !email.trim()} onClick={() => void invite()}>
              {busy ? "초대 발급 중…" : "초대 링크 발급하기"}
            </button>
          </div>}
          {invitation && <>
            <label className="invite-link">
              <span>초대 링크</span>
              <input readOnly value={invitationLink(invitation, family.familyId)}
                onFocus={(event) => event.currentTarget.select()} />
            </label>
            <div className="invite-code-actions">
              <button type="button" onClick={() => void copyInvitationLink()}>링크 복사</button>
              <button type="button" onClick={shareInvitationLink}>공유하기</button>
            </div>
          </>}
        </div>
      </section>}
    </>}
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
          {!invitation && <div className="invite-code-actions">
            <button type="button" disabled={busy || !email.trim()} onClick={() => void invite()}>
              {busy ? "초대 발급 중…" : "초대 링크 발급하기"}
            </button>
          </div>}
          {invitation && <>
            <label className="invite-link">
              <span>초대 링크</span>
              <input readOnly value={invitationLink(invitation, family.familyId)}
                onFocus={(event) => event.currentTarget.select()} />
            </label>
            <div className="invite-code-actions">
              <button type="button" onClick={() => void copyInvitationLink()}>링크 복사</button>
              <button type="button" onClick={() => void shareInvitationLink()}>공유하기</button>
            </div>
            <p className="signup-note">만료 {new Date(invitation.expiresAt).toLocaleString("ko-KR")}</p>
          </>}
        </>}
      </section>
    </>}
    {s.screen === "invite" && partner && (
      <p className="small muted">
        <a href={`/?be2=live&family=${encodeURIComponent(family.familyId)}&guardian=${encodeURIComponent(partner.guardianId)}`}>
          {partner.displayName} 계정으로 시연하기
        </a>
      </p>
    )}
    {s.screen === "start"
      ? footer(busy ? "저장 중…" : "다음", () => void saveRelationship(), !detail || !relationship || busy)
      : footer("다음 · 마이데이터 연결", () => go("connect"), !detail || busy)}
    {shareNotice && <div className="modal-backdrop" onClick={() => setShareNotice("")}>
      <section className="reset-dialog invite-share-dialog" role="dialog" aria-modal="true"
        aria-label="초대 링크 공유 완료" onClick={(event) => event.stopPropagation()}>
        <button type="button" className="close-button push" aria-label="닫기"
          onClick={() => setShareNotice("")}>×</button>
        <h2>{shareNotice}</h2>
        <p>마이데이터 연결을 먼저 진행하고,<br />초대는 나중에 홈에서 다시 할 수 있어요.</p>
      </section>
    </div>}
  </>;

}

function institutionChoiceId(group: string, institution: InstitutionGroup["institutions"][number]) {
  return institution.institutionCode ?? JSON.stringify([group, institution.institutionName]);
}

function ServerConsents({ family, api, go, footer }: Props & { api: Api }) {
  const [loaded, setLoaded] = useState(false);
  const [connections, setConnections] = useState<ServerConnection[]>([]);
  const [institutionGroups, setInstitutionGroups] = useState<InstitutionGroup[]>([]);
  const [selectedIds, setSelectedIds] = useState<string[]>([]);
  const choices = institutionGroups.flatMap(({ label, institutions }) =>
    institutions.map((institution) => ({ ...institution, id: institutionChoiceId(label, institution) })));
  const selectedChoices = choices.filter(({ id }) => selectedIds.includes(id));
  const selectedSources = connections.filter((connection) => selectedChoices.some((institution) =>
    institution.institutionCode === connection.institutionCode && institution.sector === connection.sector));
  const defaultSources = connections.filter((connection) => connection.defaultForAnalysis);
  const [reviewingConsent, setReviewingConsent] = useState(false);
  const [consentSaved, setConsentSaved] = useState(false);
  const [discovered, setDiscovered] = useState<DiscoveredInstitution[] | null>(null);
  const [partnerId, setPartnerId] = useState<string>();
  const [canShareDetailsWithOwner, setCanShareDetailsWithOwner] = useState(false);
  const [selected, setSelected] = useState({ collection: false, analysis: false, share: false });
  const [level, setLevel] = useState<"SUMMARY" | "DETAIL">("SUMMARY");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [retry, setRetry] = useState(0);
  useEffect(() => {
    const controller = new AbortController();
    Promise.all([api.family(controller.signal), api.consents(controller.signal),
      api.institutions(controller.signal), api.connections(controller.signal)])
      .then(([detail, saved, catalog, available]) => {
        if (controller.signal.aborted) return;
        const otherGuardian = detail.members.find((member) => member.guardianId !== family.guardianId);
        const partner = otherGuardian?.guardianId;
        const invitedByOwner = detail.myRole !== "OWNER" && otherGuardian?.role === "OWNER";
        const active = saved.items.filter((consent) => consent.status === "ACTIVE");
        const sharing = active.find((consent) => consent.consentType === "FAMILY_SHARE"
          && consent.scope.recipientGuardianId === partner);
        const collection = active.find((consent) => consent.consentType === "MYDATA_CONNECTION");
        setSelectedIds(catalog.flatMap(({ label, institutions }) => institutions
          .filter((institution) => collection?.scope.sources?.some((source) =>
            source.institutionCode === institution.institutionCode && source.sector === institution.sector))
          .map((institution) => institutionChoiceId(label, institution))));
        setReviewingConsent(false); setConsentSaved(false); setDiscovered(null);
        setInstitutionGroups(catalog); setConnections(available.items); setPartnerId(partner);
        setSelected({ collection: Boolean(collection),
          analysis: active.some((consent) => consent.consentType === "ANALYSIS"), share: Boolean(sharing) });
        setCanShareDetailsWithOwner(invitedByOwner);
        setLevel(sharing?.scope.level ?? "SUMMARY");
        setLoaded(true); setError("");
      }).catch((reason: unknown) => { if (!controller.signal.aborted) setError(message(reason)); });
    return () => controller.abort();
  }, [api, family.guardianId, retry]);

  function reviewConsent() {
    if (!selectedSources.length) {
      setError("선택한 기관에 연결할 시연 데이터가 없어요. 다른 기관을 선택해 주세요.");
      return;
    }
    setError("");
    setReviewingConsent(true);
  }

  async function saveAndDiscover() {
    if (busy || !selected.collection || !selected.analysis || !selectedSources.length) return;
    setBusy(true); setError("");
    try {
      if (!consentSaved) {
        await saveConsentSelection(api, selected, connections.filter((source) =>
          source.defaultForAnalysis || selectedSources.includes(source)), partnerId, level);
        setConsentSaved(true);
      }
      setDiscovered(await api.discoverAssets(selectedSources.map(({ institutionCode }) => institutionCode)));
    } catch (reason) { setError(message(reason)); }
    finally { setBusy(false); }
  }

  function setGroup(ids: string[], checked: boolean) {
    setError("");
    setSelectedIds((current) => checked
      ? [...new Set([...current, ...ids])]
      : current.filter((id) => !ids.includes(id)));
  }

  if (loaded && !reviewingConsent) {
    return <>
      <section className="institution-picker" aria-labelledby="institution-picker-title">
        <h1 id="institution-picker-title">연결할 기관을 선택해 주세요</h1>
        <p id="institution-picker-note">가져올 기관을 선택해 주세요. 시연 데이터가 있는 기관에서만 자산을 조회해요.</p>
        {error && <Notice warning>{error}</Notice>}
        <div className="institution-picker-list" aria-describedby="institution-picker-note">
          <label className="institution-picker-all">
            <input type="checkbox" disabled={busy || !choices.length}
              checked={choices.length > 0 && selectedIds.length === choices.length}
              onChange={(event) => setGroup(choices.map(({ id }) => id), event.target.checked)} />
            전체 선택
          </label>
          {institutionGroups.map(({ label, institutions }) => {
            const count = institutions.filter((institution) =>
              selectedIds.includes(institutionChoiceId(label, institution))).length;
            return <details key={label} className="institution-picker-group">
              <summary>
                <strong>{label}</strong>
                <span>{institutions.length}곳</span>
                {count > 0 && <small>{count}곳 선택</small>}
              </summary>
              <ul>
                {institutions.map((institution) => {
                  const id = institutionChoiceId(label, institution);
                  return <li key={id}>
                    <label>
                      <input type="checkbox" disabled={busy} checked={selectedIds.includes(id)}
                        onChange={(event) => setGroup([id], event.target.checked)} />
                      {institution.institutionName}
                    </label>
                  </li>;
                })}
              </ul>
            </details>;
          })}
        </div>
      </section>
      {footer("동의 내용 확인", reviewConsent, !selectedIds.length)}
    </>;
  }

  if (consentSaved) {
    return <>
      <h1 className="connect-title">연결한 금융기관</h1>
      {busy && <p role="status">동의한 기관의 보유 계좌·카드를 불러오고 있어요.</p>}
      {error && <Notice warning>{error}</Notice>}
      {discovered && <section className="analysis-card" aria-label="연결한 계좌·카드">
        <strong>보유 계좌·카드</strong>
        <ul>{discovered.map(({ institution, assets }) => (
          <li key={institution.institutionCode}>
            <strong>{institution.institutionName}</strong>
            {assets.length ? <ul>{assets.map((asset, index) => (
              <li key={index}>{institution.sector === "BANK" ? "계좌" : "카드"} {asset}</li>
            ))}</ul> : <p>보유 {institution.sector === "BANK" ? "계좌" : "카드"} 없음</p>}
          </li>
        ))}</ul>
      </section>}
      {discovered
        ? footer("다음 · 가구 재무 분석", () => go("household-analysis"))
        : footer(busy ? "조회 중…" : "다시 조회하기", () => void saveAndDiscover(), busy)}
    </>;
  }

  return <>
    <h1 className="connect-title"><span className="connect-edited-emphasis">마이데이터 동의</span>와<br />
      <span>공유 범위<span className="connect-edited-particle">를</span></span><br />확인해 주세요</h1>
    {!loaded && !error && <p role="status">서버의 연결·동의 상태를 불러오고 있어요.</p>}
    {error && <Notice warning>{error}</Notice>}
    {!loaded && error && <Button variant="secondary" onClick={() => setRetry(retry + 1)}>다시 조회하기</Button>}
    {reviewingConsent && <>
      <section className="analysis-card" aria-label="선택한 금융기관">
        <strong>선택한 금융기관</strong>
        <p>이용중인 금융상품만 자산연결됩니다.</p>
        <ul>{selectedChoices.map(({ id, institutionName }) => <li key={id}>{institutionName}</li>)}</ul>
        {defaultSources.length > 0 && <p>본인 우리은행 계좌도 수집·분석 동의 범위에 포함돼요.</p>}
        <Button variant="text" disabled={busy} onClick={() => { setReviewingConsent(false); setError(""); }}>선택 변경</Button>
      </section>
      <p className="signup-note">선택한 내용은 본인의 동의에만 적용돼요. 시연용 자료를 사용하며 실제 은행에 접속하지 않아요.</p>
      <ConsentGroup>
        <ConsentRow all title={<span className="connect-edited-consent">전체 동의</span>}
          checked={selected.collection && selected.analysis && (!partnerId || selected.share)} disabled={busy}
          onChange={(checked) => {
            setSelected({ collection: checked, analysis: checked, share: checked && Boolean(partnerId) });
            if (!checked && canShareDetailsWithOwner) setLevel("SUMMARY");
          }} />
        <ConsentRow title="[필수] 은행·카드 금융정보 수집" checked={selected.collection} disabled={busy}
          description="동의한 은행 거래와 카드 청구내역을 불러와요."
          onChange={(collection) => setSelected({ ...selected, collection })} />
        <ConsentRow title="[필수] 내 금융정보 분석" checked={selected.analysis} disabled={busy}
          description="수집한 자료로 월 소득·지출과 자녀자금 적립 여력을 계산해요."
          onChange={(analysis) => setSelected({ ...selected, analysis })} />
        <ConsentRow title="[선택] 가족에게 금융정보 공유" checked={selected.share} disabled={busy || !partnerId}
          description={partnerId ? "연결된 보호자에게 선택한 범위로 공유해요." : "가족 초대 수락 후 공유할 수 있어요."}
          onChange={(share) => {
            setSelected({ ...selected, share });
            if (!share && canShareDetailsWithOwner) setLevel("SUMMARY");
          }} />
        {canShareDetailsWithOwner && <ConsentRow title="[선택] 모임장에게 거래 상세 공유"
          checked={selected.share && level === "DETAIL"} disabled={busy}
          description="모임장이 가구 분석에 쓰인 거래의 날짜·금액·적요를 보고 반영 여부를 정할 수 있어요."
          onChange={(checked) => {
            setLevel(checked ? "DETAIL" : "SUMMARY");
            if (checked) setSelected({ ...selected, share: true });
          }} />}
      </ConsentGroup>
      {selected.share && !canShareDetailsWithOwner && <label className="direct-select-label">가족 공유 범위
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
    </>}
    {footer(busy ? "동의 저장 중…" : "동의하고 연결하기", () => void saveAndDiscover(),
      busy || !reviewingConsent || !selected.collection || !selected.analysis)}
  </>;
}
