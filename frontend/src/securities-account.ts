import { investmentTypes } from './investment-policy';
import { createUuid } from './uuid';

export const securitiesTerms = [
  { key: 'account', title: '증권계좌 개설 및 이용', required: true, text: '아이 명의 계좌의 이용 조건과 보호자의 관리 범위를 확인해요.' },
  { key: 'privacy', title: '개인정보 수집·이용', required: true, text: '계좌 준비에 필요한 보호자와 자녀 정보를 확인하고 이용해요.' },
  { key: 'documents', title: '가족관계 확인 및 서류 조회', required: true, text: '가족관계증명서와 기본증명서 등 필요한 서류의 조회 범위를 확인해요.' },
  { key: 'marketing', title: '혜택·소식 받기', required: false, text: '계좌 관련 혜택과 소식 안내에 동의해요. 동의하지 않아도 진행할 수 있어요.' },
] as const;
export type SecuritiesAccount = {
  version: 1; id: string; number: string; alias: string; investmentType: string;
  monthlyAmount: number; monthlyDay?: number | null; createdAt: string; agreedTerms: string[];
};
export const securitiesSavingsDays = [5, 10, 15, 20, 25] as const;
export type SecuritiesSavingsMode = '' | 'now' | 'later';
export function validateSecuritiesSavings(mode: SecuritiesSavingsMode, rawAmount: string, day: string, available: number | null) {
  const invalid = (message: string) => ({ valid: false, message, amount: 0, day: null as number | null });
  if (mode === '') return invalid('자동 적립을 지금 설정할지, 나중에 설정할지 선택해 주세요.');
  if (mode === 'later') return { valid: true, message: '', amount: 0, day: null };
  if (available === null || !Number.isFinite(available)) return invalid('가용금액을 확인한 뒤 설정할 수 있어요.');
  if (available < 1000) return invalid('추가 적립 가능한 금액이 1,000원 미만이에요. 나중에 설정해 주세요.');
  const cleaned = rawAmount.trim().replaceAll(',', '');
  if (!cleaned) return invalid('월 자동 적립 금액을 입력해 주세요.');
  if (!/^\d+$/.test(cleaned) || !Number.isSafeInteger(Number(cleaned))) return invalid('금액은 숫자로 입력해 주세요.');
  const amount = Number(cleaned);
  if (amount < 1000) return invalid('월 1,000원 이상 입력해 주세요.');
  if (amount % 1000 !== 0) return invalid('1,000원 단위로 입력해 주세요.');
  if (amount > available) return invalid('추가 적립 가능한 금액을 넘었어요. 금액을 줄여 주세요.');
  const monthlyDay = Number(day);
  if (!securitiesSavingsDays.some((allowed) => allowed === monthlyDay)) return invalid('매월 자동 적립할 날짜를 선택해 주세요.');
  return { valid: true, message: '', amount, day: monthlyDay };
}
export const securitiesAccountKey = (scope: string, childId: string) => `won:securities-account:v1:${encodeURIComponent(scope)}:${encodeURIComponent(childId)}`;
export function availableForSecurities(monthlyAvailable: number, remaining: number) {
  if (!Number.isFinite(monthlyAvailable) || !Number.isFinite(remaining)) return 0;
  return Math.max(0, Math.floor(Math.min(monthlyAvailable, remaining)));
}
export const recommendedSecuritiesAmount = (available: number) => Number.isFinite(available)
  ? Math.floor(Math.max(0, available) * 0.1 / 1000) * 1000 : 0;
export function validSecuritiesAccount(value: unknown): value is SecuritiesAccount {
  if (!value || typeof value !== 'object') return false;
  const a = value as Partial<SecuritiesAccount>;
  return a.version === 1 && typeof a.id === 'string' && a.id.length > 0
    && typeof a.number === 'string' && /^\d{3}-\d{2}-\d{6}$/.test(a.number)
    && typeof a.alias === 'string' && a.alias.trim().length > 0 && a.alias.length <= 20
    && investmentTypes.some((type) => type.code === a.investmentType)
    && Number.isSafeInteger(a.monthlyAmount) && a.monthlyAmount! >= 0
    && (a.monthlyDay === undefined || (a.monthlyAmount === 0 ? a.monthlyDay === null
      : securitiesSavingsDays.some((day) => day === a.monthlyDay)))
    && typeof a.createdAt === 'string' && Number.isFinite(Date.parse(a.createdAt))
    && Array.isArray(a.agreedTerms) && new Set(a.agreedTerms).size === a.agreedTerms.length
    && a.agreedTerms.every((key) => securitiesTerms.some((term) => term.key === key))
    && securitiesTerms.filter((term) => term.required).every((term) => a.agreedTerms!.includes(term.key));
}
export function readSecuritiesAccount(scope: string, childId: string, storage: Pick<Storage, 'getItem'> = localStorage): SecuritiesAccount | null {
  const raw = storage.getItem(securitiesAccountKey(scope, childId));
  if (!raw) return null;
  const value: unknown = JSON.parse(raw);
  if (!validSecuritiesAccount(value)) throw new Error('Invalid saved securities account');
  return value;
}
export function saveSecuritiesAccount(scope: string, childId: string, value: SecuritiesAccount, storage: Pick<Storage, 'setItem'> = localStorage) {
  if (!validSecuritiesAccount(value)) throw new Error('Invalid securities account');
  storage.setItem(securitiesAccountKey(scope, childId), JSON.stringify(value));
}
/** Browser-only account display identifier; no brokerage account is created. */
export function createSecuritiesAccount(data: Omit<SecuritiesAccount, 'version' | 'id' | 'number' | 'createdAt'>): SecuritiesAccount {
  const id = createUuid();
  const digits = id.replace(/-/g, '').slice(0, 11).split('').map((digit) => parseInt(digit, 16) % 10).join('');
  const account: SecuritiesAccount = { ...data, version: 1, id, number: `${digits.slice(0, 3)}-${digits.slice(3, 5)}-${digits.slice(5)}`, createdAt: new Date().toISOString() };
  if (!validSecuritiesAccount(account)) throw new Error('Invalid account settings');
  return account;
}
export function childAge(birth: string, now = new Date()) {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(birth);
  if (!match) return null;
  const [, year, month, day] = match.map(Number);
  const date = new Date(Date.UTC(year, month - 1, day));
  if (date.getUTCFullYear() !== year || date.getUTCMonth() !== month - 1 || date.getUTCDate() !== day) return null;
  const age = now.getFullYear() - year - (now.getMonth() + 1 < month || (now.getMonth() + 1 === month && now.getDate() < day) ? 1 : 0);
  return age >= 0 && age <= 120 ? age : null;
}
