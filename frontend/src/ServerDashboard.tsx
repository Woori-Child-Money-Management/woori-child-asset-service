import { HomeNews } from "./Home";
import { investmentTypes } from "./investment-policy";
import { ServerPlanHistory } from "./ServerReviewFlow";
import { useEffect, useMemo, useRef, useState } from "react";
import { AiBanner, BigNumber, Button, Card, DonutChart, ForecastNotice, Icon, KeyValueRow, Notice, Pill, RatioBar, LegendItem, Tabs, TimelineBars } from "./components";
import { financeApi, type DashboardChild, type DashboardDetail, type DashboardSummary, type ServerFamily, type GuardianRelationship, type RegisteredChild, type ServerFamilyDetail, type ServerConsent, type InvestmentProfile } from "./be2FinanceApi";
import { money, type Child } from "./model";
import type { FlowProps } from "./Registration";
import "./be4-follow-up.css";

const FOLLOW_UP_MONTH = "2026-03";
const BASELINE_MONTHS = "2025-10,2025-11,2025-12";
const FOLLOW_UP_MONTHS = "2026-01,2026-02,2026-03";

const followUpUnavailable = {
  NO_CONSENT: "마이데이터 수집·분석 동의가 필요해요.",
  FETCH_FAILED: "1~3월 거래를 불러오지 못했어요. 다시 시도해 주세요.",
  INCOMPLETE_DATA: "누락된 거래가 있어 후속 분석을 진행할 수 없어요.",
  INSUFFICIENT_PERIOD: "1~3월의 분석 자료가 충분하지 않아요.",
  INCOMPLETE_PERIOD: "2026년 1~3월 거래가 모두 준비된 가족으로 시도해 주세요.",
};

