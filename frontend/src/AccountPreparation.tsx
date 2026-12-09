import { useState } from "react";
import { Button, Card, Icon, Notice } from "./components";
import type { ServerFamily } from "./be2FinanceApi";
import type { Child } from "./model";
import type { FlowProps } from "./Registration";
import ChildService from "./ChildService";
import { accountChecks, accountPurposes, loadAccountPreparation, saveAccountPreparation,
  type AccountPreparationPlan } from "./account-preparation";
import "./account-preparation.css";

const steps = ["쓰임 정하기", "준비 확인", "준비 카드"];

export default function AccountPreparation({ childOptions, family, parent, footer, go, onAllowance }: {
  childOptions: Child[]; family?: ServerFamily; parent: string;
  footer: FlowProps["footer"]; go: FlowProps["go"]; onAllowance: (childId: string) => void;
}) {
  return <ChildService childOptions={childOptions} family={family} parent={parent} footer={footer} go={go}
    emptyTitle={<>아이의 첫 통장,<br />함께 준비해요</>}
    render={(child, scope) => <AccountEditor key={`${scope}:${child.id}`} child={child} scope={scope}
      footer={footer} go={go} onAllowance={() => onAllowance(child.id)} />} />;
}

function AccountEditor({ child, scope, footer, go, onAllowance }: {
  child: Child; scope: string; footer: FlowProps["footer"]; go: FlowProps["go"]; onAllowance: () => void;
}) {
  const [initial] = useState(() => {
    try { return { plan: loadAccountPreparation(scope, child.id), error: "" }; }
    catch { return { plan: null, error: "저장된 준비 내용을 불러오지 못했어요. 다시 작성한 뒤 저장해 주세요." }; }
  });
  const [saved, setSaved] = useState(initial.plan);
  const [stage, setStage] = useState(initial.plan ? 2 : 0);
  const [purpose, setPurpose] = useState<AccountPreparationPlan["purpose"] | null>(initial.plan?.purpose ?? null);
  const [hasAccount, setHasAccount] = useState<boolean | null>(initial.plan?.hasAccount ?? null);
  const [checked, setChecked] = useState<string[]>(initial.plan?.checked ?? []);
  const [error, setError] = useState(initial.error);
  const selectedPurpose = accountPurposes.find((item) => item.key === purpose);
  const checks = accountChecks[hasAccount ? "existing" : "new"];

  function save() {
    if (!purpose || hasAccount === null) return;
    const plan: AccountPreparationPlan = { version: 1, purpose, hasAccount, checked };
    try {
      saveAccountPreparation(scope, child.id, plan);
      setSaved(plan); setError(""); setStage(2);
    } catch { setError("준비 카드를 저장하지 못했어요. 브라우저의 저장 공간 설정을 확인하고 다시 시도해 주세요."); }
  }

  function cancel() {
    if (!saved) return;
    setPurpose(saved.purpose); setHasAccount(saved.hasAccount); setChecked(saved.checked); setError(""); setStage(2);
  }

  return <>
    <ol className="allowance-progress" aria-label="첫 통장 준비 단계">
      {steps.map((label, index) => <li key={label} className={stage >= index ? "is-done" : ""}
        aria-current={stage === index ? "step" : undefined}><span>{index + 1}</span>{label}</li>)}
    </ol>
    <div className="allowance-heading">
      <p className="allowance-eyebrow">첫 통장에 담을, 아이의 내일</p>
      <h1>{stage === 0 ? <>{child.name}의 첫 통장,<br />무엇부터 담아볼까요?</>
        : stage === 1 ? <>하나씩 확인하며<br />차근차근 준비해요</>
        : <>{child.name}의 첫 통장,<br />이렇게 준비해요</>}</h1>
      <p>{stage === 0 ? "쓰임을 정하면 돈을 모으고 쓰는 이유가 생겨요."
        : stage === 1 ? "우리 아이에게 필요한 준비부터 확인해 보세요."
        : "준비한 내용은 언제든 다시 보고 바꿀 수 있어요."}</p>
    </div>
    {error && <div role="alert"><Notice warning>{error}</Notice></div>}
    {stage === 0 && <>
      <div className="account-purpose-list" role="group" aria-label="아이 계좌 목적">
        {accountPurposes.map((item) => <button type="button" key={item.key} aria-pressed={purpose === item.key}
          onClick={() => setPurpose(item.key)}>
          <span className="account-purpose-icon"><Icon name={item.icon} size={24} /></span>
          <span><strong>{item.label}</strong><small>{item.description}</small></span>
          <span className="account-purpose-check" aria-hidden="true">{purpose === item.key && <Icon name="check" size={16} />}</span>
        </button>)}
      </div>
      <div className="allowance-tip"><Icon name="heart" size={20} /><p>통장 하나에 담을 작은 목적부터 정해요.<br />아이와 함께 이름을 붙여도 좋아요.</p></div>
      {saved && <Button variant="text" onClick={cancel}>수정 취소하고 저장된 준비 카드 보기</Button>}
      {footer("준비사항 확인하기", () => setStage(1), !purpose)}
    </>}
    {stage === 1 && <>
      <Card className="allowance-card"><h2><Icon name="bank" size={20} />아이 명의 계좌가 있나요?</h2>
        <div className="allowance-frequency" role="group" aria-label="아이 계좌 보유 여부">
          {[{ value: false, label: "아직 없어요" }, { value: true, label: "이미 있어요" }].map((item) =>
            <button type="button" key={item.label} aria-pressed={hasAccount === item.value} onClick={() => {
              if (hasAccount !== item.value) { setHasAccount(item.value); setChecked([]); }
            }}>{item.label}</button>)}
        </div>
        <p className="allowance-hint">현재 보유 여부를 직접 선택해 주세요.</p>
      </Card>
      {hasAccount !== null && <>
        <Card className="allowance-card">
          <div className="account-check-heading"><h2>{hasAccount ? "기존 계좌를 살펴봐요" : "개설 전에 확인해요"}</h2><span>{checked.length} / {checks.length}</span></div>
          <div className="account-check-progress" role="img" aria-label={`준비 항목 ${checks.length}개 중 ${checked.length}개 확인`}>
            <span style={{ width: `${checked.length / checks.length * 100}%` }} /></div>
          <div className="account-checks">{checks.map((item) => <label key={item.key}>
            <input type="checkbox" checked={checked.includes(item.key)} onChange={() => setChecked(checked.includes(item.key)
              ? checked.filter((key) => key !== item.key) : [...checked, item.key])} />
            <span><strong>{item.title}</strong><small>{item.description}</small></span>
          </label>)}</div>
          <p className="allowance-hint">아직 확인하지 못한 항목이 있어도 저장할 수 있어요.</p>
        </Card>
        <Card className="allowance-card"><h2><Icon name={selectedPurpose?.icon ?? "goal"} size={20} />이 통장으로 함께 할 약속</h2>
          <p className="account-rule">{selectedPurpose?.rule}</p></Card>
        <p className="allowance-hint">계좌 개설과 이용 조건은 은행의 최신 안내에서 확인해 주세요.</p>
      </>}
      <Button variant="text" onClick={() => { setError(""); setStage(0); }}>통장의 쓰임 다시 정하기</Button>
      {footer("준비 카드 저장하기", save, !purpose || hasAccount === null)}
    </>}
    {stage === 2 && saved && <>
      <Card className="allowance-card account-ready-card">
        <span className="account-ready-icon"><Icon name="bank" size={32} /></span>
        <p className="allowance-eyebrow">첫 통장 준비 카드</p><h2>{child.name}의 {selectedPurpose?.label} 통장</h2>
        <dl className="account-ready-details">
          <div><dt>담을 돈</dt><dd>{selectedPurpose?.description}</dd></div>
          <div><dt>계좌 보유</dt><dd>{saved.hasAccount ? "이미 있어요" : "아직 준비 중이에요"}</dd></div>
          <div><dt>준비 현황</dt><dd>{saved.checked.length === checks.length ? "준비 항목을 모두 확인했어요" : `${checks.length}개 중 ${saved.checked.length}개 확인했어요`}</dd></div>
        </dl>
        <div className="account-check-progress" role="img" aria-label={`준비 항목 ${checks.length}개 중 ${saved.checked.length}개 확인`}>
          <span style={{ width: `${saved.checked.length / checks.length * 100}%` }} /></div>
        <ul className="account-ready-checks">{checks.map((item) => <li key={item.key}>
          <span className={saved.checked.includes(item.key) ? "is-checked" : ""}>
            <Icon name={saved.checked.includes(item.key) ? "check" : "info"} size={16} />
            {saved.checked.includes(item.key) ? "확인했어요" : "확인할 예정"}</span>{item.title}</li>)}</ul>
        <div className="account-ready-rule"><Icon name="heart" size={18} /><div><strong>아이와 함께 할 약속</strong><p>{selectedPurpose?.rule}</p></div></div>
      </Card>
      <p className="allowance-storage-note"><Icon name="lock" size={14} />준비 내용은 이 계정으로 사용하는 현재 브라우저에 저장돼요.</p>
      <Button variant="text" onClick={() => setStage(0)}><Icon name="edit" size={16} />준비 내용 수정하기</Button>
      <button type="button" className="account-allowance-link" onClick={onAllowance}>
        <Icon name="wallet" size={24} /><span><strong>용돈 약속도 만들어볼까요?</strong><small>{child.name}의 쓰기·모으기·나누기 습관</small></span><Icon name="arrow" size={18} />
      </button>
      {footer("홈으로 돌아가기", () => go("home"))}
    </>}
  </>;
}
