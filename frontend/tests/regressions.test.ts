import assert from "node:assert/strict";
import test from "node:test";
import { createDemoState } from "../src/demo";
import { be1ConsentState, be1StatePatch } from "../src/be1-state";
import { ownFinancialUpdate, type State } from "../src/model";
import { be1GuardianId, type Be1Snapshot } from "../src/services";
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

test("BE1 refresh uses active consents and only the current sharing recipient", () => {
  const state = { ...createDemoState("existing"), be1FamilyId: "other-family" };
  const snapshot: Be1Snapshot = {
    family: {
      familyId: "server-family",
      myRole: "OWNER",
      pendingInvitation: null,
      members: [
        { guardianId: be1GuardianId("A"), displayName: "보호자 A", role: "OWNER", membershipStatus: "ACTIVE" },
        { guardianId: be1GuardianId("B"), displayName: "보호자 B", role: "INVITED_GUARDIAN", membershipStatus: "ACTIVE" },
      ],
    },
    connections: [{ connectionId: "connection", institutionCode: "MOCK_BANK", institutionName: "모의은행",
      sector: "BANK", dataTypes: ["BANK_TRANSACTIONS"], status: "CONNECTED" }],
    consents: [
      { consentId: "connection", consentType: "MYDATA_CONNECTION", status: "ACTIVE", scope: {} },
      { consentId: "analysis", consentType: "ANALYSIS", status: "REVOKED", scope: {} },
      { consentId: "wrong-share", consentType: "FAMILY_SHARE", status: "ACTIVE",
        scope: { recipientGuardianId: "previous-guardian", level: "DETAIL" } },
    ],
  };
  assert.equal(be1ConsentState("A", snapshot).shareLevel, "NONE");
  const patch = be1StatePatch(state, "A", snapshot);
  assert.equal(patch.be1FamilyId, "server-family");
  assert.equal(patch.invitation?.status, "accepted");
  assert.deepEqual(patch.family?.A, { connected: true, analysis: false, share: false, shareDetails: false });
  assert.equal(patch.family?.B.connected, false);
  assert.deepEqual(be1StatePatch({ ...state, ...patch }, "A", snapshot), {});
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
