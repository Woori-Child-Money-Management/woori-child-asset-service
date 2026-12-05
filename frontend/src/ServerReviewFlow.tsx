import { Fragment, useEffect, useMemo, useRef, useState } from "react";
import { AccentTitle, AgentBubble, AgentCaption, AgentCard, AgentChoices, AgentCompareRow, AgentFlow, AgentNumber, AgentProductRow, AgentProgress, AgentTag, AgentTrendBars, Button, KeyValueRow, Notice } from "./components";
import { financeApi, type DashboardSummary, type ServerFamily } from "./be2FinanceApi";
import { reviewApi, type ReviewDecision, type ReviewEvent, type ReviewOption, type ChangeHistory } from "./be4ReviewApi";
import { man, money } from "./model";
import { WonField } from "./PlanControls";
import type { FlowProps } from "./Registration";

export type ServerReviewStage = "surplus-proposal" | "replan-compare" | "replan-products" | "replan-complete";

export default function ServerReviewFlow({ family, eventId, back, footer, stage, setStage, onBusyChange }: {
  family: ServerFamily; eventId: string; back: () => void; footer: FlowProps["footer"];
  stage: ServerReviewStage; setStage: (stage: ServerReviewStage) => void; onBusyChange: (busy: boolean) => void;
}) {
  const api = useMemo(() => reviewApi(family), [family]);
  const [event, setEvent] = useState<ReviewEvent>();
  const [household, setHousehold] = useState<DashboardSummary>();
  const [canApply, setCanApply] = useState(false);
  const [child, setChild] = useState("");
  const [amount, setAmount] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [selected, setSelected] = useState("");
  const [edits, setEdits] = useState<Record<string, number>>({});
  const [decision, setDecision] = useState<ReviewDecision>();
  const [retry, setRetry] = useState(0);
  const applying = useRef<{ id: string; key: string } | undefined>(undefined);
  useEffect(() => {
    const controller = new AbortController(); let timer: ReturnType<typeof setTimeout>;
    async function load() {
      try {
        const finance = financeApi(family.guardianId, family.familyId);
        const [detail, dashboard, membership] = await Promise.all([
          api.detail(eventId, child || undefined, controller.signal),
          finance.dashboard(controller.signal),
          finance.family(controller.signal),
        ]);
        if (controller.signal.aborted) return;
        setEvent(detail); setHousehold(dashboard); setCanApply(membership.myRole === "OWNER");
        setError("");
        if (detail.review?.proposalStatus === "PREPARING") timer = setTimeout(() => void load(), 1500);
      } catch (reason) { if (!controller.signal.aborted) setError(reason instanceof Error ? reason.message : "검토를 조회하지 못했어요."); }
    }
    void load(); return () => { controller.abort(); clearTimeout(timer); };
  }, [api, eventId, child, retry, family]);
  async function execute(action: () => Promise<void>) {
    if (busy) return;
    onBusyChange(true);
    setBusy(true); setError("");
    try { await action(); } catch (reason) { setError(reason instanceof Error ? reason.message : "요청을 처리하지 못했어요."); }
    finally { setBusy(false); onBusyChange(false); }
  }
  const review = event?.review;
  const currentReview = review?.childId === child && review.revisedMonthlyBudgetKrw === Number(amount) ? review : undefined;
  const option = currentReview?.options.find((candidate) => candidate.optionId === selected);
  const readyOptions = currentReview?.proposalStatus === "READY" ? currentReview.options : [];
  const eligibleChildren = household?.children.filter((row) => row.goal && row.planId) ?? [];
  const preparing = currentReview?.proposalStatus === "PREPARING";
  const busyOrPreparing = busy || preparing;
  function showStage(next: ServerReviewStage) {
    setError("");
    setStage(next);
    window.scrollTo(0, 0);
  }
  const target = household?.children.find((candidate) => candidate.childId === child);
  const validBudget = /^\d+$/.test(amount) && Number.isSafeInteger(Number(amount)) && Number(amount) >= 0 && Number(amount) < (target?.confirmedMonthlyContributionKrw ?? 0);
  async function calculate() {
    if (!validBudget || !canApply) return;
    setSelected(""); setEdits({}); setDecision(undefined);
    await api.calculate(eventId, child, Number(amount)); setRetry((n) => n + 1);
  }
  async function apply() {
    if (!canApply || !option?.canConfirm || Object.keys(edits).length) return;
    if (applying.current?.id !== option.optionId) applying.current = { id: option.optionId, key: crypto.randomUUID() };
    const result = await api.apply(eventId, option.optionId, applying.current.key);
    setDecision(result);
    if (result.approvalStatus === "APPLIED") showStage("replan-complete");
  }
  const unchanged = event?.status === "KEPT";
  if (decision?.approvalStatus === "APPLIED" || (event && event.status !== "OPEN")) return <AgentFlow>
    <span className="agent-done-pill">{unchanged ? "현재 계획 유지" : "월 납입 조정 · 저장 완료"}</span>
    <AccentTitle lines={unchanged ? ["지금 계획을", "그대로 유지해요"] : ["우리 가족의", <>월 납입 부담을<br />줄였어요.</>]} />
    {!unchanged && (option ? <AgentCard>
      <AgentNumber accent value={man(option.comparison.afterMonthlyKrw).replace("만", "")} unit="만 원 / 월"
        caption={`${money(option.comparison.beforeMonthlyKrw)}에서 ${money(option.comparison.beforeMonthlyKrw - option.comparison.afterMonthlyKrw)} 줄었어요`} />
      <div className="agent-divider" />
      {option.comparison.changes.map((change, index) => (
        <AgentCompareRow key={change.planItemId} label={<span className="agent-row-name">{change.productName ?? `변경 상품 ${index + 1}`}</span>}
          before={man(change.beforeMonthlyKrw)} after={money(change.afterMonthlyKrw)} accent />
      ))}
    </AgentCard> : <Notice>홈에서 저장된 감액 이력을 확인해 주세요.</Notice>)}
    {unchanged && household && <AgentCard>
      <AgentNumber label="지금 월 납입액" value={man(household.householdMonthlyContributionKrw).replace("만", "")} unit="만 원 / 월"
        caption="상품과 납입액은 그대로예요" />
      {eligibleChildren.map((row) => {
        const expected = row.forecast?.expectedAmountKrw;
        const ratio = row.goal && row.goal.targetAmountKrw > 0 && expected != null ? (expected / row.goal.targetAmountKrw) * 100 : null;
        return <Fragment key={row.childId}>
          <div className="agent-divider" />
          <AgentCompareRow label={`${row.displayName}의 ${row.goal?.goalName ?? "목표"}`}
            after={ratio == null ? "—" : `목표의 ${Math.round(ratio * 10) / 10}%`} accent />
        </Fragment>;
      })}
    </AgentCard>}
    <AgentBubble>{unchanged
      ? <>이번 제안은 닫을게요.<br />변화가 또 생기면 홈에서 알려드릴게요.</>
      : <>계획에 반영했어요.<br />가족 보호자도 바뀐 계획을 볼 수 있어요.</>}</AgentBubble>
    {footer(unchanged ? "홈으로 돌아가기" : "홈에서 변경 계획 확인하기", back)}
  </AgentFlow>;
  const decrease = event?.direction === "DECREASE";
  const comparing = stage === "replan-compare";
  const reviewingResult = stage === "replan-products";
  const canReview = !!decrease && eligibleChildren.length > 0;
  const nextOption = option?.canConfirm ? option : readyOptions.find((candidate) => candidate.canConfirm);

  const openCompare = () => {
    if (!child && eligibleChildren.length === 1) setChild(eligibleChildren[0].childId);
    showStage("replan-compare");
  };
  const errorNotice = error && <Notice warning>{error}<Button variant="text" onClick={() => setRetry((n) => n + 1)}>다시 조회하기</Button></Notice>;
  const pendingNotice = decision?.approvalStatus === "PENDING" && <Notice>계획 변경 확인을 기다리고 있어요.</Notice>;
  const ownerNotice = decrease && !canApply && <Notice>변경한 계획은 모임장이 확정할 수 있어요.</Notice>;

  if (reviewingResult) return <AgentFlow>
    <AccentTitle lines={["월 납입 부담을 줄인", "계획을 확인해요"]} />
    {errorNotice}{pendingNotice}
    {option && target?.goal && option.comparison.afterExpectedAmountKrw != null && (() => {
      const goal = target.goal!;
      const expected = option.comparison.afterExpectedAmountKrw!;
      const ratio = goal.targetAmountKrw > 0 ? (expected / goal.targetAmountKrw) * 100 : 0;
      return <AgentCard title={`${target.displayName}의 ${goal.goalName}`}
        aside={<span className="agent-caption">목표 {money(goal.targetAmountKrw)}</span>}>
        <AgentNumber label="목표일 예상 금액" value={man(expected).replace("만", "")} unit="만 원"
          caption={option.comparison.beforeExpectedAmountKrw != null ? `지금 계획이면 ${money(option.comparison.beforeExpectedAmountKrw)}` : undefined} />
        <AgentProgress ratio={ratio} left={`목표의 ${Math.round(ratio * 10) / 10}%`}
          right={expected < goal.targetAmountKrw ? `${money(goal.targetAmountKrw - expected)} 부족` : "목표 달성"} />
      </AgentCard>;
    })()}
    {option && <OptionCard option={option} householdMonthly={household?.householdMonthlyContributionKrw}
      showForecast={!(target?.goal && option.comparison.afterExpectedAmountKrw != null)} />}
    {option && <details className="agent-card agent-edit">
      <summary>금액 직접 고치기</summary>
      {option.comparison.changes.map((change, index) => (
        <WonField key={change.planItemId} label={`${change.productName ?? `변경 상품 ${index + 1}`} 월 납입액`}
          value={String(edits[change.planItemId] ?? change.afterMonthlyKrw)}
          onError={setError} onChange={(value) => { if (!busy) setEdits({ ...edits, [change.planItemId]: Number(value) }); }} />
      ))}
      <Button variant="secondary" disabled={busy || !Object.keys(edits).length} onClick={() => void execute(async () => {
        if (!currentReview) return;
        const next = await api.preview(eventId, currentReview.reviewId, edits);
        setEvent(await api.detail(eventId, child)); setSelected(next.optionId); setEdits({});
      })}>바꾼 금액으로 다시 계산하기</Button>
    </details>}
    {ownerNotice}
    <AgentCaption>시연용 계산이에요. 실제 가입·거래는 일어나지 않아요.</AgentCaption>
    {footer(busy ? "처리 중…" : "이 안으로 계획 확정하기", () => void execute(apply),
      busy || !canApply || !option?.canConfirm || !!Object.keys(edits).length || event?.status !== "OPEN")}
  </AgentFlow>;

  if (comparing && decrease) return <AgentFlow>
    <AccentTitle lines={["월 납입액을", "얼마로 줄일까요?"]} />
    {errorNotice}{pendingNotice}
    <AgentCard>
      {eligibleChildren.length > 1 && (
        <label className="direct-select-label">검토할 자녀
          <select disabled={busyOrPreparing} value={child} onChange={(e) => { setChild(e.target.value); setSelected(""); setEdits({}); setAmount(""); }}>
            <option value="">자녀를 선택해 주세요</option>
            {eligibleChildren.map((row) => <option key={row.childId} value={row.childId}>{row.displayName}</option>)}
          </select>
        </label>
      )}
      <WonField label="바꾼 뒤 월 납입액" value={amount}
        hint={preparing ? "계산하는 동안은 금액을 바꿀 수 없어요"
          : target?.confirmedMonthlyContributionKrw != null ? `지금 ${money(target.confirmedMonthlyContributionKrw)}보다 적게 정해요` : undefined}
        onError={setError} onChange={(value) => {
          if (!busyOrPreparing) { setAmount(value); setSelected(""); setEdits({}); setDecision(undefined); }
        }} />
    </AgentCard>
    {preparing && <>
      <AgentBubble><span role="status"><span className="agent-dots" aria-hidden="true"><i /><i /><i /></span>
        상품 조건을 확인하고 있어요.<br />감액안을 계산하는 데 몇 초 걸려요.</span></AgentBubble>
      <AgentCard title="바꾸면 이렇게 돼요" className="agent-skeleton">
        {[70, 110, 90].map((width) => <div className="agent-row" key={width} aria-hidden="true">
          <i style={{ width }} /><i style={{ width: 96 }} />
        </div>)}
      </AgentCard>
    </>}
    {currentReview?.proposalStatus === "FAILED" && <Notice warning>감액안 계산에 실패했어요. 같은 금액으로 다시 시도할 수 있어요.</Notice>}
    {currentReview?.proposalStatus === "NO_OPTIONS" && <Notice>기존 상품의 납입 조건으로는 입력한 총액에 맞추기 어려워요. 금액을 바꿔 다시 비교해 주세요.</Notice>}
    {readyOptions.map((candidate, index) => (
      <OptionCard key={candidate.optionId} option={candidate} index={readyOptions.length > 1 ? index : undefined} disabled={busy}
        selected={nextOption?.optionId === candidate.optionId}
        onSelect={readyOptions.length > 1 ? () => { setSelected(candidate.optionId); setEdits({}); } : undefined}
        householdMonthly={household?.householdMonthlyContributionKrw} />
    ))}
    {ownerNotice}
    <AgentCaption>확정 전에는 지금 계획이 그대로예요.</AgentCaption>
    {footer(busyOrPreparing ? "감액안 계산 중…" : nextOption ? "감액 결과 미리보기" : "감액안 계산하기",
      () => {
        if (nextOption) { setSelected(nextOption.optionId); showStage("replan-products"); }
        else void execute(calculate);
      }, busyOrPreparing || !validBudget || !canApply)}
  </AgentFlow>;

  return <AgentFlow>
    <AccentTitle lines={event?.direction === "INCREASE" ? ["늘어난 여력에 맞춰,", "납입 계획을 살펴봐요."]
      : ["줄어든 여력에 맞춰,", "납입 계획을 살펴봐요."]} />
    {event && <AvailabilityCard event={event} average={household?.financeSummary.monthlyAvailableKrw} />}
    {errorNotice}{pendingNotice}
    {event && <AgentBubble>
      {decrease ? <>부담되면 기존 상품 납입액을<br />줄여볼까요?</> : event.summary}
    </AgentBubble>}
    {stage === "surplus-proposal" && event && (decrease
      ? <AgentChoices
          primary={{ label: "기존 상품 납입 줄여보기", onClick: openCompare, disabled: !canReview || busy }}
          secondary={{ label: "지금 계획 유지하기", disabled: busy || !canApply,
            onClick: () => void execute(async () => { await api.keep(eventId); back(); }) }} />
      : <div className="agent-choices">
          <button type="button" className="agent-choice" disabled={busy || !canApply}
            onClick={() => void execute(async () => { await api.keep(eventId); back(); })}>지금 계획 유지하기</button>
        </div>)}
    {ownerNotice}
  </AgentFlow>;
}

