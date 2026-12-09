import { useEffect, useMemo, useState } from 'react';
import { Button, Card, Field, Icon, Notice } from './components';
import { financeApi, type DashboardChild, type RegisteredChild, type ServerFamily } from './be2FinanceApi';
import type { FlowProps } from './Registration';
import { appendFinancialCapsule, readFinancialCapsules, snapshotCapsulePlan, validCapsuleDate,
  type CapsulePlanSnapshot, type FinancialCapsule } from './server-capsule';
import { createUuid } from './uuid';
import './financial-capsule.css';

const won = (value: number) => `${value.toLocaleString('ko-KR')}원`;
const dateLabel = (value: string) => validCapsuleDate(value)
  ? new Date(`${value}T12:00:00`).toLocaleDateString('ko-KR', { year: 'numeric', month: 'long', day: 'numeric' }) : '날짜 미지정';
const todayInSeoul = () => new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Seoul', year: 'numeric', month: '2-digit', day: '2-digit' }).format(new Date());

export default function ServerCapsule({ family, selectedChildId, footer, notify, back }: {
  family: ServerFamily; selectedChildId?: string; footer: FlowProps['footer'];
  notify: FlowProps['notify']; back: () => void;
}) {
  const api = useMemo(() => financeApi(family.guardianId, family.familyId), [family.guardianId, family.familyId]);
  const [result, setResult] = useState<{ children: RegisteredChild[]; plans: DashboardChild[]; planIssue: boolean }>();
  const [selected, setSelected] = useState(selectedChildId);
  const [issue, setIssue] = useState('');
  const [version, setVersion] = useState(0);
  useEffect(() => {
    let active = true;
    void Promise.allSettled([api.children(), api.dashboard()]).then(([children, dashboard]) => {
      if (!active) return;
      if (children.status === 'rejected') { setIssue('아이 정보를 불러오지 못했어요. 다시 시도해 주세요.'); return; }
      setIssue(''); setResult({ children: children.value.items, plans: dashboard.status === 'fulfilled' ? dashboard.value.children : [], planIssue: dashboard.status === 'rejected' });
    });
    return () => { active = false; };
  }, [api, version]);
  if (issue) return <><Notice warning>{issue}</Notice><Button onClick={() => setVersion(value => value + 1)}>다시 조회하기</Button></>;
  if (!result) return <p role="status">아이의 자금 계획을 불러오고 있어요.</p>;
  const child = result.children.find(item => item.childId === selected) ?? result.children[0];
  if (!child) return <><h1 className="won-detail-title">먼저 아이를<br />등록해 주세요.</h1>{footer('홈으로 돌아가기', back)}</>;
  const plan = result.plans.find(item => item.childId === child.childId);
  return <div className="financial-capsule-page">
    {result.children.length > 1 && <label className="capsule-child-select">편지를 받을 아이
      <select value={child.childId} onChange={event => setSelected(event.target.value)}>
        {result.children.map(item => <option key={item.childId} value={item.childId}>{item.displayName}</option>)}
      </select></label>}
    <CapsuleEditor key={`${family.guardianId}:${family.familyId}:${child.childId}`} family={family} child={child}
      snapshot={plan ? snapshotCapsulePlan(plan) : null} planIssue={result.planIssue}
      retry={() => setVersion(value => value + 1)} footer={footer} notify={notify} back={back} />
  </div>;
}

