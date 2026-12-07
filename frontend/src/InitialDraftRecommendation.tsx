import { createUuid } from "./uuid";
import { useEffect, useMemo, useRef, useState } from "react";
import { Button, Icon, Notice, SignupProgress } from "./components";
import { financeApi, type AppliedInitialPlan, type DraftCandidate, type DraftCandidateDesign, type DraftForecastItem, type DraftPreview, type DraftRecommendation, type GoalDraft, type ServerFamily, type InvestmentProfile, type ServerProductDetail } from "./be2FinanceApi";
import { duration, money, won } from "./model";
import { investmentTypes } from "./investment-policy";
import { manWon } from "./man-won";
import type { FlowProps } from "./Registration";
import "./server-portfolio.css";

export type ServerPlanStage = "portfolio" | "products" | "approval" | "complete";
type EditingPlan = DraftCandidateDesign & {
  editedProductId?: string;
  rejectedAmountProductId?: string;
  invalidAmountInputs?: Record<string, string | undefined>;
};

export default function InitialDraftRecommendation({ draft, family, profile, onPrevious, childName, onConfirmed, onNextChild, stage, setStage, footer, onHome, onBusyChange }: {
  draft: GoalDraft; family: ServerFamily; profile: InvestmentProfile; onPrevious: () => void; childName?: string;
  onConfirmed: () => void; onNextChild?: () => void;
  stage: ServerPlanStage; setStage: (stage: ServerPlanStage) => void;
  footer: FlowProps["footer"]; onHome: () => void; onBusyChange: (busy: boolean) => void;
}) {
  const { guardianId, familyId } = family;
  const api = useMemo(() => financeApi(guardianId, familyId), [guardianId, familyId]);
  const [run, setRun] = useState<DraftRecommendation | null>(null);
  const [productDetails, setProductDetails] = useState<Record<string, ServerProductDetail>>({});
  const productNames = Object.fromEntries(Object.entries(productDetails).map(([id, detail]) => [id, detail.summary.productName]));
  const [preview, setPreview] = useState<DraftPreview | null>(null);
  const [applied, setApplied] = useState<AppliedInitialPlan | null>(null);
  const request = useRef<{ simulationId: string; key: string } | null>(null);
  const [pending, setPending] = useState(draft.status !== "CONFIRMED");
  const [error, setError] = useState("");
  const [productGroup, setProductGroup] = useState<ProductGroup>("예·적금");
  const [selectedCandidateId, setSelectedCandidateId] = useState<string>();
  const [editing, setEditing] = useState<EditingPlan | null>(null);

  const [attempt, setAttempt] = useState(0);
  const recommendation = useRef<{ attempt: number; result: Promise<DraftRecommendation> } | null>(null);

  useEffect(() => {
    if (draft.status === "CONFIRMED") return;
    let active = true;
    if (recommendation.current?.attempt !== attempt) {
      recommendation.current = { attempt, result: api.recommendDraft(draft) };
    }
    const resultPromise = recommendation.current.result;
    void (async () => {
      try {
        const result = await resultPromise;
        if (!active) return;
        const ids = [...new Set(result.topPortfolios.flatMap(({ items }) => items.map(({ productId }) => productId)))];
        const details = await Promise.allSettled(ids.map((id) => api.productDetail(id)));
        if (!active) return;
        setProductDetails(Object.fromEntries(details.flatMap((detail) => detail.status === "fulfilled"
          ? [[detail.value.summary.productId, detail.value]] : [])));
        setRun(result);
      } catch (problem) {
        if (active) setError(problem instanceof Error ? problem.message : "추천을 불러올 수 없어요.");
      } finally {
        if (active) setPending(false);
      }
    })();
    return () => { active = false; };
  }, [api, attempt, draft]);

  function retryRecommendation() {
    setPending(true);
    setError("");
    setRun(null);
    setSelectedCandidateId(undefined);
    setEditing(null);
    setPreview(null);
    setAttempt((value) => value + 1);
  }

  function showStage(next: ServerPlanStage) {
    setError("");
    setStage(next);
    window.scrollTo(0, 0);
  }

  async function compare(result: DraftRecommendation, candidate: DraftCandidateDesign, stayOnProducts = false) {
    onBusyChange(true);
    setPending(true);
    setError("");
    setPreview(null);
    try {
      setPreview(await api.previewDraft(draft, result, candidate));
      if (!stayOnProducts) showStage("approval");
    } catch (problem) {
      setError(problem instanceof Error ? problem.message : "미리보기를 불러올 수 없어요.");
    } finally {
      setPending(false);
      onBusyChange(false);
    }
  }

  async function confirm(result: DraftPreview) {
    if (!result.canConfirm || pending || applied) return;
    if (request.current?.simulationId !== result.simulationId) {
      request.current = { simulationId: result.simulationId, key: createUuid() };
    }
    onBusyChange(true);
    setPending(true);
    setError("");
    try {
      setApplied(await api.confirmDraft(draft, result.simulationId, request.current.key));
      onConfirmed();
      showStage("complete");
    } catch (problem) {
      setError(problem instanceof Error ? problem.message : "계획을 확정할 수 없어요.");
    } finally {
      setPending(false);
      onBusyChange(false);
    }
  }

  const typeName = investmentTypes.find((type) => type.code === profile.investmentType)?.name;
  const target = childName ? `${childName}` : "아이";
  const goalLine = `${draft.goal.goalName} ${manWon(draft.goal.targetAmountKrw)} · ${duration(draft.goal.durationMonths)}`;
  const nameOf = (item: { productId: string; catalogKey: string }) => productNames[item.productId] ?? item.catalogKey;
  const providerOf = (item: { productId: string }) => productDetails[item.productId]?.summary.providerName;
  const subOf = (item: DraftForecastItem) => [providerOf(item), assetInfo(item.assetClass ?? productDetails[item.productId]?.summary.assetClass).kind]
    .filter(Boolean).join(" · ");

  if (applied || draft.status === "CONFIRMED") {
    const end = draft.targetDate ? new Date(draft.targetDate) : null;
    return <div className="server-plan server-plan-complete">
      <span className="server-plan-check"><Icon name="check" size={30} /></span>
      <h1 className="server-plan-title is-center">{target}의 계획을<br /><span>확정했어요</span></h1>
      <p className="server-plan-lead is-center">홈에서 진행 상황을 볼 수 있어요.</p>
      <section className="server-plan-card server-plan-rows">
        <p><span>목표</span><strong>{draft.goal.goalName} {manWon(draft.goal.targetAmountKrw)}</strong></p>
        <p><span>기간</span><strong>{duration(draft.goal.durationMonths)}{end && !Number.isNaN(end.getTime()) ? ` · ${end.getFullYear()}년 ${end.getMonth() + 1}월` : ""}</strong></p>
        <p><span>매달</span><strong>{manWon(preview?.allocatedKrw ?? draft.goal.monthlyBudgetKrw)}</strong></p>
      </section>
      {onNextChild && <button type="button" className="server-plan-link" onClick={onNextChild}>다른 아이 목표도 정하기</button>}
      {footer("홈으로", onHome)}
    </div>;
  }

  const selectedItems = editing?.items.filter((item) => item.selected !== false) ?? [];
  if (stage === "approval" && preview && run && editing) {
    const expectedPct = preview.expectedAmountKrw != null && draft.goal.targetAmountKrw > 0
      ? Math.round((preview.expectedAmountKrw / draft.goal.targetAmountKrw) * 100) : null;
    return <div className="server-plan">
      <PlanProgress />
      <h1 className="server-plan-title">이 계획으로<br /><span>확정할까요?</span></h1>
      {error && <Notice warning>{error}</Notice>}
      <section className="server-plan-card server-plan-goal">
        <small>{target}의 {draft.goal.goalName}</small>
        <strong>{manWon(draft.goal.targetAmountKrw)} · {duration(draft.goal.durationMonths)}</strong>
        {preview.expectedAmountKrw != null && <>
          <p className="server-plan-expect"><span>{duration(draft.goal.durationMonths)} 뒤</span>
            <b>{manWon(preview.expectedAmountKrw)}{expectedPct != null ? ` (${expectedPct}%)` : ""}</b></p>
          <div className="server-plan-meter"><i style={{ width: `${Math.min(100, expectedPct ?? 0)}%` }} /></div>
        </>}
        <p className="server-plan-total"><span>매달 넣을 돈</span><strong>{manWon(preview.allocatedKrw)}</strong></p>
      </section>
      <section className="server-plan-card server-plan-products">
        {selectedItems.filter((item) => item.monthlyAmountKrw > 0).map((item) => (
          <div className="server-plan-product" key={`${item.productId}:${item.optionCode}`}>
            <i style={{ background: assetInfo(item.assetClass).color }} />
            <div><strong>{nameOf(item)}</strong><small>{subOf(item)} · {duration(item.paymentMonths)} 납입</small></div>
            <b>{manWon(item.monthlyAmountKrw)}</b>
          </div>
        ))}
      </section>
      {preview.violations.map((violation, index) => <Notice warning key={`${violation.code}:${index}`}>{violation.message || violation.code}</Notice>)}
      {preview.warnings.map((warning) => <Notice key={warning}>{warning}</Notice>)}
      {!preview.canConfirm && <Notice warning>금액을 다시 바꿔서 확인해 주세요.</Notice>}
      <p className="server-plan-fineprint">예상 금액은 지금 가정으로 계산한 예시예요. 실제 수령액을 보장하지 않아요.</p>
      <button type="button" className="server-plan-link" disabled={pending} onClick={() => showStage("products")}>금액 다시 바꾸기</button>
      {footer(pending ? "계획 저장 중…" : "이 계획으로 확정하기", () => void confirm(preview),
        pending || !preview.canConfirm)}
    </div>;
  }

  const designing = stage === "products" && editing;
  const allocated = selectedItems.reduce((sum, item) => sum + item.monthlyAmountKrw, 0);
  const budgetExceeded = run !== null && allocated > run.monthlyBudgetKrw;
  const budgetItem = selectedItems.find((item) => item.productId === editing?.editedProductId) ?? selectedItems[0];
  const groupedItems = (editing?.items ?? []).map((item, index) => {
    const detail = productDetails[item.productId];
    const asset = item.assetClass ?? detail?.summary.assetClass;
    const productOption = detail?.summary.options.find((option) => option.optionCode === item.optionCode);
    const minMonthly = productOption?.demoEffective?.minMonthlyKrw ?? productOption?.minMonthlyKrw ?? 0;
    const maxMonthly = productOption?.demoEffective?.maxMonthlyKrw ?? productOption?.maxMonthlyKrw ?? Infinity;
    const maxTotal = productOption?.demoEffective?.maxTotalKrw ?? productOption?.maxTotalKrw;
    const maxForPeriod = maxTotal == null ? Infinity : Math.floor(maxTotal / item.paymentMonths);
    const maxAmount = Math.min(maxMonthly, maxForPeriod);
    const invalidAmountInput = editing?.invalidAmountInputs?.[item.productId];
    const amountError = invalidAmountInput === undefined
      ? amountLimitMessage(item.monthlyAmountKrw, Math.max(1, minMonthly), maxMonthly, maxForPeriod)
      : invalidAmountMessage(invalidAmountInput);
    return { item, index, detail, asset, group: groupForAsset(asset), productOption, minMonthly, maxMonthly, maxAmount, amountError, invalidAmountInput };
  });
  const itemHasError = ({ item, amountError }: typeof groupedItems[number]) => item.selected !== false && amountError !== null;
  const hasAmountErrors = groupedItems.some(itemHasError);
  const cannotCalculate = pending || selectedItems.length === 0 || hasAmountErrors || budgetExceeded;
  const productGroups: ProductGroup[] = groupedItems.some(({ group }) => group === "기타")
    ? ["예·적금", "펀드", "보험", "기타"] : ["예·적금", "펀드", "보험"];
  const groupTotal = (group: ProductGroup) => groupedItems
    .filter((row) => row.group === group && row.item.selected !== false)
    .reduce((sum, row) => sum + row.item.monthlyAmountKrw, 0);
  const errorGroups = productGroups.filter((group) => groupedItems.some((row) => row.group === group && itemHasError(row)));
  const visibleItems = groupedItems.filter(({ group }) => group === productGroup);
  const candidate = run?.topPortfolios.find((item) => item.candidateId === selectedCandidateId)
    ?? run?.topPortfolios[0];
  const startEditing = (next: DraftCandidate) => {
    setEditing(next); setProductGroup("예·적금"); setPreview(null);
  };

  if (!designing) {
    const expectedPct = candidate && draft.goal.targetAmountKrw > 0
      ? Math.round((candidate.expectedAmountKrw / draft.goal.targetAmountKrw) * 100) : null;
    const candidateTotal = candidate?.items.reduce((sum, item) => sum + item.monthlyAmountKrw, 0) ?? 0;
    const fullAllocation = candidate?.recommendationReasons?.allocationReasonCodes.includes("FULL_ALLOCATION");
    return <div className="server-plan">
      <PlanProgress />
      <h1 className="server-plan-title">{target}에게 맞춘<br />
        {run && run.topPortfolios.length > 1 ? <><span>추천 {run.topPortfolios.length}가지</span>예요</> : <span>추천 구성이에요</span>}
      </h1>
      <p className="server-plan-lead">{goalLine} · 매달 {manWon(run?.monthlyBudgetKrw ?? draft.goal.monthlyBudgetKrw)}</p>
      {pending && <p role="status" className="server-plan-lead">추천을 계산하고 있어요.</p>}
      {error && <Notice warning>{error}</Notice>}
      {run && run.topPortfolios.length === 0 && <Notice>조건에 맞는 추천안이 없어요.</Notice>}
      {run && candidate && <>
        {run.topPortfolios.length > 1 && (
          <div className="server-plan-segment" role="tablist" aria-label="추천안">
            {run.topPortfolios.map((item) => (
              <button key={item.candidateId} type="button" role="tab" aria-selected={item.candidateId === candidate.candidateId}
                className={item.candidateId === candidate.candidateId ? "is-active" : ""}
                onClick={() => setSelectedCandidateId(item.candidateId)}>
                {item.rank}안{item.rank === 1 ? " · 추천" : ""}
              </button>
            ))}
          </div>
        )}
        <section className="server-plan-card server-plan-forecast">
          <div className="server-plan-forecast-head">
            <div><small>{duration(draft.goal.durationMonths)} 뒤 예상</small>
              <p><b>{Math.round(candidate.expectedAmountKrw / 10000).toLocaleString("ko-KR")}</b> 만원</p></div>
            {expectedPct != null && <span className="server-plan-badge">목표의 {expectedPct}%</span>}
          </div>
          <div className="server-plan-stack" aria-hidden="true">
            {candidate.items.filter((item) => item.monthlyAmountKrw > 0).map((item) => (
              <i key={`${item.productId}:${item.optionCode}`} style={{ flexGrow: item.monthlyAmountKrw, background: assetInfo(item.assetClass).color }} />
            ))}
          </div>
          {candidate.items.filter((item) => item.monthlyAmountKrw > 0).map((item) => (
            <div className="server-plan-product" key={`${item.productId}:${item.optionCode}`}>
              <i style={{ background: assetInfo(item.assetClass).color }} />
              <div><strong>{nameOf(item)}</strong><small>{subOf(item)}</small></div>
              <b>{manWon(item.monthlyAmountKrw)}</b>
            </div>
          ))}
        </section>
        <p className="server-plan-fineprint">
          {fullAllocation ? `예산 ${manWon(candidateTotal)}을 다 쓰고, ` : ""}{typeName ? `${typeName}에 맞춰 골랐어요.` : "선호도에 맞춰 골랐어요."}
        </p>
        <button type="button" className="server-plan-link" disabled={pending || !candidate.canApply}
          onClick={() => { startEditing(candidate); showStage("products"); }}>상품별 금액 바꾸기</button>
        {footer(pending ? "계획 확인 중…" : "이 구성으로 하기", () => { startEditing(candidate); void compare(run, candidate); },
          pending || !candidate.canApply)}
      </>}
      {!candidate && !pending && <div className="server-portfolio-links">
        <Button variant="text" onClick={onPrevious}>이전 단계</Button>
        <Button variant="text" onClick={retryRecommendation}>추천 다시 받기</Button>
      </div>}
    </div>;
  }

  if (!run || !editing) return null;
  const remaining = run.monthlyBudgetKrw - allocated;
  return (
    <div className="server-plan">
      <PlanProgress />
      <h1 className="server-plan-title">상품별 금액을<br /><span>조정해 보세요</span></h1>
      {error && <Notice warning>{error}</Notice>}
      <section className="server-plan-card server-plan-budget">
        <p><span>매달 <b>{manWon(run.monthlyBudgetKrw)}</b> 중 <b>{manWon(allocated)}</b> 담았어요</span>
          <strong className={remaining < 0 ? "is-over" : ""}>{remaining < 0 ? `${manWon(-remaining)} 넘어요` : `남은 ${manWon(remaining)}`}</strong></p>
        <div className="server-plan-stack" aria-hidden="true">
          {productGroups.map((group) => <i key={group} style={{ flexGrow: groupTotal(group), background: groupColor[group] }} />)}
        </div>
        <ul className="server-plan-legend">
          {productGroups.map((group) => <li key={group}><i style={{ background: groupColor[group] }} />{group} {manWon(groupTotal(group))}</li>)}
        </ul>
      </section>
      <div className="server-plan-tabs" role="tablist" aria-label="상품 종류">
        {productGroups.map((group) => (
          <button key={group} type="button" role="tab" aria-selected={group === productGroup}
            className={group === productGroup ? "is-active" : ""} onClick={() => setProductGroup(group)}>
            {errorGroups.includes(group) && <i className="server-plan-dot" aria-label="확인 필요" />}
            <b>{group}</b><small>{manWon(groupTotal(group))}</small>
          </button>
        ))}
      </div>
      <p className="server-plan-hint">동그라미를 눌러 빼거나 다시 담고, 금액 숫자를 누르면 바로 입력돼요.</p>
      {visibleItems.length === 0 && <p className="server-plan-hint">이 추천안에는 {productGroup} 상품이 없어요.</p>}
      <div className="server-plan-items">
        {visibleItems.map(({ item, index, detail, asset, group, productOption, minMonthly, maxAmount, amountError, invalidAmountInput }) => {
          const selected = item.selected !== false;
          const insurance = group === "보험";
          const name = nameOf(item);
          const serverAmountError = preview?.violations.find((violation) =>
            violation.code === "AMOUNT_OUT_OF_RANGE" && violation.productId === item.productId)?.message;
          const budgetError = budgetExceeded && item === budgetItem
            ? `다른 상품을 그대로 두면 이 상품에는 월 ${limitMoney(Math.max(0, run.monthlyBudgetKrw - (allocated - item.monthlyAmountKrw)))}까지 담을 수 있어요.`
            : null;
          const minText = minMonthly > 0 ? limitMoney(minMonthly) : null;
          const maxText = Number.isFinite(maxAmount) ? limitMoney(maxAmount) : null;
          const limitLabel = minText && maxText ? `월 ${minText} ~ ${maxText}`
            : minText ? `월 ${minText}부터 · 최대 제한 없음` : maxText ? `월 ${maxText}까지` : "";
          const canSetMonths = asset === "CASH" || asset === "BOND_FUND" || asset === "EQUITY_FUND";
          const savingsOptions = asset === "SAVINGS" ? detail?.summary.options.filter((option) =>
            option.active && option.termMonths != null && option.termMonths <= draft.goal.durationMonths) ?? [] : [];
          const warn = selected && Boolean(amountError || serverAmountError);
          const updateItem = (changes: Partial<Pick<typeof item, "selected" | "monthlyAmountKrw" | "paymentMonths" | "optionCode">>) => {
            setEditing({ ...editing, editedProductId: item.productId, rejectedAmountProductId: undefined,
              invalidAmountInputs: changes.monthlyAmountKrw === undefined ? editing.invalidAmountInputs
                : { ...editing.invalidAmountInputs, [item.productId]: undefined },
              items: editing.items.map((row, i) => i === index ? { ...row, ...changes } : row) });
            setPreview(null);
          };
          const step = (delta: number) => updateItem({ monthlyAmountKrw: Math.max(0, item.monthlyAmountKrw + delta) });
          return <article className={`server-plan-card server-plan-item${selected ? "" : " is-off"}`} key={item.productId}>
            <div className="server-plan-item-head">
              <button type="button" className={`server-plan-pick${selected ? " is-on" : ""}`} disabled={pending}
                aria-pressed={selected} aria-label={`${name} ${selected ? "빼기" : "담기"}`}
                onClick={() => updateItem({ selected: !selected })}>{selected && <Icon name="check" size={14} />}</button>
              <div><strong>{name}</strong><small>{subOf(item)}{!selected && limitLabel ? ` · ${limitLabel}` : ""}</small></div>
            </div>
            {!selected ? (
              <button type="button" className="server-plan-readd" disabled={pending} onClick={() => updateItem({ selected: true })}>눌러서 다시 담기</button>
            ) : insurance ? <>
              <div className="server-plan-fixed"><span>월 납입액</span><strong>{won(item.monthlyAmountKrw)}<Icon name="lock" size={14} /></strong></div>
              <p className="server-plan-row"><span>납입기간</span>
                <b>{duration(item.paymentMonths)} 납입{productOption?.termMonths != null ? ` · ${duration(productOption.termMonths)} 만기` : ""}</b></p>
              <p className="server-plan-cond">보험은 월 보험료와 납입기간이 정해져 있어 바꿀 수 없어요. 담거나 빼기만 할 수 있어요.</p>
              <p className="server-plan-cond">중간에 해지하면 낸 보험료보다 적게 돌려받을 수 있어요.</p>
            </> : <>
              <div className="server-plan-amount">
                <button type="button" aria-label={`${name} 1만원 줄이기`} disabled={pending} onClick={() => step(-10000)}>−</button>
                <label className={warn ? "is-warn" : ""}>
                  <input inputMode="numeric" disabled={pending} aria-label={`${name} 월 납입액`}
                    aria-invalid={warn || Boolean(budgetError)}
                    value={invalidAmountInput ?? item.monthlyAmountKrw.toLocaleString("ko-KR")}
                    size={Math.max(4, (invalidAmountInput ?? item.monthlyAmountKrw.toLocaleString("ko-KR")).length)}
                    onFocus={(event) => event.currentTarget.select()}
                    onChange={(event) => {
                      const raw = event.target.value.replace(/,/g, "").trim();
                      if (!/^(0|[1-9][0-9]*)$/.test(raw) || !Number.isSafeInteger(Number(raw))) {
                        setEditing({ ...editing, rejectedAmountProductId: undefined,
                          invalidAmountInputs: { ...editing.invalidAmountInputs, [item.productId]: raw } });
                        setPreview(null);
                        return;
                      }
                      updateItem({ monthlyAmountKrw: Number(raw) });
                    }} />
                  <span>원 / 월</span><Icon name="edit" size={14} />
                </label>
                <button type="button" aria-label={`${name} 1만원 늘리기`} disabled={pending} onClick={() => step(10000)}>+</button>
              </div>
              {warn && <p className="server-plan-warn" role="alert">{amountError ?? serverAmountError}</p>}
              {budgetError && <p className="server-plan-warn" role="alert">{budgetError}</p>}
              {limitLabel && <p className="server-plan-cond">{limitLabel}</p>}
              {canSetMonths ? <>
                <label className="server-plan-row"><span>납입기간</span>
                  <select value={item.paymentMonths} disabled={pending}
                    onChange={(event) => updateItem({ paymentMonths: Number(event.target.value) })}>
                    {Array.from({ length: draft.goal.durationMonths }, (_, i) => i + 1).map((months) =>
                      <option key={months} value={months}>{duration(months)}</option>)}
                  </select></label>
                <p className="server-plan-cond">1개월 ~ 목표기간 {duration(draft.goal.durationMonths)} 안에서 바꿀 수 있어요.</p>
              </> : savingsOptions.length > 1 ? <>
                <div className="server-plan-row"><span>납입기간</span>
                  <div className="server-plan-chips">
                    {savingsOptions.map((option) => (
                      <button key={option.optionCode} type="button" disabled={pending}
                        className={option.optionCode === item.optionCode ? "is-active" : ""}
                        onClick={() => { if (option.termMonths) updateItem({ paymentMonths: option.termMonths, optionCode: option.optionCode }); }}>
                        {option.termMonths}개월
                      </button>
                    ))}
                  </div></div>
                <p className="server-plan-cond">적금은 정해진 기간 중에서 골라요. 만기 뒤엔 다시 가입해야 해요.</p>
              </> : (
                <p className="server-plan-row"><span>납입기간</span><b>{duration(item.paymentMonths)}{asset === "SAVINGS" ? " 고정" : ""}</b></p>
              )}
            </>}
          </article>;
        })}
      </div>
      {hasAmountErrors && <p className="server-plan-alert">{errorGroups.join(", ")}에 조건에 맞지 않는 상품이 있어요. 고치면 다음으로 넘어갈 수 있어요.</p>}
      {!hasAmountErrors && budgetExceeded && <p className="server-plan-alert">한 달 예산보다 {manWon(-remaining)} 많이 담았어요. 금액을 줄여 주세요.</p>}
      {selectedItems.length === 0 && <p className="server-plan-alert">상품을 하나 이상 담아 주세요.</p>}
      {footer(pending ? "계획 확인 중…" : "계획 확인하기", () => void compare(run, editing), cannotCalculate)}
    </div>
  );
}

