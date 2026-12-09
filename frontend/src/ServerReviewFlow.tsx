import { createUuid } from "./uuid";
import { Fragment, useEffect, useMemo, useRef, useState } from "react";
import { createPortal } from "react-dom";
import ChatComposer from "./ChatComposer";
import AiReductionCard from "./AiReductionCard";
import { AccentTitle, AgentBubble, AgentCaption, AgentCard, AgentCheck, AgentChoices, AgentCompareRow, AgentEquation, AgentFlow, AgentNumber, AgentProductRow, AgentProgress, AgentTag, AgentTrendBars, AmountStepper, Button, Icon, KeyValueRow, Notice } from "./components";
import { financeApi, type DashboardSummary, type ServerFamily } from "./be2FinanceApi";
import { reviewApi, type ReviewChatReply, type ReviewDecision, type ReviewEvent, type ReviewOption, type ChangeHistory } from "./be4ReviewApi";
import { money, won } from "./model";
import { manWon, manWonParts } from "./man-won";
import { agentTerms } from "./agent-terms";
import { WonField } from "./PlanControls";
import type { FlowProps } from "./Registration";
import type { ServerReviewStage, ReviewPreviewOrigin } from "./review-navigation";

export type { ServerReviewStage } from "./review-navigation";

export default function ServerReviewFlow({ family, eventId, back, footer, stage, setStage, previewFrom, onBusyChange }: {
  family: ServerFamily; eventId: string; back: () => void; footer: FlowProps["footer"];
  stage: ServerReviewStage; setStage: (stage: ServerReviewStage) => void; onBusyChange: (busy: boolean) => void;
  previewFrom: ReviewPreviewOrigin;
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
  const [agreed, setAgreed] = useState<Record<string, boolean>>({});
  const applying = useRef<{ id: string; key: string } | undefined>(undefined);
  const [messages, setMessages] = useState<ChatMessage[]>([]);
  const [guardianName, setGuardianName] = useState("");
  const [typing, setTyping] = useState(false);
  const [calcAnchor, setCalcAnchor] = useState("");
  const [startedAt] = useState(clock);
  // 상담 첫 화면은 '연결 → 입력 중 → 인사 → 가용금액 카드 → 질문 → 빠른 답장' 순서로 하나씩 보여줘요.
  const [intro, setIntro] = useState(0);
  const eventLoaded = !!event;
  useEffect(() => {
    if (!eventLoaded) return;
    const reduced = typeof window !== "undefined" && window.matchMedia?.("(prefers-reduced-motion: reduce)").matches;
    if (reduced) { setIntro(INTRO_DONE); return; }
    const timers = INTRO_DELAYS.map((delay, index) => setTimeout(() => setIntro(index + 1), delay));
    return () => timers.forEach(clearTimeout);
  }, [eventLoaded]);
  const chatEnd = useRef<HTMLDivElement>(null);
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
        setGuardianName(membership.members.find((member) => member.guardianId === family.guardianId)?.displayName ?? "");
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
  // 새 메시지가 생기면 그 메시지의 시작 위치까지만 부드럽게 내려가요(페이지 끝으로 한 번에 점프하지 않게).
  const previousChatStage = useRef(stage);
  useEffect(() => {
    const stageChanged = previousChatStage.current !== stage;
    previousChatStage.current = stage;
    if (stage !== "surplus-proposal" || stageChanged) return;
    if (!messages.length && !typing && intro < 2) return;
    chatEnd.current?.scrollIntoView?.({ block: "nearest", behavior: "smooth" });
  }, [stage, messages.length, typing, readyOptions.length, preparing, intro]);
  function showStage(next: ServerReviewStage) {
    setError("");
    setStage(next);
  }
  const target = household?.children.find((candidate) => candidate.childId === child);
  const validBudget = /^\d+$/.test(amount) && Number.isSafeInteger(Number(amount)) && Number(amount) >= 0 && Number(amount) < (target?.confirmedMonthlyContributionKrw ?? 0);
  async function calculate() {
    if (!validBudget || !canApply) return;
    await calculateWith(child, Number(amount));
  }
  /** 채팅에서 바로 계산할 때는 state가 아직 안 바뀌었을 수 있어서 값을 직접 받아요. */
  async function calculateWith(childId: string, budget: number) {
    setSelected(""); setEdits({}); setDecision(undefined);
    await api.calculate(eventId, childId, budget); setRetry((n) => n + 1);
  }
  async function apply() {
    if (!canApply || !option?.canConfirm || Object.keys(edits).length) return;
    if (applying.current?.id !== option.optionId) applying.current = { id: option.optionId, key: createUuid() };
    const result = await api.apply(eventId, option.optionId, applying.current.key);
    setDecision(result);
    if (result.approvalStatus === "APPLIED") showStage("replan-complete");
  }
  const unchanged = event?.status === "KEPT";
  if (decision?.approvalStatus === "APPLIED" || (event && event.status !== "OPEN")) return <AgentFlow>
    <span className="agent-done-pill">{unchanged ? "현재 계획 유지" : "월 납입 조정 · 저장 완료"}</span>
    <AccentTitle lines={unchanged ? ["지금 계획을", "그대로 유지해요"] : ["우리 가족의", <>월 납입 부담을<br />줄였어요.</>]} />
    {!unchanged && (option ? <AgentCard>
      <AgentNumber accent value={manWonParts(option.comparison.afterMonthlyKrw)[0]} unit={`${manWonParts(option.comparison.afterMonthlyKrw)[1]} / 월`}
        caption={`${manWon(option.comparison.beforeMonthlyKrw)}에서 ${manWon(option.comparison.beforeMonthlyKrw - option.comparison.afterMonthlyKrw)} 줄었어요`} />
      <div className="agent-divider" />
      {option.comparison.changes.map((change, index) => (
        <AgentCompareRow key={change.planItemId} label={<span className="agent-row-name">{change.productName ?? `변경 상품 ${index + 1}`}</span>}
          before={change.beforeMonthlyKrw.toLocaleString("ko-KR")} after={won(change.afterMonthlyKrw)} accent />
      ))}
    </AgentCard> : <Notice>홈에서 저장된 감액 이력을 확인해 주세요.</Notice>)}
    {unchanged && household && <AgentCard>
      <AgentNumber label="지금 매달 넣는 돈" value={manWonParts(household.householdMonthlyContributionKrw)[0]} unit={`${manWonParts(household.householdMonthlyContributionKrw)[1]} / 월`}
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
  const latestAvailable = event?.availabilityTrend?.months.find((month) => month.month === event.detectedMonth)?.availableKrw;
  const householdMonthly = household?.householdMonthlyContributionKrw;
  const usable = latestAvailable != null && householdMonthly != null ? latestAvailable - householdMonthly : undefined;
  const agreedAll = agentTerms.every((term) => agreed[term.id]);
  const recalculate = () => void execute(async () => {
    if (!currentReview) return;
    const next = await api.preview(eventId, currentReview.reviewId, edits);
    setEvent(await api.detail(eventId, child)); setSelected(next.optionId); setEdits({});
    showStage("replan-products");
  });

  const chatChild = child || (eligibleChildren.length === 1 ? eligibleChildren[0].childId : "");
  const chatTarget = household?.children.find((row) => row.childId === chatChild);
  const currentMonthly = chatTarget?.confirmedMonthlyContributionKrw ?? 0;
  const push = (role: ChatMessage["role"], text: string, chips?: ChipKey[], trace?: ChatMessage["trace"]) => {
    const id = createUuid();
    setMessages((list) => [...list, { id, role, text, chips, trace, time: clock() }]);
    return id;
  };
  /** AI 답은 '입력 중…'을 잠깐 보여준 뒤에 나와요. 너무 빨리 넘어가지 않게 최소 시간을 둬요. */
  async function reply(text: string, chips?: ChipKey[], trace?: ChatMessage["trace"]) {
    setTyping(true);
    try { if (!trace) await pause(TYPING_MS); }
    finally { setTyping(false); }
    return push("agent", text, chips, trace);
  }
  // 금액 예시 버튼: 지금 납입액의 90%·80%를 만 원 단위로 내림해요. 누르면 채팅으로 보내 에이전트가 계산해요.
  const amountChips = (): ChipKey[] => [0.9, 0.8]
    .map((rate) => Math.floor((currentMonthly * rate) / 10_000) * 10_000)
    .filter((value, index, list) => value > 0 && value < currentMonthly && list.indexOf(value) === index)
    .map((value) => `amount:${value}` as ChipKey);
  const askAmount = (said: string) => void execute(async () => {
    push("user", said);
    await reply(`${chatTarget ? `${chatTarget.displayName}의 ` : ""}계획은 지금 월 ${manWon(currentMonthly)}을 넣고 있어요. 얼마로 줄일까요? 금액만 말하면 처음 정한 비율대로, "펀드는 그대로"처럼 조건을 붙이면 그 조건대로 나눠 볼게요.`, amountChips());
  });
  const sendChat = (text: string): boolean => {
    const message = text.trim();
    if (!message || busyOrPreparing) return false;
    if (!chatChild) { setError("상담할 자녀를 먼저 선택해 주세요."); return false; }
    // 짧은 대화 기억: 화면에 있는 최근 대화 6줄을 같이 보내요. 서버에는 저장하지 않아요.
    const history = messages.slice(-6).map((item) => ({
      role: item.role,
      text: item.trace?.budget != null ? `${item.text} (만든 맞춤안: 월 ${item.trace.budget.toLocaleString("ko-KR")}원)` : item.text,
    }));
    push("user", message);
    void execute(async () => {
      let answer: ReviewChatReply;
      setTyping(true);
      try {
        answer = await api.chat(eventId, chatChild, message, history);
      } catch (reason) {
        await reply(reason instanceof Error ? reason.message : "답변을 만들지 못했어요. 다시 말씀해 주세요.");
        return;
      }
      // 계산 시작은 상담 에이전트가 calculateReduction 도구로 이미 했어요. 화면은 결과를 기다리기만 해요.
      const started = answer.action === "REDUCE" && answer.monthlyBudgetKrw != null;
      const chips: ChipKey[] | undefined = answer.action === "KEEP" ? ["keepConfirm", "keepCancel"]
        : started ? undefined : ["reduce", "keep"];
      const anchor = await reply(answer.reply, chips, { tools: answer.tools ?? [], by: answer.interpretedBy, budget: started ? answer.monthlyBudgetKrw : null });
      if (!started) return;
      setCalcAnchor(anchor); setSelected(""); setEdits({}); setDecision(undefined);
      setChild(chatChild); setAmount(String(answer.monthlyBudgetKrw)); setRetry((n) => n + 1);
    });
    return true;
  };
  const keepNow = () => void execute(async () => { await api.keep(eventId); back(); });
  function chip(key: ChipKey): { label: string; run: () => void } {
    if (key.startsWith("amount:")) {
      const value = Number(key.slice(7));
      return { label: `월 ${manWon(value)}`, run: () => sendChat(`월 ${manWon(value)}으로 줄여줘`) };
    }
    if (key.startsWith("ask:")) return { label: key.slice(4), run: () => sendChat(key.slice(4)) };
    switch (key) {
      // 기존 감액 검토: 금액을 입력하면 서버의 비율 유지안·수익 보완안 중 AI가 하나를 추천해요.
      case "reduce": return { label: "기존 상품 납입 줄여보기", run: () => askAmount("기존 상품 납입 줄여보기") };
      case "otherAmount": return { label: "다른 조건으로 비교하기", run: () => askAmount("다른 조건으로 비교하기") };
      case "manual": return { label: "금액 직접 입력하기", run: openCompare };
      case "keep": return { label: "지금 계획 유지하기", run: () => void execute(async () => {
        push("user", "지금 계획 유지하기");
        await reply("지금 계획을 그대로 유지할까요? 유지하면 이번 안내는 닫히고, 변화가 또 생기면 홈에서 알려 드릴게요.", ["keepConfirm", "keepCancel"]);
      }) };
      case "keepConfirm": return { label: "네, 유지할게요", run: keepNow };
      case "keepCancel": return { label: "아니요", run: () => void execute(async () => {
        push("user", "아니요");
        await reply("좋아요. 줄이고 싶은 금액이 있으면 편하게 말씀해 주세요.", ["reduce"]);
      }) };
      case "preview": return { label: "감액 결과 미리보기", run: () => { if (nextOption) { setSelected(nextOption.optionId); showStage("replan-products"); } } };
    }
    return { label: key, run: () => undefined };
  }
  const openCompare = () => {
    if (!child && eligibleChildren.length === 1) setChild(eligibleChildren[0].childId);
    showStage("replan-compare");
  };
  const errorNotice = error && <Notice warning>{error}<Button variant="text" onClick={() => setRetry((n) => n + 1)}>다시 조회하기</Button></Notice>;
  const pendingNotice = decision?.approvalStatus === "PENDING" && <Notice>계획 변경 확인을 기다리고 있어요.</Notice>;
  const ownerNotice = decrease && !canApply && <Notice>변경한 계획은 모임장이 확정할 수 있어요.</Notice>;

  if (stage === "replan-adjust" && option) {
    const total = option.comparison.afterMonthlyKrw + option.comparison.changes.reduce((sum, item) =>
      sum + ((edits[item.planItemId] ?? item.afterMonthlyKrw) - item.afterMonthlyKrw), 0);
    const householdAfter = householdMonthly != null ? householdMonthly - option.comparison.beforeMonthlyKrw + total : undefined;
    const left = latestAvailable != null && householdAfter != null ? latestAvailable - householdAfter : undefined;
    const fill = latestAvailable && householdAfter != null ? Math.min(100, Math.max(0, (householdAfter / latestAvailable) * 100)) : 0;
    return <AgentFlow>
      <AccentTitle lines={["상품별 금액을", "직접 정해요"]} />
      {errorNotice}
      <AgentCard title="줄일 수 있는 상품">
        {option.comparison.changes.map((change, index) => {
          const value = edits[change.planItemId] ?? change.afterMonthlyKrw;
          return <AmountStepper key={change.planItemId} head={change.productName ?? `변경 상품 ${index + 1}`}
            value={value} min={0} max={change.beforeMonthlyKrw} disabled={busy}
            onChange={(next) => setEdits({ ...edits, [change.planItemId]: next })}
            result={<>지금 {won(change.beforeMonthlyKrw)} → <b>{won(value)}</b></>} />;
        })}
      </AgentCard>
      <AgentCard title="매달 넣는 돈" aside={<b className="agent-total">{manWon(total)}</b>}>
        {latestAvailable != null && left != null && <div className="agent-room">
          <div className="server-goal-bar"><i style={{ width: `${fill}%` }} /></div>
          <p>
            <span>우리 가족 여유 {manWon(latestAvailable)} 중</span>
            <span className={left < 0 ? "is-over" : ""}>{left < 0 ? `${manWon(-left)} 넘어요` : `남는 돈 ${manWon(left)}`}</span>
          </p>
        </div>}
        <span className="agent-caption">바꾼 금액은 다시 계산한 뒤 확정할 수 있어요</span>
      </AgentCard>
      {footer(busy ? "다시 계산하는 중…" : "이 금액으로 다시 계산하기", recalculate, busy || !Object.keys(edits).length)}
    </AgentFlow>;
  }

  if (reviewingResult) return <AgentFlow>
    <AccentTitle lines={["월 납입 부담을 줄인", "계획을 확인해요"]} />
    {errorNotice}{pendingNotice}
    {option && target?.goal && option.comparison.afterExpectedAmountKrw != null && (() => {
      const goal = target.goal!;
      const expected = option.comparison.afterExpectedAmountKrw!;
      const ratio = goal.targetAmountKrw > 0 ? (expected / goal.targetAmountKrw) * 100 : 0;
      return <AgentCard title={`${target.displayName}의 ${goal.goalName}`}
        aside={<span className="agent-caption">목표 {manWon(goal.targetAmountKrw)}</span>}>
        <p className="agent-goal-summary">수정된 계획대로라면 <b>{option.comparison.targetDate.slice(0, 4)}년</b>에는<br /><b>{won(expected)}</b>이 모여요.</p>
        <AgentNumber label="목표일 예상 금액" value={manWonParts(expected)[0]} unit={manWonParts(expected)[1]}
          caption={option.comparison.beforeExpectedAmountKrw != null ? `지금 계획이면 ${manWon(option.comparison.beforeExpectedAmountKrw)}` : undefined} />
        <AgentProgress ratio={ratio} left={`목표의 ${Math.round(ratio * 10) / 10}%`}
          right={expected < goal.targetAmountKrw ? `${manWon(goal.targetAmountKrw - expected)} 부족` : "목표 달성"} />
      </AgentCard>;
    })()}
    {option && <OptionCard option={option} householdMonthly={householdMonthly} usable={usable}
      showForecast={!(target?.goal && option.comparison.afterExpectedAmountKrw != null)} />}
    {option && <button type="button" className="agent-link-button" disabled={busy} onClick={() => showStage("replan-adjust")}>
      <Icon name="edit" size={16} />금액 직접 조정하기
    </button>}
    {ownerNotice}
    <AgentCard className="agent-terms">
      <AgentCheck strong label="약관에 모두 동의해요" checked={agreedAll}
        onChange={(checked) => setAgreed(Object.fromEntries(agentTerms.map((term) => [term.id, checked])))} />
      <div className="agent-divider" />
      {agentTerms.map((term) => (
        <AgentCheck key={term.id} label={term.label} detail={term.detail} checked={!!agreed[term.id]}
          onChange={(checked) => setAgreed({ ...agreed, [term.id]: checked })} />
      ))}
    </AgentCard>
    <button type="button" className="agent-link-button" disabled={busy} onClick={() => showStage(previewFrom)}>
      <Icon name="back" size={16} />제안으로 돌아가기
    </button>
    <AgentCaption>지금 계산 가정에 따른 예시예요. 실제 수령액을 보장하지 않아요.</AgentCaption>
    {footer(busy ? "처리 중…" : "이 안으로 계획 확정하기", () => void execute(apply),
      busy || !canApply || !option?.canConfirm || !!Object.keys(edits).length || event?.status !== "OPEN" || !agreedAll)}
  </AgentFlow>;

  if (comparing && decrease) return <AgentFlow>
    <AccentTitle lines={["월 납입액을", "얼마로 줄일까요?"]} />
    {errorNotice}{pendingNotice}
    {usable != null && latestAvailable != null && householdMonthly != null && <AgentCard>
      <span className="agent-caption-label">매달 쓸 수 있는 돈</span>
      <div className="agent-number is-accent is-display">{manWonParts(usable)[0]}<span> {manWonParts(usable)[1]} / 월</span></div>
      <AgentEquation items={[
        { value: manWon(latestAvailable), label: "가용금액" }, "−",
        { value: manWon(householdMonthly), label: "매달 넣는 돈" },
      ]} />
      {event?.availabilityTrend && <span className="agent-caption">
        가용금액이 {manWon(event.availabilityTrend.baselineAvailableKrw)}에서 {manWon(event.availabilityTrend.baselineAvailableKrw - latestAvailable)} 줄었어요
      </span>}
    </AgentCard>}
    <AgentCard>
      {eligibleChildren.length > 1 && (
        <label className="direct-select-label">검토할 자녀
          <select disabled={busyOrPreparing} value={child} onChange={(e) => { setChild(e.target.value); setSelected(""); setEdits({}); setAmount(""); }}>
            <option value="">자녀를 선택해 주세요</option>
            {eligibleChildren.map((row) => <option key={row.childId} value={row.childId}>{row.displayName}</option>)}
          </select>
        </label>
      )}
      <WonField label="바꾼 뒤 매달 넣는 돈" value={amount}
        hint={preparing ? "계산하는 동안은 금액을 바꿀 수 없어요"
          : target?.confirmedMonthlyContributionKrw != null ? `지금 ${won(target.confirmedMonthlyContributionKrw)}보다 적게 정해요` : undefined}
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
    {currentReview?.proposalStatus === "NO_OPTIONS" && <Notice>{currentReview.guidance ?? "기존 상품의 납입 조건으로는 입력한 총액에 맞추기 어려워요. 금액을 바꿔 다시 비교해 주세요."}</Notice>}
    {readyOptions.map((candidate, index) => (
      <OptionCard key={candidate.optionId} option={candidate} index={readyOptions.length > 1 ? index : undefined} disabled={busy}
        selected={nextOption?.optionId === candidate.optionId}
        onSelect={readyOptions.length > 1 ? () => { setSelected(candidate.optionId); setEdits({}); } : undefined}
        householdMonthly={householdMonthly} usable={usable} />
    ))}
    {ownerNotice}
    <AgentCaption>확정 전에는 지금 계획이 그대로예요.</AgentCaption>
    {footer(busyOrPreparing ? "감액안 계산 중…" : nextOption ? "감액 결과 미리보기" : "감액안 계산하기",
      () => {
        if (nextOption) { setSelected(nextOption.optionId); showStage("replan-products"); }
        else void execute(calculate);
      }, busyOrPreparing || !validBudget || !canApply)}
  </AgentFlow>;

  if (decrease && stage === "surplus-proposal") {
    const lastId = messages.at(-1)?.id;
    const chatLocked = busyOrPreparing || typing;
    const chipRow = (keys: ChipKey[] | undefined, active: boolean) => keys?.length ? <div className="chat-chips">
      {keys.map((key) => { const c = chip(key); return <button key={key} type="button" className="chat-chip"
        disabled={!active || chatLocked || (key !== "keepConfirm" && key !== "keepCancel" && key !== "manual" && !canReview)}
        onClick={c.run}>{c.label}</button>; })}
    </div> : null;
    const result = <>
      {preparing && <BotRow><div className="chat-bubble"><span role="status"><span className="agent-dots" aria-hidden="true"><i /><i /><i /></span>
        월 {manWon(Number(amount))}에 맞춰 상품별 금액을 나누고 있어요</span></div></BotRow>}
      {currentReview?.proposalStatus === "FAILED" && <BotRow><div className="chat-bubble">감액안 계산에 실패했어요. 같은 금액을 다시 말씀해 주시면 다시 계산할게요.</div></BotRow>}
      {currentReview?.proposalStatus === "NO_OPTIONS" && <BotRow chips={chipRow(["otherAmount"], lastId === calcAnchor)}>
        <div className="chat-bubble">{currentReview.guidance ?? "지금 상품의 납입 조건으로는 그 금액을 맞추기 어려워요. 다른 금액을 말씀해 주세요."}</div></BotRow>}
      {readyOptions.length > 0 && <BotRow chips={chipRow(["otherAmount"], lastId === calcAnchor)}>
        {readyOptions[0]?.strategy !== "AI_ALLOCATION" && <div className="chat-bubble">{readyOptions.length > 1
          ? "두 가지 감액안을 준비했어요. 첫 번째가 AI가 추천하는 안이에요. 마음에 드는 안으로 결과를 미리 볼 수 있어요." : "감액안을 준비했어요."}</div>}
        {readyOptions.map((candidate, index) => (
          <OptionCard key={candidate.optionId} option={candidate} index={readyOptions.length > 1 ? index : undefined} disabled={busy}
            selected={readyOptions.length > 1 && nextOption?.optionId === candidate.optionId}
            selectLabel="이 안으로 결과 미리보기"
            onSelect={() => { setSelected(candidate.optionId); setEdits({}); showStage("replan-products"); }}
            householdMonthly={householdMonthly} usable={usable} />
        ))}
      </BotRow>}
    </>;
    return <AgentFlow>
      <div className="review-chat">
        <div className="chat-date"><span>{today()}</span></div>
        <div className="chat-status"><i />내 조건으로 비교하기</div>
        {errorNotice}{pendingNotice}
        {intro >= 1 && <BotRow time={intro >= INTRO_DONE ? startedAt : undefined}
          chips={intro >= INTRO_DONE ? chipRow(["reduce", "keep", "ask:펀드는 그대로 두고 3만원 줄여줘"], !messages.length) : undefined}>
          <h2 className="chat-greeting">{guardianName ? `${guardianName} 보호자님,` : "보호자님,"} 안녕하세요.<br />첫WON 납입 상담 AI예요.</h2>
          {intro >= 2 && <>
            <p className="chat-lead">최근 3개월 동안 월 가용금액이 줄었어요.</p>
            {event && <AvailabilityCard event={event} average={household?.financeSummary.monthlyAvailableKrw} householdMonthly={householdMonthly} />}
          </>}
          {intro >= 3 && <div className="chat-bubble">
            {usable == null || usable >= 0 ? "부담되면 매달 넣는 돈을 줄여볼까요?" : <>지금 계획이 월 가용금액보다 커요. 납입액을 줄여볼까요?</>}
            <span className="chat-hint">원하는 조건이 있으면 말로 알려 주세요. 예: "월 25만 원으로 줄여줘", "펀드는 그대로 두고 3만 원 줄여줘"</span>
          </div>}
          {intro >= 3 && eligibleChildren.length > 1 && <div className="chat-bubble">
            <label className="direct-select-label">어느 자녀 계획을 상담할까요?
              <select disabled={chatLocked} value={child} onChange={(e) => { setChild(e.target.value); setSelected(""); setEdits({}); setAmount(""); }}>
                <option value="">자녀를 선택해 주세요</option>
                {eligibleChildren.map((row) => <option key={row.childId} value={row.childId}>{row.displayName}</option>)}
              </select>
            </label>
          </div>}
        </BotRow>}
        {intro < INTRO_DONE && <BotRow><div className="chat-bubble"><span role="status"><span className="agent-dots" aria-hidden="true"><i /><i /><i /></span> 입력 중…</span></div></BotRow>}
        {messages.map((message) => <Fragment key={message.id}>
          {message.role === "user"
            ? <div className="chat-user"><p>"{message.text}"</p><time>{message.time}</time></div>
            : <BotRow time={message.time} chips={chipRow(message.chips, message.id === lastId)}>
                <div className="chat-bubble">{message.text}</div>
              </BotRow>}
          {message.id === calcAnchor && result}
        </Fragment>)}
        {typing && <BotRow><div className="chat-bubble"><span role="status"><span className="agent-dots" aria-hidden="true"><i /><i /><i /></span> AI가 생각 중…</span></div></BotRow>}
        {ownerNotice}
        <button type="button" className="agent-link-button chat-form-link" disabled={chatLocked || !canReview} onClick={openCompare}>
          금액 입력 화면으로 비교하기
        </button>
        <div ref={chatEnd} className="chat-end" />
      </div>
      {createPortal(<ChatComposer disabled={chatLocked || !canReview} onSend={sendChat} />,
        document.getElementById("app-actions") ?? document.body)}
    </AgentFlow>;
  }

  return <AgentFlow>
    <AccentTitle lines={event?.direction === "INCREASE" ? ["늘어난 여력에 맞춰,", "납입 계획을 살펴봐요."]
      : ["줄어든 여력에 맞춰,", "납입 계획을 살펴봐요."]} />
    {event && <AvailabilityCard event={event} average={household?.financeSummary.monthlyAvailableKrw} householdMonthly={householdMonthly} />}
    {errorNotice}{pendingNotice}
    {event && <AgentBubble>
      {decrease ? (usable == null || usable >= 0 ? "부담되면 매달 넣는 돈을 줄여볼까요?" : <>지금 계획이 월 가용금액보다 커요.<br />납입액을 줄여볼까요?</>) : event.summary}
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

const strategyName: Record<string, string> = { AI_ALLOCATION: "AI 맞춤안", KEEP_RATIO: "비율 유지안", RETURN_SUPPORT: "수익 보완안" };

type ChipKey = "reduce" | "keep" | "keepConfirm" | "keepCancel" | "preview" | "otherAmount" | "manual" | `amount:${number}` | `ask:${string}`;
type ChatMessage = { id: string; role: "user" | "agent"; text: string; time: string; chips?: ChipKey[];
  trace?: { tools: string[]; by: "MODEL" | "RULES"; budget?: number | null } };
const TYPING_MS = 1500;
/** 첫 화면 단계별 등장 시각(ms): 인사 → 가용금액 카드 → 질문 → 빠른 답장 */
const INTRO_DELAYS = [1500, 3300, 5300, 6300];
const INTRO_DONE = INTRO_DELAYS.length;
const pause = (ms: number) => new Promise((resolve) => setTimeout(resolve, ms));
const clock = () => new Date().toLocaleTimeString("ko-KR", { hour: "2-digit", minute: "2-digit", second: "2-digit", hour12: false });
const today = () => { const d = new Date(); return `${d.getFullYear()}.${String(d.getMonth() + 1).padStart(2, "0")}.${String(d.getDate()).padStart(2, "0")}`; };

/** 상담봇 한 턴: 아바타 → 내용 → 빠른 답장 → 시각 */
function BotRow({ children, chips, time }: { children: React.ReactNode; chips?: React.ReactNode; time?: string }) {
  return <div className="chat-bot">
    <span className="chat-avatar" aria-hidden="true">
      <svg viewBox="0 0 40 40" width="40" height="40">
        <circle cx="20" cy="20" r="20" fill="#E3EDFF" />
        <line x1="20" y1="6" x2="20" y2="10" stroke="#2B3A55" strokeWidth="2" strokeLinecap="round" />
        <circle cx="20" cy="5.5" r="1.8" fill="#2B3A55" />
        <rect x="9" y="11" width="22" height="18" rx="9" fill="#fff" stroke="#3D6FE8" strokeWidth="2.2" />
        <circle cx="16" cy="19" r="1.8" fill="#2B3A55" /><circle cx="24" cy="19" r="1.8" fill="#2B3A55" />
        <path d="M16.5 23.5q3.5 2.5 7 0" stroke="#2B3A55" strokeWidth="1.8" fill="none" strokeLinecap="round" />
      </svg>
    </span>
    <div className="chat-bot-body">{children}</div>
    {chips}
    {time && <time>{time}</time>}
  </div>;
}

function AvailabilityCard({ event, average, householdMonthly }: { event: ReviewEvent; average?: number; householdMonthly?: number }) {
  const trend = event.availabilityTrend;
  const latest = trend?.months.find((month) => month.month === event.detectedMonth);
  const difference = trend && latest ? latest.availableKrw - trend.baselineAvailableKrw : null;
  const decrease = event.direction === "DECREASE";
  const monthLabel = (month: string) => {
    const [, m] = month.split("-");
    return m ? `${Number(m)}월` : month;
  };
  const [diffValue, diffUnit] = manWonParts(Math.abs(difference ?? 0));

  return <AgentCard>
    <div className="agent-card-head">
      <span className="agent-caption-label">월 가용금액</span>
      <AgentTag>3개월 연속 {decrease ? "줄었어요" : "늘었어요"}</AgentTag>
    </div>
    {difference != null && trend && latest ? <>
      <AgentNumber accent={difference < 0} value={`${difference < 0 ? "−" : "+"}${diffValue}`} unit={`${diffUnit} / 월`}
        caption={`기준 ${manWon(trend.baselineAvailableKrw)} → ${monthLabel(latest.month)} ${manWon(latest.availableKrw)}, ${manWon(Math.abs(difference))} ${difference < 0 ? "줄었어요" : "늘었어요"}`} />
      <AgentTrendBars compact
        label={`최초 기준 ${manWon(trend.baselineAvailableKrw)}, ${trend.months.map((month) => `${month.month} ${manWon(month.availableKrw)}`).join(", ")}`}
        bars={[
          { label: "기준", amount: trend.baselineAvailableKrw },
          ...trend.months.map((month) => ({ label: monthLabel(month.month), amount: month.availableKrw })),
        ]} />
      {householdMonthly != null && <>
        <div className="agent-divider" />
        <dl className="availability-calculation">
          <div><dt>{monthLabel(latest.month)} 가용금액</dt><dd>{manWon(latest.availableKrw)}</dd></div>
          <div><dt>매달 넣는 돈</dt><dd>− {manWon(householdMonthly)}</dd></div>
          <div className="availability-calculation-total"><dt>쓸 수 있는 돈</dt><dd>{manWon(latest.availableKrw - householdMonthly)}</dd></div>
        </dl>
      </>}
    </> : <>
      {average != null && <AgentNumber value={manWonParts(average)[0]} unit={`${manWonParts(average)[1]} / 월`} caption="최근 확정 분석의 월평균 가용액" />}
      <p className="agent-note">이 이벤트의 기준액과 월별 확정값을 확인할 수 없어요.</p>
    </>}
  </AgentCard>;
}

function OptionCard({ option, index, selected, onSelect, selectLabel = "이 조정안 선택하기", disabled, householdMonthly, showForecast = true }: {
  option: ReviewOption; index?: number; selected?: boolean; onSelect?: () => void; selectLabel?: string; disabled?: boolean;
  householdMonthly?: number; usable?: number; showForecast?: boolean;
}) {
  const c = option.comparison;
  const amount = (value: number | null) => value == null ? "—" : manWon(value);
  if (option.strategy === "AI_ALLOCATION") return <AiReductionCard option={option} disabled={disabled}
    onSelect={onSelect} selectLabel={selectLabel} householdMonthly={householdMonthly} showForecast={showForecast} />;
  return <AgentCard className={`agent-option-card${selected && index !== undefined ? " replan-comparison-card" : ""}`}
    title={index !== undefined ? (strategyName[option.strategy ?? ""] ?? `조정안 ${index + 1}`)
      : option.strategy === "AI_ALLOCATION" ? "AI 맞춤안" : "바꾸면 이렇게 돼요"}
    aside={option.strategy === "AI_ALLOCATION" ? <AgentTag>AI 맞춤</AgentTag>
      : index !== undefined ? <>{index === 0 && option.strategy !== "DIRECT" && <AgentTag>AI 추천</AgentTag>}{selected && <AgentTag>선택됨</AgentTag>}</> : undefined}>
    <div className="agent-option-monthly"><AgentNumber label="매달 넣는 돈" accent value={manWonParts(c.afterMonthlyKrw)[0]} unit={manWonParts(c.afterMonthlyKrw)[1]}
      caption={<>현재 {manWon(c.beforeMonthlyKrw)}{c.beforeMonthlyKrw > c.afterMonthlyKrw
        ? <>보다 <b>{manWon(c.beforeMonthlyKrw - c.afterMonthlyKrw)} 줄어요</b></> : "을 유지해요"}</>} /></div>
    {showForecast && <div className="agent-option-forecast">
      <dl>
        {[
          { label: "목표일 예상 금액", before: c.beforeExpectedAmountKrw, after: c.afterExpectedAmountKrw },
          { label: "목표까지 부족한 금액", before: c.beforeShortfallKrw, after: c.afterShortfallKrw },
        ].map(({ label, before, after }) => <div key={label}>
          <dt>{label}</dt>
          <dd><b><span className="sr-only">변경 후 </span>{amount(after)}</b>
            {before != null && after != null && <small>현재 {amount(before)}{after === before
              ? "을 유지해요" : <>에서 {after < before ? "감소" : "증가"}</>}</small>}
          </dd>
        </div>)}
      </dl>
    </div>}
    {householdMonthly != null && householdMonthly > c.beforeMonthlyKrw && <AgentCompareRow label="가구 전체 매달 넣는 돈"
      after={manWon(householdMonthly - c.beforeMonthlyKrw + c.afterMonthlyKrw)} />}
    <div>
      {c.changes.map((change, i) => <AgentProductRow key={change.planItemId}
        name={change.productName ?? `변경 상품 ${i + 1}`} comparison
        before={won(change.beforeMonthlyKrw)} after={won(change.afterMonthlyKrw)} accent />)}
      {(c.kept ?? []).map((item, i) => <AgentProductRow key={item.planItemId}
        name={item.productName ?? `유지 상품 ${i + 1}`} comparison after={won(item.afterMonthlyKrw)} />)}
    </div>
    {c.explanation === "보호자 직접 비교"
      ? <p className="agent-note">직접 고친 금액으로 비교했어요.</p>
      : <details className="agent-why"><summary>{option.strategy === "AI_ALLOCATION" ? "이렇게 나눈 기준"
          : c.explanation.startsWith("비교용") ? "이 안은 어떻게 계산했나요" : "AI가 이 안을 고른 이유"}</summary><p>{c.explanation}</p></details>}
    {onSelect && <Button disabled={disabled || !option.canConfirm} onClick={onSelect}>{selectLabel}</Button>}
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
