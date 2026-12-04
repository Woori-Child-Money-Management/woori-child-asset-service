import { useEffect, useMemo, useRef, useState } from "react";
import { AccentTitle, BigNumber, Button, Card, DonutChart, Icon, KeyValueRow, Notice, OptionCard as ReviewActionCard, Pill, ProductRow } from "./components";
import { financeApi, type DashboardSummary, type ServerFamily } from "./be2FinanceApi";
import { reviewApi, type ReviewDecision, type ReviewEvent, type ReviewOption, type ChangeHistory } from "./be4ReviewApi";
import { money } from "./model";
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
  const [mockProduct, setMockProduct] = useState(mockProducts[0]);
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
  if (decision?.approvalStatus === "APPLIED" || (event && event.status !== "OPEN")) return <>
    <div className="flow-head">
      <Pill tone="white">{unchanged ? "현재 계획 유지" : "월 납입 조정 · 시연 저장 완료"}</Pill>
      <AccentTitle lines={unchanged ? ["지금 계획을", "그대로 유지해요"] : ["우리 가족의", "월 납입 부담을 줄였어요."]} />
      {!unchanged && <p className="flow-lead">확인한 감액안을 계획에 반영했어요.</p>}
    </div>
    {!unchanged && (
      <Card className="flow-card">
        <h2>월 납입액 변경</h2>
        {option ? <>
          <BigNumber value={money(option.comparison.afterMonthlyKrw)} unit="변경 후 월 납입액" />
          <p className="flow-card-text">기존 {money(option.comparison.beforeMonthlyKrw)}에서 월 {money(option.comparison.beforeMonthlyKrw - option.comparison.afterMonthlyKrw)} 줄였어요.</p>
          {option.comparison.changes.map((change, index) => (
            <div className="summary-line" key={change.planItemId}>
              <span>{change.productName ?? `변경 상품 ${index + 1}`}</span>
              <strong>{money(change.beforeMonthlyKrw)} → {money(change.afterMonthlyKrw)}</strong>
            </div>
          ))}
        </> : <Notice>홈에서 저장된 감액 이력을 확인해 주세요.</Notice>}
      </Card>
    )}
    <Notice>시연용 계획이에요. 실제 상품의 해지·납입 변경·거래는 이루어지지 않아요.</Notice>
    {footer("홈에서 변경 계획 확인하기", back)}
  </>;
  const decrease = event?.direction === "DECREASE";
  const comparing = stage === "replan-compare";
  const reviewingResult = stage === "replan-products";
  const canReview = !!decrease && eligibleChildren.length > 0;
  const currentMonth = event?.availabilityTrend?.months.find((month) => month.month === event.detectedMonth);
  const nextOption = option?.canConfirm ? option : readyOptions.find((candidate) => candidate.canConfirm);

  return <>
    {!reviewingResult && <>
      <div className="flow-head">
        <Pill tone="white">{event?.direction === "INCREASE" ? "잉여자금 증가 · 시연용 제안" : "잉여자금 감소 · 시연용 제안"}</Pill>
        <AccentTitle lines={comparing ? ["변경 전후를 비교하고", "월 납입액을 줄여봐요."]
          : event?.direction === "INCREASE" ? ["늘어난 여력에 맞춰,", "납입 계획을 살펴봐요."]
          : ["줄어든 여력에 맞춰,", "납입 계획을 살펴봐요."]} />
        <p className="flow-lead">{event?.summary ?? "변화 안내를 확인하고 있어요."}</p>
      </div>
      {event && <AvailabilityCard event={event} average={household?.financeSummary.monthlyAvailableKrw} />}
    </>}
    {error && <Notice warning>{error}<Button variant="text" onClick={() => setRetry((n) => n + 1)}>다시 조회하기</Button></Notice>}
    {decision?.approvalStatus === "PENDING" && <Notice>계획 변경 확인을 기다리고 있어요.</Notice>}
    {stage === "surplus-proposal" && event && <>
      <div className="flow-subheading"><h2>앞으로의 납입을 함께 살펴봐요</h2></div>
      <div className="option-cards">
        {decrease && <ReviewActionCard title="기존 상품 납입 줄여보기"
          description="새 상품을 추가하지 않고 납입액을 줄여 비교해요."
          disabled={!canReview || busy} onClick={() => {
            if (!child && eligibleChildren.length === 1) setChild(eligibleChildren[0].childId);
            showStage("replan-compare");
          }} />}
        <ReviewActionCard title="지금 계획 유지하기" description="이번 제안을 닫고 기존 상품과 월 납입액을 유지해요."
          disabled={busy || !canApply} onClick={() => void execute(async () => { await api.keep(eventId); back(); })} />
      </div>
      {decrease && footer("감액안 검토하기", () => {
        if (!child && eligibleChildren.length === 1) setChild(eligibleChildren[0].childId);
        showStage("replan-compare");
      }, !canReview || busy)}
    </>}
    {comparing && decrease && <>
      {eligibleChildren.length > 1 && (
        <label className="direct-select-label">검토할 자녀
          <select disabled={busyOrPreparing} value={child} onChange={(e) => { setChild(e.target.value); setSelected(""); setEdits({}); setAmount(""); }}>
            <option value="">자녀를 선택해 주세요</option>
            {eligibleChildren.map((row) => <option key={row.childId} value={row.childId}>{row.displayName}</option>)}
          </select>
        </label>
      )}
      <label className="direct-select-label">납입액을 줄일 모의 상품
        <select value={mockProduct} onChange={(e) => setMockProduct(e.target.value)} disabled={busyOrPreparing}>
          {mockProducts.map((product) => <option key={product}>{product}</option>)}
        </select>
      </label>
      <WonField label="변경 후 자녀의 월 납입 총액" value={amount}
        hint={target?.confirmedMonthlyContributionKrw != null ? `현재 총액 ${money(target.confirmedMonthlyContributionKrw)}보다 적게 입력해 주세요.` : undefined}
        onError={setError} onChange={(value) => {
          if (!busyOrPreparing) { setAmount(value); setSelected(""); setEdits({}); setDecision(undefined); }
        }} />
      <Notice>상품 선택은 화면 시연용이에요. 실제 감액안은 입력한 월 납입 총액으로 에이전트가 계산해요.</Notice>
      {preparing && <Notice><span role="status">AI가 상품 조건을 확인하고 감액안을 계산하고 있어요.</span></Notice>}
      {currentReview?.proposalStatus === "FAILED" && <Notice warning>비교에 실패했어요. 다시 계산할 수 있어요.</Notice>}
      {currentReview?.proposalStatus === "NO_OPTIONS" && <Notice>조건을 충족하는 조정안이 없어요. 금액을 바꿔 다시 비교해 주세요.</Notice>}
      {readyOptions.map((candidate, index) => (
        <OptionCard key={candidate.optionId} option={candidate} index={index} disabled={busy}
          selected={nextOption?.optionId === candidate.optionId}
          onSelect={() => { setSelected(candidate.optionId); setEdits({}); }}
          currentMonthlyBudget={target?.goal?.monthlyBudgetKrw} revisedMonthlyBudget={currentReview?.revisedMonthlyBudgetKrw}
          householdMonthly={household?.householdMonthlyContributionKrw} latestAvailable={currentMonth?.availableKrw} />
      ))}
      <Button variant="secondary" disabled={busy} onClick={() => showStage("surplus-proposal")}>제안 선택으로 돌아가기</Button>
      <Notice>최종 확정 전까지 기존 계획은 유지돼요.</Notice>
      {footer(busyOrPreparing ? "감액안 계산 중…" : nextOption ? "감액 결과 미리보기" : "AI 조정안 비교하기",
        () => {
          if (nextOption) { setSelected(nextOption.optionId); showStage("replan-products"); }
          else void execute(calculate);
        }, busyOrPreparing || !validBudget || !canApply)}
    </>}
    {reviewingResult && <>
      <div className="flow-head"><AccentTitle lines={["줄어든 월 납입액을", "최종 확인해요"]} /></div>
      {option && <OptionCard option={option} currentMonthlyBudget={target?.goal?.monthlyBudgetKrw}
        revisedMonthlyBudget={currentReview?.revisedMonthlyBudgetKrw}
        householdMonthly={household?.householdMonthlyContributionKrw} latestAvailable={currentMonth?.availableKrw} />}
      {option && <Card className="flow-card">
        <strong className="flow-card-title"><Icon name="wallet" size={16} />변경 상품 납입액 직접 조정</strong>
        {option.comparison.changes.map((change, index) => (
          <WonField key={change.planItemId} label={`${change.productName ?? `변경 상품 ${index + 1}`} 월 납입액`}
            value={String(edits[change.planItemId] ?? change.afterMonthlyKrw)}
            onError={setError} onChange={(value) => { if (!busy) setEdits({ ...edits, [change.planItemId]: Number(value) }); }} />
        ))}
        <Button variant="secondary" disabled={busy || !Object.keys(edits).length} onClick={() => void execute(async () => {
          if (!currentReview) return;
          const next = await api.preview(eventId, currentReview.reviewId, edits);
          setEvent(await api.detail(eventId, child)); setSelected(next.optionId); setEdits({});
        })}>변경한 금액으로 다시 계산하기</Button>
      </Card>}
      <Button variant="secondary" disabled={busy} onClick={() => showStage("replan-compare")}>감액 검토로 돌아가기</Button>
      {footer(busy ? "처리 중…" : "이 안으로 계획 확정하기", () => void execute(apply),
        busy || !canApply || !option?.canConfirm || !!Object.keys(edits).length || event?.status !== "OPEN")}
    </>}
    {decrease && !canApply && <Notice>변경한 계획은 모임장이 확정할 수 있어요.</Notice>}
  </>;
}

