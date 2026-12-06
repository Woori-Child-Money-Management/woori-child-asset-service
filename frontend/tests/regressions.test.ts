import assert from "node:assert/strict";
import test from "node:test";
import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import ServerHome from "../src/ServerHome";
import { canStartAnalysis } from "../src/analysis-review";
import { saveConsentSelection } from "../src/server-consents";
import { childrenWithoutActiveGoal } from "../src/server-goals";
import { surveyProfileInput } from "../src/server-survey";
import type { DashboardChild, DashboardSummary } from "../src/be2FinanceApi";
import type { ServerConsent, ServerConnection } from "../src/be2FinanceApi";
import { createDemoState } from "../src/demo";
import { ownFinancialUpdate, type State } from "../src/model";
import { canAnalyzeParent } from "../src/plan-household";
import {
  createDecreaseDraft,
  decreasePreview,
  eligibleDecreases,
  finishReplan,
  hasDecreaseSignal,
  isLegacyIncreaseFixture,
  mockSurplusEvent,
  revisedMonthlyInput,
  type SurplusEvent,
} from "../src/replan";

function scenario() {
  const state = createDemoState("existing");
  state.surplusEvent = mockSurplusEvent(state);
  state.replanDraft = createDecreaseDraft(state.savedPlan!, state.surplusEvent);
  return state;
}

test("가구 분석은 보호자 한 명도 동의 완료 시 시작하고, 미동의 가족과 비모임장은 차단한다", () => {
  assert.equal(canStartAnalysis({ owner: true, guardianCount: 1, readyGuardianCount: 1 }), true);
  assert.equal(canStartAnalysis({ owner: true, guardianCount: 2, readyGuardianCount: 2 }), true);
  assert.equal(canStartAnalysis({ owner: true, guardianCount: 1, readyGuardianCount: 0 }), false);
  assert.equal(canStartAnalysis({ owner: true, guardianCount: 2, readyGuardianCount: 1 }), false);
  assert.equal(canStartAnalysis({ owner: false, guardianCount: 2, readyGuardianCount: 2 }), false);
  assert.equal(canStartAnalysis({ owner: true, guardianCount: 0, readyGuardianCount: 0 }), false);
  assert.equal(canStartAnalysis(undefined), false);
});

test("server survey submission keeps risk caps, actual income score and provisional preferences", () => {
  const survey: State["survey"] = { risk: [0, 4, 4, 4, 4], pairs: Array(6).fill("equal"), index: 10, completed: true, by: "A" };
  assert.deepEqual(surveyProfileInput(survey), { investmentType: "CONSERVATIVE", preferenceType: "BALANCED",
    incomeStabilityScore: 4, preferenceAssessment: "FINAL" });
  const unknown = surveyProfileInput({ ...survey, pairs: Array(6).fill("unknown") });
  assert.equal(unknown?.preferenceType, "BALANCED");
  assert.equal(unknown?.preferenceAssessment, "BALANCED_UNKNOWN");
  assert.equal(surveyProfileInput({ ...survey, risk: [4, 4, 0, 4, 4] })?.incomeStabilityScore, 0);
  assert.equal(surveyProfileInput({ ...survey, completed: false }), null);
  assert.equal(surveyProfileInput({ ...survey, risk: [0, 4, null, 4, 4] }), null);
});

test("first-plan entry excludes children with an active goal and unknown dashboard state", () => {
  const registered = ["active", "empty", "unknown"].map((id) => ({ childId: id, displayName: id, birthDate: "2024-01-01" }));
  const entry = (id: string, hasGoal: boolean): DashboardChild => ({ childId: id, displayName: id,
    goal: hasGoal ? { goalId: "goal", goalName: "Education", targetAmountKrw: 20000000, targetDate: "2036-12-03", monthlyBudgetKrw: 100000 } : null,
    planId: hasGoal ? "plan" : null, revision: hasGoal ? 1 : null, confirmedMonthlyContributionKrw: hasGoal ? 100000 : null, forecast: null });
  const dashboard: DashboardSummary = { financeSummary: { monthlyAvailableKrw: 423333 }, householdMonthlyContributionKrw: 100000,
    remainingKrw: 323333, overBudget: false, activeReviewEvent: null, children: [entry("active", true), entry("empty", false)] };
  assert.deepEqual(childrenWithoutActiveGoal(registered, dashboard).map((child) => child.childId), ["empty"]);
  assert.deepEqual(childrenWithoutActiveGoal([registered[0]!], dashboard), []);
  assert.deepEqual(childrenWithoutActiveGoal([], dashboard), []);
});

