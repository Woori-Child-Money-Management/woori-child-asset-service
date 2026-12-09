import type { DashboardDetail } from './be2FinanceApi';

// Education sources: https://www.investor.gov/introduction-investing/investing-basics/investment-products/mutual-funds-and-exchange-traded-funds-etfs/mutual-funds
// https://www.investor.gov/introduction-investing/investing-basics/glossary/bond-funds-and-income-funds
export const investmentLessons = [
  { key: 'principal', title: '투자한 돈이 줄어들 수도 있어요', icon: 'shield',
    description: '펀드는 투자한 자산의 가치에 따라 손익이 달라져요. 주식형뿐 아니라 채권형 펀드도 원금 손실이 생길 수 있어요.',
    question: '채권형 펀드는 원금이 보장된다.', answer: false,
    explanation: '채권형 펀드도 채권 가격과 신용 상태 등의 영향을 받아 투자금이 줄어들 수 있어요.' },
  { key: 'changes', title: '평가금액은 달라질 수 있어요', icon: 'chart',
    description: '계획에 보이는 예상 금액은 확정된 수령액이 아니에요. 실제 결과는 시장 상황과 상품 조건에 따라 달라져요.',
    question: '계획의 예상 금액과 실제 결과는 다를 수 있다.', answer: true,
    explanation: '예상 금액은 가정을 바탕으로 한 계산이에요. 실제 수익이나 목표 달성을 보장하지 않아요.' },
  { key: 'timing', title: '돈이 필요한 날도 함께 생각해요', icon: 'goal',
    description: '목표일까지 남은 기간과 중간에 돈이 필요할 가능성을 함께 살펴봐요. 상품의 환매 시점·비용은 해당 상품 설명에서 확인해요.',
    question: '투자를 준비할 때 돈이 필요한 시점도 확인한다.', answer: true,
    explanation: '돈을 사용할 시점과 상품의 환매 조건을 알아두면 목표와 계획을 함께 살펴볼 수 있어요.' },
] as const;

export const investmentRules = [
  { key: 'living', text: '생활에 필요한 돈과 목표를 위한 돈을 구분해요.' },
  { key: 'review', text: '가격이 바뀌면 서두르기보다 목표와 위험을 다시 확인해요.' },
  { key: 'regular', text: '목표와 계획을 정기적으로 함께 살펴봐요.' },
  { key: 'understand', text: '이해하기 어려운 상품은 설명을 먼저 확인해요.' },
] as const;

export type InvestmentAnswers = Partial<Record<typeof investmentLessons[number]['key'], boolean>>;
export type InvestmentPrinciples = { version: 1; answers: InvestmentAnswers; rules: string[] };
export function investmentBasicsComplete(answers: InvestmentAnswers) {
  return investmentLessons.every((lesson) => answers[lesson.key] === lesson.answer);
}
export function investmentItems(detail: DashboardDetail | null) {
  if (!detail?.planId || !detail.goal) return [];
  return detail.items.filter((item) => ['BOND_FUND', 'EQUITY_FUND'].includes(item.assetClass) && item.monthlyAmountKrw > 0);
}
export function validInvestmentPrinciples(value: unknown): value is InvestmentPrinciples {
  if (!value || typeof value !== 'object') return false;
  const plan = value as Partial<InvestmentPrinciples>;
  return plan.version === 1 && !!plan.answers && typeof plan.answers === 'object' && !Array.isArray(plan.answers)
    && Object.keys(plan.answers).length === investmentLessons.length && investmentBasicsComplete(plan.answers)
    && Array.isArray(plan.rules) && plan.rules.length > 0 && plan.rules.length <= investmentRules.length
    && new Set(plan.rules).size === plan.rules.length && plan.rules.every((key) => investmentRules.some((rule) => rule.key === key));
}
export const investmentPrinciplesKey = (scope: string, childId: string) => `won:investment-principles:v1:${encodeURIComponent(scope)}:${encodeURIComponent(childId)}`;
export function readInvestmentPrinciples(scope: string, childId: string, storage: Pick<Storage, 'getItem'> = localStorage): InvestmentPrinciples | null {
  const raw = storage.getItem(investmentPrinciplesKey(scope, childId));
  if (raw === null) return null;
  const value: unknown = JSON.parse(raw);
  if (!validInvestmentPrinciples(value)) throw new Error('Invalid investment principles');
  return value;
}
export function saveInvestmentPrinciples(scope: string, childId: string, plan: InvestmentPrinciples, storage: Pick<Storage, 'setItem'> = localStorage) {
  if (!validInvestmentPrinciples(plan)) throw new Error('Invalid investment principles');
  storage.setItem(investmentPrinciplesKey(scope, childId), JSON.stringify(plan));
}
