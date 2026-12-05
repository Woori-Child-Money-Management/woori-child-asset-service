import { AmountField, Field, Notice } from "./components";
import type { FlowProps } from "./Registration";
import { birthOrder, duration, money, type State } from "./model";
import { WonField } from "./PlanControls";
import { budgetConfirmation, budgetValue, currentDesign, wonAmount } from "./plan-calculations";
import {
  analysisBasis,
  availableMonthly,
  committedMonthly,
  planForChild,
  plansOf,
  startPlanFor,
} from "./household-plans";

export default function GoalEntry({
  s,
  update,
  fail,
  footer,
  proceed,
  serverSaving,
  serverBudget,
  onLater,
}: FlowProps & { proceed: () => void; serverSaving?: boolean; onLater?: () => void;
  serverBudget?: { committed: number; remaining: number } }) {
  const live = serverSaving !== undefined;
  const goal = s.goal;
  const options = s.planOptions;
  const setOptions = (patch: Partial<State["planOptions"]>) =>
    update({ planOptions: { ...options, ...patch } }, true);
  const target = s.children.find((c) => c.id === options.childId) ?? s.children[0];
  // 자녀를 바꾸면 그 자녀의 저장된 계획(있으면)으로 목표·납입액을 불러와요.
  const chooseChild = (id: string) => update(startPlanFor(s, id), true);
  const design = currentDesign(s);
  const budget = budgetValue(design.budgetInput);
  const basis = analysisBasis(s);
  const committed = serverBudget?.committed ?? committedMonthly(s);
  const available = serverBudget?.remaining ?? availableMonthly(s);
  const others = plansOf(s).filter((p) => p.childId && p.childId !== target?.id);
  const needed =
    !options.periodUndecided && goal.months > 0 ? Math.ceil(goal.amount / goal.months) : 0;
  const exceeds = budget > 0 && budget > available;
  const acknowledged = design.acknowledgedSurplus === budgetConfirmation(s, design);
  const setDesign = (patch: Partial<typeof design>) =>
    update({ planDesign: { ...design, ...patch } }, true);
  return (
    <>
      <h1 className="goal-title">
        {target ? `${target.name}에게` : "아이에게"} 어떤 미래를
        <br />
        <span>선물하고 싶으세요?</span>
      </h1>
      <p className="goal-lead">
        우리 가구의 가용금액을 참고해
        <br />
        목표와 월 납입액을 정해 주세요.
      </p>
      {s.children.length > 1 && (
        <section className="goal-section">
          <p className="goal-question">누구를 위한 목표인가요?</p>
          <div className="goal-chips" role="radiogroup" aria-label="대상 자녀">
            {s.children.map((c, i) => (
              <button
                key={c.id}
                type="button"
                role="radio"
                aria-checked={target?.id === c.id}
                className={target?.id === c.id ? "active" : ""}
                onClick={() => chooseChild(c.id)}
              >
                {birthOrder(i)} · {c.name}
                {planForChild(s, c.id) ? " · 계획 있음" : ""}
              </button>
            ))}
          </div>
        </section>
      )}
      <section className="goal-section">
        <p className="goal-question integrated-goal-purpose-question">무엇을 준비할까요?</p>
        <div className="goal-chips integrated-goal-purpose-options" role="radiogroup" aria-label="자금 마련 목적">
          {["교육자금", "성장자금", "독립자금", "직접 입력"].map((name) => {
            const custom = !["교육자금", "성장자금", "독립자금"].includes(goal.name);
            const active = name === "직접 입력" ? custom : goal.name === name;
            return (
              <button
                key={name}
                type="button"
                role="radio"
                aria-checked={active}
                className={active ? "active" : ""}
                onClick={() =>
                  update({ goal: { ...goal, name: name === "직접 입력" ? "" : name } }, true)
                }
              >
                {name}
              </button>
            );
          })}
        </div>
        {!["교육자금", "성장자금", "독립자금"].includes(goal.name) && (
          <Field
            label="목적 직접 입력"
            placeholder="예: 아이의 첫 유학"
            maxLength={40}
            value={goal.name}
            onChange={(e) => update({ goal: { ...goal, name: e.target.value } }, true)}
          />
        )}
      </section>
      <section className="goal-section">
        <p className="goal-question">얼마를 모을까요?</p>
        <AmountField
          label="목표금액"
          value={goal.amount}
          onChange={(amount) => update({ goal: { ...goal, amount } }, true)}
        />
        <div className="goal-chips is-small">
          {[10000000, 20000000, 30000000, 50000000].map((amount) => (
            <button
              key={amount}
              type="button"
              className={`${goal.amount === amount ? "active" : ""} ${amount === 20000000 ? "integrated-goal-amount-2000" : ""}`}
              onClick={() => update({ goal: { ...goal, amount } }, true)}
            >
              {money(amount)}
            </button>
          ))}
        </div>
      </section>
      <section className="goal-section">
        <p className="goal-question">언제까지 모을까요?</p>
        {!options.periodUndecided && (
          <Field
            label="목표기간"
            type="number"
            inputMode="numeric"
            min={1}
            max={live ? 360 : 600}
            suffix={goal.months > 0 ? `개월 · ${duration(goal.months)}` : "개월"}
            value={goal.months || ""}
            onChange={(e) => update({ goal: { ...goal, months: Number(e.target.value) } }, true)}
          />
        )}
        <div className="goal-chips is-small">
          {[12, 36, 60, 120, 180].map((months) => (
            <button
              key={months}
              type="button"
              className={!options.periodUndecided && goal.months === months ? "active" : ""}
              onClick={() => {
                update(
                  { goal: { ...goal, months }, planOptions: { ...options, periodUndecided: false } },
                  true,
                );
              }}
            >
              {months / 12}년
            </button>
          ))}
          <button
            type="button"
            disabled={live}
            className={options.periodUndecided ? "active" : ""}
            onClick={() => setOptions({ periodUndecided: !options.periodUndecided })}
          >
            아직 정하지 않았어요
          </button>
        </div>
        {options.periodUndecided && (
          <p className="goal-hint">
            기간이 정해지지 않으면 언제든 꺼낼 수 있는 수시입출금 위주로 잠정 추천해요. 상품 설계
            화면에서는 아래에 남아 있는 기간({goal.months}개월)을 예시로 계산해요.
          </p>
        )}
      </section>
      {s.screen !== "goal" && (
        <section className="goal-section goal-essential">
          <p className="goal-question">꼭 필요한 자금인가요?</p>
          <div className="goal-chips" role="radiogroup" aria-label="필수 자금 여부">
            <button
              type="button"
              role="radio"
              aria-checked={options.essential}
              className={options.essential ? "active" : ""}
              onClick={() => setOptions({ essential: true })}
            >
              꼭 필요해요
            </button>
            <button
              type="button"
              role="radio"
              aria-checked={!options.essential}
              className={!options.essential ? "active" : ""}
              onClick={() => setOptions({ essential: false })}
            >
              여유 있게 준비해요
            </button>
          </div>
          {options.essential && (
            <p className="goal-hint">
              등록금처럼 그 시점에 꼭 있어야 하는 돈은 원금이 안전한 수시입출금·예·적금으로만
              추천해요.
            </p>
          )}
        </section>
      )}
      <section className="goal-section goal-monthly">
        <p className="goal-question">매달 얼마씩 넣을까요?</p>
        <div className="goal-budget">
          <div>
            <span>월 가용금액</span>
            <span>{money(basis.surplus)}</span>
          </div>
          <div>
            <span>다른 자녀 계획</span>
            <span>{live && !serverBudget ? "서버에서 검증" : `− ${money(committed)}`}</span>
          </div>
          {others.map((p) => (
            <p className="goal-budget-note" key={p.id}>
              {p.child.name} {p.goal.name} · 월 {money(p.portfolio.monthly)}
            </p>
          ))}
          <div className="is-total">
            <span>이번 목표에 쓸 수 있는 금액</span>
            <strong className={available > 0 ? "" : "is-negative"}>
              {live && !serverBudget ? "작성안 저장 시 확인" : money(Math.max(0, available))}
            </strong>
          </div>
        </div>
        <WonField
          label="이 목표에 매달 넣을 금액"
          value={design.budgetInput}
          onChange={(budgetInput) => setDesign({ budgetInput, acknowledgedSurplus: null })}
          onError={fail}
          hint="원 단위로 직접 입력해 주세요. 이 금액을 추천 포트폴리오로 나눠요."
        />
        <div className="goal-chips is-small">
          {needed > 0 && (
            <button
              type="button"
              onClick={() => setDesign({ budgetInput: String(needed), acknowledgedSurplus: null })}
            >
              목표 필요액 {money(needed)}
            </button>
          )}
          {available > 0 && (!live || serverBudget) && (
            <button
              type="button"
              onClick={() => setDesign({ budgetInput: String(available), acknowledgedSurplus: null })}
            >
              가용금액 전부 {money(available)}
            </button>
          )}
        </div>
        {needed > 0 && budget > 0 && budget < needed && (
          <p className="goal-hint integrated-goal-needed-note">
            원금 기준으로 목표까지 매달 약 {money(needed)}이 필요해요. 예상 수익은 추천 화면에서
            확인할 수 있어요.
          </p>
        )}
      </section>
      {exceeds && !live && (
        <Notice warning>
          월 납입액이 이번 목표에 쓸 수 있는 금액보다 {wonAmount(budget - Math.max(0, available))}{" "}
          많아요. 계속하기 전에 매월 부담할 금액을 직접 확인해 주세요.
          <label className="check-label">
            <input
              type="checkbox"
              checked={acknowledged}
              onChange={(e) =>
                setDesign({ acknowledgedSurplus: e.target.checked ? budgetConfirmation(s, design) : null })
              }
            />
            <span>가용금액 초과를 확인했으며, 입력한 금액으로 진행할게요.</span>
          </label>
        </Notice>
      )}
      {footer(
        live ? (serverSaving ? "저장 중…" : "다음 · 투자 성향 확인")
          : s.survey.completed ? "다음 · 선호도 확인" : "다음 · 선호도 수집",
        () => {
          if (
            !goal.name.trim() ||
            !Number.isSafeInteger(goal.amount) ||
            goal.amount <= 0 ||
            !Number.isInteger(goal.months) ||
            goal.months <= 0 ||
            goal.months > (live ? 360 : 600)
          ) {
            fail(`목표금액과 목적을 확인하고 기간은 1~${live ? 360 : 600}개월로 입력해 주세요.`);
            return;
          }
          proceed();
        },
        serverSaving ?? false,
        live ? "자녀와 목표를 저장하고 투자 성향을 확인해요."
          : "신규 납입 기준이에요. 서비스 이용 전에 모아둔 자금은 더하지 않아요. 다음 단계에서 우리 가족의 선호도와 투자유형을 확인해요.",
        onLater ? { label: "다음에 하기", action: onLater } : undefined,
      )}
    </>
  );
}
