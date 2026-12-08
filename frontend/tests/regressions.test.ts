import { isDemoEnabled, hasConsecutiveDemoPeriods } from "../src/demo-mode";
import { loadSavedFamilyPlan } from "../src/saved-family-plan";
import { FinanceApiError, previewTotals, type AnalysisDraft, type ReviewGroup } from "../src/be2FinanceApi";
import demoScenario from "../../infra/database/demo/be2-institution-selection/scenario.json";
import { createUuid } from "../src/uuid";
import assert from "node:assert/strict";
import test from "node:test";
import { restoreConsentSelection, saveConsentSelection } from "../src/server-consents";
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

test("preview retains summary-shared amounts when the owner reviews their transactions", () => {
  const group = (groupId: string, category: ReviewGroup["category"], classification: ReviewGroup["classification"],
    totalKrw: number | null): ReviewGroup => ({
    groupId, category, classification, totalKrw, label: groupId, decisionMode: "INCLUDE_OR_EXCLUDE",
    reasonCodes: [], itemCount: 1, transferId: null,
  });
  const draft: AnalysisDraft = {
    analysisId: "analysis", status: "DRAFT", draftVersion: 1, analysisMonths: ["2026-09", "2026-10", "2026-11"],
    warnings: [], preview: { autoIncomeTotalKrw: 15_000_000, autoFixedExpenseTotalKrw: 12_750_000, summaryOnly: true },
    reviewGroups: [
      group("owner-income", "INCOME", "INCLUDED", 7_500_000),
      group("hidden-income", "INCOME", "INCLUDED", null),
      group("hidden-expense", "FIXED_EXPENSE", "INCLUDED", null),
      group("apartment", "FIXED_EXPENSE", "REVIEW_REQUIRED", 750_000),
      group("contract-income", "INCOME", "REVIEW_REQUIRED", 180_000),
    ],
  };
  assert.equal(previewTotals(draft, {}).monthlyAvailableKrw, 750_000);
  assert.equal(previewTotals(draft, { apartment: "INCLUDE", "contract-income": "EXCLUDE" }).monthlyAvailableKrw, 500_000);
  assert.equal(previewTotals(draft, { "hidden-income": "EXCLUDE" }).monthlyAvailableKrw, 750_000);
  assert.equal(previewTotals(draft, { "owner-income": "EXCLUDE" }).monthlyAvgIncomeKrw, 2_500_000);
});

function scenario() {
  const state = createDemoState("existing");
  state.surplusEvent = mockSurplusEvent(state);
  state.replanDraft = createDecreaseDraft(state.savedPlan!, state.surplusEvent);
  return state;
}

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