const mockProducts = ["WON 미래나무 펀드 · 시연용", "WON 든든 채권펀드 · 시연용"];

function AvailabilityCard({ event, average }: { event: ReviewEvent; average?: number }) {
  const trend = event.availabilityTrend;
  const latest = trend?.months.find((month) => month.month === event.detectedMonth);
  const difference = trend && latest ? latest.availableKrw - trend.baselineAvailableKrw : null;
  const decrease = event.direction === "DECREASE";
  const signedMoney = (amount: number) => `${amount < 0 ? "−" : "+"}${money(Math.abs(amount))}`;

  return <Card className="flow-card surplus-card">
    <div className="flow-card-head">
      <span>월 잉여액 변화</span>
      <Pill tone="sky">3개월 연속 기준보다 {decrease ? "감소" : "증가"}</Pill>
    </div>
    {difference != null && trend && latest ? <>
      <BigNumber size="display" value={`${difference < 0 ? "−" : "+"}${(Math.abs(difference) / 10000).toLocaleString("ko-KR", { maximumFractionDigits: 2 })}`} unit="만 원 / 월" />
      {difference < 0 && latest.availableKrw >= 0 && <div className="surplus-donut">
        <DonutChart label="기준 월 가용액 중 줄어든 금액과 최근 완료월 금액" size={200} thickness={28} parts={[
          { value: -difference, label: "줄어든 금액", color: "var(--color-primary)" },
          { value: latest.availableKrw, label: "최근 완료월 가용액", color: "var(--color-primary-soft)" },
        ]}>
          <strong className="recommend-donut-value">{money(latest.availableKrw)}</strong><small>최근 완료월 가용액</small>
        </DonutChart>
      </div>}
      <div className="product-rows">
        <ProductRow color="var(--color-primary)" name={difference <= 0 ? "줄어든 금액" : "늘어난 금액"}
          description="최초 기준과 최근 완료월의 차이" amount={signedMoney(difference)} />
        <ProductRow color="var(--color-primary-soft)" name="최근 완료월 가용액"
          description={`최초 기준 ${money(trend.baselineAvailableKrw)}`} amount={money(latest.availableKrw)} />
      </div>
      <div className="surplus-trend">
        {trend.months.map((month) => <div key={month.month} className={month.month === event.detectedMonth ? "is-current" : ""}>
          <small>{month.month}</small><strong>{money(month.availableKrw)}</strong>
          <small>기준 대비 {signedMoney(month.availableKrw - trend.baselineAvailableKrw)}</small>
        </div>)}
      </div>
    </> : <>
      {average != null && <BigNumber value={money(average)} unit="최근 확정 분석의 월평균 가용액" />}
      <p>이 이벤트의 기준액과 월별 확정값을 확인할 수 없어요.</p>
    </>}
    <p className="flow-card-text">월 가용금액과 자녀의 월 납입 예산은 서로 달라요.</p>
  </Card>;
}