function AvailabilityCard({ event, average }: { event: ReviewEvent; average?: number }) {
  const trend = event.availabilityTrend;
  const latest = trend?.months.find((month) => month.month === event.detectedMonth);
  const difference = trend && latest ? latest.availableKrw - trend.baselineAvailableKrw : null;
  const decrease = event.direction === "DECREASE";
  const monthLabel = (month: string) => {
    const [, m] = month.split("-");
    return m ? `${Number(m)}월` : month;
  };

  return <AgentCard>
    <div className="agent-card-head">
      <span className="agent-caption-label">월 가용금액</span>
      <AgentTag>3개월 연속 {decrease ? "줄었어요" : "늘었어요"}</AgentTag>
    </div>
    {difference != null && trend && latest ? <>
      <div className={`agent-number is-large${difference < 0 ? " is-accent" : ""}`}>
        {difference < 0 ? "−" : "+"}{man(Math.abs(difference)).replace("만", "")}<span> 만 원 / 월</span>
      </div>
      <AgentTrendBars
        label={`최초 기준 ${money(trend.baselineAvailableKrw)}, ${trend.months.map((month) => `${month.month} ${money(month.availableKrw)}`).join(", ")}`}
        bars={[
          { label: "기준", amount: trend.baselineAvailableKrw },
          ...trend.months.map((month) => ({ label: monthLabel(month.month), amount: month.availableKrw })),
        ]} />
    </> : <>
      {average != null && <AgentNumber value={man(average).replace("만", "")} unit="만 원 / 월" caption="최근 확정 분석의 월평균 가용액" />}
      <p className="agent-note">이 이벤트의 기준액과 월별 확정값을 확인할 수 없어요.</p>
    </>}
  </AgentCard>;
}