test("live consent preserves the same selection and replaces a changed collection scope", async () => {
  const collection: ServerConsent = { consentId: "collection", consentType: "MYDATA_CONNECTION",
    policyVersion: "mydata-2026.12", status: "ACTIVE", scope: { sources: [
      { institutionCode: "BANK_ONLY", sector: "BANK", dataTypes: ["BANK_TRANSACTION"] },
    ] } };
  const writes: string[] = [];
  const api = {
    consents: async () => ({ items: [collection] }),
    registerConsent: async () => { writes.push("register"); return collection; },
    revokeConsent: async () => { writes.push("revoke"); return collection; },
  };
  const extraCard: ServerConnection = { connectionId: "card", institutionCode: "CARD", institutionName: "Card",
    sector: "CARD", status: "AVAILABLE", dataTypes: ["CARD_STATEMENT"] };
  const bank: ServerConnection = { connectionId: "bank", institutionCode: "BANK_ONLY", institutionName: "Bank",
    sector: "BANK", status: "CONNECTED", dataTypes: ["BANK_TRANSACTION"] };
  await saveConsentSelection(api, { collection: true, analysis: false, share: false }, [bank], undefined, "SUMMARY");
  assert.deepEqual(writes, [], "retrying the same selection does not write again");
  await saveConsentSelection(api, { collection: true, analysis: false, share: false }, [extraCard], undefined, "SUMMARY");
  assert.deepEqual(writes, ["register"], "a changed selection replaces the prior scope");
});

test("live collection can be re-enabled after withdrawal and upstream failures are propagated", async () => {
  const source: ServerConnection = { connectionId: "bank", institutionCode: "MOCK_BANK", institutionName: "Bank",
    sector: "BANK", status: "DISCONNECTED", dataTypes: ["BANK_TRANSACTION"] };
  const saved: ServerConsent = { consentId: "new", consentType: "MYDATA_CONNECTION", policyVersion: "mydata-2026.12",
    status: "ACTIVE", scope: {} };
  const registered: unknown[] = [];
  const api = {
    consents: async () => ({ items: [] as ServerConsent[] }),
    registerConsent: async (body: unknown) => { registered.push(body); return saved; },
    revokeConsent: async () => saved,
  };
  await saveConsentSelection(api, { collection: true, analysis: false, share: false }, [source], undefined, "SUMMARY");
  assert.deepEqual(registered, [{ consentType: "MYDATA_CONNECTION", policyVersion: "mydata-2026.12", renew: true,
    scope: { sources: [{ institutionCode: "MOCK_BANK", sector: "BANK", dataTypes: ["BANK_TRANSACTION"] }] } }]);
  await assert.rejects(saveConsentSelection({ ...api, registerConsent: async () => { throw new Error("offline"); } },
    { collection: true, analysis: false, share: false }, [source], undefined, "SUMMARY"), /offline/);
});

