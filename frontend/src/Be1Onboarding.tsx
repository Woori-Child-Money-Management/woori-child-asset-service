import { useEffect, useRef, useState } from "react";
import { be1ConsentState } from "./be1-state";
import { ConsentGroup, ConsentRow, Notice, Switcher } from "./components";
import { initialState, otherParent, type Screen, type State } from "./model";
import { be1Api, Be1ApiError, type Be1Snapshot, type ShareLevel } from "./services";
import { be2Enabled } from "./be2-api";
import type { FlowProps } from "./Registration";

type Props = FlowProps & {
  connectionReturn: Screen;
  syncBe1: (parent: State["parent"], snapshot: Be1Snapshot) => void;
};

function linkToken() {
  const url = new URL(window.location.href);
  return new URLSearchParams(url.hash.slice(1)).get("invite") ?? url.searchParams.get("invite") ?? "";
}

export default function Be1Onboarding({ s, update, go, footer, fail, notify, connectionReturn, syncBe1 }: Props) {
  const { parent, be1FamilyId: familyId } = s;
  const [loaded, setLoaded] = useState<{ key: string; snapshot: Be1Snapshot }>();
  const [readError, setReadError] = useState("");
  const [busy, setBusy] = useState(false);
  const [refresh, setRefresh] = useState(0);
  const [issuedToken, setIssuedToken] = useState("");
  const [enteredToken, setEnteredToken] = useState(linkToken);
  const [connect, setConnect] = useState(false);
  const [analysis, setAnalysis] = useState(false);
  const [shareLevel, setShareLevel] = useState<ShareLevel>("NONE");
  const mounted = useRef(true);
  const key = `${parent}:${familyId ?? ""}:${refresh}`;
  const snapshot = loaded?.key === key ? loaded.snapshot : undefined;
  const consents = snapshot ? be1ConsentState(parent, snapshot) : undefined;

  useEffect(() => {
    mounted.current = true;
    return () => { mounted.current = false; };
  }, []);

  useEffect(() => {
    if (!familyId) return;
    const abort = new AbortController();
    be1Api.snapshot(parent, familyId, abort.signal).then((next) => {
      if (abort.signal.aborted) return;
      const current = be1ConsentState(parent, next);
      setLoaded({ key, snapshot: next });
      setConnect(!!current.connection);
      setAnalysis(!!current.analysis);
      setShareLevel(current.shareLevel);
      setReadError("");
      syncBe1(parent, next);
    }).catch((error: unknown) => {
      if (!abort.signal.aborted) {
        setReadError(error instanceof Be1ApiError && error.code === "FORBIDDEN" && parent === "B"
          ? "초대 링크를 수락하면 가족의 연결 상태를 볼 수 있어요."
          : errorMessage(error));
      }
    });
    return () => abort.abort();
  }, [familyId, key, parent, syncBe1]);

  async function action(work: () => Promise<void>) {
    if (busy) return;
    setBusy(true);
    fail("");
    try {
      await work();
    } catch (error) {
      if (mounted.current) fail(errorMessage(error));
    } finally {
      if (mounted.current) setBusy(false);
    }
  }

  async function ensureFamily() {
    if (familyId) return familyId;
    const created = await be1Api.createFamily(parent);
    update(familyPatch(created.familyId));
    return created.familyId;
  }

  function familyPatch(id: string): Partial<State> {
    return id === familyId ? { be1FamilyId: id } : {
      be1FamilyId: id,
      family: initialState.family,
      invitation: { ...s.invitation, status: "none" },
    };
  }

  function issueInvite() {
    return action(async () => {
      const id = await ensureFamily();
      if (!mounted.current) return;
      const invitation = await be1Api.invite(parent, id, otherParent(parent));
      if (!mounted.current) return;
      setIssuedToken(invitation.inviteToken);
      setRefresh((value) => value + 1);
      notify("백엔드에서 시연용 가족 초대를 만들었어요.");
    });
  }

  function acceptInvite() {
    return action(async () => {
      const token = enteredToken.trim() || issuedToken;
      if (!token) return;
      const accepted = await be1Api.acceptInvitation(parent, token);
      const patch = familyPatch(accepted.familyId);
      if (!mounted.current) {
        update(patch);
        return;
      }
      const url = new URL(window.location.href);
      if (new URLSearchParams(url.hash.slice(1)).has("invite")) url.hash = "";
      url.searchParams.delete("invite");
      window.history.replaceState(null, "", url);
      setEnteredToken("");
      setIssuedToken("");
      go("connect", patch);
      notify("가족 초대를 수락했어요. 본인의 금융정보 동의를 확인해 주세요.");
    });
  }

  function save() {
    if (!snapshot || !consents || !familyId) return;
    return action(async () => {
      try {
        if (connect) {
          const sources = snapshot.connections.map(({ institutionCode, sector, dataTypes }) => ({ institutionCode, sector, dataTypes }));
          await be1Api.saveConsent(parent, familyId, "MYDATA_CONNECTION", { sources });
        } else if (consents.connection) {
          await be1Api.revokeConsent(parent, familyId, consents.connection.consentId);
        }
        if (analysis) {
          await be1Api.saveConsent(parent, familyId, "ANALYSIS", {});
        } else if (consents.analysis) {
          await be1Api.revokeConsent(parent, familyId, consents.analysis.consentId);
        }
        if (shareLevel !== "NONE" && consents.peer) {
          await be1Api.saveConsent(parent, familyId, "FAMILY_SHARE",
            { level: shareLevel, recipientGuardianId: consents.peer.guardianId });
        } else if (consents.sharing) {
          await be1Api.revokeConsent(parent, familyId, consents.sharing.consentId);
        }
      } catch (error) {
        // Previous calls may already have been applied. Re-read the server state before retry.
        setRefresh((value) => value + 1);
        throw error;
      }
      if (mounted.current) {
        notify("금융정보 동의 상태를 저장했어요.");
        go("family");
      }
    });
  }

  const switcher = (
    <div className="signup-demo">
      <Switcher parent={parent} onChange={(next) => {
        if (!busy) {
          setReadError("");
          update({ parent: next });
        }
      }} />
      <p>로컬 백엔드의 시연용 보호자로 전환해요.</p>
    </div>
  );

  const status = readError
    ? <Notice warning>{readError} <button type="button" onClick={() => {
        setReadError("");
        setRefresh((value) => value + 1);
      }}>다시 확인</button></Notice>
    : familyId && !snapshot ? <p className="signup-lead" role="status">서버에서 가족 정보를 읽고 있어요.</p> : null;

  if (s.screen === "invite") {
    const inviteUrl = new URL(window.location.pathname, window.location.origin);
    if (issuedToken) inviteUrl.hash = new URLSearchParams({ invite: issuedToken }).toString();
    return (
      <>
        <h1 className="signup-title">함께 볼 가족을 <span>초대해요</span></h1>
        <p className="signup-lead">시연용 보호자끼리 가족을 연결해요. 금융정보 동의는 각자 진행해요.</p>
        {switcher}
        {status}
        {snapshot && snapshot.family.members.length > 1 ? (
          <>
            <Notice>가족이 연결됐어요.</Notice>
            {footer("금융정보 연결 상태 확인", () => go("family"))}
          </>
        ) : parent === "A" ? (
          <>
            <section className="invite-code-card" aria-label="배우자 초대 정보">
              <span className="invite-code-label">시연용 보호자 B 초대</span>
              {issuedToken && (
                <label className="invite-link">
                  <span>초대 링크</span>
                  <input aria-label="초대 링크" readOnly value={inviteUrl.toString()}
                    onFocus={(event) => event.currentTarget.select()} />
                </label>
              )}
              {issuedToken && (
                <button type="button" className="family-card-action" onClick={() => void action(async () => {
                  await navigator.clipboard.writeText(inviteUrl.toString());
                  notify("초대 링크를 복사했어요.");
                })} disabled={busy}>링크 복사</button>
              )}
              {snapshot?.family.pendingInvitation?.status === "PENDING" && (
                <button type="button" className="family-card-action" disabled={busy}
                  onClick={() => setRefresh((value) => value + 1)}>초대 상태 다시 확인</button>
              )}
            </section>
            <button type="button" className="invite-later" disabled={busy}
              onClick={() => void action(async () => {
                const id = await ensureFamily();
                if (mounted.current) go("connect", { be1FamilyId: id });
              })}>나중에 초대할게요</button>
            {/* oxlint-disable-next-line react/refs -- footer attaches the callback to a click handler. */}
            {footer(busy ? "요청 중…" : "초대 링크 만들기", () => void issueInvite(), busy)}
          </>
        ) : (
          <>
            <label className="invite-link">
              <span>초대 코드 또는 링크</span>
              <input aria-label="초대 코드 또는 링크" value={enteredToken || issuedToken} onChange={(event) => {
                const value = event.target.value.trim();
                if (!value.startsWith("http")) {
                  setEnteredToken(value);
                  if (!value) setIssuedToken("");
                  return;
                }
                try {
                  const url = new URL(value);
                  setEnteredToken(new URLSearchParams(url.hash.slice(1)).get("invite") ?? "");
                } catch {
                  setEnteredToken(value);
                }
              }} />
            </label>
            {/* oxlint-disable-next-line react/refs -- footer attaches the callback to a click handler. */}
            {footer(busy ? "수락 중…" : "초대 수락", () => void acceptInvite(), busy || !(enteredToken || issuedToken))}
          </>
        )}
      </>
    );
  }

  if (s.screen === "family") {
    const connected = !!consents?.connection && !!snapshot?.connections.some((item) => item.status === "CONNECTED");
    const ready = connected && !!consents?.analysis;
    return (
      <>
        <h1 className="signup-title">우리 가족의 <span>연결 상태예요</span></h1>
        {switcher}
        {status}
        {snapshot && (
          <>
            <section className="family-card">
              <div className="family-card-head"><strong>가족 보호자</strong></div>
              {snapshot.family.members.map((member) => <p className="family-card-line" key={member.guardianId}>{member.displayName}</p>)}
            </section>
            <section className="family-card">
              <div className="family-card-head"><strong>내 금융정보</strong></div>
              <p className="family-card-line">금융 연결 {connected ? "완료" : "확인 필요"} · 분석 {consents?.analysis ? "동의" : "미동의"}</p>
              <button type="button" className="family-card-action" onClick={() => go("connect")}>연결·동의 확인</button>
            </section>
          </>
        )}
        <button type="button" className="invite-later" onClick={() => go("invite")}>가족 초대 확인</button>
        {ready && footer(s.confirmedAnalysis && connectionReturn !== "family" ? "하던 작업으로 돌아가기" : "가구 재무 분석으로",
          () => go(s.confirmedAnalysis && connectionReturn !== "family" ? connectionReturn : "household-analysis"),
          false, be2Enabled() ? "동의한 시연용 금융정보를 분석해요." : "가구 재무 분석 이후에는 시연용 계산을 사용해요.")}
      </>
    );
  }

  return (
    <>
      <h1 className="connect-title"><span>마이데이터 동의</span>와 공유 범위를 확인해 주세요</h1>
      {switcher}
      {status}
      {!familyId && parent === "A" && footer(busy ? "등록 중…" : "시연 가족 등록하기",
        // oxlint-disable-next-line react/refs -- footer attaches the callback to a click handler.
        () => void action(async () => { await ensureFamily(); }), busy)}
      {!snapshot && (familyId || parent === "B") && (
        <button className="invite-later" type="button" onClick={() => go("invite")}>초대 확인하기</button>
      )}
      {snapshot && (
        <>
          <section className="connect-card">
            <span className="connect-card-text">
              <strong>내 모의 금융정보</strong>
              <small>{snapshot.connections.length ? snapshot.connections.map((item) => item.institutionName).join(" · ") : "연결 가능한 금융정보가 없어요."}</small>
            </span>
          </section>
          <ConsentGroup>
            <ConsentRow title="모의 금융기관 연결 동의" checked={connect} onChange={setConnect}
              disabled={busy || snapshot.connections.length === 0} />
            <ConsentRow title="내 모의 금융정보 분석 동의" checked={analysis} onChange={setAnalysis} disabled={busy} />
          </ConsentGroup>
          {consents?.peer && (
            <label className="invite-link">
              <span>가족에게 공유할 범위</span>
              <select aria-label="가족에게 공유할 범위" value={shareLevel} disabled={busy}
                onChange={(event) => setShareLevel(event.target.value as ShareLevel)}>
                <option value="NONE">공유하지 않기</option>
                <option value="SUMMARY">가계 요약 공유</option>
                <option value="DETAIL">자산·소득·지출 요약 공유</option>
              </select>
            </label>
          )}
          {/* oxlint-disable-next-line react/refs -- footer attaches the callback to a click handler. */}
          {footer(busy ? "저장 중…" : "동의 상태 저장", () => void save(), busy)}
        </>
      )}
    </>
  );
}

function errorMessage(error: unknown) {
  if (error instanceof Be1ApiError && error.code === "ALREADY_IN_FAMILY") {
    return "이 보호자는 이미 가족에 연결돼 있어요. 가족을 등록한 브라우저에서 이어서 진행해 주세요.";
  }
  return error instanceof Error ? error.message : "요청을 처리하지 못했어요.";
}
