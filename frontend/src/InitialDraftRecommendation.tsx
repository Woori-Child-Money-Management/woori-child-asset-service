import { useEffect, useMemo, useRef, useState } from "react";
import { AccentTitle, BigNumber, Button, Card, DonutChart, Field, Icon, KeyValueRow, Notice, Pill, ProductRow, Tabs } from "./components";
import { financeApi, type AppliedInitialPlan, type DraftCandidate, type DraftPreview, type DraftRecommendation, type GoalDraft, type ServerFamily, type InvestmentProfile, type ServerProductDetail } from "./be2FinanceApi";
import { ProductRequirements } from "./ProductRequirements";
import { duration, money } from "./model";
import { assetClasses, investmentTypes, policies } from "./investment-policy";
import { PlanActions } from "./PlanControls";
import { BudgetChart, ForecastChart } from "./DirectCharts";
import type { FlowProps } from "./Registration";
import "./server-portfolio.css";

export type ServerPlanStage = "portfolio" | "products" | "approval" | "complete";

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
  const [editing, setEditing] = useState<DraftCandidate | null>(null);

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

  async function compare(result: DraftRecommendation, candidate: DraftCandidate, stayOnProducts = false) {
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
      request.current = { simulationId: result.simulationId, key: crypto.randomUUID() };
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

  if (applied || draft.status === "CONFIRMED") {
    return <div className="save-complete complete-split server-complete">
      <section className="complete-hero">
        <span className="pill pill-blue complete-pill">계획 확정 · 시연용</span>
        <span className="complete-check"><Icon name="check" size={28} /></span>
        <h1>{childName ? `${childName}의` : "아이의"} 계획을<br />확정했어요</h1>
        <p>홈 대시보드에서 가구 전체 납입 계획과<br />자녀별 달성 전망을 확인할 수 있어요.</p>
        <div className="complete-timeline"><div><span>지금 · 시작</span><span>{draft.goal.goalName} · {duration(draft.goal.durationMonths)} 뒤</span></div><i /></div>
      </section>
      <section className="complete-sheet">
        <div className="home-rows">
          <KeyValueRow label="목표" value={`${draft.goal.goalName} ${money(draft.goal.targetAmountKrw)}`} />
          <KeyValueRow label="기간" value={duration(draft.goal.durationMonths)} />
          <KeyValueRow label="월 총부담" value={money(preview?.allocatedKrw ?? draft.goal.monthlyBudgetKrw)} className="is-total" />
        </div>
        {onNextChild && <Button onClick={onNextChild}>다른 자녀 목표 설정하기</Button>}
        <p className="complete-note">시연용 계획을 저장했어요. 실제 상품 가입·납입·거래는 이루어지지 않아요.</p>
      </section>
      {footer("홈에서 내 계획 확인하기", onHome)}
    </div>;
  }

  if (stage === "approval" && preview && run && editing) {
    const selected = editing.items.filter((item) => item.monthlyAmountKrw > 0);
    return <>
      <div className="flow-head">
        <Pill tone="outline">확정 전 · 최종 확인</Pill>
        <AccentTitle lines={["아이를 위한 계획을", "한눈에 살펴보세요"]} />
      </div>
      {error && <Notice warning>{error}</Notice>}
      <Card className="flow-card plan-summary">
        <div className="flow-card-head"><span>{childName ? `${childName}의 ` : ""}{draft.goal.goalName}</span></div>
        <BigNumber size="display"
          value={(draft.goal.targetAmountKrw / 10000).toLocaleString("ko-KR", { maximumFractionDigits: 2 })}
          unit={`만 원 · ${duration(draft.goal.durationMonths)}`} />
        <div className="home-rows">
          <KeyValueRow label="설정 월 예산" value={money(run.monthlyBudgetKrw)} />
          <KeyValueRow label="월 총부담" value={money(preview.allocatedKrw)} className="is-total" />
        </div>
      </Card>
      <div className="flow-subheading"><h2>선택한 상품 구성</h2><Pill tone="white">읽기 전용</Pill></div>
      <Card className="flow-card">
        <div className="product-rows">
          {selected.map((item) => (
            <ProductRow key={`${item.productId}:${item.optionCode}`}
              color={assetInfo(item.assetClass).color} name={productNames[item.productId] ?? item.catalogKey}
              description={`납입기간 ${duration(item.paymentMonths)}`} amount={money(item.monthlyAmountKrw)}
              percent={`${preview.allocatedKrw ? ((item.monthlyAmountKrw / preview.allocatedKrw) * 100).toFixed(1) : 0}%`} />
          ))}
        </div>
      </Card>
      {preview.expectedAmountKrw !== null && <ForecastChart expected={preview.expectedAmountKrw} target={draft.goal.targetAmountKrw} />}
      {preview.violations.map((violation, index) => <Notice warning key={`${violation.code}:${index}`}>{violation.message || violation.code}</Notice>)}
      {preview.warnings.map((warning) => <Notice key={warning}>{warning}</Notice>)}
      {!preview.canConfirm && <Notice warning>상품 설계에서 금액을 조정해 다시 확인해 주세요.</Notice>}
      <div className="flow-secondary">
        <Button variant="secondary" disabled={pending} onClick={() => showStage("products")}>상품 설계 수정하기</Button>
      </div>
      {footer(pending ? "계획 저장 중…" : "이 계획으로 확정하기", () => void confirm(preview),
        pending || !preview.canConfirm)}
    </>;
  }

  const designing = stage === "products" && editing;
  const groupedItems = (editing?.items ?? []).map((item, index) => ({
    item, index, group: groupForAsset(item.assetClass ?? productDetails[item.productId]?.summary.assetClass),
  }));
  const productGroups: ProductGroup[] = groupedItems.some(({ group }) => group === "기타")
    ? ["예·적금", "보험", "펀드", "기타"] : ["예·적금", "보험", "펀드"];
  const visibleItems = groupedItems.filter(({ group }) => group === productGroup);
  const candidate = run?.topPortfolios.find((item) => item.candidateId === selectedCandidateId)
    ?? run?.topPortfolios[0];
  const matchesRecommendation = !!editing && candidate?.candidateId === editing.candidateId
    && editing.items.every((item, index) => item.monthlyAmountKrw === candidate.items[index]?.monthlyAmountKrw);
  const expected = preview ? preview.expectedAmountKrw : matchesRecommendation ? candidate.expectedAmountKrw : null;
  const reasons = candidate?.recommendationReasons;
  const reasonLabels = reasons
    ? [...reasons.allocationReasonCodes, ...reasons.productReasonCodes, ...reasons.rankingReasonCodes]
        .flatMap((code) => recommendationReasonLabels[code] ?? [])
    : [];
  return (
    <div className="server-portfolio">
      <div className={designing ? "page-intro" : "flow-head"}>
        {designing ? <>
          <span className="eyebrow">06 · 추천 · 계획 확정 · 보호자 상품 선택</span>
          <h1>예산 안에서,<br />아이의 내일을 직접 그려요.</h1>
          <p>{duration(draft.goal.durationMonths)} 뒤 {money(draft.goal.targetAmountKrw)} 목표</p>
        </> : <>
          <div className="flow-pills">
            <Pill tone="white">{investmentTypes.find((type) => type.code === profile.investmentType)?.name ?? "설문 결과"}</Pill>
            <Pill tone="outline">{Object.values(policies).find((policy) => policy.code === profile.preferenceType)?.name ?? "선택 기준"}</Pill>
          </div>
          <AccentTitle lines={[`${childName ? `${childName}에게` : "우리 아이에게"} 맞춘`, "포트폴리오예요"]} />
          <p className="flow-lead">{draft.goal.goalName} {money(draft.goal.targetAmountKrw)} · {duration(draft.goal.durationMonths)} 뒤</p>
        </>}
      </div>
      {pending && <p role="status">서버에서 계산 중이에요.</p>}
      {error && <Notice warning>{error}</Notice>}
      {!designing && <>
        {run && run.topPortfolios.length === 0 && <Notice>조건에 맞는 추천안이 없어요.</Notice>}
        {run && candidate && <>
          {run.topPortfolios.length > 1 && (
            <Tabs options={run.topPortfolios.map(recommendationLabel)} value={recommendationLabel(candidate)}
              onChange={(label) => setSelectedCandidateId(run.topPortfolios.find((item) => recommendationLabel(item) === label)?.candidateId)} />
          )}
          <Card className="flow-card recommend-portfolio">
            <span className="flow-eyebrow">매달 나눠 넣을 금액 (목표 설정에서 정한 월 납입액)</span>
            <CandidateComposition candidate={candidate} budget={run.monthlyBudgetKrw} productNames={productNames} />
          </Card>
          {reasonLabels.length > 0 && <Card className="flow-card recommend-reasons">
            <strong className="flow-card-title"><Icon name="check" size={16} />이렇게 구성한 이유</strong>
            <ol className="recommend-steps">{reasonLabels.map((reason) => <li key={reason}>{reason}</li>)}</ol>
          </Card>}
          <PlanActions previous={onPrevious} disabled={pending || !candidate.canApply}
            next={() => { setEditing(candidate); setProductGroup("예·적금"); setPreview(null); showStage("products"); }}
            label="이 추천으로 상품 고르기" />
        </>}
        {!candidate && !pending && <div className="server-portfolio-links">
          <Button variant="text" onClick={onPrevious}>이전 단계</Button>
          <Button variant="text" onClick={retryRecommendation}>추천 다시 받기</Button>
        </div>}
      </>}
      {run && designing && editing && <>
        {editing.items.every((item) => item.assetClass) ? <BudgetChart splitDeposits budget={run.monthlyBudgetKrw} amounts={{
          예금: editing.items.filter((item) => item.assetClass === "CASH").reduce((sum, item) => sum + item.monthlyAmountKrw, 0),
          적금: editing.items.filter((item) => item.assetClass === "SAVINGS").reduce((sum, item) => sum + item.monthlyAmountKrw, 0),
          보험: editing.items.filter((item) => item.assetClass === "INSURANCE").reduce((sum, item) => sum + item.monthlyAmountKrw, 0),
          펀드: editing.items.filter((item) => item.assetClass === "BOND_FUND" || item.assetClass === "EQUITY_FUND").reduce((sum, item) => sum + item.monthlyAmountKrw, 0),
        }} /> : <Card className="direct-allocation">
          <h2>월 납입 예산 배분</h2>
          <DonutChart size={170} thickness={22} label="월 납입액 배분" parts={compositionParts(editing.items)}>
            <small>배분 합계</small><strong>{money(editing.items.reduce((sum, item) => sum + item.monthlyAmountKrw, 0))}</strong>
          </DonutChart>
          <Notice>상품군이 확인되지 않은 상품이 있어 상품별 납입액으로 표시해요.</Notice>
        </Card>}
        <div className="section-heading"><h2>상품 선택·납입 조건</h2><span>추천 {editing.rank}안</span></div>
        <Tabs options={productGroups} value={productGroup} onChange={setProductGroup} />
        {visibleItems.length === 0 && <Notice>이 추천안에 포함된 {productGroup} 상품이 없어요.</Notice>}
        {visibleItems.map(({ item, index, group }) => {
          const original = candidate?.items[index];
          const forecast = preview
            ? preview.items?.find((row) => row.productId === item.productId && row.optionCode === item.optionCode
                && row.monthlyAmountKrw === item.monthlyAmountKrw && row.paymentMonths === item.paymentMonths)
            : original?.productId === item.productId && original.optionCode === item.optionCode
              && original.monthlyAmountKrw === item.monthlyAmountKrw && original.paymentMonths === item.paymentMonths ? original : undefined;
          const insurance = group === "보험";
          const detail = productDetails[item.productId];
          const asset = item.assetClass ?? detail?.summary.assetClass;
          const productOption = detail?.summary.options.find((option) => option.optionCode === item.optionCode);
          const canSetMonths = asset === "CASH" || asset === "BOND_FUND" || asset === "EQUITY_FUND";
          const savingsOptions = asset === "SAVINGS" ? detail?.summary.options.filter((option) =>
            option.active && option.termMonths != null && option.termMonths <= draft.goal.durationMonths) ?? [] : [];
          const changePeriod = (paymentMonths: number, optionCode = item.optionCode) => {
            setEditing({ ...editing, items: editing.items.map((row, i) => i === index
              ? { ...row, paymentMonths, optionCode } : row) });
            setPreview(null);
          };
          return <Card className="direct-editable-product selected" key={item.productId}>
            <div className="row"><span className="badge">시연용 상품 · {assetInfo(item.assetClass ?? detail?.summary.assetClass).label}</span><label className="direct-product-check push">
              <input type="checkbox" checked disabled aria-label={`${productNames[item.productId] ?? item.catalogKey} 선택`} />
              <span>선택</span>
            </label></div>
            <h2>{productNames[item.productId] ?? item.catalogKey}</h2>
            <Field label="상품별 월 납입액" aria-label={`${productNames[item.productId] ?? item.catalogKey} 월 납입액`} suffix="원"
              type="number" min="0" step="1" inputMode="numeric" disabled={pending} readOnly={insurance} value={item.monthlyAmountKrw} onChange={(event) => {
              const value = event.target.valueAsNumber;
              setEditing({ ...editing, items: editing.items.map((row, i) => i === index
                ? { ...row, monthlyAmountKrw: Number.isSafeInteger(value) && value >= 0 ? value : 0 } : row) });
              setPreview(null);
            }} />
            {canSetMonths ? (
              <label className="direct-select-label">납입기간
                <select value={item.paymentMonths} disabled={pending} onChange={(event) => changePeriod(Number(event.target.value))}>
                  {Array.from({ length: draft.goal.durationMonths }, (_, index) => index + 1).map((months) =>
                    <option key={months} value={months}>{months}개월</option>)}
                </select>
              </label>
            ) : savingsOptions.length > 1 ? (
              <label className="direct-select-label">가입·납입기간
                <select value={item.optionCode} disabled={pending} onChange={(event) => {
                  const option = savingsOptions.find((entry) => entry.optionCode === event.target.value);
                  if (option?.termMonths) changePeriod(option.termMonths, option.optionCode);
                }}>
                  {savingsOptions.map((option) => <option key={option.optionCode} value={option.optionCode}>
                    {option.termMonths}개월
                  </option>)}
                </select>
              </label>
            ) : (
              <p>납입기간 {duration(item.paymentMonths)}
                {insurance && productOption?.termMonths != null && ` · 만기 ${duration(productOption.termMonths)}`}
                {insurance && " (납입기간과 월 보험료 고정)"}
              </p>
            )}
            <p className="small muted integrated-product-terms">자녀 목표기간은 {duration(draft.goal.durationMonths)}이며, 상품 납입기간과 별도예요.</p>
            <div className="direct-product-projection">
              <div className="row">
                <strong>목표시점 예상 {insurance ? "환급금" : "수령액"}</strong>
                <b className="push">{forecast?.expectedReceiptKrw == null ? "—" : money(forecast.expectedReceiptKrw)}</b>
              </div>
              <small>{item.monthlyAmountKrw === 0 ? "합계 미반영"
                : forecast?.expectedReceiptKrw != null ? "합계 반영"
                : preview ? "계산 결과를 확인해 주세요."
                : "계획 한눈에 보기에서 계산해요."}</small>
            </div>
            <details className="scope-details direct-product-details">
              <summary>상품 상세보기·계산 가정</summary>
              {detail ? <ProductRequirements detail={detail} optionCode={item.optionCode} />
                : <p>현재 상품 상세를 조회할 수 없어요.</p>}
              {forecast?.principalKrw != null && (
                <p><strong>{insurance ? "목표일까지 납입 보험료" : "목표일까지 납입 원금"}</strong> {money(forecast.principalKrw)}</p>
              )}
              {forecast?.receiptDate && <p><strong>수령 가능일</strong> {forecast.receiptDate}</p>}
              <p>예상 금액은 시연용 계산 결과예요. {insurance && "해지 시점과 상품 조건에 따라 환급금이 달라질 수 있어요."}</p>
            </details>
          </Card>;
        })}
        {expected != null
          ? <ForecastChart expected={expected} target={draft.goal.targetAmountKrw} />
          : <section className="direct-forecast">
              <div className="section-heading"><h2>목표 시점 예상 수령액</h2></div>
              <Card>
                <p>{preview ? "상품별 납입 조건을 확인해 주세요." : "현재 납입액으로 예상 수령액을 다시 계산할 수 있어요."}</p>
                {preview?.violations.map((violation, index) => (
                  <Notice warning key={`${violation.code}:${index}`}>{violation.message || violation.code}</Notice>
                ))}
                {!preview && <Button variant="secondary" disabled={pending}
                  onClick={() => void compare(run, editing, true)}>예상 수령액 다시 계산</Button>}
              </Card>
            </section>}
        <details className="scope-details">
          <summary>금리·세금·만기 계산 가정</summary>
          <p>새로 납입할 금액을 기준으로 계산해요. 기존 자녀 자금과 가구의 전체 금융자산은 합산하지 않아요.</p>
          <p>상품별 납입기간과 목표일을 기준으로 계산해요. 상품 금리, 세금·수수료, 만기·환급 조건은 서버의 상품별 계산 기준을 적용해요.</p>
          <p>상품별 납입 조건과 수령 가능일은 각 상품의 상세보기에서 확인할 수 있어요.</p>
        </details>
        <PlanActions previous={() => { if (!pending) showStage("portfolio"); }} disabled={pending}
          next={() => void compare(run, editing)}
          label={pending ? "계획 확인 중…" : "계획 한눈에 보기"} />
      </>}
      <p className="flow-note is-left">시연용 상품과 설문 결과로 구성한 계획이에요. 실제 상품 가입이나 거래는 이루어지지 않아요.</p>
    </div>
  );
}

