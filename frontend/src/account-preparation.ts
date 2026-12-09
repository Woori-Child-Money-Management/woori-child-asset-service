export const accountPurposes = [
  { key: "saving", label: "목표 저축", description: "교육비·독립자금처럼 오래 모을 돈", icon: "goal", rule: "정해둔 날, 목표를 얼마나 준비했는지 함께 살펴봐요." },
  { key: "allowance", label: "용돈 관리", description: "아이가 직접 쓰고 관리할 돈", icon: "wallet", rule: "일주일에 한 번, 어디에 썼는지 함께 이야기해요." },
  { key: "gift", label: "선물 모으기", description: "생일·명절에 받은 소중한 돈", icon: "heart", rule: "선물 받은 날, 아이와 함께 기록해요." },
] as const;

export const accountChecks = {
  new: [
    { key: "method", title: "개설 대상·이용 방법 확인", description: "아이 명의 계좌를 개설할 수 있는 방법을 은행 안내에서 확인해요." },
    { key: "documents", title: "필요한 서류 확인", description: "선택한 은행의 최신 안내에서 준비할 서류와 발급 기준을 확인해요." },
    { key: "application", title: "신청 전 확인사항 살펴보기", description: "신청 가능 시간과 보호자 확인 절차를 은행 안내에서 확인해요." },
  ],
  existing: [
    { key: "holder", title: "아이 명의 계좌인지 확인", description: "이미 있는 계좌의 명의와 사용 목적을 확인해요." },
    { key: "purpose", title: "통장의 쓰임 정리", description: "목표 저축·용돈·선물 중 어떤 돈을 관리할지 아이와 이야기해요." },
    { key: "usage", title: "이용·관리 방법 확인", description: "입출금과 이체 한도, 보호자의 관리 방법을 은행 안내에서 확인해요." },
  ],
} as const;

export type AccountPreparationPlan = {
  version: 1;
  purpose: typeof accountPurposes[number]["key"];
  hasAccount: boolean;
  checked: string[];
};

export function validAccountPreparation(value: unknown): value is AccountPreparationPlan {
  if (!value || typeof value !== "object") return false;
  const plan = value as Partial<AccountPreparationPlan>;
  if (plan.version !== 1 || !accountPurposes.some((item) => item.key === plan.purpose)
    || typeof plan.hasAccount !== "boolean" || !Array.isArray(plan.checked)) return false;
  const keys: string[] = accountChecks[plan.hasAccount ? "existing" : "new"].map((item) => item.key);
  return plan.checked.length <= keys.length && new Set(plan.checked).size === plan.checked.length
    && plan.checked.every((key) => keys.includes(key));
}

export function accountPreparationKey(scope: string, childId: string) {
  return `won:account-preparation:v1:${encodeURIComponent(scope)}:${encodeURIComponent(childId)}`;
}

export function loadAccountPreparation(scope: string, childId: string, storage: Pick<Storage, "getItem"> = localStorage): AccountPreparationPlan | null {
  const raw = storage.getItem(accountPreparationKey(scope, childId));
  if (raw === null) return null;
  const value: unknown = JSON.parse(raw);
  if (!validAccountPreparation(value)) throw new Error("Invalid account preparation");
  return value;
}

export function saveAccountPreparation(scope: string, childId: string, plan: AccountPreparationPlan, storage: Pick<Storage, "setItem"> = localStorage) {
  if (!validAccountPreparation(plan)) throw new Error("Invalid account preparation");
  storage.setItem(accountPreparationKey(scope, childId), JSON.stringify(plan));
}
