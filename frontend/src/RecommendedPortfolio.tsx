import { AccentTitle, Card, DonutChart, Icon, Notice, Pill, ProductRow } from "./components";
import { duration, money, type State } from "./model";
import type { FlowProps } from "./Registration";
import {
  allocationTable,
  assetClasses,
  diagnose,
  investmentTypes,
  policies,
  recommendAllocation,
  toMonthlyAmounts,
} from "./investment-policy";
import { directCatalog, recommendedProductIds } from "./plan-catalog";
import { budgetValue, currentDesign, defaultDirectTerms } from "./plan-calculations";
import type { DirectTerms } from "./plan-types";
import { PlanActions } from "./PlanControls";

export const assetColors = [
  "var(--color-primary-soft)",
  "var(--color-primary)",
  "var(--color-primary-mid)",
  "var(--color-primary-strong)",
  "var(--color-level-below)",
];
const catalogProduct = (id: string) => directCatalog.find((p) => p.id === id)!;

/** 진단 결과·목표·예산으로 추천 배분과 상품군별 월 금액을 계산해요. */
export function recommendationFor(s: State) {
  const result = diagnose(s.survey);
  if (!result) return null;
  const budget = budgetValue(currentDesign(s).budgetInput);
  const input = {
    rank: result.type.rank,
    policy: result.preference.code,
    months: s.planOptions.periodUndecided ? null : s.goal.months,
    essential: s.planOptions.essential,
    incomeScore: s.survey.risk[2] ?? 0,
    liquidityReady: s.planOptions.liquidityReady,
    insuranceConsent: s.planOptions.insuranceConsent,
  };
  const allocation = recommendAllocation(input);
  const minimums = recommendedProductIds.map((id) => catalogProduct(id).minMonthly);
  const { amounts, notes } = toMonthlyAmounts(allocation.weights, budget, minimums);
  return { ...result, input, allocation, amounts, notes, budget };
}

/** 추천 금액을 상품 설계 화면의 초기 선택으로 바꿔요. 적금 한도를 넘는 예·적금 몫은 예금으로 나눠요. */
export function designTerms(amounts: number[], goalMonths: number) {
  const terms: Record<string, DirectTerms> = {};
  const put = (id: string, monthly: number) => {
    if (monthly <= 0) return;
    const product = catalogProduct(id);
    terms[id] = { ...defaultDirectTerms(product, goalMonths), selected: true, monthly };
  };
  recommendedProductIds.forEach((id, i) => {
    if (id === "saving") {
      const saving = catalogProduct("saving");
      put("saving", Math.min(amounts[i], saving.maxMonthly));
      put("deposit", Math.max(0, amounts[i] - saving.maxMonthly));
    } else put(id, amounts[i]);
  });
  return terms;
}