/** 계획 만들기 3단계 중 3단계 진행 막대 */
function PlanProgress() {
  return <div className="server-plan-progress"><SignupProgress step={3} total={3} label="추천 · 계획 확정" name="계획 만들기" /></div>;
}

const groupColor: Record<ProductGroup, string> = {
  "예·적금": "var(--color-primary)",
  펀드: "var(--color-primary-strong)",
  보험: "var(--color-level-below)",
  기타: "var(--color-line)",
};

function limitMoney(amount: number) {
  return amount % 100 === 0 ? money(amount) : won(amount);
}

function invalidAmountMessage(input: string) {
  if (input === "") return "월 납입액을 입력해 주세요.";
  if (input.startsWith("-")) return "월 납입액에는 음수를 입력할 수 없어요.";
  if (/^0[0-9]/.test(input)) return "올바른 납입액을 입력해 주세요. 금액 앞에는 0을 붙일 수 없어요.";
  return "올바른 납입액을 원 단위 정수로 입력해 주세요.";
}

function amountLimitMessage(amount: number, minimum: number, monthlyLimit: number, periodLimit: number) {
  if (amount > monthlyLimit) return `이 상품은 월 ${limitMoney(monthlyLimit)}까지 납입할 수 있어요.`;
  if (amount > periodLimit) return `선택한 납입기간에는 월 ${limitMoney(periodLimit)}까지 납입할 수 있어요.`;
  if (amount === 0 && minimum === 1) return "선택한 상품의 납입액을 1원 이상 입력해 주세요.";
  if (amount < minimum) return `이 상품은 월 ${limitMoney(minimum)} 이상 납입해야 해요.`;
  return null;
}

type ProductGroup = "예·적금" | "펀드" | "보험" | "기타";

function groupForAsset(asset: DraftCandidate["items"][number]["assetClass"]): ProductGroup {
  switch (asset) {
    case "CASH":
    case "SAVINGS":
      return "예·적금";
    case "INSURANCE":
      return "보험";
    case "BOND_FUND":
    case "EQUITY_FUND":
      return "펀드";
    default:
      return "기타";
  }
}

const assetStyles = {
  CASH: { kind: "통장", color: "var(--color-primary-soft)" },
  SAVINGS: { kind: "적금", color: "var(--color-primary)" },
  BOND_FUND: { kind: "채권형 펀드", color: "var(--color-primary-mid)" },
  EQUITY_FUND: { kind: "주식형 펀드", color: "var(--color-primary-strong)" },
  INSURANCE: { kind: "저축보험", color: "var(--color-level-below)" },
};

function assetInfo(asset: DraftCandidate["items"][number]["assetClass"]) {
  return asset ? assetStyles[asset] : { kind: "상품", color: "var(--color-muted)" };
}
