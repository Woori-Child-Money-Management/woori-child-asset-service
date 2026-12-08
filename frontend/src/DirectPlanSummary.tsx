import { useState } from "react";
import {
  AccentTitle,
  AgentBubble,
  AgentCaption,
  AgentCheck,
  AgentCard,
  AgentCompareRow,
  AgentFlow,
  AgentNumber,
  AgentProductRow,
  AgentProgress,
  AiBanner,
  BigNumber,
  Button,
  Card,
  colors,
  DonutChart,
  Icon,
  KeyValueRow,
  Pill,
  ProductRow,
} from "./components";
import {
  categories,
  duration,
  won,
  money,
  type Portfolio,
} from "./model";
import type { FlowProps } from "./Registration";
import { directCatalog } from "./plan-catalog";
import { currentDesign, designFromPortfolio, wonAmount } from "./plan-calculations";
import { BudgetChart, ForecastChart } from "./DirectCharts";
import { decreasePreview } from "./replan";
import { manWon, manWonParts } from "./man-won";
import { plansOf } from "./plan-household";
import { agentTerms } from "./agent-terms";

export default function DirectPlanSummary({
  s,
  update,
  go,
  footer,
  save,
  saving,
  portfolio: p,
}: FlowProps & { save: () => void; saving: boolean; portfolio: Portfolio }) {
  const [agreed, setAgreed] = useState<Record<string, boolean>>({});
  const saved = s.screen === "dashboard",
    snapshot = p.design!;
  const goal = saved ? s.savedPlan!.goal : s.goal,
    child = saved ? s.savedPlan!.child : s.child;
  const redesign =
    !saved &&
    !!s.savedPlan &&
    !!s.replanDraft &&
    !s.resolvedSurplusEvents?.includes(s.replanDraft.eventId);
  const decreasing = redesign && s.replanDraft?.mode === "decrease";
  const before = redesign
    ? (decreasing ? decreasePreview(s).beforePortfolio ?? s.savedPlan!.portfolio : s.savedPlan!.portfolio)
    : null;
  if (saved)
    return (
      <PlanDashboard
        s={s}
        go={go}
        footer={footer}
        portfolio={p}
        goalName={goal.name}
        goalAmount={goal.amount}
        childName={child.name}
      />
    );
  if (decreasing && before) {
    const ratio = goal.amount > 0 ? (p.result / goal.amount) * 100 : 0;
    const monthlyCut = before.monthly - p.monthly;
    const resultCut = Math.max(0, before.result - p.result);
    const beforeDesign = designFromPortfolio(before);
    const latest = s.surplusEvent?.months.at(-1)?.amount;
    const householdMonthly = plansOf(s).reduce((sum, item) => sum + item.portfolio.monthly, 0) || before.monthly;
    const [resultValue, resultUnit] = manWonParts(p.result);
    const agreedAll = agentTerms.every((term) => agreed[term.id]);
    return (
      <AgentFlow>
        <AccentTitle lines={["월 납입 부담을 줄인", "계획을 확인해요"]} />
        <AgentBubble>
          매달 <b>{manWon(monthlyCut)}</b>을 덜 내는 대신,<br />
          {duration(p.months)} 뒤 예상 금액은 <b>{manWon(Math.round(resultCut / 10000) * 10000)}</b> 줄어요.
        </AgentBubble>
        <AgentCard
          title={`${child.name}의 ${goal.name}`}
          aside={<span className="agent-caption">목표 {manWon(goal.amount)} · {duration(p.months)}</span>}
        >
          <AgentNumber
            label={`${duration(p.months)} 뒤 예상 금액`}
            value={resultValue}
            unit={resultUnit}
            caption={`지금 계획이면 ${manWon(before.result)}`}
          />
          <AgentProgress
            ratio={ratio}
            left={`목표의 ${Math.round(ratio * 10) / 10}%`}
            right={p.result < goal.amount ? `${manWon(goal.amount - p.result)} 부족` : "목표 달성"}
          />
          <div className="agent-divider" />
          <AgentCompareRow label="매달 넣는 돈" before={manWon(before.monthly)} after={manWon(p.monthly)} accent />
          {latest !== undefined && (
            <AgentCompareRow label="쓸 수 있는 돈" before={manWon(latest - householdMonthly)} after={manWon(latest - householdMonthly + monthlyCut)} />
          )}
          {p.premium > 0 && <AgentCompareRow label="월 보험료" after={won(p.premium)} />}
        </AgentCard>
        <AgentCard title="상품 구성">
          <div>
            {snapshot.lines.filter((line) => line.monthly > 0).map((line) => {
              const product = directCatalog.find((item) => item.id === line.productId);
              const changed = (beforeDesign.terms[line.productId]?.monthly ?? 0) !== line.monthly;
              return (
                <AgentProductRow
                  key={line.productId}
                  name={product?.name ?? line.productId}
                  description={`납입기간 ${duration(line.months)}`}
                  after={won(line.monthly)}
                  accent={changed}
                />
              );
            })}
          </div>
        </AgentCard>
        <AgentCard className="agent-terms">
          <AgentCheck strong label="약관에 모두 동의해요" checked={agreedAll}
            onChange={(checked) => setAgreed(Object.fromEntries(agentTerms.map((term) => [term.id, checked])))} />
          <div className="agent-divider" />
          {agentTerms.map((term) => (
            <AgentCheck key={term.id} label={term.label} detail={term.detail} checked={!!agreed[term.id]}
              onChange={(checked) => setAgreed({ ...agreed, [term.id]: checked })} />
          ))}
        </AgentCard>
        <button type="button" className="agent-link-button" onClick={() => go("replan-compare")}>
          <Icon name="back" size={16} />제안으로 돌아가기
        </button>
        <AgentCaption>
          지금 계산 가정에 따른 예시예요. 실제 수령액을 보장하지 않고, 기존에 모은 돈은 합치지 않았어요.
        </AgentCaption>
        {footer(saving ? "저장 중…" : "감액 계획 확인하고 저장", () => save(), saving || !agreedAll)}
      </AgentFlow>
    );
  }
  return (
    <>
      <div className="flow-head">
        <Pill tone="outline">{saved ? "확정한 계획 · 모의 저장" : "확정 전 · 최종 확인"}</Pill>
        <AccentTitle lines={decreasing ? ["월 납입 부담을 줄인", "계획을 확인해요"] : ["아이를 위한 계획을", "한눈에 살펴보세요"]} />
        <p className="flow-lead">{decreasing ? "감액한 금액과 목표일 예상액을 확인한 뒤 모의 저장해요." : "목표·예산·상품·예상 결과를 확인한 뒤 모의 저장해요."}</p>
      </div>
      <Card className="flow-card plan-summary">
        <div className="flow-card-head">
          <span>
            {child.name}의 {goal.name}
          </span>
          <Pill tone="sky">{saved ? "모의 저장됨" : "저장 전"}</Pill>
        </div>
        <BigNumber
          size="display"
          value={(goal.amount / 10000).toLocaleString("ko-KR", { maximumFractionDigits: 2 })}
          unit={`만 원 · ${duration(p.months)}`}
        />
        <div className="home-rows">
          <KeyValueRow label="설정 월 예산" value={wonAmount(snapshot.budget)} />
          <KeyValueRow label="월 적립·투자" value={money(p.investment)} />
          <KeyValueRow label="월 보험료" value={money(p.premium)} />
          <KeyValueRow label="신규 적립 기준" value="기존 자금 미합산" />
          <KeyValueRow label="월 총부담" value={money(p.monthly)} className="is-total" />
        </div>
      </Card>
      {before && (
        <Card className="flow-card">
          <div className="flow-card-head">
            <strong className="flow-card-title">변경 전후 핵심 비교</strong>
            <Pill tone="sky">{decreasing ? "같은 계산 기준" : "계획 복사본"}</Pill>
          </div>
          <div className="home-rows">
            <KeyValueRow
              label="월 총 납입액"
              value={`${money(before.monthly)} → ${money(p.monthly)}`}
            />
            <KeyValueRow
              label="목표시점 예상 수령액"
              value={`${money(before.result)} → ${money(p.result)}`}
            />
            <KeyValueRow
              label={decreasing ? "예상 수령액 감소분" : "예상 수령액 증가분"}
              value={decreasing ? `−${money(Math.max(0, before.result - p.result))}` : `+${money(Math.max(0, p.result - before.result))}`}
              className="is-total"
            />
          </div>
          <p className="flow-card-text">
            시연에서는 신규 납입만 비교해요. 기존에 모은 자금은 합산하지 않고,
            같은 {duration(p.months)} 기간과 상품별 계산 가정을 적용했어요.
          </p>
        </Card>
      )}
      <BudgetChart amounts={p.amounts} budget={snapshot.budget} />
      <div className="flow-subheading">
        <h2>선택한 상품 구성</h2>
        <Pill tone="white">읽기 전용</Pill>
      </div>
      <Card className="flow-card">
        <div className="product-rows">
          {snapshot.lines.map((line, i) => {
            const product = directCatalog.find((item) => item.id === line.productId);
            return (
              <div className="plan-line" key={line.productId}>
                <ProductRow
                  color={
                    [
                      "var(--color-primary)",
                      "var(--color-primary-mid)",
                      "var(--color-level-below)",
                      "var(--color-primary-soft)",
                      "var(--color-primary-strong)",
                    ][i % 5]
                  }
                  name={product?.name ?? line.productId}
                  description={`납입기간 ${duration(line.months)}`}
                  amount={wonAmount(line.monthly)}
                  percent={`${(snapshot.budget ? (line.monthly / snapshot.budget) * 100 : 0).toFixed(1)}%`}
                />
                <KeyValueRow
                  label={`목표시점 예상 ${product?.group === "보험" ? "환급금" : "수령액"}`}
                  value={wonAmount(line.receipt)}
                />
                <details className="plan-line-details">
                  <summary>상품별 계산 상세</summary>
                  <p>
                    목표일까지 납입 {product?.group === "보험" ? "보험료" : "원금"}{" "}
                    {wonAmount(line.paid)}
                  </p>
                  {product?.group !== "보험" && (
                    <p>
                      예상 이자·평가손익 {wonAmount(line.gain)} · 예상 세금 {wonAmount(line.tax)}
                    </p>
                  )}
                  <p>{line.timing}</p>
                  <p>{line.assumption}</p>
                </details>
              </div>
            );
          })}
        </div>
      </Card>
      <ForecastChart expected={p.result} target={goal.amount} />

      <details className="flow-card flow-details">
        <summary>저장할 계산 가정</summary>
        {snapshot.assumptions.map((text) => (
          <p key={text}>{text}</p>
        ))}
      </details>
      <div className="flow-secondary">
        <Button
          variant="secondary"
          onClick={() => {
            if (redesign) {
              go(s.replanDraft && ["increase", "decrease"].includes(s.replanDraft.mode) ? "replan-compare" : "products");
              return;
            }
            if (saved)
              update({
                goal: { ...goal },
                planDesign: designFromPortfolio(p),
                draftPortfolio: structuredClone(p),
                amounts: p.amounts,
                selected: p.productIds,
              });
            else update({ planDesign: currentDesign(s) });
            go("products");
          }}
        >
          {redesign ? "수정하기" : "3단계에서 상품 설계 수정하기"}
        </Button>
      </div>
      {footer(
        saved
          ? "홈으로 돌아가기"
          : saving
            ? "계획 모의 저장 중…"
            : redesign
              ? decreasing ? "감액 계획 확인하고 저장" : "변경 계획 확인하고 저장"
              : "이 계획으로 확정하기",
        () => (saved ? go("home") : save()),
        saving,
        "저장 전 수정 내용은 홈의 기존 계획에 반영되지 않아요.",
      )}
    </>
  );
}

