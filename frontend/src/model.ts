import type { DesignSnapshot, PlanDesign } from "./plan-types";
import type { PairAnswer } from "./investment-policy";
import type { ChangeRecord, ReplanDraft, SurplusEvent } from "./replan";

export type Screen =
  | "surplus-proposal"
  | "replan-compare"
  | "replan-products"
  | "replan-complete"
  | "splash"
  | "home"
  | "invite"
  | "connect"
  | "household-analysis"
  | "assets"
  | "complete"
  | "goal-details"
  | "start"
  | "child-count"
  | "child"
  | "family"
  | "survey-intro"
  | "survey"
  | "survey-result"
  | "goal"
  | "analysis"
  | "portfolio"
  | "recommend"
  | "products"
  | "approval"
  | "dashboard"
  | "won-service"
  | "capsule";
export type WonService = "account" | "teenteen" | "invest";
export type Profile = "안정형" | "균형형" | "성장형";
export type Category = "예금" | "적금" | "펀드" | "보험";
export type Parent = "A" | "B";
export type Role = "엄마" | "아빠" | "보호자";
export const roles: Role[] = ["엄마", "아빠", "보호자"];
export type Member = { name: string; role: Role | "" };
export type Child = { id: string; name: string; birth: string };
export const MAX_CHILDREN = 5;
export type ChildAsset = {
  id: string;
  owner: Parent;
  name: string;
  amount: number;
  source: "mock" | "manual";
};
export type Portfolio = {
  design?: DesignSnapshot;
  id: string;
  name: string;
  profile?: Profile;
  description: string;
  reason: string;
  amounts: Record<Category, number>;
  productIds: Record<Category, string>;
  months: number;
  result: number;
  monthly: number;
  investment: number;
  premium: number;
};
export type SavedPlan = {
  id: string;
  fingerprint: string;
  savedAt: string;
  child: State["child"];
  goal: State["goal"];
  portfolio: Portfolio;
  /** 어느 자녀의 계획인지 (자녀별 계획) */
  childId?: string;
  approvalStatus: "undecided";
  executionStatus: "not-executed";
};
export type ConfirmedAnalysis = {
  status: "CONFIRMED";
  confirmedAt: string;
  version: number;
  included: Parent[];
  assets: number;
  income: number;
  expenses: number;
  surplus: number;
};
export type Product = {
  id: string;
  category: Category;
  name: string;
  subtitle: string;
  months: number;
  limit: number;
  rate: number;
  condition: string;
  assumption: string;
};
export const products: Product[] = [
  {
    id: "deposit",
    category: "예금",
    name: "WON 아이 첫 예금",
    subtitle: "차곡차곡 지키는 우리 아이의 자금",
    months: 12,
    limit: 1000000,
    rate: 2.5,
    condition: "보호자 명의 · 월 적립금을 모아 예치하는 모의 방식",
    assumption: "연 2.5% 단리 · 세전 · 매월 말 예치 가정",
  },
  {
    id: "saving",
    category: "적금",
    name: "WON 꿈모아 적금",
    subtitle: "작은 약속이 모여, 커다란 내일로",
    months: 36,
    limit: 500000,
    rate: 3.2,
    condition: "만 19세 미만 자녀의 보호자 · 월 50만원 이하",
    assumption: "연 3.2% 단리 · 세전 · 매월 말 납입 가정",
  },
  {
    id: "saving2",
    category: "적금",
    name: "WON 한걸음 적금",
    subtitle: "부담 없이 시작하는 매월의 한 걸음",
    months: 12,
    limit: 300000,
    rate: 2.8,
    condition: "보호자 명의 · 월 30만원 이하",
    assumption: "연 2.8% 단리 · 세전 · 매월 말 납입 가정",
  },
  {
    id: "fund",
    category: "펀드",
    name: "WON 미래나무 펀드",
    subtitle: "긴 호흡으로 함께하는 분산 투자",
    months: 60,
    limit: 1000000,
    rate: 4,
    condition: "보호자 명의 · 투자설명서 확인 필요 · 원금 손실 가능",
    assumption: "연 4% 수익률 일정 가정 · 월말 투자 · 세금·보수 제외. 실제 수익률과 다름",
  },
  {
    id: "insurance",
    category: "보험",
    name: "WON 아이안심 보험",
    subtitle: "목표자금과 별도로 준비하는 작은 안심",
    months: 120,
    limit: 100000,
    rate: 0,
    condition: "자녀 만 0~15세 · 보장성 보험 · 가입 심사 가정",
    assumption: "순수 보장성 · 만기환급금 0원 · 보험료는 목표자산에 포함하지 않음",
  },
];
export type State = {
  surplusEvent?: SurplusEvent;
  replanDraft?: ReplanDraft;
  seenSurplusEvents?: string[];
  resolvedSurplusEvents?: string[];
  changeHistory?: ChangeRecord[];
  planDesign?: PlanDesign;
  /** 홈 '우리WON과 준비하기'에서 연 서비스 안내 */
  wonService?: WonService;
  /** 금융 타임캡슐: 자녀 id별로 남긴 편지 (모의 저장) */
  capsuleNotes?: Record<string, { text: string; savedAt: string }>;
  screen: Screen;
  registrationCompleted: boolean;
  planningPromptSeen: boolean;
  assets: ChildAsset[];
  assetEntry: { name: string; amount: number };
  selectedPortfolioId: string;
  draftPortfolio: Portfolio | null;
  /** 지금 보고 있거나 변경 중인 계획 (자녀별 계획 중 하나) */
  savedPlan: SavedPlan | null;
  /** 자녀별로 저장한 계획 (자녀당 1개) */
  plans: SavedPlan[];
  /** 03 가구 재무 분석 확정 결과. 없으면 자녀 등록·목표·추천·대시보드를 제한해요. */
  confirmedAnalysis: ConfirmedAnalysis | null;
  invitation: {
    status: "none" | "pending" | "accepted" | "declined";
    from: Parent;
    code: string;
  };
  // Planning still uses one child at a time; `child` mirrors the child the plan is for.
  child: { name: string; birth: string; saved: boolean };
  children: Child[];
  childCount: number;
  members: Record<Parent, Member>;
  /** 투자성향 진단 응답 (가족 공통, 한 번 진단) */
  survey: {
    risk: (number | null)[];
    pairs: (PairAnswer | null)[];
    index: number;
    completed: boolean;
    by: Parent | null;
  };
  /** 추천 계산에 쓰는 목표별 조건 */
  planOptions: {
    childId: string;
    essential: boolean;
    periodUndecided: boolean;
    liquidityReady: boolean;
    insuranceConsent: boolean;
  };
  parent: Parent;
  family: Record<
    Parent,
    { connected: boolean; analysis: boolean; share: boolean; shareDetails?: boolean }
  >;
  preferences: Record<Parent, Profile | null>;
  preferenceDrafts: Record<Parent, Profile | null>;
  goalMode: "AI 목표 추천" | "직접 입력";
  goal: { name: string; amount: number; months: number; current: number; allowExtension: boolean };
  profile: Profile;
  monthly: number;
  compareMonths: number;
  scenario: "date" | "budget";
  amounts: Record<Category, number>;
  selected: Record<Category, string>;
  version: number;
  approvals: Record<Parent, { version: number; status: "approved" | "rejected" } | null>;
  savedVersion: number | null;
};
export const initialState: State = {
  screen: "splash",
  registrationCompleted: false,
  planningPromptSeen: false,
  assets: [],
  assetEntry: { name: "", amount: 0 },
  selectedPortfolioId: "base",
  draftPortfolio: null,
  savedPlan: null,
  plans: [],
  confirmedAnalysis: null,
  invitation: { status: "none", from: "A", code: "WON-JIWOO-2026" },
  child: { name: "", birth: "", saved: false },
  children: [],
  childCount: 0,
  members: { A: { name: "", role: "" }, B: { name: "", role: "" } },
  survey: { risk: [null, null, null, null, null], pairs: Array(6).fill(null), index: 0, completed: false, by: null },
  planOptions: {
    childId: "",
    essential: false,
    periodUndecided: false,
    liquidityReady: false,
    insuranceConsent: false,
  },
  parent: "A",
  family: {
    A: { connected: false, analysis: false, share: false },
    B: { connected: false, analysis: false, share: false },
  },
  preferences: { A: null, B: null },
  preferenceDrafts: { A: null, B: null },
  goalMode: "AI 목표 추천",
  goal: {
    name: "교육자금",
    amount: 20000000,
    months: 120,
    // 서비스 이용 전에 모아둔 돈은 반영하지 않기로 했어요 (신규 납입 기준).
    current: 0,
    allowExtension: false,
  },
  profile: "균형형",
  monthly: 120000,
  compareMonths: 120,
  scenario: "date",
  amounts: { 예금: 30000, 적금: 60000, 펀드: 60000, 보험: 0 },
  selected: { 예금: "deposit", 적금: "saving", 펀드: "fund", 보험: "insurance" },
  version: 1,
  approvals: { A: null, B: null },
  savedVersion: null,
};
export const CAPACITY = 120000;
export const categories: Category[] = ["예금", "적금", "펀드", "보험"];
/**
 * 금액 표기 규칙
 * - 기본: 원 단위 정수 + 세 자리마다 쉼표 (49,000원 · 1,234,000원 · -5,000원 · 0원)
 * - 소수점 만 원(16.67만 원)은 쓰지 않아요.
 * - 큰 숫자 칸(홈·분석 요약 등)은 bigMoney / bigMoneyParts로 만원 단위 (75만원 · 1억 2,000만원 · 107만 5,000원)
 */