const recommendationReasonLabels: Record<string, string> = {
  FULL_ALLOCATION: "설정한 월 납입액 안에서 예산을 전부 배분했어요.",
  PARTIAL_ALLOCATION: "상품의 납입 조건에 맞춰 월 예산의 일부를 배분했어요.",
  ELIGIBLE_PRODUCT_OPTIONS: "상품별 납입 조건을 충족하는 구성을 골랐어요.",
  WEIGHTED_PORTFOLIO_SCORE: "선호도를 반영한 평가 기준으로 추천 순서를 정했어요.",
};

const recommendationLabel = (candidate: DraftCandidate) => `추천 ${candidate.rank}안`;

type ProductGroup = "예·적금" | "보험" | "펀드" | "기타";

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
  CASH: { label: assetClasses[0], color: "var(--color-primary-soft)" },
  SAVINGS: { label: assetClasses[1], color: "var(--color-primary)" },
  BOND_FUND: { label: assetClasses[2], color: "var(--color-primary-mid)" },
  EQUITY_FUND: { label: assetClasses[3], color: "var(--color-primary-strong)" },
  INSURANCE: { label: assetClasses[4], color: "var(--color-level-below)" },
};

function assetInfo(asset: DraftCandidate["items"][number]["assetClass"]) {
  return asset ? assetStyles[asset] : { label: "상품", color: "var(--color-muted)" };
}

