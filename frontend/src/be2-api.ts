import type { Parent } from "./model";
import { be1Enabled, request } from "./services";

export const be2Enabled = () => be1Enabled() && import.meta.env.VITE_BE2_MODE === "local";

export type Be2Analysis = {
  analysisId: string;
  status: "CONFIRMED";
  analysisMonths: string[];
  monthlyAvgIncomeKrw: number;
  monthlyAvgFixedExpenseKrw: number;
  monthlyAvailableKrw: number;
  confirmedAt: string;
};

export type Be2ReviewGroup = {
  groupId: string;
  label: string;
  totalKrw: number | null;
  itemCount: number;
  classification: "INCLUDED" | "EXCLUDED" | "REVIEW_REQUIRED";
  decisionMode: "INCLUDE_OR_EXCLUDE" | "EXCLUDE_ONLY" | "LOCKED" | "RELEASE_TRANSFER";
};
export type Be2Draft = {
  analysisId: string;
  status: "DRAFT";
  draftVersion: number;
  analysisMonths: string[];
  reviewGroups: Be2ReviewGroup[];
};
export type Be2Decision = "INCLUDE" | "EXCLUDE";

type GoalInput = {
  child: { displayName: string; birthDate: string };
  goal: { goalName: string; targetAmountKrw: number; durationMonths: number; monthlyBudgetKrw: number };
};

export type Be2GoalDraft = {
  compositionRef: string;
  draftVersion: number;
  confirmedAnalysisId: string;
  budget: { remainingKrw: number };
};

const analysisPath = (family: string) => `/families/${encodeURIComponent(family)}/finance-analyses`;
const goalPath = (family: string) => `/families/${encodeURIComponent(family)}/initial-plans`;

export const be2Api = {
  latest: (actor: Parent, family: string, signal: AbortSignal) =>
    request<{ availability: "AVAILABLE" | "NO_ACCESSIBLE_CONFIRMED"; analysis: Be2Analysis | null }>(
      actor, `${analysisPath(family)}/latest-confirmed`, undefined, signal),
  start: (actor: Parent, family: string, key: string) =>
    request<Be2Draft | { availabilityCode: "UNAVAILABLE"; reasonCode: string }>(
      actor, analysisPath(family), {}, undefined, { method: "POST", key }),
  confirm: (actor: Parent, family: string, draft: Be2Draft, decisions: Record<string, Be2Decision>,
    excludeRemaining: boolean, key: string) =>
    request<Be2Analysis>(actor, `${analysisPath(family)}/${encodeURIComponent(draft.analysisId)}/confirm`, {
      expectedDraftVersion: draft.draftVersion,
      decisions: Object.entries(decisions).map(([groupId, action]) => ({ groupId, action })),
      excludeRemainingReviewRequired: excludeRemaining,
    }, undefined, { method: "POST", key }),
  createGoal: (actor: Parent, family: string, input: GoalInput, key: string) =>
    request<Be2GoalDraft>(actor, goalPath(family), input, undefined, { method: "POST", key }),
  editGoal: (actor: Parent, family: string, draft: Be2GoalDraft, input: GoalInput) =>
    request<Be2GoalDraft>(actor, `${goalPath(family)}/${encodeURIComponent(draft.compositionRef)}`, {
      ...input, expectedDraftVersion: draft.draftVersion,
    }, undefined, { method: "PATCH" }),
};
