import { useState } from "react";
import { HomeNews, HomeTodos } from './Home';
import { AiBanner, BigNumber, Button, Card, Tabs, ForecastNotice, Icon, KeyValueRow, Pill, RatioBar } from './components';
import { investmentTypes } from './investment-policy';
import { wonServices } from './WonServices';
import type { AnalysisDraft, DashboardSummary, InvestmentProfile } from './be2FinanceApi';
import { money, type Child, type WonService } from './model';
import type { FlowProps } from './Registration';
import { selectedServerHomeChild, serverHomeChildren } from './server-home';

export default function ServerHome({ summary, pendingChildren, selectedChildId, onSelectChild, openChild, openGoal,
  openAnalysis, openReview, openService, openCapsule, profile, footer, canStartFollowUp, followUpDraft,
  startingFollowUp, followUpError, waitingForReview, onStartFollowUp, openFollowUp }: {
  canStartFollowUp: boolean; followUpDraft?: AnalysisDraft; startingFollowUp: boolean; followUpError: string;
  waitingForReview: boolean; onStartFollowUp: () => void; openFollowUp: () => void;
  summary: DashboardSummary; pendingChildren: readonly Child[]; selectedChildId?: string;
  onSelectChild: (id: string) => void; openChild: (id: string) => void; openGoal: (id?: string) => void;
  openAnalysis: () => void; openReview: (id: string) => void; openService: (key: WonService) => void;
  openCapsule: (id: string) => void; profile: InvestmentProfile | null; footer: FlowProps['footer'];
}) {
  const [tab, setTab] = useState<"현황" | "알림" | "AI 코치">("현황");
  const children = serverHomeChildren(summary, pendingChildren);
  const selected = selectedServerHomeChild(children, selectedChildId);
  const plan = selected?.plan;
  const goal = plan?.goal;
  const event = summary.activeReviewEvent;
  const nextChild = selected && (!selected.plan?.planId || !selected.plan.goal) ? selected : undefined;
  const confirmedCount = summary.children.filter(child => child.planId).length;
  const expected = plan?.forecast?.expectedAmountKrw;
  const ratio = goal && goal.targetAmountKrw > 0 && expected != null ? expected / goal.targetAmountKrw : null;
  const investmentType = investmentTypes.find(type => type.code === profile?.investmentType);
  const date = goal?.targetDate.split('-');
  const targetDate = date ? `${date[0]}년 ${Number(date[1])}월` : '';
  const todos = [
    ...(!event && summary.overBudget ? [{ key: 'over-budget', icon: 'chart', title: '납입 계획이 가용금액을 넘었어요',
      description: '분석 결과와 월 납입 계획을 다시 확인해 주세요.', onClick: openAnalysis }] : []),
    ...(nextChild ? [{ key: 'next-child', icon: 'goal', title: `${nextChild.name} 목표를 세워요`,
      description: '남은 여유로 월 납입액을 정할 수 있어요.', onClick: () => openGoal(nextChild.id) }] : []),
  ];
  const news = [
    ...(event ? [{ key: event.eventId, icon: 'spark', title: 'AI 코치가 여윳돈 변화를 발견했어요', meta: `${event.detectedMonth} · 서버 감지` }] : []),
    ...summary.children.filter(child => child.planId).map(child => ({ key: child.childId, icon: 'check',
      title: `${child.displayName} 계획을 확정했어요`, meta: '서버에 저장된 시연용 계획' })),
  ].slice(0, 3);
  return <>
    <section className="home-hero server-home-hero">
      <div className="home-hero-top">
        <div className="home-child-tabs" role="tablist" aria-label="자녀 선택">
          {children.map(child => <button key={child.id} type="button" role="tab" aria-selected={selected?.id === child.id}
            className={selected?.id === child.id ? 'active' : ''} onClick={() => onSelectChild(child.id)}>{child.name}</button>)}
        </div>
        {news.length > 0 && <button type="button" className="home-bell" aria-label="최근 소식 보기" onClick={() => {
          document.getElementById('home-news')?.scrollIntoView({ behavior: 'smooth' });
        }}><Icon name="bell" size={20} /></button>}
      </div>
      {goal && plan?.planId ? <div role="tabpanel" aria-label={`${selected?.name}의 준비 계획`}>
        <div className="home-goal">
          <p className="home-goal-eyebrow">{selected?.name}의 빛나는 미래를 위해,</p>
          <h1 className="home-goal-title">{targetDate}까지<br />{money(goal.targetAmountKrw)}을 목표로 준비해요</h1>
        </div>
        <div className="home-progress">
          <BigNumber size="display" value={ratio == null ? '—' : (ratio * 100).toFixed(1)} unit="% 예상 준비율" />
          <p>월 {plan.confirmedMonthlyContributionKrw == null ? '납입액 확인 중' : money(plan.confirmedMonthlyContributionKrw)}<br />{goal.goalName}</p>
        </div>
        {ratio != null && <div className="home-goal-bar" role="img" aria-label={`목표 대비 예상 준비율 ${(ratio * 100).toFixed(1)}%`}>
          <span style={{ width: `${Math.min(100, Math.max(0, ratio * 100))}%` }} />
        </div>}
        <div className="home-goal-ends"><span>현재 계획 기준 전망</span><span>{targetDate} · 목표</span></div>
        {expected != null && <ForecastNotice title={<>이대로면 {targetDate}에 <b>{money(expected)}</b> 예상</>}
          description={expected >= goal.targetAmountKrw ? '목표 달성 전망이에요' : `${money(Math.max(0, goal.targetAmountKrw - expected))} 추가 준비가 필요해요`} />}
        <p className="server-home-estimate-note">실제 잔액·납입 실적이 아닌, 서버에서 계산한 전망이에요.</p>
      </div> : <div className="home-welcome">
        <span className="eyebrow">WON FAMILY · 우리 가족의 자산</span>
        <h1>{selected ? `${selected.name}의 내일,` : '우리 아이의 내일,'}<br />함께 준비해요.</h1>
        <p>{selected ? '아이의 목표와 월 납입 계획을 세워보세요.' : '자녀를 등록하고 목표를 세워보세요.'}</p>
      </div>}
    </section>
    <section className="home-sheet">
      <div className="home-todos" aria-label="AI 코치 새 제안">
        <h2>새 제안 <b>{event ? 1 : 0}</b></h2>
        {event ? <AiBanner
          title={event.direction === 'DECREASE' ? '최근 3개월, 월 가용금액이 줄었어요' : '월 가용금액이 늘었어요'}
          description="가족의 월 납입 계획을 다시 살펴보세요."
          onClick={() => openReview(event.eventId)} />
          : <p className="small muted" role="status">{waitingForReview ? '확정한 재무 분석에서 여윳돈 변화를 확인하고 있어요.' : '새 제안이 없어요.'}</p>}
        {!event && canStartFollowUp && followUpDraft && <Card className="home-card">
          <strong>3개월 뒤 거래를 확인해 주세요</strong>
          <Button variant="secondary" onClick={openFollowUp}>거래 내역 확인하기</Button>
        </Card>}
        {!event && canStartFollowUp && !followUpDraft && !waitingForReview && <>
          <Button variant="secondary" disabled={startingFollowUp} onClick={onStartFollowUp}>
            {startingFollowUp ? '최근 거래를 불러오는 중…' : '3개월 뒤로 이동'}
          </Button>
          {followUpError && <p role="alert">{followUpError}</p>}
        </>}
      </div>
      <HomeTodos todos={todos} />
      <Card className="home-card integrated-family-summary">
        <div className="home-card-head"><span className="home-card-heading">매달 모을 수 있는 돈</span>
          {investmentType && <Pill tone="sky">보호자 성향 · {investmentType.name}</Pill>}
        </div>
        <div className={`home-family-number${summary.overBudget ? ' home-negative' : ''}`}>
          <BigNumber value={(summary.remainingKrw / 10000).toLocaleString('ko-KR', { maximumFractionDigits: 2 })} unit="만 원 남은 여유 / 월" />
        </div>
        <RatioBar label="월 가용금액 중 자녀 계획 비율" parts={[
          { value: summary.householdMonthlyContributionKrw, color: 'var(--color-primary)', label: '자녀 계획' },
          { value: Math.max(0, summary.remainingKrw), color: 'var(--color-gray-bg)', label: '남은 여유' },
        ]} />
        <div className="home-rows">
          <KeyValueRow label="월 가용금액" value={money(summary.financeSummary.monthlyAvailableKrw)} />
          <KeyValueRow label={`자녀 계획 합계 (${confirmedCount}/${children.length}명)`} value={money(summary.householdMonthlyContributionKrw)} />
        </div>
        <Button variant="text" onClick={openAnalysis}>가구 재무 분석 보기</Button>
      </Card>
      <Card className="home-card">
        <div><h2 className="home-card-heading">우리WON과 준비하기</h2><p className="home-card-note">미래를 위한 계획을, 오늘의 준비로</p></div>
        <div className="home-services">{wonServices.map(service => <button type="button" key={service.key} className="home-service" onClick={() => openService(service.key)}>
          <Icon name={service.icon} size={24} />{service.label}
        </button>)}</div>
      </Card>
      {selected?.plan && <button type="button" className="home-capsule" onClick={() => openCapsule(selected.id)}>
        <Icon name="mail" size={26} /><span><strong>돈과 함께, 마음도 차곡차곡</strong><small>{selected.name}에게 남기는 금융 타임캡슐</small></span><Icon name="arrow" size={18} />
      </button>}
      <div id="server-home-tabs" className="home-tabs">
        <Tabs options={["현황", "알림", "AI 코치"]} value={tab} onChange={setTab} />
      </div>
      <Card className="home-card">
        <div className="home-card-head">
          <span className="home-card-title">
            <span className="home-news-icon"><Icon name={tab === "현황" ? "chart" : tab === "알림" ? "bell" : "spark"} size={18} /></span>
            {tab === "현황" ? "적립 현황" : tab === "알림"
              ? plan?.planId ? "계획을 시연용으로 저장했어요." : "아직 확정한 계획이 없어요."
              : "우리 가족의 속도로 준비해요."}
          </span>
        </div>
        <p className="home-card-note">{tab === "현황" ? "시연에서는 실제 상품 가입·납입·투자 내역을 집계하지 않아요."
          : tab === "알림" ? plan?.planId ? "선택한 포트폴리오는 계획 상세에서 다시 볼 수 있어요." : "계획을 확정하면 여기에서 확인할 수 있어요."
          : "가족 상황이 달라지면 월 가용금액과 납입 계획을 다시 살펴보세요."}</p>
        {event && tab !== "현황" && <Button variant="text" onClick={() => openReview(event.eventId)}>가계 변화 확인하기</Button>}
      </Card>
      <HomeNews items={news} />
      <p className="home-card-note server-home-disclaimer">시연용 계획이에요. 실제 상품 가입·납입·거래는 이루어지지 않아요.</p>
    </section>
    {footer(goal && plan?.planId ? '내 계획 한눈에 보기' : selected ? `${selected.name} 목표 설정하기` : '자녀 목표 설정하기',
      () => goal && plan?.planId ? openChild(plan.childId) : openGoal(selected?.id))}
  </>;
}