function compositionParts(items: DraftCandidate["items"]) {
  return items.map((item) => ({ value: item.monthlyAmountKrw, color: assetInfo(item.assetClass).color,
    label: `${assetInfo(item.assetClass).label}:${item.productId}:${item.optionCode}` }));
}

function CandidateComposition({ candidate, budget, productNames }: {
  candidate: DraftCandidate; budget: number; productNames: Record<string, string>;
}) {
  const percent = (amount: number) => budget > 0 ? Math.round((amount / budget) * 100) : 0;
  const groups = Object.entries(assetStyles).map(([asset, style]) => {
    const items = candidate.items.filter((item) => item.assetClass === asset);
    return {
      ...style,
      value: items.reduce((sum, item) => sum + item.monthlyAmountKrw, 0),
      description: items.length ? items.map((item) => productNames[item.productId] ?? item.catalogKey).join(" · ")
        : "이번 추천에서 제외",
    };
  });
  const rows = [...groups, ...candidate.items.filter((item) => !item.assetClass).map((item) => ({
    ...assetInfo(undefined), label: productNames[item.productId] ?? item.catalogKey,
    value: item.monthlyAmountKrw, description: "상품군 미확인",
  }))];
  const largest = rows.reduce((most, row) => row.value > most.value ? row : most);
  return <>
    <div className="recommend-donut">
      <DonutChart label="상품군별 추천 비율" size={200} thickness={28} parts={rows}>
        <strong className="recommend-donut-value">{money(budget)}</strong><small>매달</small>
      </DonutChart>
      <p className="recommend-summary">
        <strong>{rows.filter((row) => row.value > 0).length}개 상품군에<br />나눠 담았어요</strong>
        <small>가장 큰 비중은 {largest.label} {percent(largest.value)}%</small>
      </p>
    </div>
    <div className="product-rows">{rows.map((row) => <ProductRow key={row.label}
      color={row.color} name={row.label} description={row.description} amount={money(row.value)}
      percent={`${percent(row.value)}%`} />)}</div>
  </>;
}
