import { isDemoEnabled, hasConsecutiveDemoPeriods } from "../src/demo-mode";
import { loadSavedFamilyPlan } from "../src/saved-family-plan";
import { FinanceApiError, previewTotals, type AnalysisDraft, type ReviewGroup } from "../src/be2FinanceApi";
import demoScenario from "../../infra/database/demo/be2-institution-selection/scenario.json";
import { createUuid } from "../src/uuid";
import assert from "node:assert/strict";
import test from "node:test";
import { backendDevCookies, devAuthCookieName, scopeDevSetCookie } from "../src/dev-auth-cookies";
import { previousReviewStage, reviewPreviewOrigin } from "../src/review-navigation";

test('review preview returns to its entry screen, including after editing product amounts', () => {
  const fromChat = reviewPreviewOrigin('surplus-proposal', 'replan-products', 'replan-compare');
  assert.equal(fromChat, 'surplus-proposal');
  assert.equal(previousReviewStage('replan-products', fromChat), 'surplus-proposal');
  assert.equal(previousReviewStage('replan-adjust', fromChat), 'replan-products');
  assert.equal(reviewPreviewOrigin('replan-adjust', 'replan-products', fromChat), fromChat);
  const fromForm = reviewPreviewOrigin('replan-compare', 'replan-products', fromChat);
  assert.equal(fromForm, 'replan-compare');
  assert.equal(previousReviewStage('replan-products', fromForm), 'replan-compare');
  assert.equal(reviewPreviewOrigin('replan-products', 'replan-adjust', fromForm), fromForm);
  assert.equal(previousReviewStage('replan-compare', fromForm), 'surplus-proposal');
});
import { availableForSecurities, childAge, createSecuritiesAccount, readSecuritiesAccount, recommendedSecuritiesAmount,
  saveSecuritiesAccount, securitiesAccountKey, validSecuritiesAccount, validateSecuritiesSavings } from "../src/securities-account";

test('automatic securities savings require explicit timing, valid amount and a scheduled day', () => {
  assert.equal(validateSecuritiesSavings('', '', '', 50000).valid, false);
  assert.equal(validateSecuritiesSavings('now', '', '5', 50000).valid, false);
  assert.equal(validateSecuritiesSavings('now', '0', '5', 50000).valid, false);
  assert.equal(validateSecuritiesSavings('now', '999', '5', 50000).valid, false);
  assert.equal(validateSecuritiesSavings('now', '1500', '5', 50000).valid, false);
  assert.equal(validateSecuritiesSavings('now', '51000', '5', 50000).valid, false);
  assert.equal(validateSecuritiesSavings('now', '-1000', '5', 50000).valid, false);
  assert.equal(validateSecuritiesSavings('now', '1.5', '5', 50000).valid, false);
  assert.equal(validateSecuritiesSavings('now', '10000', '', 50000).valid, false);
  assert.equal(validateSecuritiesSavings('now', '10000', '31', 50000).valid, false);
  assert.equal(validateSecuritiesSavings('now', '10000', '5', null).valid, false);
  assert.equal(validateSecuritiesSavings('now', '1000', '5', 0).valid, false);
  assert.equal(validateSecuritiesSavings('now', '1000', '5', 999).valid, false);
  assert.deepEqual(validateSecuritiesSavings('now', '50,000', '25', 50000), { valid: true, message: '', amount: 50000, day: 25 });
  assert.deepEqual(validateSecuritiesSavings('later', 'invalid previous draft', '', null), { valid: true, message: '', amount: 0, day: null });
  assert.equal(validateSecuritiesSavings('now', '1000', '10', 1000).valid, true);
});