const comma = (n: number) => Math.round(n).toLocaleString("ko-KR");
export const money = (n: number) => `${n < 0 ? "-" : ""}${comma(Math.abs(n))}원`;
export const won = money;
/** 큰 숫자 칸용: 값과 단위를 나눠서 돌려줘요. 예) 750000 → { value: "75", unit: "만원" } */
export function bigMoneyParts(n: number): { value: string; unit: string } {
  const sign = n < 0 ? "-" : "";
  const abs = Math.abs(n);
  if (abs < 10000) return { value: `${sign}${comma(abs)}`, unit: "원" };
  const whole = Math.round(abs);
  const below = whole % 10000; // 만원 아래 자리는 버리지 않고 "107만 5,000원"처럼 붙여요.
  const man = Math.floor(whole / 10000);
  const eok = Math.floor(man / 10000);
  const rest = man % 10000;
  const head = [eok ? `${eok}억` : "", rest ? `${comma(rest)}만` : ""].filter(Boolean).join(" ");
  if (below) return { value: `${sign}${head} ${comma(below)}`, unit: "원" };
  if (!rest) return { value: `${sign}${head}`, unit: "원" };
  return { value: `${sign}${head.slice(0, -1)}`, unit: "만원" };
}
/** 큰 숫자 한 줄 표기: 750000 → "75만원", 120000000 → "1억 2,000만원", 1075000 → "107만 5,000원" */
export const bigMoney = (n: number) => {
  const { value, unit } = bigMoneyParts(n);
  return `${value}${unit}`;
};
export const duration = (months: number) =>
  `${Math.floor(months / 12) ? `${Math.floor(months / 12)}년` : ""}${months % 12 ? ` ${months % 12}개월` : ""}`.trim();
