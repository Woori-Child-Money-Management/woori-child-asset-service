import type { AnalysisDraft, AnalysisReadiness, ReviewGroup, Selection } from './be2FinanceApi';

export function canStartAnalysis(readiness: AnalysisReadiness | undefined): boolean {
  return Boolean(readiness?.owner && readiness.guardianCount > 0
    && readiness.readyGuardianCount === readiness.guardianCount);
}

export type ReviewChoices = Record<string, Selection['action']>;
export const selectable = (group: ReviewGroup) =>
  group.decisionMode === 'INCLUDE_OR_EXCLUDE' || group.decisionMode === 'EXCLUDE_ONLY';
export const needsReview = (group: ReviewGroup, choices: ReviewChoices) =>
  group.classification === 'REVIEW_REQUIRED' && !choices[group.groupId];

export function includeUnselected(groups: ReviewGroup[], choices: ReviewChoices): ReviewChoices {
  const next = { ...choices };
  for (const group of groups) {
    if (group.decisionMode === 'INCLUDE_OR_EXCLUDE' && !next[group.groupId]) next[group.groupId] = 'INCLUDE';
  }
  return next;
}

/** Display-only preview. Final confirmation continues to use the server's validation and calculation. */
export function previewAnalysis(draft: AnalysisDraft, choices: ReviewChoices) {
  if (!draft.analysisMonths.length) return null;
  let income = 0n;
  let expenses = 0n;
  for (const group of draft.reviewGroups) {
    const included = choices[group.groupId] === 'INCLUDE'
      || (!choices[group.groupId] && group.classification === 'INCLUDED');
    if (!included) continue;
    if (group.totalKrw === null || !Number.isSafeInteger(group.totalKrw)) return null;
    if (group.category === 'INCOME') income += BigInt(group.totalKrw);
    else expenses += BigInt(group.totalKrw);
  }
  const count = BigInt(draft.analysisMonths.length);
  const average = (total: bigint) => {
    const sign = total < 0n ? -1n : 1n;
    const value = total < 0n ? -total : total;
    return Number(sign * ((value * 2n + count) / (count * 2n)));
  };
  const monthlyAvgIncomeKrw = average(income);
  const monthlyAvgFixedExpenseKrw = average(expenses);
  const monthlyAvailableKrw = monthlyAvgIncomeKrw - monthlyAvgFixedExpenseKrw;
  if (![monthlyAvgIncomeKrw, monthlyAvgFixedExpenseKrw, monthlyAvailableKrw].every(Number.isSafeInteger)) return null;
  return { analysisId: draft.analysisId, analysisMonths: draft.analysisMonths,
    monthlyAvgIncomeKrw, monthlyAvgFixedExpenseKrw, monthlyAvailableKrw, confirmedAt: '' };
}

const reasons: Record<string, string> = {
  PARTIAL_MATCH: '정기 지출 여부를 확인해 주세요',
  UNKNOWN_ORIGIN: '거래 출처를 확인해 주세요',
  GOVERNMENT_SUPPORT: '정부 지원금의 반영 여부를 골라 주세요',
  SAVING_OR_INVESTMENT: '저축·투자 납입인지 확인해 주세요',
  FOREIGN_CURRENCY: '외화 거래의 금액 확인이 필요해요',
  UNCLEAR_CARD_ITEM: '카드 거래 내용을 확인해 주세요',
  DUPLICATE_SUSPECTED: '중복된 거래인지 확인해 주세요',
  UNLINKED_ADJUSTMENT: '원거래를 찾지 못한 정정·취소예요',
  BANK_ADJUSTMENT: '정정·취소된 은행 거래예요',
  CARD_ADJUSTMENT: '정정·취소된 카드 거래예요',
  CARD_PAYMENT_WITHOUT_STATEMENT: '카드 청구서가 없는 결제예요',
  CARD_DUPLICATE_SUSPECTED: '카드 결제 중복이 의심돼요',
  INTERNAL_TRANSFER_SUSPECTED: '내부이체인지 확인해 주세요',
  UNCLEAR_TRANSACTION: '거래 내용을 확인해 주세요',
  INTERNAL_TRANSFER_RELEASED: '내부이체 해제 후 확인이 필요해요',
  UNKNOWN_CURRENCY: '거래 통화를 확인해 주세요',
  NON_KRW: '원화 환산 금액 확인이 필요해요',
  PARTIAL_CANCELLATION: '부분 취소 거래예요',
  INSTALLMENT: '할부 거래예요',
};
export function reviewReason(group: ReviewGroup) {
  return group.reasonCodes?.map(code => reasons[code]).find(Boolean) ?? '거래의 반영 여부를 확인해 주세요';
}