export default function RecommendedPortfolio({ s, update, go, fail }: FlowProps) {
  const rec = recommendationFor(s);
  if (!rec)
    return (
      <>
        <Notice warning>성향 진단을 먼저 마쳐 주세요.</Notice>
        <PlanActions previous={() => go("goal")} next={() => go("survey-intro")} label="선호도 수집하기" />
      </>
    );
  const { type, preference, allocation, amounts, notes, budget, input } = rec;
  const child = s.children.find((c) => c.id === s.planOptions.childId) ?? s.children[0];
  const needed = input.months ? Math.ceil(s.goal.amount / input.months) : 0;
  const offersInsurance = allocationTable[type.rank][preference.code][4] > 0 && !input.essential;
  const setOption = (patch: Partial<State["planOptions"]>) =>
    update({ planOptions: { ...s.planOptions, ...patch } }, true);
  return (
    <>
      <div className="flow-head">
        <div className="flow-pills">
          <Pill tone="white">{investmentTypes[type.rank].name}</Pill>
          <Pill tone="outline">{policies[preference.code].name}</Pill>
        </div>
        <AccentTitle lines={[`${child ? `${child.name}에게` : "우리 아이에게"} 맞춘`, "포트폴리오예요"]} />
        <p className="flow-lead">
          {s.goal.name} {money(s.goal.amount)} ·{" "}
          {input.months ? `${duration(input.months)} 뒤` : "기간 미정"}
          {input.essential ? " · 꼭 필요한 자금" : ""}
        </p>
      </div>
      <Card className="flow-card recommend-portfolio">
        <span className="flow-eyebrow">매달 나눠 넣을 금액 (목표 설정에서 정한 월 납입액)</span>
        <div className="recommend-donut">
          <DonutChart
            label="상품군별 추천 비율"
            size={200}
            thickness={28}
            parts={allocation.weights.map((w, i) => ({
              value: w,
              color: assetColors[i],
              label: assetClasses[i],
            }))}
          >
            <strong className="recommend-donut-value">{money(budget)}</strong>
            <small>매달</small>
          </DonutChart>
          <p className="recommend-summary">
            <strong>
              {allocation.weights.filter((w) => w > 0).length}개 상품군에
              <br />
              나눠 담았어요
            </strong>
            <small>
              가장 큰 비중은{" "}
              {assetClasses[allocation.weights.indexOf(Math.max(...allocation.weights))]}{" "}
              {Math.max(...allocation.weights)}%
            </small>
          </p>
        </div>
        <div className="product-rows">
          {assetClasses.map((name, i) => {
            const product = catalogProduct(recommendedProductIds[i]);
            return (
              <ProductRow
                key={name}
                color={assetColors[i]}
                name={name}
                description={amounts[i] ? product.name : "이번 추천에서 제외"}
                amount={money(amounts[i])}
                percent={`${allocation.weights[i]}%`}
              />
            );
          })}
        </div>
      </Card>
      {notes.map((note) => (
        <Notice key={note} warning>
          {note}
        </Notice>
      ))}
      {needed > budget && (
        <Notice warning>
          목표까지 매달 약 {money(needed)}이 필요해요. 예산보다 {money(needed - budget)} 많아요.
          목표금액이나 기간을 조정할 수 있어요.
        </Notice>
      )}
      {offersInsurance && (
        <Card className="flow-card insurance-check">
          <strong>저축성 보험 편입 조건</strong>
          <ul>
            {allocation.checks.map((c) => (
              <li key={c.label} className={c.ok ? "ok" : ""}>
                {c.ok ? "✓" : "–"} {c.label}
              </li>
            ))}
          </ul>
          <label className="check-label">
            <input
              type="checkbox"
              checked={s.planOptions.liquidityReady}
              onChange={(e) => setOption({ liquidityReady: e.target.checked })}
            />
            <span>
              비상자금을 이미 확보했어요.
              <small>급하게 쓸 돈을 따로 모아뒀다면 체크해 주세요.</small>
            </span>
          </label>
          <label className="check-label">
            <input
              type="checkbox"
              checked={s.planOptions.insuranceConsent}
              onChange={(e) => setOption({ insuranceConsent: e.target.checked })}
            />
            <span>
              저축성 보험을 포트폴리오에 넣는 데 동의해요.
              <small>10년 이상 유지해야 하고, 일찍 해지하면 낸 돈보다 적게 돌려받아요.</small>
            </span>
          </label>
          <p className="small muted">
            하나라도 충족하지 않으면 보험 몫({allocationTable[type.rank][preference.code][4]}%)은
            예·적금으로 바꿔요.
          </p>
        </Card>
      )}
      <Card className="flow-card recommend-reasons">
        <strong className="flow-card-title">
          <Icon name="check" size={16} />
          이렇게 구성한 이유
        </strong>
        <ol className="recommend-steps">
          {allocation.steps.map((step) => (
            <li key={step.label}>{step.label}</li>
          ))}
        </ol>
      </Card>
      <p className="flow-note is-left preview-hidden">
        모든 상품은 가상이에요. 채권형·주식형은 원금 손실이, 저축성 보험은 중도 해지 시 손실이 생길
        수 있어요. 다음 화면에서 상품과 금액을 직접 바꿀 수 있어요.
      </p>
      <PlanActions
        previous={() => go("survey-result")}
        next={() => {
          if (!budget) {
            fail("자녀별 목표 설정에서 월 납입액을 먼저 입력해 주세요.");
            return;
          }
          const design = currentDesign(s);
          update(
            {
              planDesign: {
                ...design,
                terms: designTerms(amounts, s.goal.months),
                group: "예·적금",
              },
            },
            true,
          );
          go("products");
        }}
        label="이 추천으로 상품 고르기"
        note="추천 상품·금액이 담긴 채로 열려요. 보호자가 고른 뒤 계획을 확정해요."
      />
    </>
  );
}
