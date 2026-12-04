import { useRef, useState } from "react";
import { AccentTitle, Button, Card, DonutChart, Field, Icon, KeyValueRow, Notice, Pill, ProductRow } from "./components";
import { financeApi, type AppliedInitialPlan, type DraftCandidate, type DraftPreview, type DraftRecommendation, type GoalDraft, type ServerFamily, type InvestmentProfile } from "./be2FinanceApi";
import { duration, money } from "./model";
import { investmentTypes, policies } from "./investment-policy";
import { PlanActions } from "./PlanControls";
import { BudgetChart, ForecastChart } from "./DirectCharts";
import "./server-portfolio.css";

export default function InitialDraftRecommendation({ draft, family, profile, onRetake, childName }: {
  draft: GoalDraft; family: ServerFamily; profile: InvestmentProfile; onRetake: () => void; childName?: string;
}) {
  const api = financeApi(family.guardianId, family.familyId);
  const [run, setRun] = useState<DraftRecommendation | null>(null);
  const [productNames, setProductNames] = useState<Record<string, string>>({});
  const [preview, setPreview] = useState<DraftPreview | null>(null);
  const [applied, setApplied] = useState<AppliedInitialPlan | null>(null);
  const request = useRef<{ simulationId: string; key: string } | null>(null);
  const [pending, setPending] = useState(false);
  const [error, setError] = useState("");
  const [editing, setEditing] = useState<DraftCandidate | null>(null);

  async function recommend() {
    setPending(true);
    setError("");
    setRun(null);
    setPreview(null);
    setEditing(null);
    try {
      const result = await api.recommendDraft(draft);
      setRun(result);
      const productIds = [...new Set(result.topPortfolios.flatMap(({ items }) => items.map(({ productId }) => productId)))];
      const details = await Promise.allSettled(productIds.map((id) => api.productDetail(id)));
      setProductNames(Object.fromEntries(details.flatMap((detail) => detail.status === "fulfilled"
        ? [[detail.value.summary.productId, detail.value.summary.productName]] : [])));
    } catch (problem) {
      setError(problem instanceof Error ? problem.message : "추천을 불러올 수 없어요.");
    } finally {
      setPending(false);
    }
  }

  async function compare(result: DraftRecommendation, candidate: DraftCandidate) {
    setPending(true);
    setError("");
    setPreview(null);
    try {
      setPreview(await api.previewDraft(draft, result, candidate));
    } catch (problem) {
      setError(problem instanceof Error ? problem.message : "미리보기를 불러올 수 없어요.");
    } finally {
      setPending(false);
    }
  }

  async function confirm(result: DraftPreview) {
    if (!result.canConfirm || pending || applied) return;
    if (request.current?.simulationId !== result.simulationId) {
      request.current = { simulationId: result.simulationId, key: crypto.randomUUID() };
    }
    setPending(true);
    setError("");
    try {
      setApplied(await api.confirmDraft(draft, result.simulationId, request.current.key));
    } catch (problem) {
      setError(problem instanceof Error ? problem.message : "계획을 확정할 수 없어요.");
    } finally {
      setPending(false);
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
        <p className="complete-note">시연용 계획을 저장했어요. 실제 상품 가입·납입·거래는 이루어지지 않아요.</p>
      </section>
    </div>;
  }

  return (
    <div className="server-portfolio">
      <div className={editing ? "page-intro" : "flow-head"}>
        <div className="flow-pills">
          <Pill tone="white">{investmentTypes.find((type) => type.code === profile.investmentType)?.name ?? "설문 결과"}</Pill>
          <Pill tone="outline">{Object.values(policies).find((policy) => policy.code === profile.preferenceType)?.name ?? "선택 기준"}</Pill>
        </div>
        {editing ? <h1>예산 안에서,<br />아이의 내일을 직접 그려요.</h1>
          : <AccentTitle lines={[`${childName ? `${childName}에게` : "우리 아이에게"} 맞춘`, "포트폴리오예요"]} />}
        <p className="flow-lead">{draft.goal.goalName} {money(draft.goal.targetAmountKrw)} · {duration(draft.goal.durationMonths)} 뒤</p>
      </div>
      {pending && <p role="status">서버에서 계산 중이에요.</p>}
      {error && <Notice warning>{error}</Notice>}
      {!editing && <>
        {!run && <Card className="flow-card server-recommend-start">
          <strong className="flow-card-title"><Icon name="check" size={16} />우리 가족의 설문 결과를 반영해요</strong>
          <p className="flow-card-text">목표와 월 납입액을 기준으로 상품 구성과 예상 금액을 확인해요.</p>
          <div className="summary-line"><span>매달 준비할 금액</span><strong>{money(draft.goal.monthlyBudgetKrw)}</strong></div>
          <Button disabled={pending} onClick={() => void recommend()}>우리 아이 포트폴리오 추천받기</Button>
        </Card>}
        {run && <div className="section-heading"><h2>추천 포트폴리오</h2><span>{run.topPortfolios.length}개 안</span></div>}
        {run && run.topPortfolios.length === 0 && <Notice>조건에 맞는 추천안이 없어요.</Notice>}
        {run && run.topPortfolios.map((candidate) => <Card className="flow-card recommend-portfolio" key={candidate.candidateId}>
          <div className="flow-card-head"><span className="flow-eyebrow">매달 나눠 넣을 금액 (목표 설정에서 정한 월 납입액)</span><Pill tone="outline">추천 {candidate.rank}안</Pill></div>
          <CandidateComposition candidate={candidate} budget={run.monthlyBudgetKrw} productNames={productNames} />
          <div className="direct-product-projection"><div className="row"><strong>목표일 예상액</strong><b className="push">{money(candidate.expectedAmountKrw)}</b></div>
            <small>목표일 {draft.targetDate} · 현재 계산 기준</small></div>
          <Button variant="secondary" disabled={pending || !candidate.canApply}
            onClick={() => { setEditing(candidate); setPreview(null); }}>이 추천으로 상품 고르기</Button>
        </Card>)}
        <div className="server-portfolio-links">
          <Button variant="text" disabled={pending} onClick={onRetake}>투자 성향 다시 진단하기</Button>
          {run && <Button variant="text" disabled={pending} onClick={() => void recommend()}>추천 다시 받기</Button>}
        </div>
      </>}
      {run && editing && <>
        {editing.items.every((item) => item.assetClass) ? <BudgetChart budget={run.monthlyBudgetKrw} amounts={{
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
        {editing.items.map((item, index) => <Card className="direct-editable-product selected" key={`${item.productId}:${item.optionCode}`}>
          <div className="row"><span className="badge">시연용 상품 · {assetInfo(item.assetClass).label}</span><span className="push server-selected-label"><Icon name="check" size={16} />선택됨</span></div>
          <h2>{productNames[item.productId] ?? item.catalogKey}</h2>
          <Field label={`${productNames[item.productId] ?? item.catalogKey} 월 납입액`} suffix="원"
            type="number" min="0" step="1" inputMode="numeric" disabled={pending} value={item.monthlyAmountKrw} onChange={(event) => {
            const value = event.target.valueAsNumber;
            setEditing({ ...editing, items: editing.items.map((row, i) => i === index
              ? { ...row, monthlyAmountKrw: Number.isSafeInteger(value) && value >= 0 ? value : 0 } : row) });
            setPreview(null);
          }} />
          <div className="summary-line"><span>납입기간</span><strong>{duration(item.paymentMonths)} · {item.paymentMonths}개월</strong></div>
          <p className="small muted integrated-product-terms">자녀 목표기간은 {duration(draft.goal.durationMonths)}이며, 상품 납입기간과 별도예요.</p>
          <details className="scope-details direct-product-details"><summary>상품 옵션 확인</summary><p>{item.optionCode}</p><p>추천안에 포함된 상품과 옵션을 사용해요. 금액을 조정한 뒤 서버에서 조건을 확인해 주세요.</p></details>
        </Card>)}
        {preview && <div aria-live="polite">
          {preview.expectedAmountKrw !== null && <ForecastChart expected={preview.expectedAmountKrw} target={draft.goal.targetAmountKrw} />}
          <Card className="flow-card"><strong className="flow-card-title"><Icon name="check" size={16} />확정 전 · 최종 확인</strong>
            <div className="home-rows"><KeyValueRow label="목표" value={`${draft.goal.goalName} ${money(draft.goal.targetAmountKrw)}`} />
              <KeyValueRow label="목표일" value={draft.targetDate} /></div>
            <div className="summary-line"><span>월 납입액</span><strong>{money(preview.allocatedKrw)}</strong></div>
            {preview.shortfallKrw !== null && <div className="summary-line"><span>목표 부족액</span><strong>{money(preview.shortfallKrw)}</strong></div>}
            {preview.violations.map((violation, index) => <Notice warning key={`${violation.code}:${index}`}>{violation.message || violation.code}</Notice>)}
            {preview.warnings.map((warning) => <Notice key={warning}>{warning}</Notice>)}
            {!preview.canConfirm && <Notice warning>이 미리보기는 확정 조건을 충족하지 않았어요. 금액을 조정해 다시 확인해 주세요.</Notice>}
          </Card>
        </div>}
        <PlanActions previous={() => setEditing(null)} disabled={pending}
          next={() => { if (preview?.canConfirm) void confirm(preview); else void compare(run, editing); }}
          label={pending ? "서버에서 확인 중…" : preview?.canConfirm ? "계획 확정하기" : "이 구성으로 계획 확인하기"}
          note="시연용 계획이에요. 실제 상품 가입이나 거래는 이루어지지 않아요." />
      </>}
      <p className="flow-note is-left">시연용 상품과 설문 결과로 구성한 계획이에요. 실제 상품 가입이나 거래는 이루어지지 않아요.</p>
    </div>
  );
}

const assetStyles = {
  CASH: { label: "수시입출금", color: "var(--color-primary-soft)" },
  SAVINGS: { label: "예·적금", color: "var(--color-primary)" },
  BOND_FUND: { label: "채권형 펀드", color: "var(--color-primary-mid)" },
  EQUITY_FUND: { label: "주식형 펀드", color: "var(--color-primary-strong)" },
  INSURANCE: { label: "보험", color: "var(--color-level-below)" },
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
  return <>
    <div className="recommend-donut">
      <DonutChart label="상품군별 추천 비율" size={200} thickness={28} parts={compositionParts(candidate.items)}>
        <strong className="recommend-donut-value">{money(budget)}</strong><small>매달</small>
      </DonutChart>
      <p className="recommend-summary"><strong>{candidate.items.length}개 상품에<br />나눠 담았어요</strong><small>목표와 설문 결과를 반영했어요.</small></p>
    </div>
    <div className="product-rows">{candidate.items.map((item) => <ProductRow key={`${item.productId}:${item.optionCode}`}
      color={assetInfo(item.assetClass).color} name={assetInfo(item.assetClass).label}
      description={productNames[item.productId] ?? item.catalogKey} amount={money(item.monthlyAmountKrw)}
      percent={`${budget > 0 ? Math.round(item.monthlyAmountKrw / budget * 100) : 0}%`} />)}</div>
  </>;
}