function OptionCard({ option, index, selected, onSelect, disabled, householdMonthly, showForecast = true }: {
  option: ReviewOption; index?: number; selected?: boolean; onSelect?: () => void; disabled?: boolean;
  householdMonthly?: number; showForecast?: boolean;
}) {
  const c = option.comparison;
  const amount = (value: number | null) => value == null ? "—" : money(value);
  return <AgentCard className={selected && index !== undefined ? "replan-comparison-card" : ""}
    title={index !== undefined ? `조정안 ${index + 1}` : "바꾸면 이렇게 돼요"}
    aside={index !== undefined && selected ? <AgentTag>선택됨</AgentTag> : undefined}>
    <AgentCompareRow label="월 납입액" before={man(c.beforeMonthlyKrw)} after={money(c.afterMonthlyKrw)} accent />
    {showForecast && <>
      <AgentCompareRow label="목표일 예상 금액"
        before={c.beforeExpectedAmountKrw == null ? undefined : man(c.beforeExpectedAmountKrw)} after={amount(c.afterExpectedAmountKrw)} />
      <AgentCompareRow label="목표까지 부족" after={amount(c.afterShortfallKrw)} />
    </>}
    {householdMonthly != null && householdMonthly > c.beforeMonthlyKrw && <AgentCompareRow label="가구 전체 월 납입액"
      after={money(householdMonthly - c.beforeMonthlyKrw + c.afterMonthlyKrw)} />}
    <div>
      {c.changes.map((change, i) => <AgentProductRow key={change.planItemId}
        name={change.productName ?? `변경 상품 ${i + 1}`} tag="감액"
        before={man(change.beforeMonthlyKrw)} after={money(change.afterMonthlyKrw)} accent />)}
    </div>
    {c.explanation === "보호자 직접 비교"
      ? <p className="agent-note">직접 고친 금액으로 비교했어요.</p>
      : <details className="agent-why"><summary>AI가 이 안을 고른 이유</summary><p>{c.explanation}</p></details>}
    {onSelect && <Button variant="secondary" disabled={disabled || !option.canConfirm} onClick={onSelect}>이 조정안 선택하기</Button>}
  </AgentCard>;
}