function OptionCard({ option, index, selected, onSelect, disabled, currentMonthlyBudget, revisedMonthlyBudget,
  householdMonthly, latestAvailable }: {
  option: ReviewOption; index?: number; selected?: boolean; onSelect?: () => void; disabled?: boolean;
  currentMonthlyBudget?: number; revisedMonthlyBudget?: number | null; householdMonthly?: number; latestAvailable?: number;
}) {
  const c = option.comparison;
  const amount = (value: number | null) => value == null ? "—" : money(value);
  return <Card className={`flow-card${selected ? " replan-comparison-card" : ""}`}>
    {index !== undefined && <div className="flow-card-head"><strong>조정안 {index + 1}</strong><Pill tone="outline">{selected ? "선택됨" : "비교 가능"}</Pill></div>}
    <h2>감액 전후 비교</h2>
    <KeyValueRow label="총 월 납입액" value={`${money(c.beforeMonthlyKrw)} → ${money(c.afterMonthlyKrw)}`} />
    {currentMonthlyBudget != null && revisedMonthlyBudget != null && (
      <KeyValueRow label="설정 월 예산" value={`${money(currentMonthlyBudget)} → ${money(revisedMonthlyBudget)}`} />
    )}
    <KeyValueRow label="목표일 예상액" value={`${amount(c.beforeExpectedAmountKrw)} → ${amount(c.afterExpectedAmountKrw)}`} />
    <KeyValueRow label="변경 후 목표 부족액" value={amount(c.afterShortfallKrw)} />
    {householdMonthly != null && <KeyValueRow label="변경 후 가구 전체 월 납입액"
      value={money(householdMonthly - c.beforeMonthlyKrw + c.afterMonthlyKrw)} />}
    {latestAvailable != null && <KeyValueRow label="최근 완료월 가용액" value={money(latestAvailable)} />}
    {c.changes.map((change, index) => <KeyValueRow key={change.planItemId}
      label={change.productName ?? `변경 상품 ${index + 1}`}
      value={`${money(change.beforeMonthlyKrw)} → ${money(change.afterMonthlyKrw)}`} />)}
    <p className="flow-card-title"><Icon name="spark" size={16} />{c.explanation === "보호자 직접 비교" ? "직접 조정한 안의 비교 근거" : "AI가 이 안을 비교한 이유"}</p>
    <p className="flow-card-text">{c.explanation}</p>
    {onSelect && <Button variant="secondary" disabled={disabled || !option.canConfirm} onClick={onSelect}>이 조정안 선택하기</Button>}
  </Card>;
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