/** 13 내 계획 한눈에 보기 (design/13-dashboard.html). 확정·모의 저장한 계획을 읽기 전용으로 보여줘요. */
export function PlanDashboard({
  s,
  go,
  footer,
  portfolio: p,
  goalName,
  goalAmount,
  childName,
}: Pick<FlowProps, "s" | "go" | "footer"> & {
  portfolio: Portfolio;
  goalName: string;
  goalAmount: number;
  childName: string;
}) {
  const snapshot = p.design;
  const savedAt = new Date(s.savedPlan!.savedAt);
  const target = new Date(savedAt);
  target.setMonth(target.getMonth() + p.months);
  const targetLabel = `${target.getFullYear()}년 ${target.getMonth() + 1}월`;
  const ratio = goalAmount > 0 ? (p.result / goalAmount) * 100 : 0;
  // 상품 설계 계획은 상품별 납입 원금 합계, 예전 형식 계획은 월 총부담 × 기간이에요.
  const totalPaid = snapshot
    ? snapshot.lines.reduce((sum, line) => sum + line.paid, 0)
    : p.monthly * p.months;
  const parts = categories
    .filter((c) => p.amounts[c] > 0)
    .map((c) => ({ label: c, value: p.amounts[c], color: colors[c] }));
  return (
    <>
      <div className="dash-pills">
        <span className="dash-pill is-strong">확정한 계획</span>
        <span className="dash-pill">모의 저장됨</span>
      </div>
      <h1 className="dash-title">
        {childName}의 <span>{goalName}</span>
        <br />
        이렇게 준비해요
      </h1>
      <section className="dash-card">
        <span className="dash-label">{targetLabel} 예상 수령액</span>
        <BigNumber
          value={(p.result / 10000).toLocaleString("ko-KR", { maximumFractionDigits: 0 })}
          unit="만 원"
        />
        <div
          className="dash-progress"
          role="img"
          aria-label={`목표 ${money(goalAmount)}의 ${Math.round(ratio)}% 전망`}
        >
          <span style={{ width: `${Math.min(100, ratio)}%` }} />
        </div>
        <div className="dash-progress-labels">
          <span>{savedAt.getFullYear()} · 시작</span>
          <span>목표 {money(goalAmount)}</span>
        </div>
        <div className="dash-forecast">
          <span className="dash-forecast-icon">
            <Icon name="check" size={14} />
          </span>
          <span>이대로면 목표의 {Math.round(ratio)}%를 준비해요</span>
        </div>
      </section>
      <section className="dash-card">
        <span className="dash-label">매달 나눠 넣는 금액</span>
        <div className="dash-split">
          <DonutChart
            parts={parts}
            size={132}
            thickness={16}
            label={parts.map((part) => `${part.label} ${money(part.value)}`).join(", ")}
          >
            <strong>{(p.monthly / 10000).toLocaleString("ko-KR", { maximumFractionDigits: 2 })}</strong>
            <small>만 원 / 월</small>
          </DonutChart>
          <ul className="dash-legend">
            {parts.map((part) => (
              <li key={part.label}>
                <i style={{ background: part.color }} aria-hidden="true" />
                <span>{part.label}</span>
                <span>{money(part.value)}</span>
              </li>
            ))}
          </ul>
        </div>
      </section>
      <section className="dash-card dash-rows">
        <div>
          <span>목표 금액</span>
          <span>{money(goalAmount)}</span>
        </div>
        <div>
          <span>목표일</span>
          <span>
            {targetLabel} · {duration(p.months)} 뒤
          </span>
        </div>
        <div>
          <span>총 납입 예정</span>
          <span>{money(totalPaid)}</span>
        </div>
        <div>
          <span>가족 공유</span>
          <span>{s.invitation.status === "accepted" ? "가족과 공유 중" : "배우자 초대 전"}</span>
        </div>
      </section>
      <div className="dash-ai">
        <AiBanner
          title="AI 코치가 지켜보고 있어요"
          description="금융 변화가 생기면 먼저 제안할게요"
          onClick={() => go("home")}
        />
      </div>
      {!!snapshot?.assumptions.length && (
        <details className="dash-details">
          <summary>계산 가정 보기</summary>
          {snapshot.assumptions.map((text) => (
            <p key={text}>{text}</p>
          ))}
        </details>
      )}
      {footer(
        "홈으로 돌아가기",
        () => go("home"),
        false,
        "모의 계획이에요. 실제 상품 가입·납입·거래는 이루어지지 않아요.",
      )}
    </>
  );
}
