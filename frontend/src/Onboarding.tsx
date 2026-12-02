import { useEffect, useRef, useState, type ReactNode } from "react";
import {
  Button,
  Card,
  ConsentGroup,
  ConsentRow,
  Icon,
  Notice,
  Switcher,
} from "./components";
import {
  isMember,
  memberLabel,
  money,
  otherParent,
  ownFinancialUpdate,
  respondToInvitation,
  type Screen,
  type State,
} from "./model";
import type { AnalysisMode } from "./services";
import ChildInformation from "./ChildInformation";
import { ChildCount } from "./FamilyRegistration";
import GoalEntry from "./GoalEntry";
import FinancialCollection from "./FinancialCollection";
import { mockApi } from "./services";
import { parentFinances, summarizeFinance } from "./plan-household";

export const onboardingScreens: Screen[] = [
  "home",
  "start",
  "child-count",
  "child",
  "family",
  "invite",
  "connect",
  "goal",
  "goal-details",
];
type Props = {
  s: State;
  update: (patch: Partial<State>, affectsPlan?: boolean) => void;
  go: (screen: Screen) => void;
  footer: (label: string, action: () => void, disabled?: boolean, subtitle?: string) => ReactNode;
  notify: (message: string) => void;
  fail: (message: string) => void;
  analyze: () => void;
  mode: AnalysisMode;
  setMode: (m: AnalysisMode) => void;
  connectionReturn: Screen;
};
function Intro({
  eyebrow,
  title,
  children,
}: {
  eyebrow: string;
  title: string;
  children?: ReactNode;
}) {
  return (
    <div className="page-intro compact-intro">
      <span className="eyebrow">{eyebrow}</span>
      <h1>{title}</h1>
      {children && <p>{children}</p>}
    </div>
  );
}
export default function Onboarding({
  s,
  update,
  go,
  footer,
  notify,
  fail,
  analyze,
  mode,
  setMode,
  connectionReturn,
}: Props) {
  const [shareFallback, setShareFallback] = useState(false);
  const [connecting, setConnecting] = useState(false);
  const alive = useRef(true),
    connectingRef = useRef(false);
  useEffect(() => {
    alive.current = true;
    return () => {
      alive.current = false;
    };
  }, []);
  const codeRef = useRef<HTMLInputElement>(null);
  const me = s.parent,
    own = s.family[me];
  const consentsDone = own.analysis && own.share && own.shareDetails === true;
  const member = isMember(s, me);
  const invitation = s.invitation;
  // First-time registration: 가족 등록 → 마이데이터 연결 → 자녀 등록, by the inviting parent.
  const registering = !s.registrationCompleted && me === invitation.from;
  const invitationLink = `${window.location.origin}/?invite=${encodeURIComponent(invitation.code)}`;
  const startInvitation = () => {
    update({ invitation: { ...invitation, from: me, status: "pending" } }, true);
    notify("모의 초대를 만들었어요. 링크나 코드를 공유해 주세요.");
  };
  const copy = async () => {
    try {
      await navigator.clipboard.writeText(invitationLink);
      notify("모의 초대 링크를 복사했어요.");
    } catch {
      setShareFallback(true);
      codeRef.current?.focus();
      codeRef.current?.select();
      fail("자동 복사를 사용할 수 없어요. 아래 링크를 길게 눌러 복사해 주세요.");
    }
  };
  const share = async () => {
    if (!navigator.share) {
      setShareFallback(true);
      await copy();
      return;
    }
    try {
      await navigator.share({
        title: "우리 아이 WON해 · 보호자 초대",
        text: `${s.child.name || "우리 아이"}의 내일을 함께 준비해 주세요. (모의 초대)`,
        url: invitationLink,
      });
    } catch (e) {
      if ((e as Error).name !== "AbortError") {
        setShareFallback(true);
        await copy();
      }
    }
  };
  if (s.screen === "child-count")
    return <ChildCount s={s} update={update} go={go} footer={footer} notify={notify} fail={fail} />;
  if (s.screen === "child")
    return (
      <ChildInformation s={s} update={update} go={go} footer={footer} notify={notify} fail={fail} />
    );
  if (s.screen === "family")
    return (
      <FinancialCollection
        s={s}
        update={update}
        go={go}
        footer={footer}
        notify={notify}
        fail={fail}
      />
    );
  if (s.screen === "connect")
    return (
      <>
        <h1 className="connect-title">
          마이데이터 동의와
          <br />
          <span>공유 범위를</span>
          <br />
          확인해 주세요
        </h1>
        {!member ? (
          <>
            <Notice warning>
              가족 초대를 먼저 수락해 주세요. 수락 전에는 가족 분석용 정보를 연결할 수 없어요.
            </Notice>
            <Button onClick={() => go("invite")}>초대 확인하기</Button>
          </>
        ) : (
          <>
            <section className="connect-card">
              <span className="connect-card-icon">
                <Icon name="wallet" size={20} />
              </span>
              <span className="connect-card-text">
                <strong>내 모의 금융정보</strong>
                <small>은행 거래 · 카드 청구내역</small>
              </span>
              <span className={`connect-status ${own.connected ? "is-on" : ""}`}>
                {own.connected ? "연결 완료" : "미연결"}
              </span>
            </section>
            <ConsentGroup>
              <ConsentRow
                all
                title="전체 동의"
                checked={consentsDone}
                onChange={(checked) =>
                  update(
                    ownFinancialUpdate(s, me, {
                      analysis: checked,
                      share: checked,
                      shareDetails: checked,
                    }),
                    true,
                  )
                }
              />
              <ConsentRow
                title="[필수] 내 모의 금융정보 분석"
                description="월 소득·지출 요약으로 자녀자금 적립 여력을 계산해요."
                checked={own.analysis}
                onChange={(checked) =>
                  update(ownFinancialUpdate(s, me, { analysis: checked }), true)
                }
              />
              <ConsentRow
                title="[필수] 가족에게 가계 요약 공유"
                description="월 적립 여력만 공유해요. 계좌 상세·거래내역은 공유하지 않아요."
                checked={own.share}
                onChange={(checked) => update(ownFinancialUpdate(s, me, { share: checked }), true)}
              />
              <ConsentRow
                title="[필수] 가족에게 자산·소득·지출 요약 공유"
                description="계좌번호·개별 거래내역은 공유하지 않아요. 가계 요약 공유와 별개의 동의예요."
                disabled={!own.analysis || !own.share}
                checked={own.shareDetails === true}
                onChange={(checked) =>
                  update(ownFinancialUpdate(s, me, { shareDetails: checked }), true)
                }
              />
            </ConsentGroup>
            <section className="connect-scope" aria-label="공유 범위">
              <div>
                <strong>배우자에게 보여요</strong>
                <p>
                  월 적립 여력
                  <br />
                  분석 결과 요약
                </p>
              </div>
              <div>
                <strong className="is-muted">보이지 않아요</strong>
                <p>
                  계좌 상세
                  <br />
                  거래내역
                </p>
              </div>
            </section>
            <div className="connect-action">
              <Button
                variant="secondary"
                disabled={connecting || (!own.connected && !consentsDone)}
                onClick={async () => {
                  if (connectingRef.current) return;
                  if (own.connected) {
                    update(ownFinancialUpdate(s, me, { connected: false }), true);
                    return;
                  }
                  if (!consentsDone) return;
                  connectingRef.current = true;
                  setConnecting(true);
                  try {
                    await mockApi.connectFinancials(mode);
                    if (alive.current) {
                      update(ownFinancialUpdate(s, me, { connected: true }), true);
                      fail("");
                    }
                  } catch (e) {
                    if (alive.current) fail((e as Error).message);
                  } finally {
                    connectingRef.current = false;
                    if (alive.current) setConnecting(false);
                  }
                }}
              >
                {connecting
                  ? "모의 정보 연결 중…"
                  : own.connected
                    ? "모의 연결 해제"
                    : consentsDone
                      ? "마이데이터 연결하기 (모의)"
                      : "위 항목에 모두 동의하면 연결할 수 있어요"}
              </Button>
            </div>
            {own.connected && (
              <div className="own-summary">
                <span>
                  나의 모의 월 소득 <b>{me === "A" ? "320" : "280"}만 원</b>
                </span>
                <span>
                  나의 모의 월 지출 <b>{money(summarizeFinance([parentFinances[me]]).expenses)}</b>
                </span>
              </div>
            )}
            <Notice>
              가족 초대를 수락해도 금융정보 공유에는 자동 동의되지 않아요. 실제 계좌 연결이나 조회는
              이루어지지 않아요.
            </Notice>
            <details className="demo-options">
              <summary>시연용 연결 응답 설정</summary>
              <select
                aria-label="모의 금융정보 연결 응답"
                value={mode}
                onChange={(e) => setMode(e.target.value as AnalysisMode)}
              >
                <option value="success">정상 연결</option>
                <option value="empty">조회 정보 없음</option>
                <option value="failure">연결 실패</option>
              </select>
            </details>
            {footer(
              registering ? "다음 · 가구 재무 분석" : "내 정보 저장하고 계속하기",
              () => {
                if (registering) go("household-analysis");
                else if (me !== invitation.from) {
                  // The invited spouse finishes here; children were registered by the inviter.
                  go("home");
                  notify("마이데이터를 연결했어요. 이제 가족과 함께 계획을 볼 수 있어요.");
                } else go(connectionReturn);
              },
              !own.connected || !own.analysis,
              registering
                ? "연결과 분석 동의를 마치면 가구 재무 분석을 확정해요."
                : "동의하지 않아도 뒤로 이동해 다른 정보를 입력할 수 있어요.",
            )}
          </>
        )}
      </>
    );
  if (s.screen === "invite")
    return (
      <>
        <Intro
          eyebrow={registering ? "STEP 1 · 가족 연결" : "가족 초대 · 모의 서비스"}
          title="아이의 내일을 함께 준비할 배우자를 초대해보세요."
        >
          {registering
            ? "지금 초대하지 않아도 돼요. 홈의 가족·연결 상태에서 언제든 초대할 수 있어요."
            : undefined}
        </Intro>
        <Card className="invite-family">
          <span className="icon-tile">
            <Icon name="family" />
          </span>
          <div>
            <strong>{memberLabel(s, invitation.from)}님의 가족</strong>
            <small>
              {s.children.length
                ? `자녀 ${s.children.map((c) => c.name).join("·")}`
                : "자녀 정보는 다음 단계에서 입력해요."}
            </small>
            <small>
              {memberLabel(s, invitation.from)} → {memberLabel(s, otherParent(invitation.from))}
            </small>
          </div>
        </Card>
        <div className="invitation-state">
          <span className={`badge ${invitation.status === "accepted" ? "green" : ""}`}>
            {invitation.status === "accepted"
              ? "가족 연결 완료"
              : invitation.status === "declined"
                ? "초대 거절"
                : invitation.status === "pending"
                  ? "초대 대기"
                  : "아직 초대하지 않았어요"}
          </span>
          <p>
            {invitation.status === "accepted"
              ? "가족이 되었어요. 금융정보 연결과 공유 동의는 각자 진행해요."
              : "같은 목표와 준비 여력을 살펴봐요. 공동 승인 방식은 아직 검토 중이에요."}
          </p>
        </div>
        {invitation.status !== "none" && (
          <Card className="invite-code">
            <span className="eyebrow">모의 초대 코드</span>
            <strong>{invitation.code}</strong>
            <label>
              복사 가능한 모의 초대 링크
              <input
                ref={codeRef}
                readOnly
                aria-label="모의 초대 링크"
                value={invitationLink}
                onFocus={(e) => e.currentTarget.select()}
              />
            </label>
            {invitation.status === "pending" && (
              <div className="invite-share">
                <Button variant="secondary" onClick={copy}>
                  초대 복사
                </Button>
                <Button variant="secondary" onClick={share}>
                  공유하기
                </Button>
              </div>
            )}
            {shareFallback && (
              <p className="small muted">
                공유를 사용할 수 없으면 링크를 복사해 주세요. 다른 기기와 데이터가 동기화되지는
                않아요.
              </p>
            )}
            <p className="small muted">
              모의 링크예요. 다른 기기와 동기화되지는 않아요. 아래 ‘시연용 전환’으로 수락 과정을
              확인해 주세요.
            </p>
          </Card>
        )}
        <Switcher parent={me} onChange={(parent) => update({ parent })} />
        {invitation.status === "pending" &&
          (me === invitation.from ? (
            <Notice>
              다른 보호자의 수락을 기다리고 있어요. 시연하려면 부모 {otherParent(me)}로 전환해
              초대를 확인해 주세요.
            </Notice>
          ) : (
            <Card className="invite-response">
              <strong>{memberLabel(s, invitation.from)}님의 가족 초대가 도착했어요.</strong>
              <p>수락은 가족 연결에만 해당하며 금융정보 공유 동의는 별도로 받아요.</p>
              <div className="invite-share">
                <Button
                  variant="secondary"
                  onClick={() => {
                    update(respondToInvitation(s, me, false), true);
                    notify("초대를 거절했어요. 다시 초대받을 수 있어요.");
                  }}
                >
                  초대 거절
                </Button>
                <Button
                  onClick={() => {
                    update(respondToInvitation(s, me, true), true);
                    go(s.members[me].name ? "connect" : "start");
                    notify("가족 초대를 수락했어요. 내 정보를 입력하고 마이데이터를 연결해 주세요.");
                  }}
                >
                  초대 수락
                </Button>
              </div>
            </Card>
          ))}
        {invitation.status === "declined" && (
          <Notice>초대가 거절되었어요. 초대한 보호자가 다시 초대할 수 있어요.</Notice>
        )}
        {registering && invitation.status === "none" && (
          <Button variant="text" onClick={() => go("connect")}>
            나중에 초대할게요
          </Button>
        )}
        {registering && invitation.status !== "none" && me === invitation.from
          ? footer("다음 · 마이데이터 연결", () => go("connect"))
          : invitation.status === "none"
          ? footer("배우자 초대하기", startInvitation)
          : invitation.status === "declined" && me === invitation.from
            ? footer("다시 초대하기", startInvitation)
            : footer(
                invitation.status === "accepted"
                  ? "금융자산 수집으로 돌아가기"
                  : "금융정보 연결 상태 확인",
                () => go("family"),
              )}
      </>
    );
  if (s.screen === "goal" || s.screen === "goal-details")
    return (
      <GoalEntry
        s={s}
        update={update}
        go={go}
        footer={footer}
        notify={notify}
        fail={fail}
        proceed={analyze}
      />
    );
  return null;
}
