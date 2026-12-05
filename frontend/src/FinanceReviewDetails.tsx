import { useState } from 'react';
import { Button, Icon } from './components';
import { money } from './model';
import type { ReviewGroup, Transactions } from './be2FinanceApi';
import { includeUnselected, needsReview, reviewReason, selectable, type ReviewChoices } from './analysis-review';

export default function FinanceReviewDetails({ groups, choices, setChoices, transactions, readTransactions, release, busy }: {
  groups: ReviewGroup[]; choices: ReviewChoices; setChoices: (choices: ReviewChoices) => void;
  transactions: Record<string, Transactions>;
  readTransactions: (group: ReviewGroup, more: boolean) => void;
  release: (transfer: string) => void; busy: boolean;
}) {
  const [expanded, setExpanded] = useState<Record<string, boolean>>({});
  const reviewable = groups.filter(group => group.classification === 'REVIEW_REQUIRED');
  const complete = reviewable.filter(group => !needsReview(group, choices)).length;
  return <section className="finance-review-page" aria-label="소득·지출 내역">
    <div className="finance-review-heading">
      <div><h1>우리 가족의<br />소득과 지출</h1><p>항목마다 반영할지 골라 주세요.</p></div>
      <strong role="status">{complete}/{reviewable.length} 완료</strong>
    </div>
    <div className="finance-review-tools"><span>소득·지출 {groups.length}건</span>
      <Button variant="text" disabled={busy || !groups.some(g => g.decisionMode === 'INCLUDE_OR_EXCLUDE' && !choices[g.groupId])}
        onClick={() => setChoices(includeUnselected(groups, choices))}>전체 반영</Button></div>
    <div className="finance-review-list">{groups.map(group => {
      const choice = choices[group.groupId];
      const pending = needsReview(group, choices);
      const included = choice === 'INCLUDE' || (!choice && group.classification === 'INCLUDED');
      const state = pending ? 'pending' : included ? 'included' : 'excluded';
      const open = !!expanded[group.groupId];
      const items = transactions[group.groupId];
      const category = group.category === 'INCOME' ? '소득' : '고정지출';
      return <article className="finance-review-card" key={group.groupId}>
        <button type="button" className="finance-review-toggle" aria-expanded={open}
          aria-controls={`transactions-${group.groupId}`} disabled={busy} onClick={() => {
            setExpanded(current => ({ ...current, [group.groupId]: !open }));
            if (!open && !items) readTransactions(group, false);
          }}>
          <span className="finance-review-icon"><Icon name={group.category === 'INCOME' ? 'chart' : /주거|임대|월세/.test(group.label) ? 'home' : 'wallet'} /></span>
          <span className="finance-review-name"><strong>{group.label}</strong><small>{category} · 거래 {group.itemCount}건 <span aria-hidden="true">{open ? '▴' : '▾'}</span></small></span>
          <strong className="finance-review-amount">{group.totalKrw === null ? '금액 확인 필요' : money(group.totalKrw)}</strong>
        </button>
        {open && <div id={`transactions-${group.groupId}`} className="finance-review-transactions">
          {!items ? <p role="status">거래 내역을 불러오고 있어요.</p> : <>
            <ul>{items.items.map(item => <li key={item.itemId}><span>{item.transactionDate ?? '날짜 미제공'}{item.label && <small>{item.label}</small>}</span><strong>{item.amountKrw === null ? '금액 미제공' : money(item.amountKrw)}</strong></li>)}</ul>
            {!items.items.length && <p>조회할 수 있는 거래가 없어요.</p>}
            {items.nextCursor && <Button variant="text" disabled={busy} onClick={() => readTransactions(group, true)}>거래 더 보기</Button>}
          </>}
          {!items && !busy && <Button variant="text" onClick={() => readTransactions(group, false)}>다시 조회하기</Button>}
        </div>}
        <p className={`finance-review-status is-${state}`}><span aria-hidden="true">●</span>
          {pending ? `확인 필요 · ${reviewReason(group)}` : included ? '반영됨 · 월 가용금액 계산에 포함돼요' : '제외됨 · 계산에서 빠져요'}</p>
        {selectable(group) && <div className="finance-review-switch" role="group" aria-label={`${group.label} 반영 여부`}>
          <button type="button" aria-pressed={choice === 'INCLUDE'} className={choice === 'INCLUDE' ? 'is-selected' : ''}
            disabled={busy || group.decisionMode === 'EXCLUDE_ONLY'} onClick={() => setChoices({ ...choices, [group.groupId]: 'INCLUDE' })}>반영</button>
          <button type="button" aria-pressed={choice === 'EXCLUDE'} className={choice === 'EXCLUDE' ? 'is-selected' : ''}
            disabled={busy} onClick={() => setChoices({ ...choices, [group.groupId]: 'EXCLUDE' })}>제외</button>
        </div>}
        {group.decisionMode === 'EXCLUDE_ONLY' && <p className="finance-review-footnote">이 항목은 제외만 선택할 수 있어요.</p>}
        {group.transferId && group.decisionMode === 'RELEASE_TRANSFER' && <Button variant="text" disabled={busy} onClick={() => release(group.transferId!)}>내부이체 판단 해제</Button>}
      </article>;
    })}</div>
  </section>;
}
