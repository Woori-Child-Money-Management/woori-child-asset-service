import { useEffect, useMemo, useState } from "react";
import { Button, Card, ConsentGroup, ConsentRow, Notice, SignupField } from "./components";
import { financeApi, type ServerConnection, type ServerConsent, type ServerFamily, type ServerFamilyDetail } from "./be2FinanceApi";
import type { FlowProps } from "./Registration";
import { saveConsentSelection } from "./server-consents";

type Props = FlowProps & { family: ServerFamily; joinInvitation?: boolean };
type Api = ReturnType<typeof financeApi>;
const message = (error: unknown) => error instanceof Error ? error.message : "서버 정보를 확인할 수 없어요.";

export default function ServerOnboarding(props: Props) {
  const api = useMemo(() => financeApi(props.family.guardianId, props.family.familyId),
    [props.family.guardianId, props.family.familyId]);
  if (props.joinInvitation) return <ServerInvitationAccept {...props} api={api} />;
  if (props.s.screen === "connect") return <ServerConsents {...props} api={api} />;
  return <ServerFamilyStep key={props.s.screen} {...props} api={api} />;
}

function ServerInvitationAccept({ api, footer }: Props & { api: Api }) {
  const [token, setToken] = useState(() => new URLSearchParams(window.location.search).get("invite") ?? "");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  async function accept() {
    if (!token.trim() || busy) return;
    setBusy(true); setError("");
    try {
      const result = await api.acceptInvitation(token.trim());
      const query = new URLSearchParams({ be2: "live", family: result.familyId });
      window.location.assign(`${window.location.pathname}?${query}`);
    } catch (reason) { setError(message(reason)); setBusy(false); }
  }
  return <>
    <h1 className="signup-title">가족 초대를<br /><span>확인해 주세요</span></h1>
    <p className="signup-lead">초대받은 보호자의 개발용 계정으로 참여해요.</p>
    <SignupField label="초대 토큰" value={token} onChange={(event) => setToken(event.target.value)} />
    <Notice>초대 수락과 금융정보 공유 동의는 별개예요. 이미 다른 가족에 속한 계정은 서버에서 참여를 제한해요.</Notice>
    {error && <Notice warning>{error}</Notice>}
    {footer(busy ? "초대 확인 중…" : "가족 초대 수락하기", () => void accept(), busy || !token.trim())}
  </>;
}

function ServerFamilyStep({ s, family, api, go, footer }: Props & { api: Api }) {
  const [detail, setDetail] = useState<ServerFamilyDetail>();
  const [error, setError] = useState("");
  const [email, setEmail] = useState("");
  const [invitation, setInvitation] = useState<{ inviteToken: string; expiresAt: string }>();
  const [busy, setBusy] = useState(false);
  const [retry, setRetry] = useState(0);
  useEffect(() => {
    const controller = new AbortController();
    api.family(controller.signal).then((value) => {
      if (!controller.signal.aborted) { setDetail(value); setError(""); }
    }).catch((reason: unknown) => { if (!controller.signal.aborted) setError(message(reason)); });
    return () => controller.abort();
  }, [api, retry]);
  const me = detail?.members.find((member) => member.guardianId === family.guardianId);
  const partner = detail?.members.find((member) => member.guardianId !== family.guardianId);
  async function invite() {
    if (busy || !email.trim()) return;
    setBusy(true); setError("");
    try { setInvitation(await api.invite(email.trim())); }
    catch (reason) { setError(message(reason)); }
    finally { setBusy(false); }
  }

  return <>
    <h1 className="signup-title">{s.screen === "start" ? <>먼저 보호자님을<br /><span>확인해 주세요</span></>
      : <>아이의 내일을<br /><span>함께 볼 가족이에요</span></>}</h1>
    <p className="signup-lead">개발용 보호자 계정으로 서버에 저장된 가족을 이어서 사용해요.</p>
    {!detail && !error && <p role="status">가족 정보를 불러오고 있어요.</p>}
    {error && <Notice warning>{error}</Notice>}
    {!detail && error && <Button variant="secondary" onClick={() => setRetry(retry + 1)}>다시 조회하기</Button>}
    {detail && <Card className="flow-card">
      <h2>{me?.displayName ?? "보호자"}</h2>
      <p>{detail.myRole === "OWNER" ? "가족 대표 보호자" : "가족 보호자"}</p>
      <p>등록된 보호자 {detail.members.length}명</p>
      {s.screen === "invite" && detail.members.map((member) => <p key={member.guardianId}>
        {member.displayName}{member.guardianId === family.guardianId ? " · 나" : " · 가족 연결 완료"}
      </p>)}
    </Card>}
    {s.screen === "invite" && detail && !partner && <Card className="flow-card">
      <SignupField label="초대할 보호자의 시연 계정 이메일" value={email} type="email"
        onChange={(event) => setEmail(event.target.value)} placeholder="등록된 시연 계정 이메일" />
      <Button variant="secondary" disabled={busy || !email.trim()} onClick={() => void invite()}>
        {busy ? "초대 발급 중…" : "초대 링크 발급하기"}
      </Button>
      {invitation && <>
        <Notice>초대를 발급했어요. 상대 보호자는 본인의 개발용 계정으로 링크를 열어 수락해 주세요.</Notice>
        <SignupField label="초대 링크" readOnly value={`${window.location.origin}/?be2=live&invite=${encodeURIComponent(invitation.inviteToken)}`} />
        <p>만료 {new Date(invitation.expiresAt).toLocaleString("ko-KR")}</p>
      </>}
    </Card>}
    <Notice>로그인·본인인증은 준비 중이에요. 가족·동의·분석·계획은 실제 서버와 DB에서 조회하고 저장해요. 시연 자료만 사용해 주세요.</Notice>
    {s.screen === "start" && detail && <Button variant="text" onClick={() => go("household-analysis")}>저장된 분석부터 이어보기</Button>}
    {footer(s.screen === "start" ? "다음 · 가족 확인" : "다음 · 마이데이터 동의",
      () => go(s.screen === "start" ? "invite" : "connect"), !detail || busy)}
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
    <h1 className="connect-title">마이데이터 동의와<br /><span>공유 범위를 확인해 주세요</span></h1>
    {!loaded && !error && <p role="status">서버의 연결·동의 상태를 불러오고 있어요.</p>}
    {error && <Notice warning>{error}</Notice>}
    {!loaded && error && <Button variant="secondary" onClick={() => setRetry(retry + 1)}>다시 조회하기</Button>}
    {loaded && <>
      <Card className="flow-card"><h2>내 금융정보 연결</h2>
        {sources.map((source) => <p key={source.connectionId}>{source.institutionName || source.institutionCode} · {source.status === "CONNECTED" ? "연결 완료" : "연결 가능"}</p>)}
        {!sources.length && <p>조회 가능한 연결이 없어요.</p>}
      </Card>
      <ConsentGroup>
        <ConsentRow title="[필수] 은행·카드 금융정보 수집" checked={selected.collection} disabled={busy}
          description="독립 금융원천 서버에서 허용된 은행 거래와 카드 청구자료를 조회해요."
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
      <p>현재 서버의 유효 동의 {consents.filter((c) => c.status === "ACTIVE").length}개</p>
      <Notice>선택한 내용은 본인의 동의에만 적용돼요. 금융자료는 시연용이며 실제 은행에 접속하지 않아요.</Notice>
    </>}
    {footer(busy ? "서버에 저장 중…" : "동의 저장하고 분석하기", () => void save(), busy || !loaded)}
  </>;
}
