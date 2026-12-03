import {
  AccentTitle,
  BigNumber,
  Button,
  Card,
  DonutChart,
  Notice,
  OptionCard,
  Pill,
  ProductRow,
} from "./components";
import { money } from "./model";
import type { FlowProps } from "./Registration";
import { designFromPortfolio, wonAmount } from "./plan-calculations";
import { createDecreaseDraft, currentSurplusEvent, decreasePreview, eligibleDecreases, eventDecrease, hasDecreaseSignal, isLegacyIncreaseFixture, revisedMonthlyInput } from "./replan";
import { WonField } from "./PlanControls";
import { directCatalog } from "./plan-catalog";
import { BudgetChart } from "./DirectCharts";

export default function ReplanFlow({
  s, update, go, footer, fail, save: _save, saving: _saving,
}: FlowProps & { save: () => Promise<void>; saving: boolean }) {
  const plan = s.savedPlan;
  const legacy = s.surplusEvent && isLegacyIncreaseFixture(s.surplusEvent);
  const event = s.surplusEvent ? currentSurplusEvent(s) : undefined;
  const draft = legacy && plan && event ? createDecreaseDraft(plan, event) : s.replanDraft;
  if (!event || !plan || !draft)
    return (
      <>
        <Notice>저장한 계획에서 감액 제안을 확인해 주세요.</Notice>
        <Button onClick={() => go("home")}>홈으로 돌아가기</Button>
      </>
    );
  const targets = eligibleDecreases(plan);
  const preview = decreasePreview({ ...s, surplusEvent: event, replanDraft: draft });
  const before = designFromPortfolio(plan.portfolio);
  const latest = event.months.at(-1)?.amount ?? event.baseline;
  const reduction = eventDecrease(event);
  const change = (patch: Partial<typeof draft>) => update({ surplusEvent: event, replanDraft: { ...draft, ...patch } });
  const openCompare = () => {
    const target = targets.find((item) => item.product.id === draft.productId) ?? targets[0];
    if (!target) return;
    change({
      mode: "decrease",
      productId: target.product.id,
      ...(draft.productId !== target.product.id ? { revisedMonthlyBudgetKrw: "", acknowledged: false } : {}),
    });
    go("replan-compare");
  };
  const keepCurrent = () => {
    update({
      surplusEvent: event,
      replanDraft: draft,
      resolvedSurplusEvents: [...new Set([...(s.resolvedSurplusEvents ?? []), event.id])],
    });
    go("home");
  };

  if (s.screen === "replan-complete") {
    const record = s.changeHistory?.find((item) => item.eventId === event.id && item.kind === "decrease");
    return (
      <>
        <div className="flow-head">
          <Pill tone="white">월 납입 조정 · 모의 저장 완료</Pill>
          <AccentTitle lines={["우리 가족의", "월 납입 부담을 줄였어요."]} />
          <p className="flow-lead">확인한 감액안을 계획에 반영했어요.</p>
        </div>
        <Card className="flow-card">
          <h2>월 납입액 변경</h2>
          {record ? (
            <>
              <BigNumber
                value={money(record.after.portfolio.monthly)}
                unit="변경 후 월 납입액"
              />
              <p className="flow-card-text">
                기존 {money(record.before.portfolio.monthly)}에서 월{" "}
                {money(record.before.portfolio.monthly - record.after.portfolio.monthly)} 줄였어요.
              </p>
              {directCatalog.filter((product) =>
                (designFromPortfolio(record.before.portfolio).terms[product.id]?.monthly ?? 0) !==
                (designFromPortfolio(record.after.portfolio).terms[product.id]?.monthly ?? 0),
              ).map((product) => (
                <div className="summary-line" key={product.id}>
                  <span>{product.name}</span>
                  <strong>
                    {money(designFromPortfolio(record.before.portfolio).terms[product.id]?.monthly ?? 0)}
                    {" → "}
                    {money(designFromPortfolio(record.after.portfolio).terms[product.id]?.monthly ?? 0)}
                  </strong>
                </div>
              ))}
            </>
          ) : <Notice>홈에서 저장된 감액 이력을 확인해 주세요.</Notice>}
        </Card>
        <Notice>모의 계획만 저장했어요. 실제 상품의 해지·납입 변경·거래는 이루어지지 않아요.</Notice>
        {footer("홈에서 변경 계획 확인하기", () => go("home"))}
      </>
    );
  }
  if (!hasDecreaseSignal(event))
    return (
      <>
        <Notice>기준 월보다 5만 원 이상 적은 상태가 3개월 연속 이어진 제안을 확인해 주세요.</Notice>
        <Card className="flow-card">
          <h2>월별 시연 금액</h2>
          <div className="summary-line"><span>기준 월</span><strong>{money(event.baseline)}</strong></div>
          {event.months.map((month) => (
            <div className="summary-line" key={month.label}><span>{month.label}</span><strong>{money(month.amount)}</strong></div>
          ))}
        </Card>
        {footer("홈으로 돌아가기", () => go("home"))}
      </>
    );
  if (s.resolvedSurplusEvents?.includes(event.id))
    return (
      <>
        <Notice>이미 확인을 마친 제안이에요. 홈에서 현재 계획을 확인해 주세요.</Notice>
        {footer("홈으로 돌아가기", () => go("home"))}
      </>
    );

  const after = s.draftPortfolio;
  if (s.screen === "replan-products" && after?.design) {
    const design = after.design;
    return (
      <>
        <div className="flow-head">
          <Pill tone="white">감액 결과 미리보기 · 저장 전</Pill>
          <AccentTitle lines={["줄어든 월 납입액을", "한 번 더 확인해요."]} />
          <p className="flow-lead">기존 상품은 유지하고 선택한 상품의 납입액만 줄였어요.</p>
        </div>
        <Card className="flow-card">
          <div className="summary-line">
            <span>총 월 납입액</span>
            <strong>{money(plan.portfolio.monthly)} → {money(after.monthly)}</strong>
          </div>
          <div className="summary-line">
            <span>최근 월 가용금액</span><strong>{money(latest)}</strong>
          </div>
        </Card>
        <BudgetChart amounts={after.amounts} budget={design.budget} />
        <div className="section-heading"><h2>감액 후 상품별 구성</h2></div>
        {design.lines.map((line) => {
          const product = directCatalog.find((item) => item.id === line.productId);
          const oldMonthly = before.terms[line.productId]?.monthly ?? 0;
          const changed = oldMonthly !== line.monthly;
          return (
            <Card className={`readonly-product ${changed ? "replan-changed-product" : ""}`} key={line.productId}>
              <div className="row">
                <strong>{product?.name ?? line.productId}</strong>
                <Pill tone={changed ? "sky" : "outline"}>{changed ? "납입액 감액" : "유지"}</Pill>
              </div>
              <div className="summary-line">
                <span>{product?.group ?? "상품"} · 월 납입액</span>
                <strong>{changed ? `${money(oldMonthly)} → ` : ""}{money(line.monthly)}</strong>
              </div>
            </Card>
          );
        })}
        <Notice>최종 확인에서 저장하기 전까지 기존 계획은 바뀌지 않아요.</Notice>
        <Button variant="secondary" onClick={() => go("replan-compare")}>감액 금액 수정하기</Button>
        {footer("감액 계획 최종 확인", () => go("approval"))}
      </>
    );
  }

  return (
    <>
      <div className="flow-head">
        <Pill tone="white">잉여자금 감소 · 모의 제안</Pill>
        <AccentTitle lines={s.screen === "surplus-proposal"
          ? ["줄어든 여력에 맞춰,", "납입 계획을 살펴봐요."]
          : ["변경 전후를 비교하고", "월 납입액을 줄여봐요."]} />
        <p className="flow-lead">실제 자동 감지가 아닌 시연용 가계 변화예요.</p>
      </div>
      <Card className="flow-card surplus-card">
        <div className="flow-card-head">
          <span>월 잉여액 변화</span><Pill tone="sky">3개월 연속 기준보다 감소</Pill>
        </div>
        <BigNumber
          size="display"
          value={`−${(reduction / 10000).toLocaleString("ko-KR", { maximumFractionDigits: 2 })}`}
          unit="만 원 / 월"
        />
        <div className="surplus-donut">
          {event.baseline > 0 && latest >= 0 ? <DonutChart
            label="기준 월 잉여액 중 줄어든 금액과 현재 남은 금액"
            size={200} thickness={28}
            parts={[
              { value: reduction, color: "var(--color-primary)", label: "줄어든 금액" },
              { value: latest, color: "var(--color-primary-soft)", label: "현재 잉여액" },
            ]}
          >
            <strong className="recommend-donut-value">{money(latest)}</strong>
            <small>최근 월 잉여액</small>
          </DonutChart> : <BigNumber value={money(latest)} unit="최근 월 가용금액" />}
        </div>
        <div className="product-rows">
          <ProductRow color="var(--color-primary)" name="줄어든 금액"
            description="기준 월과 최근 완료월의 차이" amount={`−${money(reduction)}`} />
          <ProductRow color="var(--color-primary-soft)" name="현재 잉여액"
            description={`기준 월 잉여액 ${money(event.baseline)}`} amount={money(latest)} />
        </div>
        <div className="surplus-trend">
          {event.months.map((month, index) => (
            <div key={month.label} className={index === event.months.length - 1 ? "is-current" : ""}>
              <small>{month.label}</small>
              <strong>{money(month.amount)}</strong>
              <small>기준 대비 −{money(event.baseline - month.amount)}</small>
            </div>
          ))}
        </div>
        <p className="flow-card-text">
          세 달 모두 기준 월보다 5만 원 이상 줄어든 시연 상황이에요. 월 가용금액과 자녀 납입 예산은 서로 다른 금액이에요.
        </p>
      </Card>
      {s.screen === "surplus-proposal" ? (
        <>
          <div className="flow-subheading"><h2>앞으로의 납입을 함께 살펴봐요</h2></div>
          <div className="option-cards">
            <OptionCard title="기존 상품 납입 줄여보기"
              description="새 상품을 추가하지 않고 납입액을 줄여 비교해요. 보험료는 유지해요."
              disabled={!targets.length} onClick={openCompare} />
            <OptionCard title="지금 계획 유지하기"
              description="이번 제안을 닫고 기존 상품과 월 납입액을 그대로 유지해요."
              onClick={keepCurrent} />
          </div>
          {!targets.length && <Notice warning>모의 조건으로 감액을 비교할 상품이 없어요. 기존 계획은 그대로 유지돼요.</Notice>}
          <p className="flow-note is-left">
            시연용 계약 조건으로 비교해요. 실제 감액 가능 여부는 별도 확인이 필요해요.
            저장 전에는 기존 계획이 바뀌지 않아요.
          </p>
          {footer("감액안 검토하기", openCompare, !targets.length)}
        </>
      ) : (
        <>
          <label className="direct-select-label">
            납입액을 줄일 모의 상품
            <select value={draft.productId} onChange={(e) => change({
              productId: e.target.value, revisedMonthlyBudgetKrw: "", acknowledged: false,
            })}>
              {targets.map((target) => (
                <option key={target.product.id} value={target.product.id}>
                  {target.product.name} · 현재 {wonAmount(target.current)}
                </option>
              ))}
            </select>
          </label>
          <WonField label="변경 후 자녀의 월 납입 총액" value={revisedMonthlyInput(draft, plan)}
            onChange={(revisedMonthlyBudgetKrw) => change({ revisedMonthlyBudgetKrw, acknowledged: false })} onError={fail}
            hint={`현재 총액 ${wonAmount(plan.portfolio.monthly)}보다 적게 입력해 주세요.`} />
          <Notice>입력한 총액에 맞춰 선택한 모의 상품의 납입액을 줄여요. 시연용 계약 조건을 적용하며 보험료·정액적금은 유지해요.</Notice>
          {preview.portfolio && (
            <Card className="flow-card">
              <h2>감액 전후 비교</h2>
              <div className="summary-line">
                <span>총 월 납입액</span>
                <strong>{money(plan.portfolio.monthly)} → {money(preview.portfolio.monthly)}</strong>
              </div>
              <div className="summary-line">
                <span>설정 월 예산</span>
                <strong>{money(Number(before.budgetInput))} → {money(preview.portfolio.design!.budget)}</strong>
              </div>
              <div className="summary-line">
                <span>목표일 예상액</span>
                <strong>{money(preview.beforePortfolio!.result)} → {money(preview.portfolio.result)}</strong>
              </div>
              <div className="summary-line">
                <span>변경 후 목표 부족액</span>
                <strong>{money(Math.max(0, plan.goal.amount - preview.portfolio.result))}</strong>
              </div>
              <div className="summary-line">
                <span>가구 전체 월 납입액</span>
                <strong>{money(preview.portfolio.monthly + preview.otherMonthly!)}</strong>
              </div>
              <div className="summary-line">
                <span>최근 월 가용금액</span><strong>{money(latest)}</strong>
              </div>
            </Card>
          )}
          {preview.error && revisedMonthlyInput(draft, plan) && <Notice warning>{preview.error}</Notice>}
          {preview.validation && <Notice warning>{preview.validation}</Notice>}
          {preview.capacityExceeded && (
            <label className="check-label">
              <input type="checkbox" checked={draft.acknowledged}
                onChange={(e) => change({ acknowledged: e.target.checked })} />
              <span>변경 후에도 가구 납입액이 최근 월 가용금액을 넘는 것을 확인했어요.</span>
            </label>
          )}
          <Button variant="secondary" onClick={() => go("surplus-proposal")}>제안 선택으로 돌아가기</Button>
          <Notice>두 예상액은 같은 상품별 계산 가정으로 비교했어요. 기존 자금은 합산하지 않아요. 최종 확인 전까지 기존 계획은 유지돼요.</Notice>
          {footer("감액 결과 미리보기", () => {
            if (!preview.portfolio || !preview.prepared || preview.error || preview.validation) return;
            update({
              goal: { ...plan.goal },
              planDesign: preview.prepared.planDesign,
              draftPortfolio: preview.portfolio,
            });
            go("replan-products");
          }, !!preview.error || !!preview.validation)}
        </>
      )}
    </>
  );
}