export function ServerPlanHistory({ family, goalId }: { family: ServerFamily; goalId: string }) {
  const api = useMemo(() => reviewApi(family), [family]); const [history, setHistory] = useState<ChangeHistory>(); const [error, setError] = useState("");
  useEffect(() => { const controller = new AbortController(); api.history(goalId, undefined, controller.signal).then(setHistory).catch((e) => { if (!controller.signal.aborted) setError(e.message); }); return () => controller.abort(); }, [api, goalId]);
  return <details className="dash-details"><summary>계획 변경 이력</summary>
    {error && <Notice warning>{error}</Notice>}{history?.items.length === 0 && <p>아직 변경한 계획이 없어요.</p>}
    {history?.items.map((item) => <div className="home-rows" key={item.changeId}><KeyValueRow label="기존 상품 감액 · 월 납입액" value={`${money(item.comparison.current.monthlyKrw)} → ${money(item.comparison.proposed.monthlyKrw)}`} /><p className="small muted">{new Date(item.appliedAt + (item.appliedAt.endsWith('Z') ? '' : 'Z')).toLocaleString('ko-KR')}</p></div>)}
    {history?.nextCursor && <Button variant="text" onClick={() => void api.history(goalId, history.nextCursor!).then((next) => setHistory({ ...next, items: [...history.items, ...next.items] })).catch((e) => setError(e.message))}>이력 더 보기</Button>}
  </details>;
}