test("retry after a partial consent save preserves the saved sources and explicit sharing scope", async () => {
  const bank: ServerConnection = { connectionId: "bank", institutionCode: "BANK", institutionName: "Bank",
    sector: "BANK", status: "AVAILABLE", dataTypes: ["BANK_TRANSACTION"] };
  const card: ServerConnection = { connectionId: "card", institutionCode: "CARD", institutionName: "Card",
    sector: "CARD", status: "AVAILABLE", dataTypes: ["CARD_STATEMENT", "CARD_ITEM"] };
  let saved: ServerConsent[] = [];
  let failAnalysis = true;
  const writes: ServerConsent["consentType"][] = [];
  const api = {
    consents: async () => ({ items: saved }),
    registerConsent: async (body: { consentType: ServerConsent["consentType"]; policyVersion: string; scope: ServerConsent["scope"] }) => {
      if (body.consentType === "ANALYSIS" && failAnalysis) throw new Error("offline");
      const consent: ServerConsent = { ...body, consentId: body.consentType, status: "ACTIVE" };
      writes.push(body.consentType);
      saved = [...saved.filter((item) => item.consentType !== consent.consentType), consent];
      return consent;
    },
    revokeConsent: async () => { throw new Error("unexpected revocation"); },
  };
  const selection = { collection: true, analysis: true, share: true };
  await assert.rejects(saveConsentSelection(api, selection, [bank, card], "partner", "DETAIL"), /offline/);
  failAnalysis = false;
  await saveConsentSelection(api, selection,
    [{ ...card, dataTypes: [...card.dataTypes].reverse() }, bank], "partner", "DETAIL");
  assert.deepEqual(writes, ["MYDATA_CONNECTION", "ANALYSIS", "FAMILY_SHARE"]);
  assert.deepEqual(saved.find((item) => item.consentType === "FAMILY_SHARE")?.scope,
    { recipientGuardianId: "partner", level: "DETAIL" });
  await saveConsentSelection(api, selection, [bank, card], "partner", "SUMMARY");
  assert.deepEqual(writes, ["MYDATA_CONNECTION", "ANALYSIS", "FAMILY_SHARE", "FAMILY_SHARE"]);
  assert.equal(saved.find((item) => item.consentType === "FAMILY_SHARE")?.scope.level, "SUMMARY");
});
const signal = (baseline: number, amounts: number[]): SurplusEvent => ({
  id: "test-event",
  baseline,
  months: amounts.map((amount, index) => ({ label: String(index), amount })),
});

test("consents can be selected in all six orders without granting premature access", () => {
  const orders = [
    ["analysis", "share", "shareDetails"], ["analysis", "shareDetails", "share"],
    ["share", "analysis", "shareDetails"], ["share", "shareDetails", "analysis"],
    ["shareDetails", "analysis", "share"], ["shareDetails", "share", "analysis"],
  ] as const;
  for (const order of orders) {
    let state = createDemoState("existing");
    state.family.A = { connected: false, analysis: false, share: false, shareDetails: false };
    for (const field of order) {
      state = { ...state, ...ownFinancialUpdate(state, "A", { [field]: true }) };
      assert.equal(canAnalyzeParent({ ...state, parent: "B" }, "A"), false);
    }
    assert.deepEqual(state.family.A, { connected: false, analysis: true, share: true, shareDetails: true });
    state = { ...state, ...ownFinancialUpdate(state, "A", { connected: true }) };
    assert.equal(canAnalyzeParent({ ...state, parent: "B" }, "A"), true);
    state = { ...state, ...ownFinancialUpdate(state, "A", { share: false }) };
    assert.equal(state.family.A.shareDetails, false);
    assert.equal(canAnalyzeParent({ ...state, parent: "B" }, "A"), false);
    assert.deepEqual(ownFinancialUpdate(state, "B", { share: true }), {});
  }
});

test("decline threshold includes 50,000 won and valid zero/negative available amounts", () => {
  assert.equal(hasDecreaseSignal(signal(600000, [550000, 540000, 530000])), true);
  assert.equal(hasDecreaseSignal(signal(600000, [550000, 550000, 550000])), true);
  assert.equal(hasDecreaseSignal(signal(600000, [550000, 560000, 530000])), false);
  assert.equal(hasDecreaseSignal(signal(600000, [650000, 660000, 650000])), false);
  assert.equal(hasDecreaseSignal(signal(600000, [550000, 540000])), false);
  assert.equal(hasDecreaseSignal(signal(0, [-50000, -60000, -70000])), true);
  assert.equal(hasDecreaseSignal(signal(-100000, [-150000, -160000, -170000])), true);
  assert.equal(hasDecreaseSignal(signal(NaN, [1, 2, 3])), false);
  assert.equal(hasDecreaseSignal(signal(0, [-50000, NaN, -70000])), false);
  const state = scenario();
  state.surplusEvent = signal(-100000, [-150000, -160000, -170000]);
  const fixture = mockSurplusEvent(state);
  assert.equal(fixture.baseline, -100000);
  assert.equal(fixture.months[2].amount, -400000);
  state.confirmedAnalysis!.surplus = 9999999;
  assert.equal(mockSurplusEvent(state).baseline, -100000, "later analysis does not replace the baseline");
});

