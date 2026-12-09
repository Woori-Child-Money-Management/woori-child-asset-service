import { Card, Notice } from "./components";
import { money, type Category } from "./model";
import { groupColors, groups } from "./plan-catalog";
import { PlanDonut } from "./PlanControls";

export function BudgetChart({
  amounts,
  budget,
  splitDeposits = false,
}: {
  amounts: Record<Category, number>;
  budget: number;
  splitDeposits?: boolean;
}) {
  const allocated = amounts.예금 + amounts.적금 + amounts.보험 + amounts.펀드;
  const values = {
    예·적금: amounts.예금 + amounts.적금,
    보험: amounts.보험,
    펀드: amounts.펀드,
    미사용: Math.max(0, budget - allocated),
  };
  const rows = [...groups, "미사용" as const].flatMap((group) =>
    splitDeposits && group === "예·적금"
      ? [
          { label: "수시입출금", amount: amounts.예금, color: "var(--color-chart-5)" },
          { label: "정기 예·적금", amount: amounts.적금, color: groupColors[group] },
        ]
      : [{ label: group, amount: values[group], color: groupColors[group] }]);
  let used = 0;
  const parts = rows.map(({ amount, color }) => {
    const value = Math.min(amount, Math.max(0, budget - used));
    used += value;
    return { value, color };
  });
  return (
    <Card className="direct-allocation">
      <h2>월 납입 예산 배분</h2>
      <div className="direct-chart-row">
        <PlanDonut
          parts={parts}
          label={`배분 합계 ${money(allocated)}, 전체 예산 ${money(budget)}`}
        >
          <small>배분 합계</small>
          <strong>{money(allocated)}</strong>
        </PlanDonut>
        <div className="direct-chart-side">
          <span>
            설정 예산<strong>{money(budget)}</strong>
          </span>
          <span>
            잔여 예산<strong>{money(Math.max(0, budget - allocated))}</strong>
          </span>
        </div>
      </div>
      <div className="direct-allocation-legend">
        {rows.map(({ label, amount, color }) => (
          <div key={label}>
            <i style={{ background: color }} />
            <span>{label}</span>
            <strong>{money(amount)}</strong>
            <small>{budget > 0 ? ((amount / budget) * 100).toFixed(1) : "0.0"}%</small>
          </div>
        ))}
      </div>
      <p className="small muted integrated-allocation-note">
        모든 비율은 전체 설정 예산 기준이에요. 미사용 예산은 납입하거나 투자하는 금액이 아니에요.
      </p>
      {budget <= 0 && (
        <Notice warning>설정 예산이 없어요. 2단계에서 양의 정수로 입력해 주세요.</Notice>
      )}
      {allocated > budget && (
        <Notice warning>
          배분 합계가 예산을 초과했어요. 선택은 유지했으며 금액을 줄이거나 상품을 해제해야 해요.
          원형에는 예산 범위까지만, 범례에는 실제 배분액·비율을 표시해요.
        </Notice>
      )}
    </Card>
  );
}
export function ForecastChart({ expected, target }: { expected: number; target: number }) {
  const ratio = target > 0 ? (expected / target) * 100 : 0,
    fill = Math.min(100, Math.max(0, ratio)),
    met = target > 0 && ratio >= 100;
  return (
    <section className="direct-forecast" id="direct-forecast">
      <div className="section-heading">
        <h2>목표 시점 예상 수령액</h2>
        <span className="badge">현재 계산 가정 기준</span>
      </div>
      <Card>
        <PlanDonut
          large
          parts={[
            { value: fill, color: met ? "var(--color-chart-4)" : "var(--color-chart-1)" },
            { value: 100 - fill, color: "var(--color-chart-empty)" },
          ]}
          label={`예상 수령액 ${money(expected)}, 목표 대비 ${ratio.toFixed(1)}%`}
        >
          <small>미래 예상 수령액</small>
          <strong>{money(expected)}</strong>
          <b className={met ? "direct-green" : ""}>{ratio.toFixed(1)}%</b>
        </PlanDonut>
        <span className={`direct-forecast-status ${met ? "met" : ""}`}>
          {target > 0
            ? met
              ? "현재 가정상 목표 충족"
              : "현재 가정상 목표 미달"
            : "목표금액 확인 필요"}
        </span>
        <div className="summary-line">
          <span>목표금액</span>
          <strong>{money(target)}</strong>
        </div>
        <div className="summary-line">
          <span>목표 대비 예상 달성률</span>
          <strong>{ratio.toFixed(1)}%</strong>
        </div>
        <div className="summary-line border-top">
          <span>{met ? "가정상 초과액" : "가정상 부족액"}</span>
          <strong>
            {money(met ? Math.max(0, expected - target) : Math.max(0, target - expected))}
          </strong>
        </div>
        <p className="small muted integrated-forecast-note">
          예상액 ÷ 목표금액 × 100이에요. 실제 적립률이나 성공 확률이 아니에요. 원형은 최대 100%까지
          채우되 숫자는 실제 비율로 표시해요.
        </p>
      </Card>
      <Notice>
        현재 가정에 따른 예시이며 실제 수령액이나 목표 달성을 보장하지 않아요. 기존 자녀 자금·부부
        전체 자산·조건부 보험 보장금액은 합산하지 않아요.
      </Notice>
    </section>
  );
}
