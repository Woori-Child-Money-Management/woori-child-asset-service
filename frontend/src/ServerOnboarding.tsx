import { useEffect, useMemo, useState } from "react";
import { Button, ConsentGroup, ConsentRow, Icon, Notice, SignupField } from "./components";
import { financeApi, FinanceApiError, type DiscoveredInstitution, type InstitutionGroup, type ServerConnection, type GuardianRelationship, type ServerFamily, type ServerFamilyDetail, type ServerIssuedInvitation } from "./be2FinanceApi";
import type { FlowProps } from "./Registration";
import { restoreConsentSelection, saveConsentSelection } from "./server-consents";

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
  window.location.assign(`${window.location.pathname}?${query}${window.location.hash}`);
}

export function ReceivedFamilyInvitations({ family, linkedInvitation, onJoined }: {
  family: ServerFamily;
  linkedInvitation?: { invitationId: string; token: string };
  onJoined?: () => Promise<void>;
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
      if (onJoined) await onJoined();
      else openJoinedFamily(guardianId, joined.familyId);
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
        <section className="invite-response received-invitation" key={invitationId} aria-label="받은 가족 초대">
          <div className="received-invitation-heading">
            <span className="received-invitation-icon" aria-hidden="true"><Icon name="mail" size={22} /></span>
            <div>
              <strong>가족 초대가 도착했어요</strong>
              <p>가족과 함께 아이의 내일을 준비해요.</p>
            </div>
          </div>
          <Button disabled={busy} onClick={() => void accept(invitationId)}>
            <span>{busy ? "초대 확인 중…" : "초대 수락하기"}</span><Icon name="arrow" size={18} />
          </Button>
          <small className="received-invitation-expiry">
            {new Date(expiresAt).toLocaleString("ko-KR", { month: "long", day: "numeric", hour: "numeric", minute: "2-digit" })}까지 수락할 수 있어요
          </small>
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
  const [invitation, setInvitation] = useState<ServerIssuedInvitation & { email: string }>();
  const [copied, setCopied] = useState(false);
  const [busy, setBusy] = useState(false);
  const [retry, setRetry] = useState(0);
  useEffect(() => {
    const controller = new AbortController();
    let timer: ReturnType<typeof setTimeout>;
    async function refresh(initial: boolean) {
      let waitingForPartner = true;
      try {
        const value = await api.family(controller.signal);
        if (controller.signal.aborted) return;
        setDetail(value);
        if (initial) setError("");
        waitingForPartner = !value.members.some((member) => member.guardianId !== family.guardianId);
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
  const relationship = relationshipDraft ?? me?.relationship ?? undefined;
  const waitingInvitation = detail?.pendingInvitation?.status === "PENDING";
  const link = invitation && invitationLink(invitation, family.familyId);
  const canContinue = Boolean(detail && relationship && (partner || invitation || waitingInvitation));

  async function saveRelationshipIfChanged() {
    if (relationship && relationship !== me?.relationship) await api.saveRelationship(relationship);
  }

  async function next() {
    if (!canContinue || busy) return;
    setBusy(true); setError("");
    try {
      await saveRelationshipIfChanged();
      go("connect");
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
      await saveRelationshipIfChanged();
      const issued = await api.invite(email.trim());
      setInvitation({ ...issued, email: email.trim() });
      setRetry((value) => value + 1);
    }
    catch (reason) {
      setError(reason instanceof FinanceApiError && reason.code === "INVITEE_NOT_ELIGIBLE"
        ? "초대받을 보호자의 가입 이메일을 확인해 주세요. 본인 계정이거나 이미 다른 가족에 연결된 계정은 초대할 수 없어요."
        : message(reason));
    }
    finally { setBusy(false); }
  }

  async function copyLink() {
    if (!link) return;
    try {
      await navigator.clipboard.writeText(link);
      setCopied(true);
    } catch {
      setError("링크를 복사하지 못했어요. 다시 시도해 주세요.");
    }
  }

  async function shareLink() {
    if (!link) return;
    if (navigator.share) {
      try { await navigator.share({ title: "우리 아이 첫 WON 가족 초대", url: link }); }
      catch { /* 공유 창을 닫은 경우 */ }
    } else await copyLink();
  }

  return <>
    <h1 className="signup-title">보호자님과 아이의<br /><span>관계를 알려주세요</span></h1>
    {!detail && !error && <p role="status">가족 정보를 불러오고 있어요.</p>}
    {error && <Notice warning>{error}</Notice>}
    {!detail && error && <Button variant="secondary" onClick={() => setRetry(retry + 1)}>다시 조회하기</Button>}
    {detail && <div className="relation-pills" role="radiogroup" aria-label="아이와의 관계">
      {(["MOTHER", "FATHER"] as const).map((option) => (
        <button key={option} type="button" role="radio" aria-checked={relationship === option}
          className={relationship === option ? "active" : ""} disabled={busy}
          onClick={() => setRelationshipDraft(option)}>
          {option === "MOTHER" ? "엄마" : "아빠"}
        </button>
      ))}
    </div>}
    {detail && relationship && <section className="family-invite" aria-label="가족 초대">
      <div className="family-invite-head">
        <strong>{partner ? "함께 볼 가족이 연결됐어요" : "함께 볼 가족을 초대해 주세요"}</strong>
        {!partner && me && <p>초대하는 보호자 · {me.displayName}</p>}
        <p>{partner ? `${partner.displayName}님과 같은 계획을 함께 볼 수 있어요.`
          : invitation || waitingInvitation ? "링크를 보내면 가족이 수락할 때 알려드릴게요."
            : "가족이 초대를 수락해야 같은 계획을 함께 볼 수 있어요."}</p>
      </div>
      {!partner && invitation && <div className="family-invite-card" role="status">
        <div className="family-invite-card-title">
          <strong>초대 링크가 만들어졌어요</strong>
          <small>만료 {new Date(invitation.expiresAt).toLocaleString("ko-KR", { month: "numeric", day: "numeric", hour: "numeric", minute: "2-digit" })}</small>
        </div>
        <p>{invitation.email} 에게 보낼 링크예요</p>
        <div className="family-invite-actions">
          <button type="button" onClick={() => void copyLink()}>{copied ? "복사했어요" : "링크 복사"}</button>
          <button type="button" onClick={() => void shareLink()}>공유하기</button>
        </div>
      </div>}
      {!partner && !invitation && <>
        {waitingInvitation && <p className="family-invite-waiting" role="status">초대 수락을 기다리고 있어요.</p>}
        <SignupField label="가족의 우리WON 가입 이메일" value={email} type="email" placeholder="example@woori.com"
          onChange={(event) => setEmail(event.target.value)} />
        <button type="button" className="family-invite-create" disabled={busy || !email.trim()} onClick={() => void invite()}>
          {busy ? "초대 링크 만드는 중…" : waitingInvitation ? "초대 링크 다시 만들기" : "초대 링크 만들기"}
        </button>
      </>}
    </section>}
    {footer(busy ? "저장 중…" : "다음", () => void next(), !canContinue || busy)}
  </>;
}

function institutionChoiceId(group: string, institution: InstitutionGroup["institutions"][number]) {
  return institution.institutionCode ?? JSON.stringify([group, institution.institutionName]);
}

const groupLabel = (label: string) => label === "온라인투자연계금융·대부" ? "P2P·대부" : label;
// 기관 목록은 서버가 모든 분야를 내려주지만, 실제로 연결되는 건 은행·카드뿐이라 두 분야만 보여줘요.
const CONNECTABLE_GROUPS = ["은행", "카드"];
const maskedAsset = (asset: string) => {
  const digits = asset.replace(/\D/g, "");
  return digits.length >= 4 ? `•••• ${digits.slice(-4)}` : asset;
};

type ConsentDetail = { title: string; rows: [string, string][] };

function ConsentItem({ detail, onDetail, ...row }: Parameters<typeof ConsentRow>[0] & {
  detail: ConsentDetail; onDetail: (detail: ConsentDetail) => void;
}) {
  return <div className="consent-item">
    <ConsentRow {...row} />
    <button type="button" className="consent-more" onClick={() => onDetail(detail)}>자세히 보기 ›</button>
  </div>;
}

function ConsentSheet({ detail, onClose }: { detail: ConsentDetail; onClose: () => void }) {
  return <div className="modal-backdrop consent-sheet-backdrop" onClick={onClose}>
    <section className="consent-sheet" role="dialog" aria-modal="true" aria-label={detail.title}
      onClick={(event) => event.stopPropagation()}>
      <span className="consent-sheet-handle" aria-hidden="true" />
      <strong>{detail.title}</strong>
      <dl>{detail.rows.map(([term, value]) => <div key={term}><dt>{term}</dt><dd>{value}</dd></div>)}</dl>
      <Button onClick={onClose}>확인</Button>
    </section>
  </div>;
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
  const [restoredConnection, setRestoredConnection] = useState(false);
  const [restoredSources, setRestoredSources] = useState<ServerConnection[]>([]);
  const [discovered, setDiscovered] = useState<DiscoveredInstitution[] | null>(null);
  const [partnerId, setPartnerId] = useState<string>();
  const [partnerName, setPartnerName] = useState("");
  const [canShareDetailsWithOwner, setCanShareDetailsWithOwner] = useState(false);
  const [selected, setSelected] = useState({ collection: false, analysis: false, share: false });
  const [level, setLevel] = useState<"SUMMARY" | "DETAIL">("SUMMARY");
  const [openGroups, setOpenGroups] = useState<string[]>([]);
  const [sheet, setSheet] = useState<ConsentDetail>();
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
        const restored = restoreConsentSelection(saved.items, available.items, partner);
        setSelectedIds(catalog.flatMap(({ label, institutions }) => institutions
          .filter((institution) => restored.sources.some((source) =>
            source.institutionCode === institution.institutionCode && source.sector === institution.sector))
          .map((institution) => institutionChoiceId(label, institution))));
        setRestoredConnection(restored.ready);
        setRestoredSources(restored.sources);
        setReviewingConsent(false); setConsentSaved(false); setDiscovered(null);
        setInstitutionGroups(catalog.filter(({ label }) => CONNECTABLE_GROUPS.includes(label))); setConnections(available.items); setPartnerId(partner);
        setPartnerName(otherGuardian?.displayName ?? "");
        setSelected(restored.selected);
        setCanShareDetailsWithOwner(invitedByOwner);
        setLevel(restored.level);
        setLoaded(true); setError("");
      }).catch((reason: unknown) => { if (!controller.signal.aborted) setError(message(reason)); });
    return () => controller.abort();
  }, [api, family.guardianId, retry]);

  function reviewConsent() {
    if (!selectedSources.length) {
      setError("고른 기관에서 불러올 계좌·카드가 없어요. 다른 기관을 골라 주세요.");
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
        await saveConsentSelection(api, selected, [...defaultSources, ...selectedSources], partnerId, level);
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

  if (loaded && restoredConnection) {
    return <>
      <h1 className="signup-title">이미 연결한 금융정보로<br /><span>이어서 진행해요</span></h1>
      <p className="signup-lead">은행·카드 연결과 분석 동의가 유효해요. 다시 동의하지 않아도 돼요.</p>
      <section className="analysis-card" aria-label="기존 연결 기관">
        <strong>연결한 금융기관</strong>
        <ul>{restoredSources.map((source) => <li key={source.connectionId}>{source.institutionName}</li>)}</ul>
        <Button variant="text" onClick={() => setRestoredConnection(false)}>연결 기관·동의 변경</Button>
      </section>
      {footer("다음 · 가구 재무 분석", () => go("household-analysis"))}
    </>;
  }

  if (loaded && !reviewingConsent) {
    const allSelected = choices.length > 0 && selectedIds.length === choices.length;
    return <>
      <h1 className="signup-title">연결할 기관을<br /><span>골라 주세요</span></h1>
      <p className="signup-lead" id="institution-picker-note">고른 기관의 계좌·카드만 불러와요.</p>
      {error && <Notice warning>{error}</Notice>}
      <section className="institution-picker" aria-describedby="institution-picker-note">
        <button type="button" role="checkbox" aria-checked={allSelected} className="institution-picker-all"
          disabled={busy || !choices.length} onClick={() => setGroup(choices.map(({ id }) => id), !allSelected)}>
          <span className={`institution-box ${allSelected ? "is-checked" : ""}`} aria-hidden="true">
            {allSelected && <Icon name="check" size={14} />}
          </span>
          전체 선택
        </button>
        {institutionGroups.map(({ label, institutions }) => {
          const count = institutions.filter((institution) =>
            selectedIds.includes(institutionChoiceId(label, institution))).length;
          const open = openGroups.includes(label);
          return <div key={label} className="institution-group">
            <button type="button" className="institution-group-head" aria-expanded={open}
              onClick={() => setOpenGroups((current) => open ? current.filter((item) => item !== label) : [...current, label])}>
              <strong>{groupLabel(label)}</strong>
              {count > 0 ? <small>{count}곳 선택</small> : <span>{institutions.length}곳</span>}
              <span className={`institution-chevron ${open ? "is-open" : ""}`} aria-hidden="true" />
            </button>
            {open && <div className="institution-grid">
              {institutions.map((institution) => {
                const id = institutionChoiceId(label, institution);
                const checked = selectedIds.includes(id);
                return <button key={id} type="button" role="checkbox" aria-checked={checked} disabled={busy}
                  className={checked ? "is-checked" : ""} onClick={() => setGroup([id], !checked)}>
                  {institution.institutionName}
                </button>;
              })}
            </div>}
          </div>;
        })}
      </section>
      {footer(selectedIds.length ? `${selectedIds.length}곳 선택 · 다음` : "기관을 골라 주세요", reviewConsent, !selectedIds.length)}
    </>;
  }

  if (consentSaved) {
    const assetCount = (discovered ?? []).reduce((sum, { assets }) => sum + assets.length, 0) + defaultSources.length;
    return <>
      {discovered ? <>
        <h1 className="signup-title">계좌·카드 {assetCount}개를<br /><span>찾았어요</span></h1>
        <p className="signup-lead">이 내역으로 우리 가족의 소득과 지출을 분석해요.</p>
      </> : <h1 className="signup-title">계좌·카드를<br /><span>찾고 있어요</span></h1>}
      {busy && <p role="status">동의한 기관의 계좌·카드를 불러오고 있어요.</p>}
      {error && <Notice warning>{error}</Notice>}
      {discovered && <>
        <ul className="asset-list" aria-label="연결한 계좌·카드">
          {discovered.flatMap(({ institution, assets }) => {
            const kind = institution.sector === "BANK" ? "계좌" : "카드";
            return assets.length ? assets.map((asset, index) => (
              <li key={`${institution.institutionCode}-${index}`}>
                <span className="asset-avatar" aria-hidden="true">{institution.institutionName.slice(0, 1)}</span>
                <strong>{institution.institutionName}</strong>
                <span>{kind} {maskedAsset(asset)}</span>
              </li>
            )) : [<li key={institution.institutionCode} className="is-empty">
              <span className="asset-avatar" aria-hidden="true">{institution.institutionName.slice(0, 1)}</span>
              <strong>{institution.institutionName}</strong>
              <span>연결된 상품 없음</span>
            </li>];
          })}
          {defaultSources.map((source) => <li key={source.connectionId}>
            <span className="asset-avatar" aria-hidden="true">{source.institutionName.slice(0, 1)}</span>
            <strong>{source.institutionName}</strong>
            <span>{source.sector === "BANK" ? "계좌" : "카드"} · 본인 주거래</span>
          </li>)}
        </ul>
        {defaultSources.length > 0 && <p className="signup-note">본인 우리은행 계좌는 따로 고르지 않아도 함께 분석해요.</p>}
      </>}
      {discovered
        ? footer("다음 · 가구 재무 분석", () => go("household-analysis"))
        : footer(busy ? "조회 중…" : "다시 조회하기", () => void saveAndDiscover(), busy)}
    </>;
  }

  const institutionNames = selectedChoices.map(({ institutionName }) => institutionName).join(" · ");
  const ownerName = partnerName || "모임장";
  const details: Record<"collection" | "analysis" | "share" | "detail", ConsentDetail> = {
    collection: { title: "내 은행·카드 정보 연결", rows: [
      ["보내는 곳", institutionNames], ["받는 곳", "우리 아이 첫 WON"],
      ["목적", "가구 재무 분석에 필요한 내 금융정보를 불러와요."],
      ["불러오는 정보", "고른 기관의 계좌 거래내역과 카드 청구내역"],
      ["동의하지 않으면", "금융정보를 연결할 수 없어요."]] },
    analysis: { title: "내 금융정보를 가구 재무 분석에 이용", rows: [
      ["이용하는 곳", "우리 아이 첫 WON"],
      ["목적", "거래를 소득과 고정지출 등으로 나눠 매달 자녀를 위해 쓸 수 있는 금액을 계산해요."],
      ["이용하는 정보", "연결한 계좌 거래내역과 카드 청구내역"],
      ["동의하지 않으면", "가구 재무 분석을 할 수 없어요."]] },
    share: { title: `${partnerName}님에게 분석 요약 공유`, rows: [
      ["받는 사람", `${partnerName}님`], ["보여주는 정보", "월평균 소득 · 고정지출 · 월 가용금액"],
      ["보이지 않는 정보", "계좌번호 · 거래내역"],
      ["동의하지 않으면", "선택 항목이라 동의하지 않아도 다음으로 넘어갈 수 있어요."]] },
    detail: { title: `${ownerName}님(모임장)에게 거래 상세도 공유`, rows: [
      ["받는 사람", `${ownerName}님(모임장)`],
      ["보여주는 정보", "거래 날짜·금액, 은행 거래 적요, 카드 가맹점명"],
      ["목적", "모임장이 가구 분석에 쓰인 거래를 보고 반영 여부를 정해요."],
      ["함께 동의돼요", "분석 요약 공유도 같이 체크돼요."],
      ["동의하지 않으면", "선택 항목이라 동의하지 않아도 다음으로 넘어갈 수 있어요."]] },
  };
  const allChecked = selected.collection && selected.analysis && (!partnerId || selected.share)
    && (!canShareDetailsWithOwner || level === "DETAIL");

  return <>
    <h1 className="signup-title"><span>마이데이터 동의</span>와<br />
      <span>공유 범위<span className="title-ink">를</span></span><br />확인해 주세요</h1>
    {!loaded && !error && <p role="status">연결·동의 상태를 불러오고 있어요.</p>}
    {error && <Notice warning>{error}</Notice>}
    {!loaded && error && <Button variant="secondary" onClick={() => setRetry(retry + 1)}>다시 조회하기</Button>}
    {reviewingConsent && <>
      <section className="consent-institutions" aria-label="연결할 기관">
        <div>
          <strong>연결할 기관 {selectedChoices.length}곳</strong>
          <button type="button" disabled={busy} onClick={() => { setReviewingConsent(false); setError(""); }}>선택 변경</button>
        </div>
        <ul className="institution-chips">{selectedChoices.map(({ id, institutionName }) => <li key={id}>{institutionName}</li>)}</ul>
        {defaultSources.length > 0 && <p>본인 우리은행 계좌도 함께 분석해요.</p>}
      </section>
      <ConsentGroup>
        <ConsentRow all title="전체 동의" checked={allChecked} disabled={busy}
          onChange={(checked) => {
            setSelected({ collection: checked, analysis: checked, share: checked && Boolean(partnerId) });
            setLevel(checked && canShareDetailsWithOwner ? "DETAIL" : "SUMMARY");
          }} />
        <ConsentItem title="[필수] 내 은행·카드 정보 연결" checked={selected.collection} disabled={busy}
          description="내가 선택한 계좌의 거래내역과 카드 청구내역을 불러와요."
          detail={details.collection} onDetail={setSheet}
          onChange={(collection) => setSelected({ ...selected, collection })} />
        <ConsentItem title="[필수] 내 금융정보를 가구 재무 분석에 이용" checked={selected.analysis} disabled={busy}
          description="거래를 소득과 고정지출 등으로 분류하고, 매달 자녀를 위해 쓸 수 있는 금액을 계산해요."
          detail={details.analysis} onDetail={setSheet}
          onChange={(analysis) => setSelected({ ...selected, analysis })} />
        {partnerId && <ConsentItem title={`[선택] ${partnerName}님에게 분석 요약 공유`} checked={selected.share}
          disabled={busy} description="월평균 소득·고정지출·월 가용금액을 보여줘요."
          detail={details.share} onDetail={setSheet}
          onChange={(share) => {
            setSelected({ ...selected, share });
            if (!share) setLevel("SUMMARY");
          }} />}
        {partnerId && canShareDetailsWithOwner && <ConsentItem title={`[선택] ${ownerName}님(모임장)에게 거래 상세도 공유`}
          checked={selected.share && level === "DETAIL"} disabled={busy}
          description="거래 날짜·금액, 은행 거래 적요, 카드 가맹점명을 보여줘요."
          detail={details.detail} onDetail={setSheet}
          onChange={(checked) => {
            setLevel(checked ? "DETAIL" : "SUMMARY");
            if (checked) setSelected({ ...selected, share: true });
          }} />}
      </ConsentGroup>
    </>}
    {sheet && <ConsentSheet detail={sheet} onClose={() => setSheet(undefined)} />}
    {footer(busy ? "동의 저장 중…" : "다음", () => void saveAndDiscover(),
      busy || !reviewingConsent || !selected.collection || !selected.analysis)}
  </>;
}