test("legacy migration recognizes the old fixture without rewriting arbitrary increases", () => {
  assert.equal(isLegacyIncreaseFixture(signal(600000, [650000, 660000, 650000])), false);
  assert.equal(isLegacyIncreaseFixture(signal(1200000, [1420000, 1450000, 1440000])), true);
});

test("revised child total is used as the R04 input; preview preserves the stored plan", () => {
  const state = scenario();
  const before = structuredClone(state);
  const preview = decreasePreview(state);
  assert.equal(preview.error, "");
  assert.equal(preview.validation, "");
  assert.equal(preview.request!.revisedMonthlyBudgetKrw, state.savedPlan!.portfolio.monthly - 10000);
  assert.equal(preview.request!.childId, state.savedPlan!.childId);
  assert.equal(preview.portfolio!.monthly, preview.request!.revisedMonthlyBudgetKrw);
  assert.equal(preview.beforePortfolio!.monthly, state.savedPlan!.portfolio.monthly);
  assert.ok(preview.beforePortfolio!.result > preview.portfolio!.result);
  assert.equal(preview.portfolio!.premium, preview.beforePortfolio!.premium);
  assert.deepEqual(
    preview.portfolio!.design!.lines.map((line) => [line.productId, line.months]),
    preview.beforePortfolio!.design!.lines.map((line) => [line.productId, line.months]),
  );
  assert.deepEqual(state, before);
  assert.ok(eligibleDecreases(state.savedPlan!).every((item) => item.product.group !== "보험" && item.product.category !== "적금"));
  const legacyDraft = { ...state.replanDraft!, revisedMonthlyBudgetKrw: undefined, extra: "10000" };
  assert.equal(revisedMonthlyInput(legacyDraft, state.savedPlan!), String(preview.portfolio!.monthly));
});

test("invalid totals, unsupported contracts and stale/resolved drafts cannot be saved", () => {
  const state = scenario();
  for (const revisedMonthlyBudgetKrw of ["", "-1", "1.5", "9007199254740992", String(state.savedPlan!.portfolio.monthly)]) {
    assert.ok(decreasePreview({ ...state, replanDraft: { ...state.replanDraft!, revisedMonthlyBudgetKrw } }).error);
  }
  // Zero is valid input, but this fixture has no contract allowing all payments to stop.
  assert.match(decreasePreview({ ...state, replanDraft: { ...state.replanDraft!, revisedMonthlyBudgetKrw: "0" } }).error, /감액안이 없어요/);
  assert.ok(decreasePreview({ ...state, replanDraft: { ...state.replanDraft!, productId: "insurance" } }).error);
  assert.ok(decreasePreview({ ...state, replanDraft: { ...state.replanDraft!, eventId: "other-event" } }).error);
  assert.ok(decreasePreview({ ...state, savedPlan: { ...state.savedPlan!, fingerprint: "new-revision" } }).error);
  assert.ok(decreasePreview({ ...state, resolvedSurplusEvents: [state.surplusEvent!.id] }).error);
});

test("over-capacity needs acknowledgement and applying changes only the selected child", () => {
  const state = scenario();
  state.surplusEvent!.months[2].amount = -10000;
  assert.ok(decreasePreview(state).validation);
  state.replanDraft!.acknowledged = true;
  const preview = decreasePreview(state);
  assert.equal(preview.validation, "");
  const other = { ...structuredClone(state.savedPlan!), childId: "child-2", id: "plan-child-2" };
  const multiple: State = { ...state, plans: [state.savedPlan!, other] };
  const saved = finishReplan(multiple, preview.snapshot!, "decrease");
  assert.deepEqual(saved.plans!.find((plan) => plan.childId === "child-2"), other);
  assert.deepEqual(saved.changeHistory![0].before, state.savedPlan);
  assert.equal(saved.changeHistory![0].kind, "decrease");
  assert.equal(saved.savedPlan!.portfolio.monthly, preview.request!.revisedMonthlyBudgetKrw);
  assert.ok(decreasePreview(saved).error, "resolved event cannot be applied again");
});