export const total = (s: State) => Object.values(s.amounts).reduce((a, b) => a + b, 0);
export const contribution = (s: State) => total(s) - s.amounts.보험;
export const neededMonthly = (amount: number, current: number, months: number) =>
  Math.max(0, Math.ceil((amount - current) / Math.max(1, months)));
export const neededMonths = (amount: number, current: number, monthly: number) =>
  Math.max(1, Math.ceil(Math.max(0, amount - current) / Math.max(1, monthly)));
export function productExample(product: Product, monthly: number) {
  const n = product.months;
  if (product.category === "보험") return 0;
  if (product.category === "펀드") {
    const rate = product.rate / 100 / 12;
    return Math.round(monthly * ((Math.pow(1 + rate, n) - 1) / rate));
  }
  return Math.round(monthly * n + (monthly * ((n * (n - 1)) / 2) * product.rate) / 100 / 12);
}
export const STORAGE_KEY = "won-kids-demo-v1";
export const memberLabel = (s: State, p: Parent) => {
  const m = s.members?.[p];
  return m?.name ? `${m.name}${m.role ? `(${m.role})` : ""}` : `부모 ${p}`;
};
export const childNames = (s: State) =>
  s.children.length ? s.children.map((c) => c.name).join("·") : s.child.name;
export const birthOrder = (i: number) =>
  ["첫째", "둘째", "셋째", "넷째", "다섯째"][i] ?? `${i + 1}번째`;
export const otherParent = (p: Parent): Parent => (p === "A" ? "B" : "A");
export const isMember = (s: State, p: Parent) =>
  p === s.invitation.from || s.invitation.status === "accepted";
