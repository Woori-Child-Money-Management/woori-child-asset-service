import { ServerPlanHistory } from "./ServerReviewFlow";
import { useEffect, useMemo, useState } from "react";
import { BigNumber, Button, Card, DonutChart, ForecastNotice, Icon, KeyValueRow, Notice, Pill, RatioBar } from "./components";
import { financeApi, type DashboardChild, type DashboardDetail, type DashboardSummary, type ServerFamily } from "./be2FinanceApi";
import { money } from "./model";
import type { FlowProps } from "./Registration";

export function ServerDashboard({ family, childId, openChild, openGoal, openAnalysis, openCatalog, back, footer, openReview }: {
  family: ServerFamily;
  openReview: (eventId: string) => void;
  footer: FlowProps["footer"];
  childId?: string;
  openChild: (childId: string) => void;
  openGoal: (childId?: string) => void;
  openAnalysis: () => void;
  openCatalog: () => void;
  back: () => void;
}) {
  const api = useMemo(() => financeApi(family.guardianId, family.familyId), [family.guardianId, family.familyId]);
  const [result, setResult] = useState<DashboardSummary | DashboardDetail>();
  const [issue, setIssue] = useState("");
  const [version, retry] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    const request = childId ? api.dashboardChild(childId, controller.signal) : api.dashboard(controller.signal);
    request.then((value) => { if (!controller.signal.aborted) setResult(value); })
      .catch((error: unknown) => {
        if (!controller.signal.aborted) setIssue(error instanceof Error ? error.message : "조회에 실패했어요.");
      });
    return () => controller.abort();
  }, [api, childId, version]);

  if (issue) return <Card><Notice warning>{issue}</Notice>
    <Button onClick={() => { setIssue(""); retry((value) => value + 1); }}>다시 조회하기</Button></Card>;
  if (!result) return <p role="status">확정 계획을 조회하고 있어요.</p>;
  if ("items" in result) {
    return (
      <>
        <div className="dash-pills"><span className="dash-pill is-strong">확정한 계획</span><span className="dash-pill">시연용</span></div>
        <h1 className="dash-title">{result.displayName}의 <span>{result.goal?.goalName ?? "목표"}</span><br />이렇게 준비해요</h1>
        <section className="dash-card">
          <span className="dash-label">{result.goal?.targetDate} 예상 수령액</span>
          <BigNumber value={result.forecast?.expectedAmountKrw == null ? "—" : (result.forecast.expectedAmountKrw / 10000).toLocaleString("ko-KR", { maximumFractionDigits: 0 })} unit="만 원" />
          <RatioBar label="목표 대비 예상 금액" parts={[
            { value: Math.min(result.goal?.targetAmountKrw ?? 0, result.forecast?.expectedAmountKrw ?? 0), color: "var(--color-primary)", label: "예상" },
            { value: Math.max(0, (result.goal?.targetAmountKrw ?? 0) - (result.forecast?.expectedAmountKrw ?? 0)), color: "var(--color-gray-bg)", label: "남은 목표" },
          ]} />
          <div className="dash-progress-labels"><span>목표일 {result.goal?.targetDate}</span><span>목표 {money(result.goal?.targetAmountKrw ?? 0)}</span></div>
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
          <div><span>목표일</span><span>{result.goal?.targetDate ?? "—"}</span></div>
          <div><span>예상 부족액</span><span>{result.forecast?.shortfallKrw == null ? "—" : money(result.forecast.shortfallKrw)}</span></div>
        </section>
        <details className="dash-card scope-details"><summary>상품별 납입 조건</summary>
          {result.items.map((item) => <div className="home-rows" key={item.productId}>
            <KeyValueRow label={item.productName} value={money(item.monthlyAmountKrw)} />
            <p className="small muted">{item.providerName} · {item.allocationPercent}%{item.termMonths !== null && ` · 납입기간 ${item.termMonths}개월`}</p>
          </div>)}
        </details>
        {result.goal && <ServerPlanHistory family={family} goalId={result.goal.goalId} />}
        <p className="flow-note is-left">시연용 계획이에요. 실제 상품 가입·납입·거래는 이루어지지 않아요.</p>
        {footer("홈에서 내 계획 확인하기", back)}
      </>
    );
  }
  const featured = result.children.find((child) => child.planId && child.goal);
  return (
    <>
      <section className="home-hero">
        {featured?.goal ? <>
          <div className="home-hero-top"><div className="home-child-tabs" aria-label="자녀별 계획">
            {result.children.map((child) => <button key={child.childId} className={featured.childId === child.childId ? "active" : ""}
              onClick={() => child.goal ? openChild(child.childId) : openGoal(child.childId)}>{child.displayName}</button>)}
          </div></div>
          <div className="home-goal"><h1>{featured.displayName}의<br /><span className="home-goal-date">{featured.goal.targetDate}</span></h1></div>
          <div className="home-progress"><BigNumber size="display" value={featured.confirmedMonthlyContributionKrw == null ? "—" : (featured.confirmedMonthlyContributionKrw / 10000).toLocaleString("ko-KR")} unit="만 원 / 월" /><p>{featured.goal.goalName} · 목표 {money(featured.goal.targetAmountKrw)}</p></div>
          {featured.forecast?.expectedAmountKrw != null && <ForecastNotice title={<>이대로면 목표일에 <b>{money(featured.forecast.expectedAmountKrw)}</b> 예상</>} description="확정한 계획의 예상 금액이에요" />}
        </> : <div className="home-welcome">
          <span className="eyebrow">WON FAMILY · 우리 가족의 자산</span>
          <h1>우리 아이의 내일,<br />함께 준비하고 있어요.</h1>
          <p>작은 준비를 한곳에서 차근차근 살펴보세요.</p>
        </div>}
      </section>
      <section className="home-sheet">
        <div className="home-todos"><h2>새 제안 <b>{result.activeReviewEvent ? 1 : 0}</b></h2>
          {result.activeReviewEvent ? <button className="home-todo" onClick={() => openReview(result.activeReviewEvent!.eventId)}><span><strong>AI와 납입 계획을 다시 살펴보세요</strong><small>{result.activeReviewEvent.detectedMonth} 가용금액에 변화가 있어요.</small></span><Icon name="arrow" size={18} /></button>
            : <p className="small muted">새 제안이 없어요.</p>}
        </div>
        <div className="home-manage-subheading"><h3>우리 가족 전체</h3><Pill tone="sky">가구 재무 분석 확정</Pill></div>
        <Card className="home-card integrated-family-summary">
          <div className="home-card-head"><span>우리 가족 전체</span></div>
          <div className={`home-family-number${result.overBudget ? " home-negative" : ""}`}>
            <BigNumber value={(result.remainingKrw / 10000).toLocaleString("ko-KR", { maximumFractionDigits: 2 })}
              unit="만 원 남은 여유 / 월" />
          </div>
          <RatioBar label="월 가용금액 중 자녀 계획 비율" parts={[
            { value: result.householdMonthlyContributionKrw, color: "var(--color-primary)", label: "자녀 계획 합계" },
            { value: Math.max(0, result.remainingKrw), color: "var(--color-primary-soft)", label: "남은 여유" },
          ]} />
          <div className="home-rows">
            <KeyValueRow label="월 가용금액" value={money(result.financeSummary.monthlyAvailableKrw)} />
            <KeyValueRow label="자녀 계획 합계" value={money(result.householdMonthlyContributionKrw)} />
          </div>
          <Button variant="text" onClick={openAnalysis}>분석 결과 보기 · 다시 확정</Button>
        </Card>
        {result.activeReviewEvent && <Notice>
          {result.activeReviewEvent.detectedMonth} 가구 가용금액이 {result.activeReviewEvent.direction === "DECREASE" ? "줄었어요." : "늘었어요."}
        </Notice>}
        <div className="home-manage-subheading"><h3>자녀별 계획</h3><Pill tone="sky">{result.children.filter((child) => child.planId).length}/{result.children.length}명 계획</Pill></div>
        {result.children.length === 0 && <Notice>등록된 자녀가 없어요.</Notice>}
        {result.children.map((child) => (
          <Card className="home-card" key={child.childId}>
            <ServerChildPlan child={child} />
            <Button variant="secondary" onClick={() => child.goal ? openChild(child.childId) : openGoal(child.childId)}>
              {child.goal ? "계획 자세히 보기" : `${child.displayName} 목표 설정하기`}
            </Button>
          </Card>
        ))}
        <Button variant="secondary" onClick={() => openGoal()}>새 자녀 목표 설정하기</Button>
        <div className="home-shortcuts"><button onClick={openCatalog}><Icon name="wallet" size={18} />상품 둘러보기</button><button onClick={openAnalysis}><Icon name="chart" size={18} />가구 재무 분석</button></div>
        <p className="home-mock-note">시연용 데이터예요.<br />실제 상품 가입·납입·거래는 이루어지지 않아요.</p>
      </section>
      {footer(featured ? "내 계획 한눈에 보기" : "자녀 목표 설정하기", () => featured ? openChild(featured.childId) : openGoal())}
    </>
  );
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
        <KeyValueRow label="목표일" value={child.goal.targetDate} />
        <KeyValueRow label="목표일 전망" value={child.forecast?.expectedAmountKrw == null ? "확인 불가" : money(child.forecast.expectedAmountKrw)} className="is-accent" />
        {child.forecast?.shortfallKrw != null && <KeyValueRow label="예상 부족액" value={money(child.forecast.shortfallKrw)} />}
      </div>
    </> : <p className="home-card-note">아직 목표가 없어요. 가용금액을 보면서 목표와 월 납입액을 정해요.</p>}
  </>;
}
