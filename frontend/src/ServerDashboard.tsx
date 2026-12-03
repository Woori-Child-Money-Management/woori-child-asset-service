import { useEffect, useMemo, useState } from "react";
import { BigNumber, Button, Card, Notice, RatioBar } from "./components";
import { financeApi, type DashboardChild, type DashboardDetail, type DashboardSummary, type ServerFamily } from "./be2FinanceApi";
import { money } from "./model";

export function ServerDashboard({ family, childId, openChild, openGoal, openAnalysis, openCatalog, back }: {
  family: ServerFamily;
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
        <section className="home-hero">
          <div className="home-welcome"><h1>{result.displayName}의 계획을<br />한눈에 살펴보세요.</h1></div>
        </section>
        <section className="home-sheet">
          <ServerChildPlan child={result} />
          {result.items.map((item) => (
            <Card className="home-card" key={item.productId}>
              <strong>{item.productName}</strong>
              <p>{item.providerName}</p>
              <p>월 {money(item.monthlyAmountKrw)} · {item.allocationPercent}%</p>
              {item.termMonths !== null && <p>납입기간 {item.termMonths}개월</p>}
            </Card>
          ))}
          <Button variant="text" onClick={back}>홈으로 돌아가기</Button>
        </section>
      </>
    );
  }
  return (
    <>
      <section className="home-hero">
        <div className="home-welcome">
          <span className="eyebrow">WON FAMILY · 우리 가족의 자산</span>
          <h1>우리 아이의 내일,<br />함께 준비하고 있어요.</h1>
        </div>
      </section>
      <section className="home-sheet">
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
          <p>월 가용금액 {money(result.financeSummary.monthlyAvailableKrw)}</p>
          <p>자녀 계획 합계 {money(result.householdMonthlyContributionKrw)}</p>
          <Button variant="text" onClick={openAnalysis}>분석 결과 보기 · 다시 확정</Button>
        </Card>
        {result.activeReviewEvent && <Notice>
          {result.activeReviewEvent.detectedMonth} 가구 가용금액이 {result.activeReviewEvent.direction === "DECREASE" ? "줄었어요." : "늘었어요."}
        </Notice>}
        <Button variant="text" onClick={openCatalog}>BE3 상품 탐색</Button>
        <h2>자녀별 계획</h2>
        {result.children.length === 0 && <Notice>등록된 자녀가 없어요.</Notice>}
        {result.children.map((child) => (
          <Card className="home-card" key={child.childId}>
            <ServerChildPlan child={child} />
            <Button variant="text" onClick={() => child.goal ? openChild(child.childId) : openGoal(child.childId)}>
              {child.goal ? "계획 자세히 보기" : `${child.displayName} 목표 설정하기`}
            </Button>
          </Card>
        ))}
        <Button variant="text" onClick={() => openGoal()}>새 자녀 목표 설정하기</Button>
      </section>
    </>
  );
}

function ServerChildPlan({ child }: { child: DashboardChild }) {
  return (
    <>
      <h3>{child.displayName}</h3>
      {child.goal ? <>
        <strong>{child.goal.goalName}</strong>
        <p>월 확정 납입액 {child.confirmedMonthlyContributionKrw === null ? "—" : money(child.confirmedMonthlyContributionKrw)}</p>
        <p>목표 {money(child.goal.targetAmountKrw)} · {child.goal.targetDate}</p>
        <p>목표일 전망 {child.forecast?.expectedAmountKrw == null ? "확인 불가" : money(child.forecast.expectedAmountKrw)}</p>
        {child.forecast?.shortfallKrw != null && <p>예상 부족액 {money(child.forecast.shortfallKrw)}</p>}
      </> : <p>아직 목표가 없어요.</p>}
    </>
  );
}
