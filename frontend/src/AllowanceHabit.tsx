import { useId, useState } from "react";
import { Button, Card, DonutChart, Field, Icon, Notice } from "./components";
import type { ServerFamily } from "./be2FinanceApi";
import ChildService from "./ChildService";
import type { Child } from "./model";
import type { FlowProps } from "./Registration";
import { allowanceAmounts, allowanceBuckets, allowancePromises, changeAllowanceShare, loadAllowance, saveAllowance,
  type AllowancePlan } from "./allowance";
import "./allowance.css";

const weekdays = ["일요일", "월요일", "화요일", "수요일", "목요일", "금요일", "토요일"];
const steps = ["용돈 정하기", "나눠 쓰기", "우리의 약속"];
const money = (amount: number) => `${amount.toLocaleString("ko-KR")}원`;

export default function AllowanceHabit({ childOptions, family, parent, footer, go, initialChildId }: {
  childOptions: Child[];
  family?: ServerFamily;
  parent: string;
  footer: FlowProps["footer"];
  go: FlowProps["go"];
  initialChildId?: string;
}) {
  return <ChildService childOptions={childOptions} family={family} parent={parent} footer={footer} go={go} initialChildId={initialChildId}
    emptyTitle={<>작은 용돈으로<br />좋은 습관을 시작해요</>}
    render={(child, scope) => <AllowanceEditor key={`${scope}:${child.id}`} scope={scope} child={child} footer={footer} go={go} />} />;
}