test('securities settings isolate guardian/family/child storage and retain required consent', () => {
  const entries = new Map<string, string>();
  const storage = { getItem: (key: string) => entries.get(key) ?? null, setItem: (key: string, value: string) => { entries.set(key, value); } };
  const account = createSecuritiesAccount({ alias: '아이의 첫 투자', investmentType: 'GROWTH', monthlyAmount: 10000, agreedTerms: ['account', 'privacy', 'documents'] });
  assert.equal(validSecuritiesAccount(account), true);
  saveSecuritiesAccount('mom:family1', 'child1', account, storage);
  assert.deepEqual(readSecuritiesAccount('mom:family1', 'child1', storage), account);
  for (const [scope, child] of [['dad:family1', 'child1'], ['mom:family2', 'child1'], ['mom:family1', 'child2']]) {
    assert.equal(readSecuritiesAccount(scope, child, storage), null);
  }
  for (const invalid of [{ ...account, alias: ' ' }, { ...account, monthlyAmount: -1 }, { ...account, investmentType: 'unknown' },
    { ...account, agreedTerms: ['account', 'privacy'] }, { ...account, agreedTerms: [...account.agreedTerms, 'documents'] }]) {
    assert.equal(validSecuritiesAccount(invalid), false);
    assert.throws(() => saveSecuritiesAccount('mom:family1', 'child1', invalid, storage));
  }
  entries.set(securitiesAccountKey('mom:family1', 'child1'), '{broken');
  assert.throws(() => readSecuritiesAccount('mom:family1', 'child1', storage));
  assert.throws(() => saveSecuritiesAccount('mom:family1', 'child1', account, { setItem: () => { throw new Error('quota'); } }));
});

test('securities savings respect remaining household capacity and birthdays use completed years', () => {
  assert.equal(availableForSecurities(395733, -164267), 0);
  assert.equal(availableForSecurities(500000, 125999), 125999);
  assert.equal(availableForSecurities(-100000, -200000), 0);
  assert.equal(availableForSecurities(NaN, 10000), 0);
  assert.equal(recommendedSecuritiesAmount(125999), 12000);
  assert.equal(recommendedSecuritiesAmount(0), 0);
  assert.equal(recommendedSecuritiesAmount(Infinity), 0);
  assert.equal(childAge('2020-12-10', new Date(2026, 11, 9)), 5);
  assert.equal(childAge('2020-12-09', new Date(2026, 11, 9)), 6);
  assert.equal(childAge('2020-02-31'), null);
});

test("local guardian cookies are isolated by port without changing cookie security attributes", () => {
  const raw = 'child_asset_refresh=legacy; XSRF-TOKEN=legacy; won_5173_child_asset_refresh=mom; won_5173_XSRF-TOKEN=mom-csrf; won_5174_child_asset_refresh=dad; won_5174_XSRF-TOKEN=dad-csrf';
  assert.equal(backendDevCookies(raw, '5173'), 'child_asset_refresh=mom; XSRF-TOKEN=mom-csrf');
  assert.equal(backendDevCookies(raw, '5174'), 'child_asset_refresh=dad; XSRF-TOKEN=dad-csrf');
  assert.equal(backendDevCookies(raw, '5175'), '');
  assert.equal(backendDevCookies(undefined, '5173'), '');
  const attributes = '=token; Path=/api/v1/auth; HttpOnly; SameSite=Lax; Secure; Max-Age=604800';
  assert.equal(scopeDevSetCookie('child_asset_refresh' + attributes, '5173'), 'won_5173_child_asset_refresh' + attributes);
  assert.equal(scopeDevSetCookie('XSRF-TOKEN=; Path=/; Max-Age=0', '5174'), 'won_5174_XSRF-TOKEN=; Path=/; Max-Age=0');
  assert.equal(scopeDevSetCookie('other=keep; Path=/', '5173'), 'other=keep; Path=/');
  assert.equal(devAuthCookieName('XSRF-TOKEN', '5173'), 'won_5173_XSRF-TOKEN');
});
import { investmentBasicsComplete, investmentItems, investmentPrinciplesKey, readInvestmentPrinciples,
  saveInvestmentPrinciples, type InvestmentPrinciples } from "../src/investment-preparation";
import type { DashboardDetail } from "../src/be2FinanceApi";
import { appendFinancialCapsule, capsuleStorageKey, financialCapsuleKey, readFinancialCapsules,
  snapshotCapsulePlan, validCapsuleDate, type FinancialCapsule } from "../src/server-capsule";
import { accountPreparationKey, loadAccountPreparation, saveAccountPreparation, validAccountPreparation,
  type AccountPreparationPlan } from "../src/account-preparation";
import { allowanceAmounts, allowanceStorageKey, changeAllowanceShare, loadAllowance, saveAllowance, validAllowancePlan,
  allowancePromises, type AllowancePlan } from "../src/allowance";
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

