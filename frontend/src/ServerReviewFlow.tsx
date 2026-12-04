import { useEffect, useMemo, useRef, useState } from "react";
import { AccentTitle, BigNumber, Button, Card, Field, Icon, KeyValueRow, Notice, Pill } from "./components";
import { financeApi, type DashboardSummary, type ServerFamily } from "./be2FinanceApi";
import { reviewApi, type ReviewDecision, type ReviewEvent, type ReviewOption, type ChangeHistory } from "./be4ReviewApi";
import { money } from "./model";
import type { FlowProps } from "./Registration";

export default function ServerReviewFlow({ family, eventId, back, footer }: { family: ServerFamily; eventId: string; back: () => void; footer: FlowProps["footer"] }) {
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
  const [kept, setKept] = useState(false);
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
        if (detail.review?.revisedMonthlyBudgetKrw != null) setAmount(String(detail.review.revisedMonthlyBudgetKrw)); setError("");
        if (detail.review?.proposalStatus === "PREPARING") timer = setTimeout(() => void load(), 1500);
      } catch (reason) { if (!controller.signal.aborted) setError(reason instanceof Error ? reason.message : "검토를 조회하지 못했어요."); }
    }
    void load(); return () => { controller.abort(); clearTimeout(timer); };
  }, [api, eventId, child, retry, family]);
  async function execute(action: () => Promise<void>) {
    if (busy) return;
    setBusy(true); setError("");
    try { await action(); } catch (reason) { setError(reason instanceof Error ? reason.message : "요청을 처리하지 못했어요."); }
    finally { setBusy(false); }
  }
  const review = event?.review;
  const option = review?.options.find((candidate) => candidate.optionId === selected);
  const target = household?.children.find((candidate) => candidate.childId === child);
  const validBudget = /^\d+$/.test(amount) && Number.isSafeInteger(Number(amount)) && Number(amount) >= 0 && Number(amount) < (target?.confirmedMonthlyContributionKrw ?? 0);
  async function calculate() {
    if (!validBudget) return;
    setSelected(""); setEdits({}); setDecision(undefined);
    await api.calculate(eventId, child, Number(amount)); setRetry((n) => n + 1);
  }
  async function apply() {
    if (!canApply || !option?.canConfirm || Object.keys(edits).length) return;
    if (applying.current?.id !== option.optionId) applying.current = { id: option.optionId, key: crypto.randomUUID() };
    const result = await api.apply(eventId, option.optionId, applying.current.key); setDecision(result);
  }
  const unchanged = kept || event?.status === "KEPT";
  if (decision?.approvalStatus === "APPLIED" || kept || (event && event.status !== "OPEN")) return <>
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
  return <>
    <div className="flow-head">
      <Pill tone="white">{event?.direction === "INCREASE" ? "잉여자금 증가 · 시연용 제안" : "잉여자금 감소 · 시연용 제안"}</Pill>
      <AccentTitle lines={event?.direction === "INCREASE" ? ["늘어난 여력에 맞춰,", "납입 계획을 살펴봐요."] : ["줄어든 여력에 맞춰,", "납입 계획을 살펴봐요."]} />
      <p className="flow-lead">{event?.summary ?? "변화 안내를 확인하고 있어요."}</p>
    </div>
    {error && <Notice warning>{error}<Button variant="text" onClick={() => setRetry((n) => n + 1)}>다시 조회하기</Button></Notice>}
    {event && <Card className="flow-card surplus-card">
      <div className="flow-card-head">
        <span>월 잉여액 변화</span>
        <Pill tone="sky">3개월 연속 기준보다 {event.direction === "DECREASE" ? "감소" : "증가"}</Pill>
      </div>
      {household && <BigNumber size="display"
        value={(household.financeSummary.monthlyAvailableKrw / 10000).toLocaleString("ko-KR", { maximumFractionDigits: 2 })}
        unit="만 원 / 월 평균 가용금액" />}
      <div className="summary-line"><span>변화 기간</span><strong>{event.streakStartMonth} ~ {event.detectedMonth}</strong></div>
      <p className="flow-card-text">최근 연속 3개월을 최초 확정 가용금액과 비교한 결과예요. 월 가용금액과 자녀 납입 예산은 서로 다른 금액이에요.</p>
    </Card>}
    {event?.direction === "DECREASE" && <>
      <div className="flow-subheading"><h2>앞으로의 납입을 함께 살펴봐요</h2></div>
      <Card className="flow-card">
        <label className="direct-select-label">검토할 자녀<select disabled={busy || review?.proposalStatus === "PREPARING"} value={child} onChange={(e) => { setChild(e.target.value); setSelected(""); setEdits({}); setAmount(""); }}>
          <option value="">자녀를 선택해 주세요</option>{household?.children.filter((row) => row.goal && row.planId).map((row) => <option key={row.childId} value={row.childId}>{row.displayName} · 월 {money(row.confirmedMonthlyContributionKrw ?? 0)}</option>)}
        </select></label>
        <Field label="변경 후 월 납입 총액" value={amount} inputMode="numeric" suffix="원" disabled={busy || review?.proposalStatus === "PREPARING"}
          onChange={(e) => { if (/^\d*$/.test(e.target.value)) { setAmount(e.target.value); setSelected(""); setEdits({}); } }} />
        <p className="small muted">변경 후 매달 납입할 총액을 입력해 주세요. 기존 상품과 납입기간을 유지하는 미실행 시연 계획이에요.</p>
        <Button variant="secondary" disabled={busy || !validBudget || review?.proposalStatus === "PREPARING"} onClick={() => void execute(calculate)}>AI 조정안 비교하기</Button>
      </Card>
      {review?.proposalStatus === "PREPARING" && <Notice><span role="status">AI가 상품 조건을 조회하고 서버 계산 결과를 비교하고 있어요.</span></Notice>}
      {review?.proposalStatus === "FAILED" && <Notice warning>비교에 실패했어요. 위 버튼으로 다시 계산할 수 있어요. 기존 계획은 유지돼요.</Notice>}
      {review?.proposalStatus === "NO_OPTIONS" && <Notice>입력한 예산으로 상품 조건을 충족하는 조정안이 없어요. 금액을 바꿔 다시 비교해 주세요.</Notice>}
      {review?.proposalStatus === "READY" && Number(amount) === review.revisedMonthlyBudgetKrw && review.options.map((candidate, i) => <OptionCard key={candidate.optionId} option={candidate} index={i} disabled={busy} selected={selected === candidate.optionId}
        onSelect={() => { setSelected(candidate.optionId); setEdits({}); }} />)}
      {option && <Card className="flow-card">
        <strong className="flow-card-title"><Icon name="wallet" size={16} />변경 상품 납입액 직접 조정</strong>
        {option.comparison.changes.map((change, index) => <Field key={change.planItemId} label={`${change.productName ?? `변경 상품 ${index + 1}`} 월 납입액`} type="number" min="0" step="1" suffix="원"
          value={edits[change.planItemId] ?? change.afterMonthlyKrw} disabled={busy} onChange={(e) => {
            if (Number.isSafeInteger(e.target.valueAsNumber) && e.target.valueAsNumber >= 0) setEdits({ ...edits, [change.planItemId]: e.target.valueAsNumber });
          }} />)}
        <Button variant="secondary" disabled={busy || !Object.keys(edits).length} onClick={() => void execute(async () => {
          const next = await api.preview(eventId, review!.reviewId, edits); const updated = await api.detail(eventId, child); setEvent(updated); setSelected(next.optionId); setEdits({});
        })}>변경한 금액으로 다시 계산하기</Button>
        <p className="small muted">금액을 바꾸면 재계산한 안을 확인한 후 확정할 수 있어요.</p>
      </Card>}
    </>}
    {event?.direction === "DECREASE" && !canApply && <Notice>변경한 계획은 모임장이 확정할 수 있어요.</Notice>}
    <Button variant="text" disabled={busy || !canApply} onClick={() => void execute(async () => { await api.keep(eventId); setKept(true); })}>지금 계획 유지하기</Button>
    {footer(busy ? "처리 중…" : "이 안으로 계획 확정하기", () => void execute(apply), busy || !canApply || !option?.canConfirm || !!Object.keys(edits).length || event?.status !== "OPEN")}
    <p className="flow-note is-left">AI는 배분 선택과 설명을 도와요. 금액·조건은 서버가 계산하며 실제 거래는 이루어지지 않아요.</p>
  </>;
}
function OptionCard({ option, index, selected, onSelect, disabled }: { option: ReviewOption; index: number; selected: boolean; onSelect: () => void; disabled: boolean }) {
  const c = option.comparison;
  return <Card className={`flow-card${selected ? " replan-comparison-card" : ""}`}><div className="flow-card-head"><strong>조정안 {index + 1}</strong><Pill tone="outline">{selected ? "선택됨" : "비교 가능"}</Pill></div>
    <h2>감액 전후 비교</h2>
    <div className="summary-line"><span>총 월 납입액</span><strong>{money(c.beforeMonthlyKrw)} → {money(c.afterMonthlyKrw)}</strong></div>
    {c.changes.map((change, index) => <KeyValueRow key={change.planItemId}
      label={change.productName ?? `변경 상품 ${index + 1}`}
      value={`${money(change.beforeMonthlyKrw)} → ${money(change.afterMonthlyKrw)}`} />)}
    <div className="summary-line">
      <span>목표일 예상액</span><strong>{c.beforeExpectedAmountKrw == null ? "—" : money(c.beforeExpectedAmountKrw)} → {c.afterExpectedAmountKrw == null ? "—" : money(c.afterExpectedAmountKrw)}</strong>
    </div>
    <div className="summary-line"><span>변경 후 목표 부족액</span><strong>{c.afterShortfallKrw == null ? "—" : money(c.afterShortfallKrw)}</strong></div>
    <p className="flow-card-title"><Icon name="spark" size={16} />{c.explanation === "보호자 직접 비교" ? "직접 조정한 안의 비교 근거" : "AI가 이 안을 비교한 이유"}</p><p className="flow-card-text">{c.explanation}</p>
    {c.afterExpectedAmountKrw != null && <p className="small muted">목표일 {c.targetDate} · 예상 금액이며 수익을 보장하지 않아요.</p>}
    <Button variant="secondary" disabled={disabled || !option.canConfirm} onClick={onSelect}>이 조정안 선택하기</Button>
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
