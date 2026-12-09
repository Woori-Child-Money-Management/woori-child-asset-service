import {
  AccentTitle,
  AgentBubble,
  AgentCaption,
  AgentCard,
  AgentChoices,
  AgentCompareRow,
  AgentFlow,
  AgentNumber,
  AgentProductRow,
  AgentSplitBar,
  AgentTag,
  AgentTrendBars,
  AgentEquation,
  AmountStepper,
  Button,
  Card,
  Icon,
  Notice,
} from "./components";
import { duration, money, won } from "./model";
import { manWon, manWonParts } from "./man-won";
import { plansOf } from "./plan-household";
import type { FlowProps } from "./Registration";
import { designFromPortfolio } from "./plan-calculations";
import { createDecreaseDraft, currentSurplusEvent, decreasePreview, eligibleDecreases, eventDecrease, hasDecreaseSignal, isLegacyIncreaseFixture, revisedMonthlyInput } from "./replan";
import { WonField } from "./PlanControls";
import { directCatalog } from "./plan-catalog";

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
    const [doneValue, doneUnit] = manWonParts(record?.after.portfolio.monthly ?? 0);
    return (
      <AgentFlow>
        <span className="agent-done-pill">월 납입 조정 · 저장 완료</span>
        <AccentTitle lines={["우리 가족의", <>월 납입 부담을<br />줄였어요.</>]} />
        {record ? (
          <AgentCard>
            <AgentNumber
              accent
              value={doneValue}
              unit={`${doneUnit} / 월`}
              caption={`${manWon(record.before.portfolio.monthly)}에서 ${manWon(record.before.portfolio.monthly - record.after.portfolio.monthly)} 줄었어요`}
            />
            <div className="agent-divider" />
            {directCatalog.filter((product) =>
              (designFromPortfolio(record.before.portfolio).terms[product.id]?.monthly ?? 0) !==
              (designFromPortfolio(record.after.portfolio).terms[product.id]?.monthly ?? 0),
            ).map((product) => (
              <AgentCompareRow
                key={product.id}
                label={<span className="agent-row-name">{product.name}</span>}
                before={(designFromPortfolio(record.before.portfolio).terms[product.id]?.monthly ?? 0).toLocaleString("ko-KR")}
                after={won(designFromPortfolio(record.after.portfolio).terms[product.id]?.monthly ?? 0)}
                accent
              />
            ))}
          </AgentCard>
        ) : <Notice>홈에서 저장된 감액 이력을 확인해 주세요.</Notice>}
        <AgentBubble>계획에 반영했어요.<br />가족 보호자도 바뀐 계획을 볼 수 있어요.</AgentBubble>
        {footer("홈에서 변경 계획 확인하기", () => go("home"))}
      </AgentFlow>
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
  const householdMonthly = plansOf(s).reduce((sum, item) => sum + item.portfolio.monthly, 0) || plan.portfolio.monthly;
  const usable = latest - householdMonthly;
  const revised = revisedMonthlyInput(draft, plan);
  const target = targets.find((item) => item.product.id === draft.productId) ?? targets[0];
  const goPreview = () => {
    if (!preview.portfolio || !preview.prepared || preview.error || preview.validation) return;
    update({
      goal: { ...plan.goal },
      planDesign: preview.prepared.planDesign,
      draftPortfolio: preview.portfolio,
    });
    go("replan-products");
  };
  const previewNotices = <>
    {preview.error && revised && <Notice warning>{preview.error}</Notice>}
    {preview.validation && <Notice warning>{preview.validation}</Notice>}
    {preview.capacityExceeded && (
      <label className="check-label">
        <input type="checkbox" checked={draft.acknowledged}
          onChange={(e) => change({ acknowledged: e.target.checked })} />
        <span>변경 후에도 가구 납입액이 최근 월 가용금액을 넘는 것을 확인했어요.</span>
      </label>
    )}
  </>;

  if (s.screen === "replan-adjust" && target) {
    const cut = /^\d+$/.test(revised) ? Math.max(0, plan.portfolio.monthly - Number(revised)) : 0;
    const productMonthly = target.current - cut;
    const total = plan.portfolio.monthly - cut;
    const left = latest - (householdMonthly - cut);
    const fill = latest > 0 ? Math.min(100, Math.max(0, ((householdMonthly - cut) / latest) * 100)) : 0;
    const fixed = (plan.portfolio.design?.lines ?? []).filter((line) => line.productId !== target.product.id && line.monthly > 0);
    return (
      <AgentFlow>
        <AccentTitle lines={["상품별 금액을", "직접 정해요"]} />
        <AgentCard title="줄일 수 있는 상품">
          <AmountStepper
            head={target.product.name}
            value={productMonthly}
            min={target.current - target.limit}
            max={target.current}
            onChange={(next) => change({ revisedMonthlyBudgetKrw: String(plan.portfolio.monthly - (target.current - next)), acknowledged: false })}
            result={<>지금 {won(target.current)} → <b>{won(productMonthly)}</b></>}
          />
        </AgentCard>
        <AgentCard title="매달 넣는 돈" aside={<b className="agent-total">{manWon(total)}</b>}>
          <div className="agent-room">
            <div className="server-goal-bar"><i style={{ width: `${fill}%` }} /></div>
            <p>
              <span>우리 가족 여유 {manWon(latest)} 중</span>
              <span className={left < 0 ? "is-over" : ""}>{left < 0 ? `${manWon(-left)} 넘어요` : `남는 돈 ${manWon(left)}`}</span>
            </p>
          </div>
          <div>
            {fixed.map((line) => (
              <AgentProductRow key={line.productId}
                name={directCatalog.find((item) => item.id === line.productId)?.name ?? line.productId}
                description="정액 상품이라 그대로예요" after={won(line.monthly)} />
            ))}
          </div>
        </AgentCard>
        {previewNotices}
        {footer("이 금액으로 다시 계산하기", goPreview, !cut || !!preview.error || !!preview.validation)}
      </AgentFlow>
    );
  }

  if (s.screen === "replan-products" && after?.design) {
    const design = after.design;
    const groups = new Map<string, number>();
    design.lines.forEach((line) => {
      const group = directCatalog.find((item) => item.id === line.productId)?.group ?? "기타";
      if (line.monthly > 0) groups.set(group, (groups.get(group) ?? 0) + line.monthly);
    });
    const unused = design.budget - after.monthly;
    const [value, unit] = manWonParts(after.monthly);
    return (
      <AgentFlow>
        <AccentTitle lines={["줄어든 월 납입액을", "한 번 더 확인해요."]} />
        <AgentCard>
          <AgentNumber
            value={value}
            unit={`${unit} / 월`}
            caption={`${manWon(plan.portfolio.monthly)}에서 줄었어요 · 쓸 수 있는 돈 ${manWon(usable + plan.portfolio.monthly - after.monthly)}`}
          />
          <AgentSplitBar parts={[...groups].map(([label, amount]) => ({ label, value: amount }))} />
          <div>
            {design.lines.filter((line) => line.monthly > 0 || (before.terms[line.productId]?.monthly ?? 0) > 0).map((line) => {
              const product = directCatalog.find((item) => item.id === line.productId);
              const oldMonthly = before.terms[line.productId]?.monthly ?? 0;
              const changed = oldMonthly !== line.monthly;
              return (
                <AgentProductRow
                  key={line.productId}
                  name={product?.name ?? line.productId}
                  tag={changed ? "감액" : undefined}
                  before={changed ? oldMonthly.toLocaleString("ko-KR") : undefined}
                  after={won(line.monthly)}
                  accent={changed}
                />
              );
            })}
          </div>
          {unused > 0 && <AgentCompareRow label="남는 예산" after={won(unused)} />}
        </AgentCard>
        <button type="button" className="agent-link-button" onClick={() => go("replan-adjust")} disabled={!target}>
          <Icon name="edit" size={16} />금액 직접 조정하기
        </button>
        <AgentCaption>확정 전에는 지금 계획이 그대로예요.</AgentCaption>
        {footer("감액 계획 최종 확인", () => go("approval"))}
      </AgentFlow>
    );
  }

  if (s.screen === "surplus-proposal")
    return (
      <AgentFlow>
        <AccentTitle lines={["줄어든 여력에 맞춰,", "납입 계획을 살펴봐요."]} />
        <AgentCard>
          <div className="agent-card-head">
            <span className="agent-caption-label">월 가용금액</span>
            <AgentTag>3개월 연속 줄었어요</AgentTag>
          </div>
          <AgentNumber
            accent
            value={`−${manWonParts(reduction)[0]}`}
            unit={`${manWonParts(reduction)[1]} / 월`}
            caption={`기준 ${manWon(event.baseline)} → 지난달 ${manWon(latest)}, ${manWon(reduction)} 줄었어요`}
          />
          <AgentTrendBars
            compact
            label={`기준 ${manWon(event.baseline)}, ${event.months.map((month) => `${month.label} ${manWon(month.amount)}`).join(", ")}`}
            bars={[
              { label: "기준", amount: event.baseline },
              ...event.months.map((month, index) => ({
                label: index === event.months.length - 1 ? "지난달" : month.label,
                amount: month.amount,
              })),
            ]}
          />
          <div className="agent-divider" />
          <AgentEquation items={[
            { value: manWon(latest), label: "지난달 가용금액" }, "−",
            { value: manWon(householdMonthly), label: "매달 넣는 돈" }, "=",
            { value: manWon(usable), label: "쓸 수 있는 돈", accent: true },
          ]} />
        </AgentCard>
        <AgentBubble>
          {usable >= 0 ? "부담되면 매달 넣는 돈을 줄여볼까요?" : <>지금 계획이 월 가용금액보다 커요.<br />납입액을 줄여볼까요?</>}
        </AgentBubble>
        <AgentChoices
          primary={{ label: "기존 상품 납입 줄여보기", onClick: openCompare, disabled: !targets.length }}
          secondary={{ label: "지금 계획 유지하기", onClick: keepCurrent }}
        />
        {!targets.length && <Notice warning>모의 조건으로 감액을 비교할 상품이 없어요. 기존 계획은 그대로 유지돼요.</Notice>}
      </AgentFlow>
    );

  const cutNow = preview.portfolio ? plan.portfolio.monthly - preview.portfolio.monthly : 0;
  const [usableValue, usableUnit] = manWonParts(usable);
  return (
    <AgentFlow>
      <AccentTitle lines={["월 납입액을", "얼마로 줄일까요?"]} />
      <AgentCard>
        <span className="agent-caption-label">매달 쓸 수 있는 돈</span>
        <div className="agent-number is-accent is-display">{usableValue}<span> {usableUnit} / 월</span></div>
        <AgentEquation items={[
          { value: manWon(latest), label: "가용금액" }, "−",
          { value: manWon(householdMonthly), label: "매달 넣는 돈" },
        ]} />
        <span className="agent-caption">가용금액이 {manWon(event.baseline)}에서 {manWon(reduction)} 줄었어요</span>
      </AgentCard>
      <AgentCard>
        <label className="direct-select-label">
          줄일 상품
          <select value={draft.productId} onChange={(e) => change({
            productId: e.target.value, revisedMonthlyBudgetKrw: "", acknowledged: false,
          })}>
            {targets.map((item) => (
              <option key={item.product.id} value={item.product.id}>
                {item.product.name} · 지금 {won(item.current)}
              </option>
            ))}
          </select>
        </label>
        <WonField label="바꾼 뒤 매달 넣는 돈" value={revised}
          onChange={(revisedMonthlyBudgetKrw) => change({ revisedMonthlyBudgetKrw, acknowledged: false })} onError={fail}
          hint={`지금 ${won(plan.portfolio.monthly)}보다 적게 정해요`} />
      </AgentCard>
      {preview.portfolio && (
        <AgentCard title="바꾸면 이렇게 돼요">
          <AgentCompareRow label="쓸 수 있는 돈" before={manWon(usable)} after={manWon(usable + cutNow)} accent />
          <AgentCompareRow label="매달 넣는 돈" before={manWon(plan.portfolio.monthly)} after={manWon(preview.portfolio.monthly)} />
          <AgentCompareRow label={`${duration(preview.portfolio.months)} 뒤 예상 금액`}
            before={manWon(preview.beforePortfolio!.result)} after={manWon(preview.portfolio.result)} />
          <p className="agent-note">같은 계산 가정으로 비교한 예시예요.<br />기존에 모은 돈은 합치지 않았어요.</p>
        </AgentCard>
      )}
      {previewNotices}
      <AgentCaption>확정 전에는 지금 계획이 그대로예요.</AgentCaption>
      {footer("감액 결과 분석하기", goPreview, !!preview.error || !!preview.validation)}
    </AgentFlow>
  );
}