test("investment preparation counts only planned funds and requires every quiz answer to be correct", () => {
  const goal = { goalId: "goal", goalName: "Education", targetAmountKrw: 10000000, targetDate: "2036-12-08", monthlyBudgetKrw: 100000 };
  const item = (productId: string, assetClass: DashboardDetail['items'][number]['assetClass'], amount: number) => ({
    productId, assetClass, monthlyAmountKrw: amount, productName: productId, providerName: "provider", allocationPercent: 10, termMonths: 120 });
  const detail: DashboardDetail = { childId: "child", displayName: "Child", goal, planId: "plan", revision: 1,
    confirmedMonthlyContributionKrw: 100000, forecast: null, items: [item("bond", "BOND_FUND", 30000), item("equity", "EQUITY_FUND", 20000),
      item("cash", "CASH", 10000), item("saving", "SAVINGS", 30000), item("insurance", "INSURANCE", 10000), item("zero", "BOND_FUND", 0)] };
  assert.deepEqual(investmentItems(detail).map((item) => item.productId), ["bond", "equity"]);
  assert.equal(investmentItems(detail).reduce((sum, item) => sum + item.monthlyAmountKrw, 0), 50000);
  assert.deepEqual(investmentItems(null), []);
  assert.deepEqual(investmentItems({ ...detail, planId: null }), []);
  assert.deepEqual(investmentItems({ ...detail, goal: null }), []);
  assert.equal(investmentBasicsComplete({}), false);
  assert.equal(investmentBasicsComplete({ principal: true, changes: true, timing: true }), false);
  assert.equal(investmentBasicsComplete({ principal: false, changes: true }), false);
  assert.equal(investmentBasicsComplete({ principal: false, changes: true, timing: true }), true);
});

test("investment principles isolate account and child storage and reject unfinished learning or invalid rules", () => {
  const values = new Map<string, string>();
  const storage = { getItem: (key: string) => values.get(key) ?? null,
    setItem: (key: string, value: string) => { values.set(key, value); } };
  const plan: InvestmentPrinciples = { version: 1, answers: { principal: false, changes: true, timing: true }, rules: ["living", "regular"] };
  saveInvestmentPrinciples("mom:family", "child", plan, storage);
  assert.deepEqual(readInvestmentPrinciples("mom:family", "child", storage), plan);
  for (const [scope, child] of [["dad:family", "child"], ["mom:other", "child"], ["mom:family", "other-child"]]) {
    assert.equal(readInvestmentPrinciples(scope, child, storage), null);
  }
  assert.notEqual(investmentPrinciplesKey("a:b", "c"), investmentPrinciplesKey("a", "b:c"));
  for (const invalid of [{ ...plan, version: 2 }, { ...plan, answers: {} }, { ...plan, answers: { ...plan.answers, principal: true } },
    { ...plan, rules: [] }, { ...plan, rules: ["living", "living"] }, { ...plan, rules: ["unknown"] }]) {
    assert.throws(() => saveInvestmentPrinciples("mom:family", "child", invalid as InvestmentPrinciples, storage));
    assert.deepEqual(readInvestmentPrinciples("mom:family", "child", storage), plan);
  }
  values.set(investmentPrinciplesKey("mom:family", "child"), "broken");
  assert.throws(() => readInvestmentPrinciples("mom:family", "child", storage));
  const denied = { getItem: () => { throw new Error("denied"); }, setItem: () => { throw new Error("full"); } };
  assert.throws(() => readInvestmentPrinciples("mom:family", "child", denied));
  assert.throws(() => saveInvestmentPrinciples("mom:family", "child", plan, denied));
});