test("service re-entry restores a confirmed child plan and does not mistake lookup failure for a new family", async () => {
  const child: DashboardChild = { childId: "child", displayName: "시연 아이",
    goal: { goalId: "goal", goalName: "교육", targetAmountKrw: 20000000, targetDate: "2036-12-01", monthlyBudgetKrw: 100000 },
    planId: "confirmed-plan", revision: 1, confirmedMonthlyContributionKrw: 100000, forecast: null };
  const dashboard = { children: [child] } as DashboardSummary;
  const signal = new AbortController().signal;
  let calls = 0;
  assert.equal(await loadSavedFamilyPlan({ dashboard: async (received) => {
    calls++; assert.equal(received, signal); return dashboard;
  } }, signal), dashboard);
  assert.equal(calls, 1);
  for (const children of [[], [{ ...child, planId: null }], [{ ...child, goal: null }]]) {
    assert.equal(await loadSavedFamilyPlan({ dashboard: async () => ({ ...dashboard, children }) }), null);
  }
  assert.equal(await loadSavedFamilyPlan({ dashboard: async () => {
    throw new FinanceApiError("NO_ACCESSIBLE_CONFIRMED", "확정 분석 없음");
  } }), null);
  for (const error of [new FinanceApiError("FORBIDDEN", "권한 없음"),
    new FinanceApiError("UPSTREAM_UNAVAILABLE", "연결 실패"), new Error("offline"),
    new DOMException("Aborted", "AbortError")]) {
    await assert.rejects(loadSavedFamilyPlan({ dashboard: async () => { throw error; } }), (reason) => reason === error);
  }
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

test("returning to connection restores active consent without requiring optional sharing", () => {
  const bank: ServerConnection = { connectionId: "bank", institutionCode: "BANK", institutionName: "시연은행",
    sector: "BANK", status: "CONNECTED", dataTypes: ["TRANSACTIONS"] };
  const collection: ServerConsent = { consentId: "collection", consentType: "MYDATA_CONNECTION",
    status: "ACTIVE", policyVersion: "mydata-2026.12",
    scope: { sources: [{ institutionCode: "BANK", sector: "BANK", dataTypes: ["TRANSACTIONS"] }] } };
  const analysis: ServerConsent = { consentId: "analysis", consentType: "ANALYSIS",
    status: "ACTIVE", policyVersion: "analysis-2026.12", scope: {} };
  const sharing: ServerConsent = { consentId: "share", consentType: "FAMILY_SHARE",
    status: "ACTIVE", policyVersion: "share-2026.12", scope: { recipientGuardianId: "partner", level: "DETAIL" } };
  const result = restoreConsentSelection([collection, analysis], [bank], "partner");
  assert.equal(result.ready, true);
  assert.deepEqual(result.selected, { collection: true, analysis: true, share: false });
  assert.deepEqual(result.sources, [bank]);
  const details = restoreConsentSelection([collection, analysis, sharing], [bank], "partner");
  assert.equal(details.selected.share, true);
  assert.equal(details.level, "DETAIL");
  const changedPartner = restoreConsentSelection([collection, analysis, sharing], [bank], "new-partner");
  assert.equal(changedPartner.selected.share, false);
  assert.equal(changedPartner.level, "SUMMARY");
  for (const status of ["EXPIRED", "REVOKED"] as const) {
    assert.equal(restoreConsentSelection([{ ...collection, status }, analysis], [bank]).ready, false);
    assert.equal(restoreConsentSelection([collection, { ...analysis, status }], [bank]).ready, false);
    assert.equal(restoreConsentSelection([collection, analysis, { ...sharing, status }], [bank], "partner").selected.share, false);
  }
  assert.equal(restoreConsentSelection([collection, analysis], []).ready, false);
  assert.equal(restoreConsentSelection([collection, analysis], [{ ...bank, status: "DISCONNECTED" }]).ready, false);
  assert.equal(restoreConsentSelection([collection, analysis], [{ ...bank, status: "EXPIRED" }]).ready, false);
  assert.equal(restoreConsentSelection([collection, analysis], [{ ...bank, dataTypes: ["UNCONSENTED"] }]).ready, false);
  assert.equal(restoreConsentSelection([{ ...collection, scope: {} }, analysis], [bank]).ready, false);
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

// The HTTP deployment has getRandomValues but no randomUUID. Restore Node's crypto after each case.
function withUuidCrypto(cryptoApi: unknown, run: () => void) {
  const descriptor = Object.getOwnPropertyDescriptor(globalThis, "crypto");
  Object.defineProperty(globalThis, "crypto", { configurable: true, value: cryptoApi });
  try {
    run();
  } finally {
    if (descriptor) Object.defineProperty(globalThis, "crypto", descriptor);
    else Reflect.deleteProperty(globalThis, "crypto");
  }
}

test("UUID generation uses native randomUUID when available", () => {
  const expected = "12345678-1234-4234-9234-123456789abc";
  let calls = 0;
  const cryptoApi = {
    randomUUID() { assert.equal(this, cryptoApi); calls++; return expected; },
    getRandomValues() { assert.fail("native UUID generation must not use the fallback"); },
  };
  withUuidCrypto(cryptoApi, () => assert.equal(createUuid(), expected));
  assert.equal(calls, 1);
});

test("HTTP UUID fallback keeps random bytes and sets the v4 version and RFC variant", () => {
  let calls = 0;
  const cryptoApi = {
    getRandomValues(bytes: Uint8Array) {
      assert.equal(this, cryptoApi);
      assert.equal(bytes.length, 16);
      calls++;
      for (let i = 0; i < bytes.length; i++) bytes[i] = i;
      return bytes;
    },
  };
  withUuidCrypto(cryptoApi, () => assert.equal(createUuid(), "00010203-0405-4607-8809-0a0b0c0d0e0f"));
  assert.equal(calls, 1);
});

test("HTTP UUID fallback draws fresh entropy for every key and masks all variant inputs", () => {
  const fills = [0x00, 0x3f, 0x40, 0x80, 0xff];
  let calls = 0;
  withUuidCrypto({
    getRandomValues(bytes: Uint8Array) { return bytes.fill(fills[calls++]!); },
  }, () => {
    const keys = fills.map(() => createUuid());
    for (const key of keys) assert.match(key, /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/);
    assert.equal(new Set(keys).size, fills.length);
  });
  assert.equal(calls, fills.length);
});

test("UUID generation rejects missing cryptographic APIs", () => {
  for (const cryptoApi of [undefined, {}]) {
    withUuidCrypto(cryptoApi, () => assert.throws(() => createUuid(), /Cryptographic random number generation is unavailable/));
  }
});

test("demo controls default off in production and require literal true; DEV remains enabled", () => {
  for (const value of [undefined, "", "false", "FALSE", "TRUE", "1", " true "]) {
    assert.equal(isDemoEnabled(false, value), false);
    assert.equal(isDemoEnabled(true, value), true);
  }
  assert.equal(isDemoEnabled(false, "true"), true);
  assert.equal(isDemoEnabled(true, "true"), true);
});

test("the seeded baseline and follow-up cover consecutive three-month windows across the year", () => {
  function completedMonths(instant: string) {
    const date = new Date(instant);
    return [-3, -2, -1].map((offset) =>
      new Date(Date.UTC(date.getUTCFullYear(), date.getUTCMonth() + offset, 1)).toISOString().slice(0, 7));
  }
  const baseline = completedMonths(demoScenario.main.mockAnalysisInstant);
  const followUp = completedMonths(demoScenario.agent.mockAnalysisInstant);
  assert.deepEqual(baseline, ["2026-09", "2026-10", "2026-11"]);
  assert.deepEqual(followUp, ["2026-12", "2027-01", "2027-02"]);
  assert.equal(hasConsecutiveDemoPeriods(baseline, followUp), true);
  assert.equal(hasConsecutiveDemoPeriods(["2025-10", "2025-11", "2025-12"], ["2026-01", "2026-02", "2026-03"]), true);
});

test("demo follow-up rejects incomplete, overlapping, duplicated, unordered or non-adjacent months", () => {
  const baseline = ["2026-09", "2026-10", "2026-11"];
  const followUp = ["2026-12", "2027-01", "2027-02"];
  for (const invalid of [[], ["2026-12"], ["2026-12", "2027-01"], baseline,
    ["2026-11", "2026-12", "2027-01"], ["2027-01", "2027-02", "2027-03"],
    ["2026-12", "2026-12", "2027-01"], ["2027-01", "2026-12", "2027-02"],
    ["2026-12", "2027-02", "2027-03"], ["2026-12", "2027-13", "2027-02"],
    ["2026-12", "2027-1", "2027-02"]]) {
    assert.equal(hasConsecutiveDemoPeriods(baseline, invalid), false, JSON.stringify(invalid));
  }
  assert.equal(hasConsecutiveDemoPeriods([], followUp), false);
  assert.equal(hasConsecutiveDemoPeriods(["2026-09", "2026-09", "2026-11"], followUp), false);
  assert.equal(hasConsecutiveDemoPeriods(["2026-09", "2026-10", "invalid"], followUp), false);
});
