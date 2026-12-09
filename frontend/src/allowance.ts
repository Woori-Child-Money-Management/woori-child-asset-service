export type AllowanceShares = { spend: number; save: number; give: number };
export type AllowancePlan = {
  version: 1;
  frequency: "weekly" | "monthly";
  day: number;
  amount: number;
  shares: AllowanceShares;
  promises: string[];
};

export const allowanceBuckets = [
  { key: "spend", label: "쓰기", description: "지금 필요한 것에 써요", icon: "wallet", color: "var(--color-primary)" },
  { key: "save", label: "모으기", description: "갖고 싶은 것을 위해 모아요", icon: "goal", color: "var(--color-primary-mid)" },
  { key: "give", label: "나누기", description: "소중한 마음을 함께 나눠요", icon: "heart", color: "var(--color-primary-soft)" },
] as const;

export const allowancePromises = [
  "필요한 것인지 한 번 더 생각하고 써요.",
  "용돈을 받으면 모을 돈부터 따로 두어요.",
  "일주일에 한 번, 어디에 썼는지 함께 이야기해요.",
];

export function validAllowancePlan(value: unknown): value is AllowancePlan {
  if (!value || typeof value !== "object") return false;
  const p = value as Partial<AllowancePlan>;
  return p.version === 1 && (p.frequency === "weekly" || p.frequency === "monthly")
    && Number.isInteger(p.day) && p.day! >= (p.frequency === "weekly" ? 0 : 1)
    && p.day! <= (p.frequency === "weekly" ? 6 : 28)
    && Number.isInteger(p.amount) && p.amount! >= 1 && p.amount! <= 1_000_000
    && !!p.shares && allowanceBuckets.every(({ key }) => Number.isInteger(p.shares![key])
      && p.shares![key] >= 0 && p.shares![key] <= 100)
    && Object.keys(p.shares).length === 3 && p.shares.spend + p.shares.save + p.shares.give === 100
    && Array.isArray(p.promises) && p.promises.length > 0 && p.promises.length <= 3
    && new Set(p.promises).size === p.promises.length
    && p.promises.every((promise) => allowancePromises.includes(promise));
}

// Keep the other two buckets proportional while preserving a total of exactly 100%.
export function changeAllowanceShare(shares: AllowanceShares, key: keyof AllowanceShares, next: number): AllowanceShares {
  const value = Number.isFinite(next) ? Math.max(0, Math.min(100, Math.round(next))) : shares[key];
  const [first, second] = allowanceBuckets.map((bucket) => bucket.key).filter((other) => other !== key);
  const remaining = 100 - value;
  const previous = shares[first] + shares[second];
  const firstValue = previous ? Math.round(remaining * shares[first] / previous) : Math.round(remaining / 2);
  return { ...shares, [key]: value, [first]: firstValue, [second]: remaining - firstValue };
}

export function allowanceAmounts(amount: number, shares: AllowanceShares): AllowanceShares {
  const parts = allowanceBuckets.map(({ key }) => ({ key, exact: amount * shares[key] / 100 }));
  const amounts = Object.fromEntries(parts.map(({ key, exact }) => [key, Math.floor(exact)])) as AllowanceShares;
  let remainder = amount - amounts.spend - amounts.save - amounts.give;
  parts.sort((a, b) => (b.exact - Math.floor(b.exact)) - (a.exact - Math.floor(a.exact)));
  for (const { key } of parts) {
    if (remainder <= 0) break;
    amounts[key]++;
    remainder--;
  }
  return amounts;
}

export function allowanceStorageKey(scope: string, childId: string) {
  return `won:allowance:v1:${encodeURIComponent(scope)}:${encodeURIComponent(childId)}`;
}

export function loadAllowance(scope: string, childId: string, storage: Pick<Storage, "getItem"> = localStorage): AllowancePlan | null {
  const raw = storage.getItem(allowanceStorageKey(scope, childId));
  if (raw === null) return null;
  const value: unknown = JSON.parse(raw);
  if (!validAllowancePlan(value)) throw new Error("Invalid allowance plan");
  return value;
}

export function saveAllowance(scope: string, childId: string, plan: AllowancePlan, storage: Pick<Storage, "setItem"> = localStorage) {
  if (!validAllowancePlan(plan)) throw new Error("Invalid allowance plan");
  storage.setItem(allowanceStorageKey(scope, childId), JSON.stringify(plan));
}
