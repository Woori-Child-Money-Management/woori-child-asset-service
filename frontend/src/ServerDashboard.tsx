import ServerHome from "./ServerHome";
import { ServerPlanHistory } from "./ServerReviewFlow";
import { useEffect, useMemo, useRef, useState } from "react";
import { AiBanner, BigNumber, Button, Card, DonutChart, Icon, Notice } from "./components";
import { financeApi, previewTotals, type AnalysisDraft, type DashboardDetail, type DashboardSummary, type ServerFamily, type ServerFamilyDetail, type ServerConsent, type InvestmentProfile } from "./be2FinanceApi";
import { money, type Child, type WonService } from "./model";
import type { FlowProps } from "./Registration";

export function ServerDashboard({ family, childId, openChild, openGoal, openAnalysis, back, footer, openReview, pendingChildren, selectedChildId, onSelectChild, openService, openCapsule, followUpDraft, onFollowUpDraft, openFollowUp, reviewWaitUntil }: {
  selectedChildId?: string;
  onSelectChild: (id: string) => void;
  openService: (key: WonService) => void;
  openCapsule: (id: string) => void;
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
}) {
  const api = useMemo(() => financeApi(family.guardianId, family.familyId), [family.guardianId, family.familyId]);
  const [result, setResult] = useState<DashboardSummary | DashboardDetail>();
  const [startingFollowUp, setStartingFollowUp] = useState(false);
  const [followUpError, setFollowUpError] = useState("");
  const followUpKey = useRef<string | null>(null);
  const [waitingForReview, setWaitingForReview] = useState(() => reviewWaitUntil > Date.now());
  const [issue, setIssue] = useState("");
  const [version, retry] = useState(0);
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
        setResult(updated);
        if (updated.activeReviewEvent) {
          setWaitingForReview(false);
          return;
        }
      } catch {
        if (controller.signal.aborted) return;
      }
      if (Date.now() < reviewWaitUntil) timer = setTimeout(checkForReview, 1500);
      else setWaitingForReview(false);
    }
    timer = setTimeout(checkForReview, 1500);
    return () => { controller.abort(); clearTimeout(timer); };
  }, [api, childId, reviewWaitUntil]);

  async function startFollowUp() {
    setStartingFollowUp(true);
    setFollowUpError("");
    try {
      const key = followUpKey.current ??= crypto.randomUUID();
      const draft = await api.startPeriod(key, "FOLLOW_UP");
      followUpKey.current = null;
      if ("reasonCode" in draft) {
        setFollowUpError("재분석할 자료가 부족해요. 금융정보 연결을 확인해 주세요.");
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
  if (!result || (childId ? !("items" in result) || result.childId !== childId : "items" in result)) return <p role="status">확정 계획을 조회하고 있어요.</p>;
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
  const isOwner = homeFamily?.myRole === "OWNER";
  const featured = result.children.find((child) => child.planId && child.goal);
  const event = isOwner ? result.activeReviewEvent : null;
  const followUpConfirmed = result.financeSummary.analysisMonths.some((month) => month >= "2027-02");
  const showFollowUp = import.meta.env.DEV && isOwner && Boolean(featured) && !event && !followUpConfirmed;
  const provisionalDecrease = followUpDraft
    && followUpDraft.reviewGroups.every((group) => group.classification !== "INCLUDED" || group.totalKrw !== null)
    && previewTotals(followUpDraft, {}).monthlyAvailableKrw < result.financeSummary.monthlyAvailableKrw;
  const followUpControls = <>
    {!event && !followUpDraft && waitingForReview && <p role="status">확정한 가구 재무 분석에서 여윳돈 변화를 확인하고 있어요.</p>}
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
  </>;
  return <ServerHome summary={result} isOwner={isOwner} followUpControls={followUpControls} pendingChildren={pendingChildren} profile={profile}
    selectedChildId={selectedChildId} onSelectChild={onSelectChild} openChild={openChild} openGoal={openGoal}
    openAnalysis={openAnalysis} openReview={openReview} openService={openService} openCapsule={openCapsule} footer={footer} />;
}

function koreanMonth(date: string) {
  const [year, month] = date.split("-");
  return year && month ? `${year}년 ${Number(month)}월` : date;
}

const chartColors = ["var(--color-primary)", "var(--color-primary-mid)", "var(--color-primary-strong)", "var(--color-primary-soft)", "var(--color-level-below)"];
