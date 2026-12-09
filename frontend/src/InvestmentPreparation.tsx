import { useEffect, useState } from 'react';
import { Button, Card, Icon, Notice } from './components';
import { financeApi, type ServerFamily } from './be2FinanceApi';
import type { Child } from './model';
import type { FlowProps } from './Registration';
import ChildService from './ChildService';
import { investmentTypes } from './investment-policy';
import { manWon } from './man-won';
import { availableForSecurities, childAge, createSecuritiesAccount, readSecuritiesAccount,
  recommendedSecuritiesAmount, saveSecuritiesAccount, securitiesTerms, securitiesSavingsDays,
  validateSecuritiesSavings, type SecuritiesSavingsMode } from './securities-account';
import './investment-preparation.css';

const steps = ['안내', '보호자 확인', '계좌 설정', '완료'];
type GuardianContext = { name: string; relationship: string | null; available: number; monthlyAvailable: number; investmentType: string | null };

export default function InvestmentPreparation({ childOptions, family, parent, footer, go }: {
  childOptions: Child[]; family?: ServerFamily; parent: string;
  footer: FlowProps['footer']; go: FlowProps['go']; viewPlan?: (childId: string) => void;
}) {
  const [childId, setChildId] = useState<string>();
  return <ChildService childOptions={childOptions} family={family} parent={parent} footer={footer} go={go} initialChildId={childId}
    emptyTitle={<>아이의 증권 계좌,<br />함께 준비해 볼까요?</>}
    render={(child, scope, children) => <SecuritiesOpening key={`${scope}:${child.id}`} child={child} children={children}
      scope={scope} family={family} parent={parent} onChild={setChildId} footer={footer} back={() => go('home')} />} />;
}