export const financialReady = (s: State, p: Parent) =>
  isMember(s, p) && s.family[p].connected && s.family[p].analysis && s.family[p].share;
export const parentReady = (s: State, p: Parent) => financialReady(s, p);
export const householdReady = (s: State) =>
  s.invitation.status === "accepted" && parentReady(s, "A") && parentReady(s, "B");
export const planningReady = (s: State) =>
  s.registrationCompleted &&
  s.child.saved &&
  isMember(s, s.parent) &&
  s.family[s.parent].connected &&
  s.family[s.parent].analysis;
export const sharedCapacity = (s: State) =>
  financialReady(s, "A") && financialReady(s, "B") && s.invitation.status === "accepted"
    ? CAPACITY
    : s.family[s.parent].connected && s.family[s.parent].analysis
      ? CAPACITY / 2
      : 0;
export const assetTotal = (s: State) =>
  s.assets
    .filter((a) => a.owner === s.parent || financialReady(s, a.owner))
    .reduce((sum, a) => sum + a.amount, 0);
export function respondToInvitation(s: State, actor: Parent, accept: boolean): Partial<State> {
  if (actor === s.invitation.from || s.invitation.status !== "pending") return {};
  return { invitation: { ...s.invitation, status: accept ? "accepted" : "declined" } };
}
export function ownFinancialUpdate(
  s: State,
  actor: Parent,
  patch: Partial<State["family"]["A"]>,
): Partial<State> {
  if (actor !== s.parent || !isMember(s, actor)) return {};
  const next = { ...s.family[actor], ...patch };
  // Consents are given before connecting, so disconnecting keeps them.
  // Consent can be selected in any order; explicitly revoking sharing clears detail consent.
  if (patch.share === false) next.shareDetails = false;
  return { family: { ...s.family, [actor]: next } };
}
export function loadState(): State {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    if (!raw) return structuredClone(initialState);
    const parsed = JSON.parse(raw);
    if (!parsed.goal || !parsed.family || !parsed.amounts || !parsed.child)
      return structuredClone(initialState);
    const restored: State = {
      ...initialState,
      ...parsed,
      // Preserve previous demo inputs, including plans created before invitations existed.
      invitation: parsed.invitation ?? {
        ...initialState.invitation,
        status: parsed.family.A?.connected && parsed.family.B?.connected ? "accepted" : "none",
      },
      screen: "splash",
      members: { ...initialState.members, ...parsed.members },
      survey: { ...initialState.survey, ...parsed.survey },
      planOptions: { ...initialState.planOptions, ...parsed.planOptions },
      children:
        parsed.children ??
        (parsed.child?.saved
          ? [{ id: "child-1", name: parsed.child.name, birth: parsed.child.birth }]
          : []),
    };
    if (!parsed.childCount) restored.childCount = restored.children.length;
    if (!parsed.savedPlan && parsed.savedVersion && parsed.child.saved) {
      const investment = contribution(restored);
      restored.savedPlan = {
        id: "family-plan",
        fingerprint: "legacy",
        savedAt: new Date().toISOString(),
        child: structuredClone(restored.child),
        goal: structuredClone(restored.goal),
        portfolio: {
          id: "legacy",
          name: "이전에 저장한 계획",
          profile: restored.profile,
          description: "이전 버전에서 모의 저장한 구성이에요.",
          reason: "기존 저장 내용을 그대로 보존했어요.",
          amounts: structuredClone(restored.amounts),
          productIds: structuredClone(restored.selected),
          months: restored.goal.months,
          result: restored.goal.current + investment * restored.goal.months,
          monthly: total(restored),
          investment,
          premium: restored.amounts.보험,
        },
        approvalStatus: "undecided",
        executionStatus: "not-executed",
      };
      restored.registrationCompleted = true;
      restored.planningPromptSeen = true;
      restored.assets = [
        {
          id: "legacy-asset",
          owner: restored.parent,
          name: "이전 모의 준비 자금",
          amount: restored.goal.current,
          source: "manual",
        },
      ];
    }
    // 자녀별 계획 도입 전에 저장한 계획은 첫 자녀의 계획으로 옮겨요.
    if (!parsed.plans) restored.plans = restored.savedPlan ? [restored.savedPlan] : [];
    return restored;
  } catch {
    return structuredClone(initialState);
  }
}
