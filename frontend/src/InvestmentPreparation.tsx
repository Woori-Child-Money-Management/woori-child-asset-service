import { useEffect, useState } from 'react';
import { Button, Card, Icon, Notice } from './components';
import { financeApi, type DashboardDetail, type ServerFamily } from './be2FinanceApi';
import type { Child } from './model';
import type { FlowProps } from './Registration';
import ChildService from './ChildService';
import { investmentLessons, investmentRules, investmentBasicsComplete, investmentItems, readInvestmentPrinciples,
  saveInvestmentPrinciples, type InvestmentAnswers, type InvestmentPrinciples } from './investment-preparation';
import './investment-preparation.css';

const won = (value: number) => `${value.toLocaleString('ko-KR')}원`;
const stepLabels = ['계획 살펴보기', '기초 알아보기', '우리 가족 원칙'];

export default function InvestmentPreparation({ childOptions, family, parent, footer, go, viewPlan }: {
  childOptions: Child[]; family?: ServerFamily; parent: string;
  footer: FlowProps['footer']; go: FlowProps['go']; viewPlan?: (childId: string) => void;
}) {
  return <ChildService childOptions={childOptions} family={family} parent={parent} footer={footer} go={go}
    emptyTitle={<>아이와 함께할 투자,<br />기초부터 알아봐요</>}
    render={(child, scope) => <InvestmentEditor key={`${scope}:${child.id}`} child={child} scope={scope}
      family={family} footer={footer} back={() => go('home')} viewPlan={viewPlan ? () => viewPlan(child.id) : undefined} />} />;
}