// Review choices must preserve exclusions and the server's monthly rounding boundary.
import { includeUnselected, needsReview, previewAnalysis } from "../src/analysis-review";
import type { AnalysisDraft, ReviewGroup } from "../src/be2FinanceApi";
const reviewGroup = (groupId: string, patch: Partial<ReviewGroup> = {}): ReviewGroup => ({
  groupId, label: groupId, category: "FIXED_EXPENSE", classification: "REVIEW_REQUIRED",
  decisionMode: "INCLUDE_OR_EXCLUDE", itemCount: 1, totalKrw: 100000, transferId: null, ...patch,
});
test("전체 반영은 기존 제외와 내부이체·제외 전용 제약을 보존한다", () => {
  const groups = [reviewGroup("new"), reviewGroup("excluded"), reviewGroup("restricted", { decisionMode: "EXCLUDE_ONLY" }),
    reviewGroup("transfer", { classification: "EXCLUDED", decisionMode: "RELEASE_TRANSFER" })];
  const choices = { excluded: "EXCLUDE" as const };
  const result = includeUnselected(groups, choices);
  assert.deepEqual(result, { excluded: "EXCLUDE", new: "INCLUDE" });
  assert.deepEqual(choices, { excluded: "EXCLUDE" });
  assert.equal(needsReview(groups[0], result), false);
  assert.equal(needsReview(groups[2], result), true);
});
test("선택 금액은 소득·지출별 합산 후 월평균 반올림하고 음수 가용액도 유지한다", () => {
  const draft: AnalysisDraft = { analysisId: "draft", status: "DRAFT", draftVersion: 1, analysisMonths: ["2026-01", "2026-02", "2026-03"], warnings: [],
    reviewGroups: [reviewGroup("salary", { category: "INCOME", classification: "INCLUDED", totalKrw: 100001 }),
      reviewGroup("cost", { totalKrw: 100003 }), reviewGroup("skipped", { totalKrw: 999999 })] };
  assert.equal(previewAnalysis(draft, {})?.monthlyAvailableKrw, 33334);
  const result = previewAnalysis(draft, { cost: "INCLUDE", skipped: "EXCLUDE" });
  assert.equal(result?.monthlyAvgIncomeKrw, 33334);
  assert.equal(result?.monthlyAvgFixedExpenseKrw, 33334);
  assert.equal(result?.monthlyAvailableKrw, 0);
  draft.reviewGroups[1].totalKrw = 200003;
  assert.equal(previewAnalysis(draft, { cost: "INCLUDE" })?.monthlyAvailableKrw, -33334);
});
test("금액이 비공개인 포함 거래는 0원으로 꾸미지 않고 예상 계산을 중단한다", () => {
  const draft: AnalysisDraft = { analysisId: "draft", status: "DRAFT", draftVersion: 1, analysisMonths: ["2026-01"], warnings: [],
    reviewGroups: [reviewGroup("private", { totalKrw: null })] };
  assert.equal(previewAnalysis(draft, { private: "INCLUDE" }), null);
  assert.equal(previewAnalysis(draft, { private: "EXCLUDE" })?.monthlyAvailableKrw, 0);
});


