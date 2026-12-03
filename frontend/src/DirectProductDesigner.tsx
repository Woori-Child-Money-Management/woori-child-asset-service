import { useState } from "react";
import { Button, Card, Field, Notice, Tabs } from "./components";
import { duration, money } from "./model";
import type { FlowProps } from "./Registration";
import { DESIGN_ASSUMPTIONS, DIRECT_POLICY, directCatalog, groups } from "./plan-catalog";
import {
  buildDirectPortfolio,
  currentDesign,
  defaultDirectTerms,
  designFromPortfolio,
  directPlanIssue,
  directProjection,
  directSummary,
  directTermsIssue,
  editDirectMonthly,
  toggleDirectProduct,
  wonAmount,
} from "./plan-calculations";
import type { DirectProduct, DirectTerms, PlanDesign } from "./plan-types";
import { PlanActions, WonField } from "./PlanControls";
import { BudgetChart, ForecastChart } from "./DirectCharts";

export default function DirectProductDesigner({ s, update, go, fail }: FlowProps) {
  const d = currentDesign(s),
    r = directSummary(s, d);
  const redesign = s.replanDraft?.mode === "new" && !!s.savedPlan;
  const previousBudget = redesign
    ? Number(designFromPortfolio(s.savedPlan!.portfolio).budgetInput)
    : 0;
  const [shown, setShown] = useState(2);
  const patch = (p: Partial<PlanDesign>, financial = true) =>
    update({ planDesign: { ...d, ...p } }, financial);
  const matches = (p: DirectProduct) =>
    (!d.filterMonthly || (d.filterMonthly >= p.minMonthly && d.filterMonthly <= p.maxMonthly)) &&
    (!d.filterMonths || p.terms.includes(d.filterMonths));
  const selected = directCatalog.filter((p) => p.group === d.group && d.terms[p.id]?.selected);
  const candidates = directCatalog.filter(
    (p) => p.group === d.group && !d.terms[p.id]?.selected && matches(p),
  );
  const changeMonths = (p: DirectProduct, months: number) =>
    patch({
      terms: {
        ...d.terms,
        [p.id]: { ...(d.terms[p.id] ?? defaultDirectTerms(p, s.goal.months)), months },
      },
    });
  return (
    <>
      <div className="page-intro">
        <span className="eyebrow">06 · 추천 · 계획 확정 · 보호자 상품 선택</span>
        <h1>
          예산 안에서,
          <br />
          아이의 내일을 직접 그려요.
        </h1>
        <p>
          {duration(s.goal.months)} 뒤 {money(s.goal.amount)} 목표
        </p>
      </div>
      {redesign && (
        <Card className="replan-comparison-card">
          <div className="row">
            <h2>변경할 월 예산</h2>
            <span className="badge push">모의 증액</span>
          </div>
          <div className="summary-line">
            <span>변경 전 → 변경 후</span>
            <strong>
              {money(previousBudget)} → {money(r.budget)}
            </strong>
          </div>
          <label className="check-label">
            <input
              type="checkbox"
              checked={s.replanDraft!.acknowledged}
              onChange={(e) =>
                update({
                  replanDraft: { ...s.replanDraft!, acknowledged: e.target.checked },
                })
              }
            />
            <span>월 예산 증액과 기존 분석 기준 잉여액을 직접 확인했어요.</span>
          </label>
          <p className="small muted">
            늘어난 예산 안에서 기존 상품은 유지하고 새 상품을 추가할 수 있어요.
          </p>
        </Card>
      )}
      <BudgetChart amounts={r.amounts} budget={r.budget} />
      <div className="section-heading">
        <h2>상품 선택·납입 조건</h2>
        <span>예산을 다 쓰지 않아도 돼요.</span>
      </div>
      <Tabs
        options={groups}
        value={d.group}
        onChange={(group) => {
          patch({ group }, false);
          setShown(2);
        }}
      />
      <details className="scope-details direct-product-filter">
        <summary>금액·기간으로 후보 찾기</summary>
        <WonField
          label="찾는 월 금액 · 빈 값은 전체"
          value={d.filterMonthly ? String(d.filterMonthly) : ""}
          onChange={(value) => {
            patch({ filterMonthly: Number(value) }, false);
            setShown(2);
          }}
          onError={fail}
        />
        <label className="direct-select-label">
          찾는 납입기간
          <select
            value={d.filterMonths}
            onChange={(e) => {
              patch({ filterMonths: Number(e.target.value) }, false);
              setShown(2);
            }}
          >
            <option value={0}>전체 기간</option>
            {[12, 24, 36, 60, 120, 180, 240, 360].map((n) => (
              <option value={n} key={n}>
                {duration(n)}
              </option>
            ))}
          </select>
        </label>
        <Button variant="text" onClick={() => patch({ filterMonthly: 0, filterMonths: 0 }, false)}>
          탐색 조건 초기화
        </Button>
        <p>탐색 조건을 바꿔도 선택 상품의 실제 금액·기간은 바꾸지 않아요.</p>
      </details>
      {d.group === "펀드" && (
        <Card className="direct-fund-assumption">
          <Field
            label="펀드 연 수익률 가정"
            type="number"
            inputMode="decimal"
            min={-50}
            max={30}
            step={0.5}
            suffix="%"
            value={Number((d.fundRate * 100).toFixed(2))}
            onChange={(e) => {
              const rate = Number(e.target.value) / 100;
              if (
                !Number.isFinite(rate) ||
                rate < DIRECT_POLICY.minFundRate ||
                rate > DIRECT_POLICY.maxFundRate
              ) {
                fail("가정 수익률은 연 -50%~30% 범위로 입력해 주세요. 기존 값은 유지했어요.");
                return;
              }
              patch({ fundRate: rate });
            }}
          />
          <div className="direct-term-buttons">
            {[-0.1, 0, DIRECT_POLICY.defaultFundRate, 0.08].map((rate) => (
              <button
                key={rate}
                className={d.fundRate === rate ? "active" : ""}
                onClick={() => patch({ fundRate: rate })}
              >
                {rate * 100}%
              </button>
            ))}
          </div>
          <p className="small muted">
            모든 선택 펀드에 적용하는 시연용 가정이에요. 원금·수익을 보장하지 않으며 손실이
            가능해요.
          </p>
        </Card>
      )}
      {selected.some((p) => !matches(p)) && (
        <Notice>
          선택 상품 중 탐색 조건과 다른 상품은 삭제하지 않고 아래에 유지했어요. 필요하면 금액·기간을
          직접 수정해 주세요.
        </Notice>
      )}
      {!candidates.length && (
        <div className="empty-inline">
          조건에 맞는 {selected.length ? "추가 " : ""}상품이 없어요.
          <Button
            variant="text"
            onClick={() => patch({ filterMonthly: 0, filterMonths: 0 }, false)}
          >
            전체 상품 보기
          </Button>
        </div>
      )}
      {[...selected, ...candidates.slice(0, shown)].map((p) => {
        const terms = d.terms[p.id] ?? defaultDirectTerms(p, s.goal.months);
        return (
          <DirectProductCard
            key={p.id}
            product={p}
            terms={terms}
            goalMonths={s.goal.months}
            fundRate={d.fundRate}
            mismatch={!matches(p)}
            fail={fail}
            onToggle={() => {
              const result = toggleDirectProduct(d, p.id, s.goal.months);
              if (result.error) fail(result.error);
              else {
                fail("");
                update({ planDesign: result.design }, true);
              }
            }}
            onMonthly={(monthly) => {
              const result = editDirectMonthly(d, p.id, monthly, s.goal.months);
              if (result.error) fail(result.error);
              else {
                fail("");
                update({ planDesign: result.design }, true);
              }
            }}
            onMonths={(months) => changeMonths(p, months)}
          />
        );
      })}
      {candidates.length > shown && (
        <Button variant="secondary" onClick={() => setShown((n) => n + 2)}>
          더 많은 상품 보기
        </Button>
      )}
      <div className="direct-investment-summary">
        <span>
          월 적립·투자 배분액 <b>{money(r.investment)}</b>
        </span>
        <span>
          월 보험료 <b>{money(r.premium)}</b>
        </span>
      </div>
      {r.invalid.length > 0 && (
        <Notice warning>
          {r.invalid.map((reason) => (
            <p key={reason}>{reason}</p>
          ))}
          조건이 맞지 않는 상품은 선택을 유지하며 예상액 합계에서만 잠시 제외해요.
        </Notice>
      )}
      <ForecastChart expected={r.result} target={s.goal.amount} />
      <details className="scope-details">
        <summary>금리·세금·만기 계산 가정</summary>
        {DESIGN_ASSUMPTIONS.map((text) => (
          <p key={text}>{text}</p>
        ))}
      </details>
      <PlanActions
        previous={() => go(s.replanDraft?.mode === "new" ? "surplus-proposal" : "portfolio")}
        next={() => {
          if (redesign && !s.replanDraft?.acknowledged) {
            fail("변경된 월 예산을 확인하고 확인란에 체크해 주세요.");
            return;
          }
          const issue = directPlanIssue(s);
          if (issue) {
            fail(issue);
            return;
          }
          const portfolio = buildDirectPortfolio(s);
          update(
            {
              planDesign: d,
              draftPortfolio: portfolio,
              selectedPortfolioId: "direct-design",
              amounts: portfolio.amounts,
              selected: portfolio.productIds,
            },
            true,
          );
          go(s.replanDraft?.mode === "new" ? "replan-products" : "approval");
        }}
        label={s.replanDraft?.mode === "new" ? "변경 결과 미리보기" : "계획 한눈에 보기"}
        note="계산·선택 단계예요. 최종 모의 저장이나 실제 거래는 아직 실행되지 않아요."
      />
    </>
  );
}
function DirectProductCard({
  product: p,
  terms: t,
  goalMonths,
  fundRate,
  mismatch,
  onToggle,
  onMonthly,
  onMonths,
  fail,
}: {
  product: DirectProduct;
  terms: DirectTerms;
  goalMonths: number;
  fundRate: number;
  mismatch: boolean;
  onToggle: () => void;
  onMonthly: (n: number) => void;
  onMonths: (n: number) => void;
  fail: (s: string) => void;
}) {
  const issue = directTermsIssue(p, t),
    projection = issue ? null : directProjection(p, t, goalMonths, fundRate);
  return (
    <Card className={`direct-editable-product integrated-product-${p.id} ${t.selected ? "selected" : ""}`}>
      <div className="row">
        <span className="badge">모의 상품 · {p.group}</span>
        <label className="direct-product-check push">
          <input
            type="checkbox"
            checked={t.selected}
            onChange={onToggle}
            aria-label={`${p.name} 선택`}
          />
          <span>선택</span>
        </label>
      </div>
      <h2>{p.name}</h2>
      <strong className="direct-product-rate">
        {p.group === "예·적금"
          ? `기본 연 ${((p.annualRate ?? 0) * 100).toFixed(1)}%`
          : p.group === "펀드"
            ? `가정 연 ${(fundRate * 100).toFixed(1)}% · 보장 아님`
            : p.refundTable?.some((row) => row.ratio > 0)
              ? "기간별 모의 환급률 적용"
              : "보장성 · 목표시점 환급금 0원"}
      </strong>
      <p className="small muted integrated-product-description">{p.description}</p>
      <WonField
        label="상품별 월 납입액"
        value={String(t.monthly)}
        onChange={(digits) => onMonthly(Number(digits))}
        onError={fail}
      />
      <label className="direct-select-label">
        납입기간
        <select value={t.months} onChange={(e) => onMonths(Number(e.target.value))}>
          {!p.terms.includes(t.months) && (
            <option value={t.months}>현재 {t.months}개월 · 조건 확인 필요</option>
          )}
          {p.terms.map((months) => (
            <option value={months} key={months}>
              {duration(months)} · {months}개월
            </option>
          ))}
        </select>
      </label>
      <p className="small muted integrated-product-terms">
        월 {wonAmount(p.minMonthly)}~{wonAmount(p.maxMonthly)} · 상품 만기·운용기간{" "}
        {duration(t.months)}
        <br />
        자녀 목표기간은 {duration(goalMonths)}로 별도예요.
      </p>
      {issue && (
        <Notice warning>
          {issue} 선택은 유지돼요. 수정할 때까지 예상 수령액 합계에는 포함하지 않아요.
        </Notice>
      )}
      {mismatch && t.selected && (
        <p className="small warning-text">현재 탐색 조건과 다르지만 선택은 유지했어요.</p>
      )}
      {projection && (
        <div className="direct-product-projection">
          <div className="row">
            <strong>목표시점 예상 {p.group === "보험" ? "환급금" : "수령액"}</strong>
            <b className="push">{money(projection.receipt)}</b>
          </div>
          <small>{t.selected ? "합계 반영" : "미선택 예시 · 합계 미반영"}</small>
        </div>
      )}
      <details className="scope-details direct-product-details">
        <summary>상품 상세보기·계산 가정</summary>
        <p>{p.method}</p>
        {projection && (
          <>
            <p>
              {p.group === "보험" ? "목표일까지 납입 보험료" : "목표일까지 납입 원금"}:{" "}
              {wonAmount(projection.paid)}
            </p>
            {p.group !== "보험" && (
              <>
                <p>
                  {p.group === "펀드" ? "예상 평가손익" : "예상 세전 이자"}:{" "}
                  {wonAmount(projection.gain)}
                </p>
                <p>예상 세금: {wonAmount(projection.tax)}</p>
              </>
            )}
            <p>{projection.timing}</p>
            <p>{projection.assumption}</p>
          </>
        )}
        {p.group === "보험" && (
          <>
            <p>조건부 보장 예시 {money(p.coverage ?? 0)}는 목표자금에 합산하지 않아요.</p>
            {p.refundTable?.map((row) => (
              <p key={row.month}>
                {row.month}개월 이상: 누적 납입 보험료 대비 모의 환급률{" "}
                {(row.ratio * 100).toFixed(0)}%
              </p>
            ))}
          </>
        )}
        <p>모든 명칭·금리·환급률은 가상이에요. 실제 가입·납입을 실행하지 않아요.</p>
      </details>
    </Card>
  );
}
