import { demoEnabled, hasConsecutiveDemoPeriods } from "./demo-mode";
import { createUuid } from "./uuid";
import { investmentTypes } from "./investment-policy";
import { ServerPlanHistory } from "./ServerReviewFlow";
import { useEffect, useMemo, useRef, useState } from "react";
import { AiBanner, BigNumber, Button, Card, RatioBar, Icon, Notice, WalkingTrack } from "./components";
import { financeApi, previewTotals, type AnalysisDraft, type DashboardDetail, type DashboardSummary, type ServerFamily, type ServerFamilyDetail, type ServerConsent, type InvestmentProfile } from "./be2FinanceApi";
import { money, type Child, type WonService } from "./model";
import { wonServices } from "./WonServices";
import type { FlowProps } from "./Registration";
import { manWon } from "./man-won";

/** 분석 확정 후 하락 알림이 나타나기까지의 최소 시간(ms). 나타난 알림은 누를 때까지 번쩍여요. */
const REVIEW_REVEAL_MS = 3_000;

export function ServerDashboard({ family, childId, openChild, openGoal, openAnalysis, back, footer, openReview, pendingChildren,
  followUpDraft, onFollowUpDraft, openFollowUp, reviewWaitUntil, openService, openCapsule }: {
  family: ServerFamily;
  pendingChildren: readonly Child[];
  openReview: (eventId: string) => void;
  footer: FlowProps["footer"];
  childId?: string;
  openChild: (childId: string) => void;
  openGoal: (childId?: string) => void;
  openAnalysis: () => void;
  back: () => void;
  followUpDraft?: AnalysisDraft;
  onFollowUpDraft: (draft: AnalysisDraft) => void;
  openFollowUp: () => void;
  reviewWaitUntil: number;
  openService: (key: WonService) => void;
  openCapsule: (childId?: string) => void;
}) {
  const api = useMemo(() => financeApi(family.guardianId, family.familyId), [family.guardianId, family.familyId]);
  const [result, setResult] = useState<DashboardSummary | DashboardDetail>();
  const [startingFollowUp, setStartingFollowUp] = useState(false);
  const [followUpError, setFollowUpError] = useState("");
  const followUpKey = useRef<string | null>(null);
  const [waitingForReview, setWaitingForReview] = useState(() => reviewWaitUntil > Date.now());
  // 재무 분석을 확정하고 홈으로 오면, 알림은 최소 REVIEW_REVEAL_MS 뒤에 '번쩍' 효과와 함께 나타나요.
  const [waitingSince] = useState(() => Date.now());
  const [flashEvent, setFlashEvent] = useState("");
  const [issue, setIssue] = useState("");
  const [version, retry] = useState(0);
  const [currentMonth] = useState(() => new Date().getMonth() + 1);
  const [homeFamily, setHomeFamily] = useState<ServerFamilyDetail>();
  const [profile, setProfile] = useState<InvestmentProfile | null>(null);
  const [consents, setConsents] = useState<ServerConsent[]>();

  useEffect(() => {
    const controller = new AbortController();
    const { signal } = controller;
    void Promise.allSettled([
      api.family(signal), api.consents(signal), childId ? undefined : api.profile(),
    ]).then(([familyResult, consentsResult, profileResult]) => {
      if (signal.aborted) return;
      if (familyResult.status === "fulfilled") setHomeFamily(familyResult.value);
      if (consentsResult.status === "fulfilled") setConsents(consentsResult.value.items);
      if (profileResult.status === "fulfilled" && profileResult.value) setProfile(profileResult.value.profile);
    });
    return () => controller.abort();
  }, [api, childId, version]);

  useEffect(() => {
    const controller = new AbortController();
    const request = childId ? api.dashboardChild(childId, controller.signal) : api.dashboard(controller.signal);
    request.then((value) => { if (!controller.signal.aborted) setResult(value); })
      .catch((error: unknown) => {
        if (!controller.signal.aborted) setIssue(error instanceof Error ? error.message : "조회에 실패했어요.");
      });
    return () => controller.abort();
  }, [api, childId, version]);

  useEffect(() => {
    if (childId || reviewWaitUntil <= Date.now()) return;
    const controller = new AbortController();
    let timer: ReturnType<typeof setTimeout>;
    async function checkForReview() {
      try {
        const updated = await api.dashboard(controller.signal);
        if (controller.signal.aborted) return;
        if (updated.activeReviewEvent) {
          const eventId = updated.activeReviewEvent.eventId;
          timer = setTimeout(() => {
            setResult(updated);
            setWaitingForReview(false);
            setFlashEvent(eventId);
          }, Math.max(0, waitingSince + REVIEW_REVEAL_MS - Date.now()));
          return;
        }
        setResult(updated);
      } catch {
        if (controller.signal.aborted) return;
      }
      if (Date.now() < reviewWaitUntil) timer = setTimeout(checkForReview, 1500);
      else setWaitingForReview(false);
    }
    timer = setTimeout(checkForReview, 1500);
    return () => { controller.abort(); clearTimeout(timer); };
  }, [api, childId, reviewWaitUntil, waitingSince]);

  async function startFollowUp() {
    if (!demoEnabled || homeFamily?.myRole !== "OWNER" || !result || "items" in result) return;
    const baselineMonths = result.financeSummary.analysisMonths;
    setStartingFollowUp(true);
    setFollowUpError("");
    try {
      const key = followUpKey.current ??= createUuid();
      const draft = await api.startPeriod(key, "FOLLOW_UP");
      followUpKey.current = null;
      if ("reasonCode" in draft) {
        setFollowUpError("재분석할 자료가 부족해요. 금융정보 연결을 확인해 주세요.");
        return;
      }
      if (!hasConsecutiveDemoPeriods(baselineMonths, draft.analysisMonths)) {
        setFollowUpError("분석 기간이 이어지지 않아요. 시연 설정을 확인해 주세요.");
        return;
      }
      onFollowUpDraft(draft);
    } catch (error: unknown) {
      setFollowUpError(error instanceof Error ? error.message : "재분석을 시작하지 못했어요.");
    } finally {
      setStartingFollowUp(false);
    }
  }

  if (issue) return <Card><Notice warning>{issue}</Notice>
    <Button onClick={() => { setIssue(""); retry((value) => value + 1); }}>다시 조회하기</Button></Card>;
  if (!result) return <p role="status">확정 계획을 조회하고 있어요.</p>;
  if ("items" in result) {
    const totalScheduled = result.items.length && result.items.every((item) => item.termMonths != null)
      ? result.items.reduce((total, item) => total + item.monthlyAmountKrw * (item.termMonths ?? 0), 0) : null;
    const partner = homeFamily?.members.find((member) => member.guardianId !== family.guardianId);
    const shareConsent = partner && consents?.some((consent) =>
      consent.status === "ACTIVE" && consent.consentType === "FAMILY_SHARE"
      && consent.scope.recipientGuardianId === partner.guardianId);
    const familySharing = !homeFamily ? "확인 불가"
      : !partner ? homeFamily.pendingInvitation?.status === "PENDING" ? "초대 수락 대기" : "배우자 초대 전"
      : shareConsent === undefined ? "공유 동의 확인 불가"
      : shareConsent ? "내 공유 동의 완료" : "내 공유 동의 전";
    const forecast = result.forecast?.expectedAmountKrw;
    const target = result.goal?.targetAmountKrw ?? 0;
    const ratio = forecast == null || target <= 0 ? null : Math.round((forecast / target) * 100);
    return (
      <>
        <div className="dash-pills">
          <span className="dash-pill is-strong">확정한 계획</span>
        </div>
        <h1 className="dash-title">{result.displayName}의 <span>{result.goal?.goalName ?? "목표"}</span><br />이렇게 준비해요</h1>
        <section className="dash-card">
          <span className="dash-label">{result.goal?.targetDate} 예상 수령액</span>
          <BigNumber value={result.forecast?.expectedAmountKrw == null ? "—" : (result.forecast.expectedAmountKrw / 10000).toLocaleString("ko-KR", { maximumFractionDigits: 0 })} unit="만 원" />
          {ratio !== null && (
            <div className="dash-progress" role="img" aria-label={`목표 ${money(target)}의 ${ratio}% 전망`}>
              <span style={{ width: `${Math.min(100, ratio)}%` }} />
            </div>
          )}
          <div className="dash-progress-labels">
            <span>목표일 {result.goal?.targetDate}</span><span>목표 {money(target)}</span>
          </div>
          {ratio !== null && (
            <div className="dash-forecast">
              <span className="dash-forecast-icon"><Icon name="check" size={14} /></span>
              <span>이대로면 목표의 {ratio}%를 준비해요</span>
            </div>
          )}
        </section>
        <section className="dash-card">
          <span className="dash-label">매달 나눠 넣는 금액</span>
          <div className="dash-split dash-split-bar">
            <BigNumber value={result.confirmedMonthlyContributionKrw == null ? "—" : (result.confirmedMonthlyContributionKrw / 10000).toLocaleString("ko-KR")} unit="만 원 / 월" />
            <RatioBar label={result.items.length ? result.items.map((item) => `${item.productName} ${money(item.monthlyAmountKrw)}`).join(", ") : "월 납입 상품 없음"}
              parts={result.items.map((item, i) => ({ value: item.monthlyAmountKrw, color: chartColors[i % chartColors.length], label: item.productName }))} />
            <ul className="dash-legend">{result.items.map((item, i) => <li key={item.productId}>
              <i style={{ background: chartColors[i % chartColors.length] }} aria-hidden="true" /><span>{item.productName}</span><span>{money(item.monthlyAmountKrw)}</span>
            </li>)}</ul>
          </div>
        </section>
        <section className="dash-card dash-rows">
          <div><span>목표 금액</span><span>{result.goal ? money(result.goal.targetAmountKrw) : "—"}</span></div>
          <div><span>목표일</span><span>{result.goal ? koreanMonth(result.goal.targetDate) : "—"}</span></div>
          <div><span>총 납입 예정</span><span>{totalScheduled != null && Number.isSafeInteger(totalScheduled) ? money(totalScheduled) : "확인 불가"}</span></div>
          <div><span>가족 공유</span><span>{familySharing}</span></div>
        </section>
        <div className="dash-ai">
          <AiBanner title="AI 코치가 지켜보고 있어요" description="금융 변화가 생기면 홈에서 확인할 수 있어요" onClick={back} />
        </div>
        {result.goal && <ServerPlanHistory family={family} goalId={result.goal.goalId} />}
        {footer("홈으로 돌아가기", back, false,
          "시연용 계획이에요. 실제 상품 가입·납입·거래는 이루어지지 않아요.")}
      </>
    );
  }
  const featured = result.children.find((child) => child.planId && child.goal);
  const isOwner = homeFamily?.myRole === "OWNER";
  // 기다리는 동안에는 알림을 감춰 두었다가 정해진 시간에 보여줘요.
  const event = isOwner && !waitingForReview ? result.activeReviewEvent : null;
  // The March rehearsal uses February 2027 as its latest completed month.
  const followUpConfirmed = result.financeSummary.analysisMonths.some((month) => month >= "2027-02");
  // 시연에서 '3개월 뒤로 이동'을 확정하면 앱 안의 이번 달은 마지막 분석 달의 다음 달(3월)이에요.
  const latestAnalysisMonth = [...result.financeSummary.analysisMonths].sort().at(-1);
  const displayMonth = followUpConfirmed && latestAnalysisMonth ? Number(latestAnalysisMonth.slice(5, 7)) % 12 + 1 : currentMonth;
  const showFollowUp = demoEnabled && isOwner && Boolean(featured) && !event && !followUpConfirmed;
  const provisionalDecrease = followUpDraft
    && followUpDraft.reviewGroups.every((group) => group.classification !== "INCLUDED" || group.totalKrw !== null)
    && previewTotals(followUpDraft, {}).monthlyAvailableKrw < result.financeSummary.monthlyAvailableKrw;
  const investmentType = investmentTypes.find((type) => type.code === profile?.investmentType);
  const target = featured?.goal?.targetAmountKrw ?? 0;
  const expected = featured?.forecast?.expectedAmountKrw;
  const ratio = expected != null && target > 0 ? expected / target : null;
  const goalMonth = featured?.goal ? koreanMonth(featured.goal.targetDate) : "";
  const todos = [
    ...(event ? [{
      key: event.eventId, ai: true,
      title: event.direction === "DECREASE" ? "최근 3개월, 월 가용금액이 줄었어요" : "월 가용금액이 늘었어요",
      description: featured ? `${featured.displayName}의 월 납입 계획을 살펴볼까요?` : "가계 변화를 확인해 보세요.",
      onClick: () => openReview(event.eventId),
    }] : []),
    ...(isOwner && !event && result.overBudget ? [{
      key: "over-budget", icon: "chart", title: "납입 계획이 가용금액을 넘었어요",
      description: "분석 결과와 월 납입 계획을 다시 확인해 주세요.", onClick: openAnalysis,
    }] : []),
    ...result.children.filter((child) => !child.goal).map((child) => ({
      key: child.childId, icon: "goal", title: `${child.displayName}의 목표를 세워요`,
      description: "남은 여유로 월 납입액을 정할 수 있어요", onClick: () => openGoal(child.childId),
    })),
    ...pendingChildren.map((child) => ({
      key: child.id, icon: "goal", title: `${child.name}의 목표를 세워요`,
      description: "남은 여유로 월 납입액을 정할 수 있어요", onClick: () => openGoal(child.id),
    })),
  ];
  const news = [
    ...(event ? [{ key: event.eventId, title: "AI 코치가 여윳돈 변화를 발견했어요", meta: koreanMonth(event.detectedMonth) }] : []),
    ...result.children.filter((child) => child.planId).map((child) => ({
      key: child.childId, title: `${child.displayName} 계획을 확정했어요`, meta: "확정한 계획",
    })),
  ].slice(0, 3);
  const confirmedCount = result.children.filter((child) => child.planId).length;
  const available = result.financeSummary.monthlyAvailableKrw;
  const planShare = available > 0 ? Math.min(100, (result.householdMonthlyContributionKrw / available) * 100) : 0;
  const hasShortfall = result.remainingKrw < 0;
  const preparedAmount = Math.max(0, available);
  const shortfallAmount = Math.max(0, -result.remainingKrw);
  const comparisonMax = Math.max(1, result.householdMonthlyContributionKrw, preparedAmount);
  return (
    <>
      <section className="home-hero home-a-hero">
        {featured?.goal ? <>
          <div className="home-hero-top"><div className="home-child-tabs" role="tablist" aria-label="자녀 선택">
            {result.children.map((child) => <button key={child.childId} role="tab" aria-selected={featured.childId === child.childId} className={featured.childId === child.childId ? "active" : ""}
              onClick={() => child.goal ? openChild(child.childId) : openGoal(child.childId)}>{child.displayName}</button>)}
          </div>
            <button type="button" className="home-bell" aria-label="최근 소식 보기" onClick={() => {
              document.getElementById("home-a-news")?.scrollIntoView({ behavior: "smooth" });
            }}><Icon name="bell" size={22} /></button>
          </div>
          <h1 className="home-a-title">{featured.displayName}의 미래,<br />
            <b>{ratio != null && ratio >= 1 ? "순조롭게" : "차근차근"}</b> 준비되고 있어요</h1>
          <div className="home-a-summary">
            <div className="home-a-summary-head">
              <span>{goalMonth} 목표 달성 예상</span>
              {ratio != null && <span className="home-a-chip">{ratio >= 1 ? "순조로워요" : "조금 더 필요해요"}</span>}
            </div>
            <p className="home-a-percent">{ratio == null ? "—" : Math.round(ratio * 100).toLocaleString("ko-KR")}<span>%</span></p>
            <WalkingTrack ratio={ratio ?? 0}
              label={ratio == null ? "예상 달성률을 계산하고 있어요" : `목표 ${money(target)}의 ${Math.round(ratio * 100)}% 예상 달성`}
              start="지금" end={<b>{goalMonth} 목표</b>} />
            <div className="home-a-stats">
              <div><span>매달 모으는 돈</span><b>{featured.confirmedMonthlyContributionKrw == null ? "—" : money(featured.confirmedMonthlyContributionKrw)}</b></div>
              <div><span>목표</span><b>{money(target)}</b></div>
              <div><span>예상</span><b>{expected == null ? "—" : money(expected)}</b></div>
            </div>
          </div>
        </> : <div className="home-welcome">
          <span className="eyebrow">WON FAMILY · 우리 가족의 자산</span>
          <h1>우리 아이의 내일,<br />함께 준비하고 있어요.</h1>
          <p>작은 준비를 한곳에서 차근차근 살펴보세요.</p>
        </div>}
        <button type="button" className="home-a-plan-detail"
          onClick={() => featured ? openChild(featured.childId) : openGoal()}>
          <span>{featured ? `${featured.displayName}의 계획 자세히 보기` : "자녀 목표 설정하기"}</span>
          <Icon name="arrow" size={18} />
        </button>
      </section>
      <section className="home-sheet home-a-sheet">
        <div className="home-a-todos-head">
          <h2>이번 달 할 일 <span>{todos.length}</span></h2>
          <span>{displayMonth}월</span>
        </div>
        {todos.map((todo) => (
          <button type="button" key={todo.key} className={`home-a-todo${"ai" in todo ? " is-ai" : ""}${todo.key === flashEvent ? " is-new" : ""}`}
            onClick={() => { if (todo.key === flashEvent) setFlashEvent(""); todo.onClick(); }}>
            <span className="home-a-todo-icon">{"ai" in todo ? "AI" : <Icon name={todo.icon} size={18} />}</span>
            <span className="home-a-todo-text"><strong>{todo.title}</strong><small>{todo.description}</small></span>
            <Icon name="arrow" size={18} />
          </button>
        ))}
        {!todos.length && !followUpDraft && <p className="home-a-empty" role="status">
          {waitingForReview ? "확정한 가구 재무 분석에서 여윳돈 변화를 확인하고 있어요." : "이번 달 할 일을 모두 마쳤어요."}</p>}
        {showFollowUp && followUpDraft && <Card className="home-card">
          <strong>{provisionalDecrease ? "자동 집계에서 월 가용금액이 줄었어요" : "3개월 뒤 거래를 확인해 주세요"}</strong>
          <Button variant="secondary" onClick={openFollowUp}>거래 내역 확인하기</Button>
        </Card>}
        {showFollowUp && !followUpDraft && !waitingForReview && reviewWaitUntil === 0 && <>
          <Button variant="secondary" disabled={startingFollowUp} onClick={() => void startFollowUp()}>
            {startingFollowUp ? "최근 거래를 불러오는 중…" : "3개월 뒤로 이동"}
          </Button>
          {followUpError && <Notice warning>{followUpError}</Notice>}
        </>}

        <div className="home-a-card home-a-money">
          <div className="home-a-card-head">
            <span>매달 모을 수 있는 돈</span>
            <span className="home-a-chip">가족 공통{investmentType ? ` · ${investmentType.name}` : ""}</span>
          </div>
          <p className={`home-a-money-number${result.overBudget ? " is-negative" : ""}`}>
            {(result.remainingKrw / 10000).toLocaleString("ko-KR", { maximumFractionDigits: 1 })}<span> 만 원 / 월</span>
          </p>
          {hasShortfall ? <>
            <div className="home-a-budget-comparison" role="img"
              aria-label={`파란 부분은 마련 가능한 돈 ${manWon(preparedAmount)}, 빨간 부분은 매달 부족한 돈 ${manWon(shortfallAmount)}`}>
              <div className="home-a-budget-labels">
                <span>마련 가능한 돈</span><span>매달 부족한 돈</span>
              </div>
              <div className="home-a-bar home-a-budget-gap"><span style={{ width: `${preparedAmount / comparisonMax * 100}%` }} /></div>
              <div className="home-a-budget-values">
                <b>{manWon(preparedAmount)}</b><b>{manWon(shortfallAmount)}</b>
              </div>
            </div>
            <p className="home-a-shortfall-note">자녀 계획이 월 가용금액을 넘고 있어요.</p>
            {isOwner && <>
              <Button className="button primary home-a-adjust-button" onClick={() => event?.direction === "DECREASE" ? openReview(event.eventId) : openAnalysis()}>월 납입액 조정하기</Button>
              <button type="button" className="home-a-link" onClick={openAnalysis}>가구 재무 분석 보기</button>
            </>}
          </> : <>
            <div className="home-a-bar" role="img" aria-label={`월 가용금액 중 자녀 계획 ${Math.round(planShare)}%`}>
              <span style={{ width: `${planShare}%` }} />
            </div>
            <div className="home-a-rows">
              <div><span>월 가용금액</span><b>{money(available)}</b></div>
              <div><span>자녀 계획 합계 ({confirmedCount}/{result.children.length + pendingChildren.length}명)</span><b>{money(result.householdMonthlyContributionKrw)}</b></div>
            </div>
            {isOwner && <button type="button" className="home-a-link" onClick={openAnalysis}>가구 재무 분석 보기</button>}
          </>}
        </div>

        <div className="home-a-card">
          <h2 className="home-a-card-title">우리WON과 준비하기</h2>
          <p className="home-a-card-sub">미래를 위한 계획을, 오늘의 준비로</p>
          <div className="home-a-services">
            {wonServices.map((service) => (
              <button type="button" key={service.key} className="home-a-service" onClick={() => openService(service.key)}>
                <Icon name={service.icon} size={24} /><span>{service.label}</span>
              </button>
            ))}
          </div>
        </div>

        <button type="button" className="home-a-card home-a-capsule" onClick={() => openCapsule(featured?.childId)}>
          <Icon name="mail" size={26} />
          <span><strong>돈과 함께, 마음도 차곡차곡</strong><small>{featured ? `${featured.displayName}에게 남기는` : "아이에게 남기는"} 금융 타임캡슐</small></span>
          <Icon name="arrow" size={18} />
        </button>

        {news.length > 0 && <div id="home-a-news" className="home-a-card home-a-news">
          <span className="home-a-card-title">최근 소식</span>
          {news.map((item, i) => (
            <div key={item.key} className="home-a-news-item">
              <i className={i === 0 ? "is-new" : ""} aria-hidden="true" />
              <span><strong>{item.title}</strong><small>{item.meta}</small></span>
            </div>
          ))}
        </div>}
      </section>
    </>
  );
}

function koreanMonth(date: string) {
  const [year, month] = date.split("-");
  return year && month ? `${year}년 ${Number(month)}월` : date;
}

const chartColors = ["var(--color-chart-1)", "var(--color-chart-2)", "var(--color-chart-3)", "var(--color-chart-4)", "var(--color-chart-5)"];