function AllowanceEditor({ scope, child, footer, go }: { scope: string; child: Child; footer: FlowProps["footer"]; go: FlowProps["go"] }) {
  const [initial] = useState(() => {
    try { return { plan: loadAllowance(scope, child.id), error: "" }; }
    catch { return { plan: null, error: "저장된 약속을 불러오지 못했어요. 새로 작성한 뒤 다시 저장해 주세요." }; }
  });
  const [saved, setSaved] = useState(initial.plan);
  const [stage, setStage] = useState(initial.plan ? 2 : 0);
  const [amount, setAmount] = useState(String(initial.plan?.amount ?? 30000));
  const [frequency, setFrequency] = useState<AllowancePlan["frequency"]>(initial.plan?.frequency ?? "weekly");
  const [day, setDay] = useState(initial.plan?.day ?? 0);
  const [shares, setShares] = useState(initial.plan?.shares ?? { spend: 50, save: 40, give: 10 });
  const [promises, setPromises] = useState(initial.plan?.promises ?? allowancePromises.slice(0, 2));
  const [error, setError] = useState(initial.error);
  const uid = useId();
  const amountValid = /^\d+$/.test(amount) && Number(amount) >= 1 && Number(amount) <= 1_000_000;
  const amounts = allowanceAmounts(amountValid ? Number(amount) : 0, shares);
  const schedule = frequency === "weekly" ? `매주 ${weekdays[day]}` : `매월 ${day}일`;

  function save() {
    if (!amountValid || promises.length === 0) return;
    const plan: AllowancePlan = { version: 1, frequency, day, amount: Number(amount), shares, promises };
    try {
      saveAllowance(scope, child.id, plan);
      setSaved(plan);
      setError("");
      setStage(2);
    } catch { setError("약속을 저장하지 못했어요. 브라우저의 저장 공간 설정을 확인하고 다시 시도해 주세요."); }
  }

  return <>
    <ol className="allowance-progress" aria-label="용돈 약속 만들기 단계">
      {steps.map((label, index) => <li key={label} aria-current={stage === index ? "step" : undefined}
        className={stage >= index ? "is-done" : ""}><span>{index + 1}</span>{label}</li>)}
    </ol>
    <div className="allowance-heading">
      <p className="allowance-eyebrow">작은 약속, 자라는 습관</p>
      <h1>{stage === 0 ? <>스스로 쓰는 첫걸음,<br />용돈부터 정해볼까요?</>
        : stage === 1 ? <>쓰고, 모으고, 나누며<br />돈과 친해져요</>
        : <>{child.name}의 용돈 약속,<br />함께 지켜가요</>}</h1>
      <p>{stage === 0 ? "아이와 이야기하며 편안한 금액을 정해요."
        : stage === 1 ? "막대를 움직여 우리 아이의 비율을 찾아보세요."
        : "아이와 함께 읽고, 작은 실천을 시작해 보세요."}</p>
    </div>
    {error && <div role="alert"><Notice warning>{error}</Notice></div>}
    {stage === 0 && <>
      <Card className="allowance-card">
        <h2><Icon name="wallet" size={20} />언제, 얼마나 줄까요?</h2>
        <div className="allowance-frequency" role="group" aria-label="용돈 주기">
          {(["weekly", "monthly"] as const).map((value) => <button type="button" key={value}
            aria-pressed={frequency === value} onClick={() => {
              if (frequency !== value) { setFrequency(value); setDay(value === "weekly" ? 0 : 1); }
            }}>
            {value === "weekly" ? "매주" : "매월"}</button>)}
        </div>
        <label className="allowance-select">용돈 받는 날
          <select value={day} onChange={(event) => setDay(Number(event.target.value))}>
            {frequency === "weekly" ? weekdays.map((label, index) => <option value={index} key={label}>{label}</option>)
              : Array.from({ length: 28 }, (_, index) => <option value={index + 1} key={index}>{index + 1}일</option>)}
          </select>
          {frequency === "monthly" && <small>매달 같은 날짜에 받을 수 있도록 1~28일 중에 골라요.</small>}
        </label>
        <Field label="한 번에 받는 용돈" inputMode="numeric" value={amount} suffix="원" maxLength={8}
          aria-invalid={!amountValid} aria-describedby={`${uid}-amount-help`}
          onChange={(event) => setAmount(event.target.value)} />
        <p id={`${uid}-amount-help`} className={amountValid ? "allowance-hint" : "allowance-error"}>
          {amountValid ? "1원부터 100만 원까지 정할 수 있어요." : "1원부터 100만 원까지 숫자로 입력해 주세요."}</p>
        <div className="allowance-presets" role="group" aria-label="용돈 금액 빠른 선택">
          {[10000, 30000, 50000].map((value) => <button type="button" key={value} aria-pressed={Number(amount) === value}
            onClick={() => setAmount(String(value))}>{value / 10000}만 원</button>)}
        </div>
      </Card>
      <div className="allowance-tip"><Icon name="heart" size={20} /><p>금액보다 중요한 건 꾸준함이에요.<br />아이와 함께 지킬 수 있는 약속부터 시작해요.</p></div>
      {saved && <Button variant="text" onClick={() => {
        setAmount(String(saved.amount)); setFrequency(saved.frequency); setDay(saved.day); setShares(saved.shares);
        setPromises(saved.promises); setError(""); setStage(2);
      }}>수정 취소하고 저장된 약속 보기</Button>}
      {footer("용돈 나눠보기", () => setStage(1), !amountValid)}
    </>}
    {stage === 1 && <>
      <Card className="allowance-card">
        <div className="allowance-total"><span>{schedule} 받는 용돈</span><strong>{money(Number(amount))}</strong></div>
        <div className="allowance-bar" role="img" aria-label={allowanceBuckets.map(({ key, label }) => `${label} ${shares[key]}%`).join(", ")}>
          {allowanceBuckets.map(({ key, color }) => <span key={key} style={{ width: `${shares[key]}%`, background: color }} />)}
        </div>
        {allowanceBuckets.map(({ key, label, description, icon, color }) => <div className="allowance-bucket" key={key}>
          <div className="allowance-bucket-heading"><span><Icon name={icon} size={18} /><label htmlFor={`${uid}-${key}`}>{label}</label></span>
            <strong>{shares[key]}% <small>{money(amounts[key])}</small></strong></div>
          <p>{description}</p>
          <input id={`${uid}-${key}`} type="range" min={0} max={100} step={1} value={shares[key]}
            aria-valuetext={`${shares[key]}%, ${money(amounts[key])}`} style={{ accentColor: color }}
            onChange={(event) => setShares(changeAllowanceShare(shares, key, Number(event.target.value)))} />
        </div>)}
        <p className="allowance-hint">비율을 바꾸면 나머지도 함께 조정돼요. 합계는 언제나 100%예요.</p>
      </Card>
      <Card className="allowance-card"><h2><Icon name="book" size={20} />함께 지킬 약속</h2>
        <p className="allowance-hint">우리 아이와 실천할 약속을 하나 이상 골라요.</p>
        <div className="allowance-promises">{allowancePromises.map((promise) => <label key={promise}>
          <input type="checkbox" checked={promises.includes(promise)} onChange={() => setPromises(promises.includes(promise)
            ? promises.filter((value) => value !== promise) : [...promises, promise])} />
          <span>{promise}</span></label>)}</div>
      </Card>
      <Button variant="text" onClick={() => { setError(""); setStage(0); }}>용돈 금액 다시 정하기</Button>
      {footer("약속 카드 저장하기", save, !amountValid || promises.length === 0)}
    </>}
    {stage === 2 && saved && <>
      <Card className="allowance-card allowance-contract">
        <span className="allowance-seal"><Icon name="check" size={24} /></span>
        <p className="allowance-eyebrow">우리의 용돈 약속</p><h2>{child.name}의 작은 첫걸음</h2>
        <p className="allowance-contract-schedule">{schedule}에 <strong>{money(saved.amount)}</strong>을 받아요.</p>
        <div className="allowance-donut"><DonutChart label={`${child.name}의 용돈 배분`} size={164} thickness={18}
          parts={allowanceBuckets.map(({ key, label, color }) => ({ label, value: saved.shares[key], color }))}>
          <span className="allowance-donut-label">차곡차곡<strong>좋은 습관</strong></span>
        </DonutChart></div>
        <dl className="allowance-summary">{allowanceBuckets.map(({ key, label, color }) => <div key={key}>
          <dt><span style={{ background: color }} />{label}<small>{saved.shares[key]}%</small></dt><dd>{money(amounts[key])}</dd></div>)}</dl>
        <ul className="allowance-contract-promises">{saved.promises.map((promise) => <li key={promise}><Icon name="check" size={16} />{promise}</li>)}</ul>
        <p className="allowance-contract-note">잘 지킨 날도, 조금 어려웠던 날도<br />함께 이야기하며 배워가요.</p>
      </Card>
      <p className="allowance-storage-note"><Icon name="lock" size={14} />이 계정의 약속은 지금 사용하는 브라우저에 저장돼요.</p>
      <Button variant="text" className="button text allowance-edit" onClick={() => setStage(0)}><Icon name="edit" size={16} /><span>용돈 약속 수정하기</span></Button>
      {footer("홈으로 돌아가기", () => go("home"))}
    </>}
  </>;
}
