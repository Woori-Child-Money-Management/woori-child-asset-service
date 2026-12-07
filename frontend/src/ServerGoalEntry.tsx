import { useRef, useState } from "react";
import type { FlowProps } from "./Registration";
import { birthOrder } from "./model";
import { manWon } from "./man-won";
import { budgetValue, currentDesign } from "./plan-calculations";
import { planForChild, startPlanFor } from "./household-plans";

const MAN = 10000;
const STEP = 5 * MAN;
const AMOUNT_CHIPS = [1000, 2000, 3000, 5000].map((man) => man * MAN);
const YEAR_CHIPS = [3, 5, 10, 15];
const MAX_MONTHS = 360;

function endDateLabel(months: number) {
  const now = new Date();
  const end = new Date(now.getFullYear(), now.getMonth() + months, 1);
  return `${end.getFullYear()}년 ${end.getMonth() + 1}월까지`;
}

function yearsLabel(months: number) {
  return months % 12 === 0 ? `${months / 12}년` : `${Math.floor(months / 12) ? `${Math.floor(months / 12)}년 ` : ""}${months % 12}개월`;
}

/** 서버 연동 목표 설정 (P01): 목표금액·기간을 고르면 매달 넣을 금액 카드가 나와요. 저장 로직은 App의 saveServerGoal 그대로예요. */
export default function ServerGoalEntry({
  s,
  update,
  footer,
  fail,
  proceed,
  serverSaving,
  serverBudget,
}: FlowProps & { proceed: () => void; serverSaving: boolean;
  serverBudget?: { committed: number; remaining: number } }) {
  const goal = s.goal;
  const design = currentDesign(s);
  const target = s.children.find((c) => c.id === s.planOptions.childId) ?? s.children[0];
  const hasDraft = design.budgetInput !== "";
  const [amountPicked, setAmountPicked] = useState(hasDraft);
  const [periodPicked, setPeriodPicked] = useState(hasDraft);
  // 처음 들어왔을 때는 기본값이 칩에 미리 선택돼 보이지 않게, 한 번 고른 뒤부터 표시해요.
  const [amountChosen, setAmountChosen] = useState(hasDraft);
  const [periodChosen, setPeriodChosen] = useState(hasDraft);
  const [amountCustom, setAmountCustom] = useState(false);
  const [periodCustom, setPeriodCustom] = useState(false);
  const [editing, setEditing] = useState(false);
  const [draftMan, setDraftMan] = useState("");
  const inputRef = useRef<HTMLInputElement>(null);

  const budget = budgetValue(design.budgetInput);
  const available = serverBudget ? Math.max(0, serverBudget.remaining) : undefined;
  const ready = amountPicked && periodPicked;
  const neededMonthly = (amount: number, months: number) =>
    months > 0 ? Math.ceil(amount / months / MAN) * MAN : 0;
  const clampMonthly = (value: number) => {
    const ceiling = available && available >= MAN ? Math.floor(available / MAN) * MAN : undefined;
    const floored = Math.max(MAN, Math.round(value / MAN) * MAN);
    return ceiling ? Math.min(floored, ceiling) : floored;
  };
  const setBudget = (value: number) =>
    update({ planDesign: { ...design, budgetInput: String(value), acknowledgedSurplus: null } }, true);
  // 두 가지를 다 고르면(또는 바꾸면), 목표를 채우는 금액을 매달 넣을 금액으로 넣어 줘요.
  const finishPicking = (amount: number, months: number, amountDone: boolean, periodDone: boolean) => {
    const patch: Partial<typeof s> = { goal: { ...goal, amount, months } };
    if (amountDone && periodDone)
      patch.planDesign = { ...design, budgetInput: String(clampMonthly(neededMonthly(amount, months))), acknowledgedSurplus: null };
    update(patch, true);
  };
  const pickAmount = (amount: number) => {
    setAmountPicked(true);
    setAmountChosen(true);
    setAmountCustom(false);
    finishPicking(amount, goal.months, true, periodPicked);
  };
  const pickMonths = (months: number) => {
    setPeriodPicked(true);
    setPeriodChosen(true);
    setPeriodCustom(false);
    finishPicking(goal.amount, months, amountPicked, true);
  };

  const startEditing = () => {
    setDraftMan(budget > 0 ? String(budget / MAN) : "");
    setEditing(true);
    requestAnimationFrame(() => inputRef.current?.select());
  };
  const finishEditing = () => {
    const man = Number(draftMan);
    if (draftMan && Number.isSafeInteger(man) && man > 0) setBudget(clampMonthly(man * MAN));
    setEditing(false);
  };
  const shownBudget = editing && /^\d+$/.test(draftMan) ? Number(draftMan) * MAN : budget;
  const total = shownBudget * goal.months;
  const left = available !== undefined ? available - shownBudget : undefined;
  const fill = available ? Math.min(100, (shownBudget / available) * 100) : 0;

  return (
    <div className="server-goal">
      <h1 className="goal-title server-goal-title">
        {target ? `${target.name}에게` : "아이에게"} 어떤 미래를
        <br />
        <span>선물하고 싶으세요?</span>
      </h1>
      {!ready && <p className="goal-lead">두 가지만 고르면 매달 넣을 금액을 계산해 드려요.</p>}
      {s.children.length > 1 && (
        <div className="goal-chips server-goal-children" role="radiogroup" aria-label="대상 자녀">
          {s.children.map((c, i) => (
            <button key={c.id} type="button" role="radio" aria-checked={target?.id === c.id}
              className={target?.id === c.id ? "active" : ""}
              onClick={() => {
                setAmountPicked(false); setPeriodPicked(false); setEditing(false);
                update(startPlanFor(s, c.id), true);
              }}>
              {birthOrder(i)} · {c.name}{planForChild(s, c.id) ? " · 계획 있음" : ""}
            </button>
          ))}
        </div>
      )}

      <div className={`server-goal-rows${ready ? " is-ready" : ""}`}>
        {amountPicked ? (
          <div className="server-goal-row">
            <span>목표금액</span>
            <strong>{manWon(goal.amount)}</strong>
            <button type="button" onClick={() => { setAmountPicked(false); setEditing(false); }}>변경</button>
          </div>
        ) : (
          <section className="server-goal-pick">
            <p className="goal-question">얼마를 모을까요?</p>
            <div className="goal-chips">
              {AMOUNT_CHIPS.map((amount) => (
                <button key={amount} type="button" className={amountChosen && !amountCustom && goal.amount === amount ? "active" : ""}
                  onClick={() => pickAmount(amount)}>{manWon(amount)}</button>
              ))}
              <button type="button" className={amountCustom ? "active" : ""} onClick={() => setAmountCustom(true)}>직접 입력</button>
            </div>
            {amountCustom && (
              <form className="server-goal-inline" onSubmit={(e) => {
                e.preventDefault();
                const man = Number(new FormData(e.currentTarget).get("man"));
                if (!Number.isSafeInteger(man) || man <= 0) { fail("목표금액을 만원 단위로 입력해 주세요."); return; }
                pickAmount(man * MAN);
              }}>
                <label>
                  <input name="man" inputMode="numeric" pattern="[0-9]*" autoFocus placeholder="예: 4000" aria-label="목표금액 직접 입력" />
                  <span>만원</span>
                </label>
                <button type="submit">확인</button>
              </form>
            )}
          </section>
        )}

        {amountPicked && (periodPicked ? (
          <div className="server-goal-row">
            <span>목표기간</span>
            <strong>{yearsLabel(goal.months)}<small> · {endDateLabel(goal.months)}</small></strong>
            <button type="button" onClick={() => { setPeriodPicked(false); setEditing(false); }}>변경</button>
          </div>
        ) : (
          <section className="server-goal-pick">
            <p className="goal-question">언제까지 모을까요?</p>
            <div className="goal-chips">
              {YEAR_CHIPS.map((years) => (
                <button key={years} type="button" className={periodChosen && !periodCustom && goal.months === years * 12 ? "active" : ""}
                  onClick={() => pickMonths(years * 12)}>{years}년</button>
              ))}
              <button type="button" className={periodCustom ? "active" : ""} onClick={() => setPeriodCustom(true)}>직접 입력</button>
            </div>
            {periodCustom && (
              <form className="server-goal-inline" onSubmit={(e) => {
                e.preventDefault();
                const years = Number(new FormData(e.currentTarget).get("years"));
                if (!Number.isInteger(years) || years <= 0 || years * 12 > MAX_MONTHS) { fail("목표기간은 1~30년으로 입력해 주세요."); return; }
                pickMonths(years * 12);
              }}>
                <label>
                  <input name="years" inputMode="numeric" pattern="[0-9]*" autoFocus placeholder="예: 7" aria-label="목표기간 직접 입력" />
                  <span>년</span>
                </label>
                <button type="submit">확인</button>
              </form>
            )}
          </section>
        ))}
      </div>

      {ready && (
        <section className="server-goal-card">
          <p className="server-goal-card-head">
            <span>매달 넣을 금액</span>
            <span className={editing ? "is-editing" : ""}>
              {editing ? `입력 중${available ? ` · 최대 ${manWon(Math.floor(available / MAN) * MAN)}` : ""}` : "숫자를 눌러 직접 입력해요"}
            </span>
          </p>
          <div className="server-goal-stepper">
            <button type="button" aria-label="5만원 줄이기" disabled={editing || budget <= MAN}
              onClick={() => setBudget(clampMonthly(budget - STEP))}>−</button>
            {editing ? (
              <label className="server-goal-amount is-editing">
                <input ref={inputRef} value={draftMan} inputMode="numeric" pattern="[0-9]*" enterKeyHint="done"
                  aria-label="매달 넣을 금액 (만원)" size={Math.max(2, draftMan.length)}
                  onChange={(e) => { if (/^\d{0,5}$/.test(e.target.value)) setDraftMan(e.target.value); }}
                  onBlur={finishEditing}
                  onKeyDown={(e) => { if (e.key === "Enter") e.currentTarget.blur(); }} />
                <span>만원</span>
              </label>
            ) : (
              <button type="button" className="server-goal-amount" aria-label="매달 넣을 금액 직접 입력" onClick={startEditing}>
                <b>{(budget / MAN).toLocaleString("ko-KR")}</b>
                <span>만원</span>
                <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M4 20h4L19 9l-4-4L4 16v4Z M13.5 6.5l4 4" /></svg>
              </button>
            )}
            <button type="button" aria-label="5만원 늘리기"
              disabled={editing || (available !== undefined && budget + STEP > available)}
              onClick={() => setBudget(clampMonthly(budget + STEP))}>+</button>
          </div>
          <p className="server-goal-result">
            이대로면 <b>{yearsLabel(goal.months)} 뒤 {manWon(total)}</b>을 모아요.
          </p>
          {available !== undefined && (
            <div className="server-goal-room">
              <div className="server-goal-bar"><i style={{ width: `${fill}%` }} /></div>
              <p>
                <span>우리 가족 여유 {manWon(available)} 중</span>
                <span className={left !== undefined && left < 0 ? "is-over" : ""}>
                  {left !== undefined && left < 0 ? `${manWon(-left)} 넘어요` : `남는 돈 ${manWon(left ?? 0)}`}
                </span>
              </p>
            </div>
          )}
        </section>
      )}

      {footer(
        serverSaving ? "저장 중…" : "다음 · 투자 성향 확인",
        () => {
          if (editing) finishEditing();
          if (!goal.name.trim() || !Number.isSafeInteger(goal.amount) || goal.amount <= 0
            || !Number.isInteger(goal.months) || goal.months <= 0 || goal.months > MAX_MONTHS) {
            fail("목표금액과 기간을 다시 골라 주세요.");
            return;
          }
          proceed();
        },
        serverSaving || !ready || budget <= 0,
      )}
    </div>
  );
}