test("financial capsules preserve plan snapshots, old letters and account boundaries", () => {
  const values = new Map<string, string>();
  const storage = { getItem: (key: string) => values.get(key) ?? null,
    setItem: (key: string, value: string) => { values.set(key, value); } };
  const family = { guardianId: "mom", familyId: "family" };
  const old = JSON.stringify({ child: { text: "Old letter", savedAt: "2026-12-08T12:00:00Z" } });
  values.set(capsuleStorageKey(family), old);
  const child: DashboardChild = { childId: "child", displayName: "Test child", planId: "plan", revision: 1,
    goal: { goalId: "goal", goalName: "Education", targetAmountKrw: 10000000, targetDate: "2036-12-08", monthlyBudgetKrw: 100000 },
    confirmedMonthlyContributionKrw: 90000, forecast: null };
  const snapshot = snapshotCapsulePlan(child)!;
  const entry: FinancialCapsule = { id: "first", childId: "child", title: "Future choices", text: "Choose what you love.",
    savedAt: "2026-12-08T13:00:00Z", openDate: "2036-12-08", snapshot };
  const saved = appendFinancialCapsule(storage, family, entry);
  assert.equal(saved.length, 2);
  assert.equal(saved[0].snapshot, null);
  assert.equal(saved[0].text, "Old letter");
  assert.equal(values.get(capsuleStorageKey(family)), old);
  child.confirmedMonthlyContributionKrw = 50000;
  child.goal!.targetAmountKrw = 20000000;
  snapshot.monthlyContributionKrw = 1;
  const restored = readFinancialCapsules(storage, family);
  assert.equal(restored[1].snapshot!.monthlyContributionKrw, 90000);
  assert.equal(restored[1].snapshot!.targetAmountKrw, 10000000);
  assert.equal(saved[1].snapshot!.monthlyContributionKrw, 90000);
  appendFinancialCapsule(storage, family, { ...entry, id: "second", childId: "second-child", snapshot: snapshotCapsulePlan(child) });
  assert.equal(readFinancialCapsules(storage, family).length, 3);
  assert.equal(readFinancialCapsules(storage, family).filter((item) => item.id === "legacy:child").length, 1);
  assert.deepEqual(readFinancialCapsules(storage, { ...family, guardianId: "dad" }), []);
  assert.deepEqual(readFinancialCapsules(storage, { ...family, familyId: "other" }), []);
  assert.throws(() => appendFinancialCapsule(storage, family, entry));
  assert.throws(() => appendFinancialCapsule(storage, family, { ...entry, id: "bad", snapshot: null }));
  assert.throws(() => appendFinancialCapsule(storage, family, { ...entry, id: "bad", openDate: "2030-02-30" }));
  assert.throws(() => appendFinancialCapsule(storage, family, { ...entry, id: "bad", text: " " }));
  assert.equal(snapshotCapsulePlan({ ...child, planId: null }), null);
  assert.equal(snapshotCapsulePlan({ ...child, confirmedMonthlyContributionKrw: null }), null);
  assert.equal(validCapsuleDate("2030-02-29"), false);
  assert.equal(validCapsuleDate("2032-02-29"), true);
  values.set(financialCapsuleKey(family), "broken");
  assert.throws(() => readFinancialCapsules(storage, family));
  assert.throws(() => appendFinancialCapsule(storage, family, { ...entry, id: "new" }));
  assert.equal(values.get(financialCapsuleKey(family)), "broken");
  const denied = { getItem: () => { throw new Error("denied"); }, setItem: () => { throw new Error("full"); } };
  assert.throws(() => readFinancialCapsules(denied, family));
  assert.throws(() => appendFinancialCapsule({ ...storage, setItem: denied.setItem }, { ...family, guardianId: "dad" }, entry));
});

test("account preparation preserves unfinished checklists and isolates accounts, families, children and allowance data", () => {
  const values = new Map<string, string>();
  const storage = { getItem: (key: string) => values.get(key) ?? null,
    setItem: (key: string, value: string) => { values.set(key, value); } };
  const plan: AccountPreparationPlan = { version: 1, purpose: "gift", hasAccount: false, checked: ["documents"] };
  saveAccountPreparation("mom:family", "one", plan, storage);
  assert.deepEqual(loadAccountPreparation("mom:family", "one", storage), plan);
  for (const [scope, child] of [["dad:family", "one"], ["mom:other", "one"], ["mom:family", "two"]]) {
    assert.equal(loadAccountPreparation(scope, child, storage), null);
  }
  assert.equal(loadAllowance("mom:family", "one", storage), null);
  assert.notEqual(accountPreparationKey("a:b", "c"), accountPreparationKey("a", "b:c"));
  assert.equal(validAccountPreparation({ ...plan, checked: [] }), true);
  assert.equal(validAccountPreparation({ ...plan, hasAccount: true, checked: ["holder", "purpose", "usage"] }), true);
  for (const invalid of [{ ...plan, version: 2 }, { ...plan, purpose: "unknown" }, { ...plan, hasAccount: null },
    { ...plan, hasAccount: true }, { ...plan, checked: ["documents", "documents"] }, { ...plan, checked: ["unknown"] }]) {
    assert.equal(validAccountPreparation(invalid), false);
    assert.throws(() => saveAccountPreparation("mom:family", "one", invalid as AccountPreparationPlan, storage));
    assert.deepEqual(loadAccountPreparation("mom:family", "one", storage), plan);
  }
  values.set(accountPreparationKey("mom:family", "one"), "not JSON");
  assert.throws(() => loadAccountPreparation("mom:family", "one", storage));
  values.set(accountPreparationKey("mom:family", "one"), JSON.stringify({ ...plan, checked: ["holder"] }));
  assert.throws(() => loadAccountPreparation("mom:family", "one", storage));
  const denied = { getItem: () => { throw new Error("denied"); }, setItem: () => { throw new Error("full"); } };
  assert.throws(() => loadAccountPreparation("mom:family", "one", denied));
  assert.throws(() => saveAccountPreparation("mom:family", "one", plan, denied));
});

