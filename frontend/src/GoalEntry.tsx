import { AmountField, Card, Field, Notice } from "./components";
import type { FlowProps } from "./Registration";
import { birthOrder, money, type State } from "./model";
import { PlanActions, WonField } from "./PlanControls";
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
  go,
  fail,
  proceed,
}: FlowProps & { proceed: () => void }) {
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
  const committed = committedMonthly(s);
  const available = availableMonthly(s);
  const others = plansOf(s).filter((p) => p.childId && p.childId !== target?.id);
  const needed =
    !options.periodUndecided && goal.months > 0 ? Math.ceil(goal.amount / goal.months) : 0;
  const exceeds = budget > 0 && budget > available;
  const acknowledged = design.acknowledgedSurplus === budgetConfirmation(s, design);
  const setDesign = (patch: Partial<typeof design>) =>
    update({ planDesign: { ...design, ...patch } }, true);
  return (
    <>
      <div className="page-intro compact-intro">
        <span className="eyebrow">05 · 자녀별 목표 설정</span>
        <h1>
          {target ? `${target.name}에게` : "아이에게"} 어떤 미래를
          <br />
          선물하고 싶으세요?
        </h1>
        <p>우리 가구의 가용금액을 참고해 목표와 월 납입액을 직접 정해 주세요.</p>
      </div>
      {s.children.length > 1 && (
        <>
          <span className="direct-select-label">누구를 위한 목표인가요?</span>
          <div className="direct-term-buttons" role="radiogroup" aria-label="대상 자녀">
            {s.children.map((c, i) => (
              <button
                key={c.id}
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
        </>
      )}
      <Card className="goal-household">
        <div className="row">
          <strong>참고 · 우리 가구 월 가용금액</strong>
          <span className="badge push">{s.confirmedAnalysis ? "확정 분석" : "분석 확정 전"}</span>
        </div>
        <div className="summary-line">
          <span>월 가용금액 (소득 − 지출)</span>
          <strong>{wonAmount(basis.surplus)}</strong>
        </div>
        <div className="summary-line">
          <span>기존 납입액 · 다른 자녀 계획</span>
          <strong>− {wonAmount(committed)}</strong>
        </div>
        {others.map((p) => (
          <p className="small muted" key={p.id}>
            {p.child.name} {p.goal.name} · 월 {money(p.portfolio.monthly)}
          </p>
        ))}
        <div className="summary-line border-top">
          <strong>이번 목표에 쓸 수 있는 금액</strong>
          <b className={available > 0 ? "" : "purple"}>{wonAmount(Math.max(0, available))}</b>
        </div>
      </Card>
      <AmountField
        label="목표금액"
        value={goal.amount}
        onChange={(amount) => update({ goal: { ...goal, amount } }, true)}
      />
      <div className="direct-quick-amounts">
        {[10000000, 20000000, 30000000, 50000000].map((amount) => (
          <button
            key={amount}
            className={goal.amount === amount ? "active" : ""}
            onClick={() => update({ goal: { ...goal, amount } }, true)}
          >
            {money(amount)}
          </button>
        ))}
      </div>
      <label className="direct-select-label">
        자금 마련 목적
        <select
          value={["교육자금", "성장자금", "독립자금"].includes(goal.name) ? goal.name : "직접 입력"}
          onChange={(e) =>
            update(
              { goal: { ...goal, name: e.target.value === "직접 입력" ? "" : e.target.value } },
              true,
            )
          }
        >
          <option>교육자금</option>
          <option>성장자금</option>
          <option>독립자금</option>
          <option>직접 입력</option>
        </select>
      </label>
      {!["교육자금", "성장자금", "독립자금"].includes(goal.name) && (
        <Field
          label="목적 직접 입력"
          placeholder="예: 아이의 첫 유학"
          maxLength={40}
          value={goal.name}
          onChange={(e) => update({ goal: { ...goal, name: e.target.value } }, true)}
        />
      )}
      {!options.periodUndecided && (
        <Field
          label="목표기간"
          type="number"
          inputMode="numeric"
          min={1}
          max={600}
          suffix="개월"
          value={goal.months || ""}
          onChange={(e) => update({ goal: { ...goal, months: Number(e.target.value) } }, true)}
        />
      )}
      <div className="direct-term-buttons">
        {[12, 36, 60, 120, 180].map((months) => (
          <button
            key={months}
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
          className={options.periodUndecided ? "active" : ""}
          onClick={() => setOptions({ periodUndecided: !options.periodUndecided })}
        >
          아직 정하지 않았어요
        </button>
      </div>
      {options.periodUndecided && (
        <Notice>
          기간이 정해지지 않으면 언제든 꺼낼 수 있는 수시입출금 위주로 잠정 추천해요. 상품 설계
          화면에서는 아래에 남아 있는 기간({goal.months}개월)을 예시로 계산해요.
        </Notice>
      )}
      <span className="direct-select-label">꼭 필요한 자금인가요?</span>
      <div className="direct-term-buttons" role="radiogroup" aria-label="필수 자금 여부">
        <button
          role="radio"
          aria-checked={options.essential}
          className={options.essential ? "active" : ""}
          onClick={() => setOptions({ essential: true })}
        >
          꼭 필요해요
        </button>
        <button
          role="radio"
          aria-checked={!options.essential}
          className={!options.essential ? "active" : ""}
          onClick={() => setOptions({ essential: false })}
        >
          여유 있게 준비해요
        </button>
      </div>
      {options.essential && (
        <Notice>
          등록금처럼 그 시점에 꼭 있어야 하는 돈은 원금이 안전한 수시입출금·예·적금으로만
          추천해요.
        </Notice>
      )}
      <Card className="direct-budget-input">
        <h2>월 납입액</h2>
        <WonField
          label="이 목표에 매달 넣을 금액"
          value={design.budgetInput}
          onChange={(budgetInput) => setDesign({ budgetInput, acknowledgedSurplus: null })}
          onError={fail}
          hint="원 단위로 직접 입력해 주세요. 이 금액을 추천 포트폴리오로 나눠요."
        />
        <div className="direct-quick-amounts">
          {needed > 0 && (
            <button onClick={() => setDesign({ budgetInput: String(needed), acknowledgedSurplus: null })}>
              목표 필요액 {money(needed)}
            </button>
          )}
          {available > 0 && (
            <button
              onClick={() => setDesign({ budgetInput: String(available), acknowledgedSurplus: null })}
            >
              가용금액 전부 {money(available)}
            </button>
          )}
        </div>
        {needed > 0 && budget > 0 && budget < needed && (
          <p className="small muted">
            원금 기준으로 목표까지 매달 약 {money(needed)}이 필요해요. 예상 수익은 추천 화면에서
            확인할 수 있어요.
          </p>
        )}
      </Card>
      {exceeds && (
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
      <Notice>
        신규 납입 기준이에요. 서비스 이용 전에 모아둔 자금은 더하지 않아요.
      </Notice>
      <PlanActions
        previous={() => go("home")}
        next={() => {
          if (
            !goal.name.trim() ||
            !Number.isSafeInteger(goal.amount) ||
            goal.amount <= 0 ||
            !Number.isInteger(goal.months) ||
            goal.months <= 0 ||
            goal.months > 600
          ) {
            fail("목표금액은 0원보다 큰 정수, 기간은 1~600개월로 입력하고 목적을 확인해 주세요.");
            return;
          }
          proceed();
        }}
        label={s.survey.completed ? "다음 · 선호도 확인" : "다음 · 선호도 수집"}
        note="추천을 받기 전에 우리 가족의 선호도와 투자유형을 확인해요."
      />
    </>
  );
}