function InvestmentEditor({ child, scope, family, footer, back, viewPlan }: {
  child: Child; scope: string; family?: ServerFamily; footer: FlowProps['footer']; back: () => void; viewPlan?: () => void;
}) {
  const [initial] = useState(() => {
    try { return { plan: readInvestmentPrinciples(scope, child.id), error: '' }; }
    catch { return { plan: null, error: '저장된 투자 원칙을 읽지 못했어요. 기초 내용을 확인한 뒤 다시 저장해 주세요.' }; }
  });
  const [saved, setSaved] = useState(initial.plan);
  const [stage, setStage] = useState(initial.plan ? 3 : 0);
  const [answers, setAnswers] = useState<InvestmentAnswers>(initial.plan?.answers ?? {});
  const [rules, setRules] = useState<string[]>(initial.plan?.rules ?? []);
  const [issue, setIssue] = useState(initial.error);
  const [lookup, setLookup] = useState<{ detail: DashboardDetail | null; error: boolean }>();
  const [attempt, setAttempt] = useState(0);
  const guardianId = family?.guardianId, familyId = family?.familyId;
  useEffect(() => {
    if (!guardianId || !familyId) return;
    const controller = new AbortController();
    void financeApi(guardianId, familyId).dashboardChild(child.id, controller.signal).then((detail) => {
      if (!controller.signal.aborted) setLookup({ detail, error: false });
    }).catch(() => { if (!controller.signal.aborted) setLookup({ detail: null, error: true }); });
    return () => controller.abort();
  }, [guardianId, familyId, child.id, attempt]);
  const detail = lookup?.detail ?? null;
  const items = investmentItems(detail);
  const monthly = items.reduce((total, item) => total + item.monthlyAmountKrw, 0);
  const complete = investmentBasicsComplete(answers);
  const correctCount = investmentLessons.filter((lesson) => answers[lesson.key] === lesson.answer).length;
  function save() {
    if (!complete || rules.length === 0) return;
    const plan: InvestmentPrinciples = { version: 1, answers, rules };
    try { saveInvestmentPrinciples(scope, child.id, plan); setSaved(plan); setIssue(''); setStage(3); }
    catch { setIssue('투자 원칙을 저장하지 못했어요. 선택한 내용은 유지되니 브라우저의 저장 공간 설정을 확인해 주세요.'); }
  }
  return <>
    <ol className="allowance-progress" aria-label="투자 준비 단계">
      {stepLabels.map((label, index) => <li key={label} className={Math.min(stage, 2) >= index ? 'is-done' : ''}
        aria-current={Math.min(stage, 2) === index ? 'step' : undefined}><span>{index + 1}</span>{label}</li>)}
    </ol>
    <div className="allowance-heading"><p className="allowance-eyebrow">이해하고 시작하는, 아이의 내일</p>
      <h1>{stage === 0 ? <>{child.name}의 투자,<br />어떤 준비가 필요할까요?</>
        : stage === 1 ? <>투자 전에 알아둘<br />세 가지를 살펴봐요</>
        : stage === 2 ? <>아이를 위한 투자,<br />우리 가족의 원칙을 정해요</>
        : <>{child.name}의<br />투자 원칙이 생겼어요</>}</h1>
      <p>{stage === 0 ? '확정 계획을 살펴보고, 투자 기초부터 차근차근 알아봐요.'
        : stage === 1 ? '짧은 설명을 읽고 OX 질문에 답해 보세요.'
        : stage === 2 ? '함께 지킬 수 있는 원칙을 하나 이상 골라요.' : '계획을 살펴볼 때 우리 가족의 약속도 떠올려 보세요.'}</p>
    </div>
    {issue && <div role="alert"><Notice warning>{issue}</Notice></div>}
    {stage === 0 && <>
      {family && !lookup ? <p role="status">확정한 투자 계획을 불러오고 있어요.</p>
        : lookup?.error ? <Card className="allowance-card"><Notice warning>현재 계획을 조회하지 못했어요. 기초 학습은 계속할 수 있어요.</Notice>
          <Button variant="secondary" onClick={() => { setLookup(undefined); setAttempt((value) => value + 1); }}>계획 다시 조회하기</Button></Card>
        : !items.length ? <Card className="allowance-card invest-empty-plan"><Icon name="book" size={32} />
          <h2>{detail?.planId ? '현재 계획에는 투자 상품이 없어요' : '투자 기초부터 편하게 알아봐요'}</h2>
          <p className="allowance-hint">투자 상품을 추가하지 않아도 괜찮아요. 먼저 특징과 위험을 이해하는 것부터 시작해요.</p></Card>
        : <>
          <Card className="allowance-card invest-plan-summary"><span className="invest-label">확정한 자금 계획 속 투자 상품</span>
            <h2>{detail?.goal?.goalName}</h2><div className="invest-monthly"><span>매달 투자할 계획 금액</span><strong>{won(monthly)}<small>/ 월</small></strong></div>
            <p className="allowance-hint">목표일 · {detail?.goal?.targetDate}</p></Card>
          {items.map((item) => <Card className="allowance-card invest-product" key={item.productId}>
            <span className="invest-label">{item.assetClass === 'BOND_FUND' ? '채권형 펀드' : '주식형 펀드'}</span>
            <h2>{item.productName}</h2><p className="invest-product-provider">{item.providerName}</p>
            <div className="invest-product-amount"><span>월 납입 계획</span><strong>{won(item.monthlyAmountKrw)}</strong></div>
            <p className="allowance-hint">{item.assetClass === 'BOND_FUND'
              ? '채권 등에 투자하는 상품군이에요. 채권 가격과 신용 상태 등에 따라 손익이 달라질 수 있어요.'
              : '주식 등에 투자하는 상품군이에요. 투자한 기업의 성과와 시장 상황 등에 따라 손익이 달라질 수 있어요.'}</p>
            <small className="allowance-hint">개별 상품의 투자 대상·위험·비용은 상품 설명에서 확인해 주세요.</small>
          </Card>)}
        </>}
      {saved && <Button variant="text" onClick={() => setStage(3)}>저장된 투자 원칙 보기</Button>}
      {footer('투자 기초 알아보기', () => setStage(1))}
    </>}
    {stage === 1 && <>
      <div className="invest-learning-progress"><span>이해한 내용</span><strong>{correctCount} / 3</strong></div>
      {investmentLessons.map((lesson, index) => {
        const answered = typeof answers[lesson.key] === 'boolean';
        const correct = answers[lesson.key] === lesson.answer;
        return <details className="invest-lesson" key={lesson.key} open={index === 0 ? true : undefined}>
          <summary><span className="invest-lesson-number">{index + 1}</span><strong>{lesson.title}</strong><Icon name="chevron" size={16} /></summary>
          <div className="invest-lesson-body"><p>{lesson.description}</p><p className="invest-question">{lesson.question}</p>
            <div className="invest-quiz" role="group" aria-label={lesson.question}>
              {[true, false].map((answer) => <button type="button" key={String(answer)} aria-pressed={answers[lesson.key] === answer}
                aria-label={`${answer ? 'O' : 'X'}: ${lesson.question}`} onClick={() => setAnswers((current) => ({ ...current, [lesson.key]: answer }))}>
                <strong>{answer ? 'O' : 'X'}</strong><span>{answer ? '맞아요' : '아니에요'}</span></button>)}
            </div>
            {answered && <div className={`invest-feedback ${correct ? 'is-correct' : ''}`} role="status"><strong>{correct ? '잘 이해했어요!' : '한 번 더 살펴볼까요?'}</strong>
              <p>{lesson.explanation}</p>{!correct && <small>설명을 읽고 다시 선택해 주세요.</small>}</div>}
          </div>
        </details>;
      })}
      <details className="invest-sources"><summary>기초 내용 참고 자료</summary><a href="https://www.investor.gov/introduction-investing/investing-basics/investment-products/mutual-funds-and-exchange-traded-funds-etfs/mutual-funds" target="_blank" rel="noreferrer">Investor.gov · 펀드의 특징과 위험</a></details>
      <Button variant="text" onClick={() => setStage(0)}>현재 계획 다시 살펴보기</Button>
      {footer('우리 가족 원칙 정하기', () => setStage(2), !complete)}
    </>}
    {stage === 2 && <>
      <Card className="allowance-card"><h2><Icon name="heart" size={20} />함께 지킬 투자 원칙</h2>
        <div className="invest-rule-options">{investmentRules.map((rule) => <label key={rule.key}>
          <input type="checkbox" checked={rules.includes(rule.key)} onChange={() => setRules((current) => current.includes(rule.key)
            ? current.filter((key) => key !== rule.key) : [...current, rule.key])} /><span>{rule.text}</span></label>)}</div>
      </Card>
      <div className="allowance-tip"><Icon name="book" size={20} /><p>모든 원칙을 고를 필요는 없어요.<br />우리 가족이 지킬 수 있는 약속부터 시작해요.</p></div>
      <Button variant="text" onClick={() => setStage(1)}>투자 기초 다시 보기</Button>
      {saved && <Button variant="text" onClick={() => { setAnswers(saved.answers); setRules(saved.rules); setIssue(''); setStage(3); }}>수정 취소하고 저장된 원칙 보기</Button>}
      {footer('투자 원칙 저장하기', save, !complete || rules.length === 0)}
    </>}
    {stage === 3 && saved && <>
      <Card className="allowance-card invest-principles"><span className="invest-principles-icon"><Icon name="shield" size={30} /></span>
        <p className="allowance-eyebrow">우리 가족의 투자 원칙</p><h2>{child.name}의 내일을 위한 약속</h2>
        <ul>{investmentRules.filter((rule) => saved.rules.includes(rule.key)).map((rule) => <li key={rule.key}><Icon name="check" size={18} /><span>{rule.text}</span></li>)}</ul>
        <p className="invest-completion"><Icon name="book" size={16} />투자 기초 세 가지를 함께 확인했어요.</p>
      </Card>
      <p className="allowance-storage-note"><Icon name="lock" size={14} />원칙은 이 계정으로 사용하는 현재 브라우저에 저장돼요.</p>
      <Button variant="text" onClick={() => setStage(2)}><Icon name="edit" size={16} />투자 원칙 수정하기</Button>
      <Button variant="text" onClick={() => setStage(0)}>투자 계획과 기초 다시 보기</Button>
      {footer(detail?.planId && viewPlan ? '우리 아이 계획 다시 보기' : '홈으로 돌아가기', detail?.planId && viewPlan ? viewPlan : back)}
    </>}
  </>;
}