import { serverHomeChildren, selectedServerHomeChild } from "../src/server-home";
import { capsuleStorageKey, readCapsuleNotes, saveCapsuleNote } from "../src/server-capsule";
test("통합 홈은 모임장에게만 AI 제안과 후속 분석 제어를 표시한다", () => {
  const summary = {
    financeSummary: { monthlyAvailableKrw: 600000 }, householdMonthlyContributionKrw: 0,
    remainingKrw: 600000, overBudget: true, children: [],
    activeReviewEvent: { eventId: "review-a", status: "DETECTED", direction: "DECREASE", detectedMonth: "2027-02" },
  } as DashboardSummary;
  const render = (isOwner: boolean) => renderToStaticMarkup(createElement(ServerHome, {
    summary, isOwner, pendingChildren: [], profile: null,
    followUpControls: createElement("button", null, "3개월 뒤로 이동"),
    onSelectChild() {}, openChild() {}, openGoal() {}, openAnalysis() {}, openReview() {},
    openService() {}, openCapsule() {}, footer: () => null,
  }));
  const owner = render(true);
  assert.match(owner, /AI 코치 새 제안/);
  assert.match(owner, /3개월 뒤로 이동/);
  assert.match(owner, /최근 3개월, 월 가용금액이 줄었어요/);
  const invited = render(false);
  assert.doesNotMatch(invited, /AI 코치 새 제안|3개월 뒤로 이동|최근 3개월, 월 가용금액이 줄었어요|납입 계획이 가용금액을 넘었어요/);
  assert.match(invited, /우리WON과 준비하기/);
});
test("서버 홈 자녀 선택은 상세 이동 없이 선택한 자녀의 서버 금액을 사용한다", () => {
  const base = { financeSummary: { monthlyAvailableKrw: 600000 }, householdMonthlyContributionKrw: 300000, remainingKrw: 300000, overBudget: false, activeReviewEvent: null };
  const first = { childId: "server-a", displayName: "같은 이름", goal: { goalId: "g-a", goalName: "교육", targetAmountKrw: 20000000, targetDate: "2036-12-05", monthlyBudgetKrw: 200000 }, planId: "p-a", revision: 1, confirmedMonthlyContributionKrw: 200000, forecast: { expectedAmountKrw: 17498354, shortfallKrw: 2501646 } };
  const second = { ...first, childId: "server-b", confirmedMonthlyContributionKrw: 100000, forecast: { expectedAmountKrw: 9000000, shortfallKrw: 11000000 } };
  const list = serverHomeChildren({ ...base, children: [first, second] }, [{ id: "server-a", name: "중복", birth: "2020-01-01" }, { id: "pending", name: "새 자녀", birth: "2021-01-01" }]);
  assert.equal(list.length, 3);
  assert.equal(selectedServerHomeChild(list, "server-b")?.plan?.confirmedMonthlyContributionKrw, 100000);
  assert.equal(selectedServerHomeChild(list, "pending")?.plan, null);
  assert.equal(selectedServerHomeChild(list, "deleted")?.id, "server-a");
  assert.equal(selectedServerHomeChild([]), undefined);
});
test("서버 타임캡슐은 가족·보호자·자녀별로 저장을 분리하고 다시 읽는다", () => {
  const values = new Map<string, string>();
  const storage = { getItem: (key: string) => values.get(key) ?? null, setItem: (key: string, value: string) => { values.set(key, value); } };
  const family = { guardianId: "guardian-a", familyId: "family-a" };
  saveCapsuleNote(storage, family, "child-a", "첫째에게", "2026-12-05T00:00:00Z");
  saveCapsuleNote(storage, family, "child-b", "둘째에게", "2026-12-05T00:00:00Z");
  assert.equal(readCapsuleNotes(storage, family)["child-a"].text, "첫째에게");
  assert.equal(readCapsuleNotes(storage, family)["child-b"].text, "둘째에게");
  assert.deepEqual(readCapsuleNotes(storage, { ...family, guardianId: "guardian-b" }), {});
  assert.deepEqual(readCapsuleNotes(storage, { ...family, familyId: "family-b" }), {});
  assert.notEqual(capsuleStorageKey(family), capsuleStorageKey({ ...family, guardianId: "guardian-b" }));
});
test("저장 실패나 손상된 기록은 타임캡슐 저장 성공으로 처리하지 않는다", () => {
  const family = { guardianId: "a", familyId: "f" };
  assert.throws(() => saveCapsuleNote({ getItem: () => null, setItem: () => { throw new Error("QuotaExceededError"); } }, family, "child", "편지", "date"));
  assert.throws(() => readCapsuleNotes({ getItem: () => "broken-json" }, family));
});


import { duplicateChildName } from "../src/child-names";
test("자녀 이름은 입력 목록과 기존 가족 모두에서 중복을 막고 동일 자녀는 허용한다", () => {
  const child = { id: "one", name: "지우", birth: "2018-01-01" };
  assert.equal(duplicateChildName([child, { ...child, id: "two", name: " 지 우 " }]), "지 우");
  assert.equal(duplicateChildName([{ ...child, id: "new" }], [child]), "지우");
  assert.equal(duplicateChildName([child], [child]), null);
  assert.equal(duplicateChildName([{ ...child, id: "new", name: "지안" }], [child]), null);
});