function SecuritiesOpening({ child, children, scope, family, parent, onChild, footer, back }: {
  child: Child; children: Child[]; scope: string; family?: ServerFamily; parent: string;
  onChild: (id: string) => void; footer: FlowProps['footer']; back: () => void;
}) {
  const [initial] = useState(() => {
    try { return { account: readSecuritiesAccount(scope, child.id), error: '' }; }
    catch { return { account: null, error: '저장된 계좌 설정을 읽지 못했어요. 브라우저 저장 상태를 확인해 주세요.' }; }
  });
  const [account, setAccount] = useState(initial.account);
  const [stage, setStage] = useState(initial.account ? 3 : 0);
  const [context, setContext] = useState<GuardianContext>();
  const [lookupError, setLookupError] = useState('');
  const [retry, setRetry] = useState(0);
  const [issue, setIssue] = useState(initial.error);
  const [relationshipConfirmed, setRelationshipConfirmed] = useState(false);
  const [agreed, setAgreed] = useState<string[]>([]);
  const [alias, setAlias] = useState(initial.account?.alias ?? `${child.name}의 첫 투자`);
  const [risk, setRisk] = useState(initial.account?.investmentType ?? '');
  const [riskEdited, setRiskEdited] = useState(false);
  const [amount, setAmount] = useState(String(initial.account?.monthlyAmount || ''));
  const [savingsMode, setSavingsMode] = useState<SecuritiesSavingsMode>(initial.account ? initial.account.monthlyAmount > 0 ? 'now' : 'later' : '');
  const [savingsDay, setSavingsDay] = useState(String(initial.account?.monthlyDay ?? ''));
  const [view, setView] = useState<'complete' | 'savings' | 'account'>('complete');
  const guardianId = family?.guardianId, familyId = family?.familyId;
  useEffect(() => {
    if (!guardianId || !familyId) return;
    let active = true;
    const controller = new AbortController();
    const api = financeApi(guardianId, familyId);
    setLookupError('');
    void Promise.all([api.family(controller.signal), api.dashboard(controller.signal), api.profile()]).then(([membership, dashboard, profile]) => {
      if (!active) return;
      const me = membership.members.find((member) => member.guardianId === guardianId);
      if (!me) throw new Error('보호자 정보를 확인하지 못했어요.');
      setContext({ name: me.displayName, relationship: me.relationship,
        monthlyAvailable: dashboard.financeSummary.monthlyAvailableKrw,
        available: availableForSecurities(dashboard.financeSummary.monthlyAvailableKrw, dashboard.remainingKrw),
        investmentType: profile.profile?.investmentType ?? null });
    }).catch(() => { if (active) setLookupError('보호자와 가구 정보를 불러오지 못했어요. 다시 확인해 주세요.'); });
    return () => { active = false; controller.abort(); };
  }, [guardianId, familyId, retry]);
  const selectedRisk = riskEdited || account ? risk : context?.investmentType ?? risk;
  const capacity = context?.available ?? 0;
  const recommended = recommendedSecuritiesAmount(capacity);
  const savings = validateSecuritiesSavings(savingsMode, amount, savingsDay, context ? capacity : null);
  const validAmount = savings.valid;
  const requiredAgreed = securitiesTerms.filter((term) => term.required).every((term) => agreed.includes(term.key));
  const guardianReady = family ? Boolean(context?.relationship) : true;
  const canContinue = guardianReady && relationshipConfirmed && requiredAgreed;
  const riskValid = investmentTypes.some((type) => type.code === selectedRisk);
  const age = childAge(child.birth);
  const relation = context?.relationship === 'MOTHER' ? '엄마' : context?.relationship === 'FATHER' ? '아빠' : parent === 'mom' ? '엄마' : parent === 'dad' ? '아빠' : '보호자';
  const next = (step: number) => { setIssue(''); setStage(step); };
  function openAccount() {
    if (account || !canContinue || !alias.trim() || alias.trim().length > 20 || !riskValid || !validAmount) return;
    try {
      const saved = createSecuritiesAccount({ alias: alias.trim(), investmentType: selectedRisk, monthlyAmount: savings.amount, monthlyDay: savings.day, agreedTerms: agreed });
      saveSecuritiesAccount(scope, child.id, saved);
      setAccount(saved); next(3);
    } catch { setIssue('계좌 설정을 저장하지 못했어요. 입력은 유지되니 다시 시도해 주세요.'); }
  }
  function saveSavings() {
    if (!account || !validAmount) return;
    try {
      const saved = { ...account, monthlyAmount: savings.amount, monthlyDay: savings.day };
      saveSecuritiesAccount(scope, child.id, saved); setAccount(saved); setView('account'); setIssue('');
    } catch { setIssue('자동 적립 설정을 저장하지 못했어요. 다시 시도해 주세요.'); }
  }
  const savingsField = <div className="securities-field securities-savings">
    <span className="securities-field-title">월 자동 적립</span>
    <fieldset className="securities-savings-mode"><legend className="sr-only">자동 적립 설정 시점</legend>
      <label><input type="radio" name="securities-savings-mode" value="now" checked={savingsMode === 'now'} disabled={!context || capacity < 1000} onChange={() => setSavingsMode('now')} /><span>지금 설정하기</span></label>
      <label><input type="radio" name="securities-savings-mode" value="later" checked={savingsMode === 'later'} onChange={() => setSavingsMode('later')} /><span>나중에 설정하기</span></label>
    </fieldset>
    {context ? <div className="securities-budget-info"><span>월 가용금액 <b>{manWon(context.monthlyAvailable)}</b></span><span>기존 계획을 뺀 추가 적립 한도 <b>{manWon(capacity)}</b></span></div>
      : <p className="allowance-hint">가용금액을 확인한 뒤 설정할 수 있어요. 지금은 ‘나중에 설정하기’를 선택할 수 있어요.</p>}
    {context && capacity < 1000 && <p className="allowance-hint">지금은 추가로 적립할 여유가 없어요. 계좌를 준비한 뒤 금액을 설정해 주세요.</p>}
    {savingsMode === 'now' && <>
      <label htmlFor="securities-monthly">매달 얼마씩 모을까요?</label>
      <div className="securities-input"><input id="securities-monthly" inputMode="numeric" value={amount} maxLength={15}
        aria-invalid={Boolean(amount) && !validAmount} aria-describedby="securities-savings-help" onChange={(event) => setAmount(event.target.value)} placeholder="1,000원 이상 입력" /><span>원 / 월</span></div>
      <small id="securities-savings-help">최소 1,000원부터, 1,000원 단위로 설정해요.</small>
      <div className="securities-amount-options" role="group" aria-label="자동 적립 금액 빠르게 선택">
        {Array.from(new Set([recommended, 10000, 30000, 50000])).filter((value) => value >= 1000 && value <= capacity).sort((a, b) => a - b).map((value) => <button type="button" key={value}
          aria-pressed={Number(amount.replaceAll(',', '')) === value} onClick={() => setAmount(String(value))}>{manWon(value)}{value === recommended ? ' 추천' : ''}</button>)}
      </div>
      <label htmlFor="securities-savings-day">매월 적립일</label>
      <select id="securities-savings-day" value={savingsDay} onChange={(event) => setSavingsDay(event.target.value)}><option value="">날짜를 선택해 주세요</option>{securitiesSavingsDays.map((day) => <option key={day} value={day}>매월 {day}일</option>)}</select>
      {validAmount && <div className="securities-savings-preview" role="status"><strong>매월 {savings.day}일, {manWon(savings.amount)}씩</strong><span>1년 동안 {manWon(savings.amount * 12)}을 모아요.</span><span>설정 후 추가로 쓸 수 있는 금액은 {manWon(capacity - savings.amount)}이에요.</span></div>}
      {!validAmount && <p className="securities-error" role="status">{savings.message}</p>}
    </>}
    {savingsMode === '' && <p className="allowance-hint">설정 시점을 선택해야 다음으로 넘어갈 수 있어요.</p>}
    {savingsMode === 'later' && <p className="allowance-hint">자동 적립 없이 진행해요. 완료 후에도 설정할 수 있어요.</p>}
  </div>;

  return <div className="securities-opening">
    <div className="securities-progress" aria-label={`계좌 개설 ${stage + 1}/4단계`}>
      <div><span>우리투자증권 · 아이 계좌</span><b>{stage + 1}/4</b></div>
      <ol>{steps.map((label, index) => <li key={label} className={index <= stage ? 'is-done' : ''} aria-current={stage === index ? 'step' : undefined}><i /><span>{label}</span></li>)}</ol>
    </div>
    <div className="allowance-heading"><p className="allowance-eyebrow">아이의 첫 투자, 함께 시작해요</p>
      <h1>{stage === 0 ? <>우리 아이 증권 계좌,<br />앱에서 바로 열어요</> : stage === 1 ? <>아이의 계좌를 열기 전,<br />보호자를 확인해요</> : stage === 2 ? <>우리 아이에게 맞게<br />계좌를 설정해요</> : view === 'savings' ? '자동 적립을 설정해요' : view === 'account' ? `${child.name}의 증권 계좌` : <>아이의 첫 증권 계좌,<br />개설을 완료했어요</>}</h1>
    </div>
    {issue && <Notice warning>{issue}</Notice>}
    {lookupError && <Card className="allowance-card"><Notice warning>{lookupError}</Notice><Button variant="secondary" onClick={() => setRetry((value) => value + 1)}>정보 다시 불러오기</Button></Card>}
    {stage === 0 && <>
      <section className="securities-child-options" aria-label="개설 대상 아이 선택"><h2>누구의 계좌를 열까요?</h2>
        {children.map((item) => <button type="button" className="securities-child" key={item.id} aria-pressed={child.id === item.id} onClick={() => onChild(item.id)}>
          <span className="securities-child-icon"><Icon name="child" /></span><span><b>{item.name}</b><small>{childAge(item.birth) === null ? '등록된 자녀' : `만 ${childAge(item.birth)}세`}</small></span><Icon name={child.id === item.id ? 'check' : 'arrow'} size={20} />
        </button>)}
      </section>
      <h2 className="securities-section-title">계좌를 열면 이렇게 준비해요</h2>
      {[['chart', '아이 이름으로 투자 시작', '아이 명의 계좌에서 투자 준비를 한곳에 모아요.'], ['wallet', '조금씩, 꾸준히 모으기', '원하는 월 적립 금액을 직접 정할 수 있어요.'], ['goal', '아이의 미래 자금 관리', '목표를 떠올리며 계좌와 계획을 함께 살펴봐요.']].map(([icon, title, text]) => <Card className="allowance-card securities-benefit" key={title}><Icon name={icon} size={24} /><div><h2>{title}</h2><p>{text}</p></div></Card>)}
      {footer(account ? '저장된 아이 계좌 보기' : '아이 계좌 개설 시작하기', () => next(account ? 3 : 1))}
    </>}
    {stage === 1 && <>
      <Card className="allowance-card"><div className="securities-verified"><Icon name="check" /><div><strong>{context?.name ?? relation} 보호자 확인</strong><p>{context ? '로그인한 보호자 정보를 확인했어요.' : family ? '보호자 정보를 확인하고 있어요.' : '로그인한 보호자 정보로 진행해요.'}</p></div></div>
        <div className="securities-info-row"><span>개설 대상</span><b>{child.name}{age === null ? '' : ` · 만 ${age}세`}</b></div>
        <label className="securities-check"><input type="checkbox" checked={relationshipConfirmed} disabled={!guardianReady} onChange={(event) => setRelationshipConfirmed(event.target.checked)} /><span>{child.name}의 {relation}이며, 법정대리인임을 확인해요.</span></label>
        {!guardianReady && <p className="securities-error">가족 등록에서 아이와의 관계를 먼저 확인해 주세요.</p>}
      </Card>
      <Card className="allowance-card"><h2><Icon name="shield" size={20} />필요한 서류는 자동으로 확인해요</h2><p className="allowance-hint">가족관계증명서와 아이의 기본증명서를 확인해요. 조회에 동의하면 직접 준비하는 번거로움을 줄일 수 있어요.</p></Card>
      <Card className="allowance-card securities-terms"><label className="securities-check securities-all"><input type="checkbox" checked={agreed.length === securitiesTerms.length} onChange={(event) => setAgreed(event.target.checked ? securitiesTerms.map((term) => term.key) : [])} /><strong>전체 동의하기</strong></label>
        {securitiesTerms.map((term) => <div className="securities-term" key={term.key}><input type="checkbox" aria-label={`${term.title} 동의`} checked={agreed.includes(term.key)} onChange={(event) => setAgreed((current) => event.target.checked ? [...current, term.key] : current.filter((key) => key !== term.key))} /><details><summary><small>{term.required ? '필수' : '선택'}</small>{term.title}</summary><p>{term.text}</p></details></div>)}
      </Card>
      <Button variant="text" onClick={() => next(0)}>이전 단계</Button>
      {footer('계좌 설정하기', () => next(2), !canContinue)}
    </>}
    {stage === 2 && <>
      <Card className="allowance-card"><div className="securities-field"><label htmlFor="securities-alias">계좌 별칭</label><input id="securities-alias" value={alias} maxLength={20} onChange={(event) => setAlias(event.target.value)} placeholder={`${child.name}의 첫 투자`} /><small>아이와 함께 부를 이름을 정해요. 최대 20자</small></div>
        <div className="securities-field"><label htmlFor="securities-risk">투자 성향</label><select id="securities-risk" value={selectedRisk} onChange={(event) => { setRiskEdited(true); setRisk(event.target.value); }}><option value="">투자 성향을 선택해 주세요</option>{investmentTypes.map((type) => <option key={type.code} value={type.code}>{type.name}</option>)}</select><p className="allowance-hint">{context?.investmentType ? '앱에서 진단한 성향을 불러왔어요. 이 계좌의 설정은 직접 바꿀 수 있어요.' : '저장된 진단이 없어요. 이 계좌에서 사용할 성향을 선택해 주세요.'}</p></div>
        {savingsField}
      </Card>
      <Button variant="text" onClick={() => next(1)}>이전 단계</Button>
      {footer('계좌 개설 완료하기', openAccount, !canContinue || !alias.trim() || !riskValid || !validAmount)}
    </>}
    {stage === 3 && account && <>
      <Card className="allowance-card securities-account-card"><span className="securities-success"><Icon name="check" size={28} /></span><p className="allowance-eyebrow">우리투자증권</p><h2>{account.alias}</h2><span>{child.name} 명의 증권 계좌</span><strong className="securities-account-number">{account.number}</strong>
        {view === 'account' && <><div className="securities-info-row"><span>투자 성향</span><b>{investmentTypes.find((type) => type.code === account.investmentType)?.name}</b></div><div className="securities-info-row"><span>월 자동 적립</span><b>{account.monthlyAmount ? `${manWon(account.monthlyAmount)}${account.monthlyDay ? ` · 매월 ${account.monthlyDay}일` : ''}` : '설정하지 않음'}</b></div><div className="securities-info-row"><span>계좌 잔액</span><b>0원</b></div></>}
      </Card>
      {view === 'savings' ? <><Card className="allowance-card">{savingsField}</Card>{footer('자동 적립 설정 저장하기', saveSavings, !validAmount)}</>
        : <div className="securities-complete-actions"><Button onClick={() => { setAmount(String(account.monthlyAmount || '')); setSavingsMode(account.monthlyAmount ? 'now' : ''); setSavingsDay(String(account.monthlyDay ?? '')); setView('savings'); }}>자동 적립 설정하기</Button><Button variant="secondary" onClick={() => setView('account')}>아이 계좌 보러 가기</Button>{children.length > 1 && <Button variant="text" onClick={() => { setView('complete'); next(0); }}>다른 아이 계좌 준비하기</Button>}<Button variant="text" onClick={back}>홈으로 돌아가기</Button></div>}
    </>}
  </div>;
}