function CapsuleEditor({ family, child, snapshot, planIssue, retry, footer, notify, back }: {
  family: ServerFamily; child: RegisteredChild; snapshot: CapsulePlanSnapshot | null; planIssue: boolean;
  retry: () => void; footer: FlowProps['footer']; notify: FlowProps['notify']; back: () => void;
}) {
  const [local, setLocal] = useState(() => {
    try { return { entries: readFinancialCapsules(localStorage, family), issue: '' }; }
    catch { return { entries: [] as FinancialCapsule[], issue: '저장된 캡슐을 읽지 못했어요. 브라우저의 저장 공간 설정을 확인해 주세요.' }; }
  });
  const [mode, setMode] = useState<'write' | 'archive'>('write');
  const [opened, setOpened] = useState<string>();
  const [title, setTitle] = useState('');
  const [text, setText] = useState('');
  const [openDate, setOpenDate] = useState('');
  const [saveIssue, setSaveIssue] = useState('');
  const entries = local.entries.filter(entry => entry.childId === child.childId).slice().reverse();
  const today = todayInSeoul();
  const dateValid = validCapsuleDate(openDate) && openDate >= today;
  const canSave = !!snapshot && !!title.trim() && !!text.trim() && dateValid && !local.issue;
  function save() {
    if (!canSave || !snapshot) return;
    try {
      const entry: FinancialCapsule = { id: createUuid(), childId: child.childId, title: title.trim(), text: text.trim(),
        savedAt: new Date().toISOString(), openDate, snapshot };
      const updated = appendFinancialCapsule(localStorage, family, entry);
      setLocal({ entries: updated, issue: '' }); setSaveIssue(''); setOpened(entry.id); setMode('archive');
      setTitle(''); setText(''); setOpenDate('');
      notify('오늘의 자금 계획과 마음을 캡슐에 담았어요.');
    } catch { setSaveIssue('캡슐을 저장하지 못했어요. 편지는 그대로 있으니 저장 공간 설정을 확인하고 다시 시도해 주세요.'); }
  }
  return <>
    <div className="capsule-topline"><span>돈과 함께, 마음도 차곡차곡</span><button type="button" onClick={() => setMode(mode === 'write' ? 'archive' : 'write')}>
      <Icon name={mode === 'write' ? 'mail' : 'edit'} size={16} />{mode === 'write' ? `보관함 ${entries.length}` : '새 편지 쓰기'}</button></div>
    <div className="capsule-heading"><h1>{child.displayName}에게 남기는<br />{mode === 'write' ? '오늘의 준비와 마음' : '우리의 금융 타임캡슐'}</h1>
      <p>{mode === 'write' ? '아이를 위해 준비하는 돈에, 부모의 마음도 함께 담아요.' : '그때의 자금 계획과 마음을 함께 꺼내 보세요.'}</p></div>
    {(local.issue || saveIssue) && <div role="alert"><Notice warning>{local.issue || saveIssue}</Notice></div>}
    {mode === 'write' ? <>
      {snapshot ? <PlanSnapshot snapshot={snapshot} /> : <Card className="capsule-panel"><h2>함께 담을 자금 계획</h2>
        <p>{planIssue ? '확정 계획을 불러오지 못했어요. 다시 확인해 주세요.' : '아이의 목표와 자금 계획을 먼저 확정하면 함께 담을 수 있어요.'}</p>
        <Button variant="secondary" onClick={planIssue ? retry : back}>{planIssue ? '계획 다시 불러오기' : '홈에서 계획 확인하기'}</Button></Card>}
      <Card className="capsule-panel"><h2><Icon name="heart" size={20} />돈에 담은 마음</h2>
        <Field label="편지 제목" value={title} maxLength={80} placeholder="예: 너의 대학 생활을 응원하며" onChange={event => setTitle(event.target.value)} />
        <div className="capsule-writing-hints"><strong>이런 이야기를 들려주세요</strong><span>이 목표를 준비하는 이유</span><span>아이가 이 돈으로 경험했으면 하는 것</span><span>돈을 대하는 데 도움이 될 한마디</span></div>
        <label className="capsule-field"><span>미래의 아이에게</span>
          <textarea value={text} maxLength={1000} rows={7} placeholder="이 돈이 네가 배우고 싶은 것을 선택하는 데 작은 용기가 되었으면 좋겠어…"
            onChange={event => setText(event.target.value)} /><small>{text.length}/1000</small></label>
      </Card>
      <Card className="capsule-panel"><h2><Icon name="mail" size={20} />언제 함께 읽어볼까요?</h2>
        <Field label="함께 읽어볼 날" type="date" min={today} max="9999-12-31" value={openDate} aria-invalid={!!openDate && !dateValid}
          onChange={event => setOpenDate(event.target.value)} />
        {snapshot && snapshot.targetDate >= today && <Button variant="text" onClick={() => setOpenDate(snapshot.targetDate)}>목표일인 {dateLabel(snapshot.targetDate)}로 정하기</Button>}
        <p className="capsule-fineprint">날짜를 기억해 두고, 보관함에서 직접 꺼내 읽어요.</p>
        {!!openDate && !dateValid && <p role="alert">오늘 이후의 날짜를 선택해 주세요.</p>}
      </Card>
      <p className="capsule-fineprint"><Icon name="lock" size={14} />이 브라우저에 현재 보호자의 기록으로 저장돼요.</p>
      {footer('자금 계획과 편지 담기', save, !canSave)}
    </> : <>
      {!entries.length ? <Card className="capsule-panel capsule-empty"><Icon name="mail" size={40} /><h2>아직 담아둔 캡슐이 없어요</h2><p>오늘의 준비와 마음을 첫 편지로 남겨보세요.</p></Card>
        : entries.map(entry => <article key={entry.id} className={`capsule-envelope ${opened === entry.id ? 'is-open' : ''}`}>
          <button type="button" className="capsule-envelope-cover" aria-expanded={opened === entry.id} aria-controls={`letter-${entry.id}`}
            onClick={() => setOpened(opened === entry.id ? undefined : entry.id)}>
            <span className="capsule-envelope-stamp"><Icon name="mail" size={24} /></span>
            <span className="capsule-envelope-caption">{entry.snapshot?.goalName ?? '이전에 남긴 편지'}</span><strong>{entry.title}</strong>
            {entry.snapshot && <span>당시 매달 {won(entry.snapshot.monthlyContributionKrw)}을 준비하기로 했어요</span>}
            <small>{entry.openDate ? `함께 읽을 날 · ${dateLabel(entry.openDate)}` : '이전 기록을 보관했어요'} · {opened === entry.id ? '접기' : '편지 읽기'}</small>
          </button>
          {opened === entry.id && <div id={`letter-${entry.id}`} className="capsule-letter">
            {entry.snapshot ? <PlanSnapshot snapshot={entry.snapshot} /> : <p className="capsule-fineprint">이전 편지에는 자금 계획이 첨부되어 있지 않아요.</p>}
            <p className="capsule-letter-to">사랑하는 {child.displayName}에게</p><p className="capsule-letter-text">{entry.text}</p>
            <p className="capsule-letter-date">{dateLabel(entry.savedAt.slice(0, 10))}에 남긴 마음</p>
          </div>}
        </article>)}
      {footer('새 캡슐 만들기', () => { setMode('write'); setOpened(undefined); })}
    </>}
  </>;
}

function PlanSnapshot({ snapshot }: { snapshot: CapsulePlanSnapshot }) {
  return <Card className="capsule-panel capsule-plan"><span className="capsule-plan-label">작성 당시 자금 계획</span>
    <h2><Icon name="goal" size={20} />{snapshot.goalName}</h2>
    <div className="capsule-plan-monthly"><span>매달 준비할 금액</span><strong>{won(snapshot.monthlyContributionKrw)}<small>/ 월</small></strong></div>
    <dl><div><dt>목표 금액</dt><dd>{won(snapshot.targetAmountKrw)}</dd></div><div><dt>목표일</dt><dd>{dateLabel(snapshot.targetDate)}</dd></div></dl>
    <p className="capsule-fineprint">계획이 달라져도 이 캡슐에는 작성 당시의 약속이 남아요.</p>
  </Card>;
}