test("allowance sliders preserve 100% and rounding preserves every won without funding a zero-share bucket", () => {
  for (const shares of [{ spend: 50, save: 40, give: 10 }, { spend: 100, save: 0, give: 0 }, { spend: 0, save: 0, give: 100 }]) {
    for (const key of ["spend", "save", "give"] as const) {
      for (const value of [0, 1, 33, 50, 99, 100]) {
        const next = changeAllowanceShare(shares, key, value);
        assert.equal(next[key], value);
        assert.equal(next.spend + next.save + next.give, 100);
        for (const amount of [1, 2, 101, 30000, 999999]) {
          const result = allowanceAmounts(amount, next);
          assert.equal(result.spend + result.save + result.give, amount);
          for (const bucket of ["spend", "save", "give"] as const) {
            assert.ok(Number.isInteger(result[bucket]) && result[bucket] >= 0);
            assert.ok(Math.abs(result[bucket] - amount * next[bucket] / 100) < 1);
            if (next[bucket] === 0) assert.equal(result[bucket], 0);
          }
        }
      }
    }
  }
});

test("allowance plans restore per account, family and child and reject invalid or unavailable storage", () => {
  const plan: AllowancePlan = { version: 1, frequency: "weekly", day: 0, amount: 30000,
    shares: { spend: 50, save: 40, give: 10 }, promises: allowancePromises.slice(0, 2) };
  const values = new Map<string, string>();
  const storage = { getItem: (key: string) => values.get(key) ?? null,
    setItem: (key: string, value: string) => { values.set(key, value); } };
  saveAllowance("mom:family", "first", plan, storage);
  assert.deepEqual(loadAllowance("mom:family", "first", storage), plan);
  for (const [scope, child] of [["dad:family", "first"], ["mom:other-family", "first"], ["mom:family", "second"]]) {
    assert.equal(loadAllowance(scope, child, storage), null);
  }
  assert.notEqual(allowanceStorageKey("a:b", "c"), allowanceStorageKey("a", "b:c"));
  for (const invalid of [{ ...plan, amount: 0 }, { ...plan, amount: 1.5 }, { ...plan, amount: 1000001 },
    { ...plan, day: 7 }, { ...plan, frequency: "monthly", day: 29 }, { ...plan, promises: [] },
    { ...plan, promises: ["unknown"] }, { ...plan, promises: [plan.promises[0], plan.promises[0]] },
    { ...plan, shares: { spend: 50, save: 50, give: 1 } }, { ...plan, shares: { spend: 100, save: -1, give: 1 } }]) {
    assert.equal(validAllowancePlan(invalid), false);
    assert.throws(() => saveAllowance("mom:family", "first", invalid as AllowancePlan, storage));
    assert.deepEqual(loadAllowance("mom:family", "first", storage), plan);
  }
  assert.equal(validAllowancePlan({ ...plan, frequency: "monthly", day: 28, amount: 1 }), true);
  values.set(allowanceStorageKey("mom:family", "first"), "broken JSON");
  assert.throws(() => loadAllowance("mom:family", "first", storage));
  const denied = { getItem: () => { throw new Error("denied"); }, setItem: () => { throw new Error("full"); } };
  assert.throws(() => loadAllowance("mom:family", "first", denied));
  assert.throws(() => saveAllowance("mom:family", "first", plan, denied));
});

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