export function ServerDashboard({ family, childId, openChild, openGoal, openAnalysis, back, footer, openReview, pendingChildren, followUpConfirmedId, openFollowUpDraft }: {
  family: ServerFamily;
  pendingChildren: readonly Child[];
  openReview: (eventId: string) => void;
  footer: FlowProps["footer"];
  childId?: string;
  openChild: (childId: string) => void;
  openGoal: (childId?: string) => void;
  openAnalysis: () => void;
  followUpConfirmedId?: string;
  openFollowUpDraft: (analysisId: string) => void;
  back: () => void;
}) {
  const api = useMemo(() => financeApi(family.guardianId, family.familyId), [family.guardianId, family.familyId]);
  const [result, setResult] = useState<DashboardSummary | DashboardDetail>();
  const [issue, setIssue] = useState("");
  const [version, retry] = useState(0);
  const [tab, setTab] = useState<"현황" | "알림" | "AI 코치">("현황");
  const [homeFamily, setHomeFamily] = useState<ServerFamilyDetail>();
  const [registeredChildren, setRegisteredChildren] = useState<RegisteredChild[]>([]);
  const [profile, setProfile] = useState<InvestmentProfile | null>(null);
  const [consents, setConsents] = useState<ServerConsent[]>();
  const [featuredPlan, setFeaturedPlan] = useState<DashboardDetail>();
  const [followUpBusy, setFollowUpBusy] = useState(false);
  const [followUpIssue, setFollowUpIssue] = useState("");
  const [followUpDraftId, setFollowUpDraftId] = useState<string>();
  const [submittedAnalysisId, setSubmittedAnalysisId] = useState<string>();
  const [expiredFollowUpCheck, setExpiredFollowUpCheck] = useState<{ id: string; retry: number }>();
  const [followUpRetry, retryFollowUp] = useState(0);
  const followUpRequest = useRef<AbortController | null>(null);
  const followUpKey = useRef<string | null>(null);
  const waitingForAnalysis = submittedAnalysisId ?? followUpConfirmedId;
  const activeEvent = result && "activeReviewEvent" in result ? result.activeReviewEvent : null;
  const followUpEventId = activeEvent?.detectedMonth === FOLLOW_UP_MONTH ? activeEvent.eventId : undefined;
  const followUpCheck = waitingForAnalysis && !followUpEventId
    ? expiredFollowUpCheck?.id === waitingForAnalysis && expiredFollowUpCheck.retry === followUpRetry
      ? "retry" : "waiting"
    : "idle";

  const featuredId = result && "children" in result
    ? result.children.find((child) => child.planId && child.goal)?.childId : undefined;

  useEffect(() => {
    const controller = new AbortController();
    const { signal } = controller;
    void Promise.allSettled([
      api.family(signal), childId ? undefined : api.children(), api.consents(signal), childId ? undefined : api.profile(),
    ]).then(([familyResult, childrenResult, consentsResult, profileResult]) => {
      if (signal.aborted) return;
      if (familyResult.status === "fulfilled") setHomeFamily(familyResult.value);
      if (childrenResult.status === "fulfilled" && childrenResult.value) setRegisteredChildren(childrenResult.value.items);
      if (consentsResult.status === "fulfilled") setConsents(consentsResult.value.items);
      if (profileResult.status === "fulfilled" && profileResult.value) setProfile(profileResult.value.profile);
    });
    return () => controller.abort();
  }, [api, childId, version]);

  useEffect(() => {
    if (!featuredId || childId) return;
    const controller = new AbortController();
    void api.dashboardChild(featuredId, controller.signal).then((detail) => {
      if (!controller.signal.aborted) setFeaturedPlan(detail);
    }).catch(() => { if (!controller.signal.aborted) setFeaturedPlan(undefined); });
    return () => controller.abort();
  }, [api, childId, featuredId, version]);

  useEffect(() => {
    const controller = new AbortController();
    const request = childId ? api.dashboardChild(childId, controller.signal) : api.dashboard(controller.signal);
    request.then((value) => { if (!controller.signal.aborted) setResult(value); })
      .catch((error: unknown) => {
        if (!controller.signal.aborted) setIssue(error instanceof Error ? error.message : "조회에 실패했어요.");
      });
    return () => controller.abort();
  }, [api, childId, version]);

  useEffect(() => () => followUpRequest.current?.abort(), [api, childId]);

  useEffect(() => {
    if (!waitingForAnalysis || followUpEventId || childId) return;
    const controller = new AbortController();
    const { signal } = controller;
    const check = { id: waitingForAnalysis, retry: followUpRetry };
    let timer: number | undefined;
    const deadline = window.setTimeout(() => {
      controller.abort();
      window.clearTimeout(timer);
      setExpiredFollowUpCheck(check);
    }, 40_000);

    async function refresh() {
      try {
        const dashboard = await api.dashboard(signal);
        if (signal.aborted) return;
        setResult(dashboard);
        if (dashboard.activeReviewEvent?.detectedMonth === FOLLOW_UP_MONTH) {
          window.clearTimeout(deadline);
        } else {
          timer = window.setTimeout(() => void refresh(), 1_000);
        }
      } catch {
        window.clearTimeout(deadline);
        if (!signal.aborted) setExpiredFollowUpCheck(check);
      }
    }

    void refresh();
    return () => {
      controller.abort();
      window.clearTimeout(timer);
      window.clearTimeout(deadline);
    };
  }, [api, childId, followUpEventId, followUpRetry, waitingForAnalysis]);

  async function runFollowUp() {
    if (followUpRequest.current && !followUpRequest.current.signal.aborted) return;
    const controller = new AbortController();
    followUpRequest.current = controller;
    const key = followUpKey.current ??= crypto.randomUUID();
    setFollowUpBusy(true);
    setFollowUpIssue("");
    try {
      const response = await api.runFollowUpDemo(key, controller.signal);
      if (controller.signal.aborted) return;
      if (response.status === "REVIEW_REQUIRED") {
        setFollowUpDraftId(response.analysisId);
      } else if (response.status === "UNAVAILABLE") {
        followUpKey.current = null;
        setFollowUpIssue(followUpUnavailable[response.reasonCode]);
      } else {
        setSubmittedAnalysisId(response.analysisId);
      }
    } catch (failure) {
      if (!controller.signal.aborted) {
        setFollowUpIssue(failure instanceof Error ? failure.message : "후속 분석을 시작하지 못했어요.");
      }
    } finally {
      if (followUpRequest.current === controller) {
        followUpRequest.current = null;
        if (!controller.signal.aborted) setFollowUpBusy(false);
      }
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
          <span className="dash-pill">시연용 저장</span>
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
          <div className="dash-split">
            <DonutChart size={132} thickness={16} label="상품별 월 납입 비율" parts={result.items.map((item, i) => ({ value: item.monthlyAmountKrw, color: chartColors[i % chartColors.length], label: item.productName }))}>
              <strong>{result.confirmedMonthlyContributionKrw == null ? "—" : (result.confirmedMonthlyContributionKrw / 10000).toLocaleString("ko-KR")}</strong><small>만 원 / 월</small>
            </DonutChart>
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
  const event = result.activeReviewEvent;
  const analysisMonths = result.financeSummary.analysisMonths.join(",");
  const atBaseline = analysisMonths === BASELINE_MONTHS;
  const showFollowUp = import.meta.env.DEV && homeFamily?.myRole === "OWNER"
    && (atBaseline || analysisMonths === FOLLOW_UP_MONTHS || Boolean(followUpEventId));
  const canStartFollowUp = atBaseline && !event && !waitingForAnalysis && !followUpDraftId;
  const familyMembers = homeFamily?.members ?? [];
  const connected = consents?.some((consent) => consent.status === "ACTIVE" && consent.consentType === "MYDATA_CONNECTION");
  const investmentType = investmentTypes.find((type) => type.code === profile?.investmentType);
  const featuredItems = featuredPlan?.childId === featuredId ? featuredPlan?.items : undefined;
  const planAmounts = portfolioGroups.map(({ label, color, assetClasses }) => ({
    label, color, value: featuredItems?.reduce((sum, item) =>
      sum + (assetClasses.some((asset) => asset === item.assetClass) ? item.monthlyAmountKrw : 0), 0) ?? 0,
  }));
  const allocationTotal = planAmounts.reduce((sum, group) => sum + group.value, 0);
  const news = [
    ...(event ? [{ key: event.eventId, icon: "spark", title: "AI 코치가 여윳돈 변화를 발견했어요",
      meta: koreanMonth(event.detectedMonth) }] : []),
    ...result.children.filter((child) => child.planId).map((child) => ({
      key: child.childId, icon: "check", title: `${child.displayName} 계획을 확정했어요`, meta: "시연용 계획",
    })),
  ].slice(0, 3);
  const childCount = result.children.length + pendingChildren.length;
  const confirmedCount = result.children.filter((child) => child.planId).length;
  return (
    <>
      <section className="home-hero">
        {featured?.goal ? <>
          <div className="home-hero-top"><div className="home-child-tabs" role="tablist" aria-label="자녀 선택">
            {result.children.map((child) => <button key={child.childId} role="tab" aria-selected={featured.childId === child.childId} className={featured.childId === child.childId ? "active" : ""}
              onClick={() => child.goal ? openChild(child.childId) : openGoal(child.childId)}>{child.displayName}</button>)}
          </div>
            <div className="home-hero-actions">
              <span className="home-members">
                {familyMembers.map((member) => (
                  <span key={member.guardianId} className="home-avatar">{relationshipLabel(member.relationship)}</span>
                ))}
              </span>
              <button type="button" className="home-bell" aria-label="알림 보기" onClick={() => {
                setTab("알림");
                document.getElementById("server-home-tabs")?.scrollIntoView({ behavior: "smooth" });
              }}><Icon name="bell" size={20} /></button>
            </div>
          </div>
          <div className={showFollowUp ? "home-goal home-goal-with-follow-up" : "home-goal"}>
            <h1>{featured.displayName}의<br /><span className="home-goal-date">{koreanMonth(featured.goal.targetDate)}</span></h1>
            {showFollowUp && (
              <button type="button" className="home-follow-up-button"
                disabled={followUpBusy || (!followUpEventId && !canStartFollowUp)}
                onClick={() => {
                  if (followUpEventId) openReview(followUpEventId);
                  else void runFollowUp();
                }}>
                {followUpBusy ? "분석 중…" : "3개월 후"}
              </button>
            )}
          </div>
          <TimelineBars ratio={null} start="계획 시작" end={featured.goal.goalName} />
          <div className="home-progress">
            <span>적립 현황 미집계</span>
            <p>목표 {money(featured.goal.targetAmountKrw)}</p>
          </div>
          {featured.forecast?.expectedAmountKrw != null && <ForecastNotice
            title={<>이대로면 {koreanMonth(featured.goal.targetDate)}에 <b>{money(featured.forecast.expectedAmountKrw)}</b> 예상</>}
            description={featured.forecast.expectedAmountKrw >= featured.goal.targetAmountKrw
              ? "목표 달성 전망이에요" : "목표까지 추가 준비가 필요해요"} />}
        </> : <div className="home-welcome">
          <span className="eyebrow">WON FAMILY · 우리 가족의 자산</span>
          <h1>우리 아이의 내일,<br />함께 준비하고 있어요.</h1>
          <p>작은 준비를 한곳에서 차근차근 살펴보세요.</p>
        </div>}
      </section>
      <section className="home-sheet">
        <div className="home-todos">
          <h2>새 제안 <b>{event ? 1 : 0}</b></h2>
          {event ? <AiBanner
            title={event.direction === "DECREASE" ? "최근 3개월, 월 가용금액이 줄었어요" : "월 가용금액이 늘었어요"}
            description={featured ? `${featured.displayName}의 월 납입 계획을 살펴볼까요?` : "가계 변화를 확인해 보세요."}
            onClick={() => openReview(event.eventId)} />
            : <>
              <p className="small muted" role="status">
                {followUpBusy ? "2026년 1~3월 거래를 분석하고 있어요."
                  : followUpCheck === "waiting" ? "후속 분석을 확정했어요. 새 제안을 확인하고 있어요."
                  : followUpCheck === "retry" ? "아직 새 제안이 확인되지 않았어요."
                  : "새 제안이 없어요."}
              </p>
              {followUpCheck === "retry" && (
                <Button variant="text" onClick={() => retryFollowUp((value) => value + 1)}>새 제안 다시 조회</Button>
              )}
            </>}
          {followUpIssue && <p className="small muted" role="alert">{followUpIssue}</p>}
          {!event && followUpDraftId && (
            <Notice>후속 분석에 직접 확인이 필요한 거래가 있어요.
              <Button variant="text" onClick={() => openFollowUpDraft(followUpDraftId)}>거래 내역 확인하기</Button>
            </Notice>
          )}
        </div>
        {featured?.goal && (
          <Card className="home-card">
            <div className="home-card-head">
              <span>{featured.displayName}의 포트폴리오</span>
              <span className="muted">{featured.goal.goalName}</span>
            </div>
            <BigNumber value={featured.confirmedMonthlyContributionKrw == null ? "—" : (featured.confirmedMonthlyContributionKrw / 10000).toLocaleString("ko-KR", { maximumFractionDigits: 2 })}
              unit="만 원 / 월" />
            {allocationTotal > 0 && <>
              <RatioBar label="상품 종류별 월 납입 비율" parts={planAmounts} />
              <div className="home-legend">
                {planAmounts.map(({ label, value }) => (
                  <LegendItem key={label} label={label} value={`${Math.round(value / allocationTotal * 100)}%`} />
                ))}
              </div>
            </>}
            <Button variant="secondary" onClick={() => openChild(featured.childId)}>계획 자세히 보기</Button>
          </Card>
        )}
        <Card className="home-card integrated-family-summary">
          <div className="home-card-head">
            <span>우리 가족 전체</span>
            {investmentType && <Pill tone="sky">{investmentType.name}</Pill>}
          </div>
          <div className={`home-family-number${result.overBudget ? " home-negative" : ""}`}>
            <BigNumber value={(result.remainingKrw / 10000).toLocaleString("ko-KR", { maximumFractionDigits: 2 })}
              unit="만 원 남은 여유 / 월" />
          </div>
          <RatioBar label="월 가용금액 중 자녀 계획 비율" parts={[
            { value: result.householdMonthlyContributionKrw, color: "var(--color-primary)", label: "자녀 계획 합계" },
            { value: Math.max(0, result.remainingKrw), color: "var(--color-gray-bg)", label: "남은 여유" },
          ]} />
          <div className="home-rows">
            <KeyValueRow label="월 가용금액" value={money(result.financeSummary.monthlyAvailableKrw)} />
            <KeyValueRow label={`자녀 계획 합계 (${confirmedCount}/${result.children.length}명)`} value={money(result.householdMonthlyContributionKrw)} />
          </div>
          <Button variant="text" onClick={openAnalysis}>분석 결과 보기 · 다시 확정</Button>
        </Card>
        <HomeNews items={news} />
      </section>
      <section className="home-manage">
        <div className="home-manage-heading"><h2>가족·계획 관리</h2></div>
        <Card className="home-card">
          <div className="home-card-head">
            <span className="home-card-title"><span className="home-news-icon"><Icon name="family" size={18} /></span>우리 가족</span>
            {homeFamily && <Pill tone="sky">가족 연결 완료</Pill>}
          </div>
          <div className="home-rows">
            {familyMembers.map((member) => (
              <KeyValueRow key={member.guardianId} label={`보호자 · ${relationshipLabel(member.relationship)}`}
                value={member.guardianId === family.guardianId && connected !== undefined
                  ? connected ? "마이데이터 연결" : "연결 전" : "가족 연결"} />
            ))}
            {homeFamily && familyMembers.length === 1 && <KeyValueRow label="배우자"
              value={homeFamily.pendingInvitation?.status === "PENDING" ? "초대 수락 대기" : "초대 전"} />}
            {registeredChildren.map((child) => (
              <KeyValueRow key={child.childId} label={`자녀 · ${child.displayName}`} value={child.birthDate} />
            ))}
          </div>
        </Card>
        <div className="home-manage-subheading">
          <h3>자녀별 계획</h3>
          <Pill tone="sky">{childCount ? `${confirmedCount}/${childCount}명 계획` : "자녀 등록 전"}</Pill>
        </div>
        {childCount === 0 && (
          <Card className="home-card home-empty">
            <span className="home-news-icon"><Icon name="goal" size={18} /></span>
            <strong>꿈을 준비할 계획을 만들어볼까요?</strong>
            <p className="home-card-note">자녀를 등록하고 목표를 세워요.</p>
          </Card>
        )}
        {result.children.map((child) => (
          <Card className="home-card" key={child.childId}>
            <ServerChildPlan child={child} />
            <Button variant="secondary" onClick={() => child.goal ? openChild(child.childId) : openGoal(child.childId)}>
              {child.goal ? "계획 보기" : `${child.displayName} 목표 설정하기`}
            </Button>
          </Card>
        ))}
        {pendingChildren.map((child) => (
          <Card className="home-card" key={child.id}>
            <div className="home-card-head"><span>{child.name}</span><Pill tone="outline">목표 없음</Pill></div>
            <Button variant="secondary" onClick={() => openGoal(child.id)}>{child.name} 목표 설정하기</Button>
          </Card>
        ))}
        <div id="server-home-tabs" className="home-tabs">
          <Tabs options={["현황", "알림", "AI 코치"]} value={tab} onChange={setTab} />
        </div>
        <Card className="home-card">
          <div className="home-card-head">
            <span className="home-card-title">
              <span className="home-news-icon"><Icon name={tab === "현황" ? "chart" : tab === "알림" ? "bell" : "spark"} size={18} /></span>
              {tab === "현황" ? "적립 현황" : tab === "알림"
                ? featured ? "계획을 시연용으로 저장했어요." : "아직 확정한 계획이 없어요."
                : "우리 가족의 속도로 준비해요."}
            </span>
          </div>
          <p className="home-card-note">{tab === "현황" ? "시연에서는 실제 상품 가입·납입·투자 내역을 집계하지 않아요."
            : tab === "알림" ? featured ? "선택한 포트폴리오는 계획 상세에서 다시 볼 수 있어요." : "계획을 확정하면 여기에서 확인할 수 있어요."
            : "가족 상황이 달라지면 월 가용금액과 납입 계획을 다시 살펴보세요."}</p>
          {event && tab !== "현황" && <Button variant="text" onClick={() => openReview(event.eventId)}>가계 변화 확인하기</Button>}
        </Card>
        <p className="home-mock-note">시연용 데이터예요.<br />실제 상품 가입·납입·거래는 이루어지지 않아요.</p>
      </section>
      {footer(featured ? "내 계획 한눈에 보기" : "자녀 목표 설정하기", () => featured ? openChild(featured.childId) : openGoal())}
    </>
  );
}

const portfolioGroups = [
  { label: "예금", color: "var(--color-primary)", assetClasses: ["CASH"] },
  { label: "적금", color: "var(--color-primary-mid)", assetClasses: ["SAVINGS"] },
  { label: "펀드", color: "var(--color-primary-soft)", assetClasses: ["BOND_FUND", "EQUITY_FUND"] },
  { label: "보험", color: "var(--color-level-below)", assetClasses: ["INSURANCE"] },
] as const;

function relationshipLabel(relationship: GuardianRelationship | null) {
  return relationship === "MOTHER" ? "엄마" : relationship === "FATHER" ? "아빠" : "보호자";
}

function koreanMonth(date: string) {
  const [year, month] = date.split("-");
  return year && month ? `${year}년 ${Number(month)}월` : date;
}

const chartColors = ["var(--color-primary)", "var(--color-primary-mid)", "var(--color-primary-strong)", "var(--color-primary-soft)", "var(--color-level-below)"];

function ServerChildPlan({ child }: { child: DashboardChild }) {
  return <>
    <div className="home-card-head"><span>{child.displayName}{child.goal ? ` · ${child.goal.goalName}` : ""}</span><Pill tone={child.planId ? "sky" : "outline"}>{child.planId ? "계획 확정" : child.goal ? "목표 설정됨" : "목표 없음"}</Pill></div>
    {child.goal ? <>
      <BigNumber value={child.confirmedMonthlyContributionKrw === null ? "—" : (child.confirmedMonthlyContributionKrw / 10000).toLocaleString("ko-KR", { maximumFractionDigits: 2 })} unit="만 원 / 월" />
      <RatioBar label="목표 대비 예상 금액" parts={[
        { value: Math.min(child.goal.targetAmountKrw, child.forecast?.expectedAmountKrw ?? 0), color: "var(--color-primary)", label: "예상" },
        { value: Math.max(0, child.goal.targetAmountKrw - (child.forecast?.expectedAmountKrw ?? 0)), color: "var(--color-gray-bg)", label: "남은 목표" },
      ]} />
      <div className="home-rows">
        <KeyValueRow label="목표 금액" value={money(child.goal.targetAmountKrw)} />
        <KeyValueRow label="목표일" value={koreanMonth(child.goal.targetDate)} />
        {child.forecast?.expectedAmountKrw != null && (
          <KeyValueRow label={`예상 ${money(child.forecast.expectedAmountKrw)}`}
            value={child.forecast.expectedAmountKrw >= child.goal.targetAmountKrw ? "달성 전망" : "추가 준비 필요"} className="is-accent" />
        )}
      </div>
    </> : <p className="home-card-note">아직 목표가 없어요. 가용금액을 보면서 목표와 월 납입액을 정해요.</p>}
  </>;
}
