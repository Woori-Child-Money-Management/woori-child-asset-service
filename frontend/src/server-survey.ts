import { diagnose, investmentTypes, policies } from "./investment-policy";
import { riskQuestions } from "./survey-questions";
import type { State } from "./model";
import type { InvestmentProfile } from "./be2FinanceApi";

export function surveyProfileInput(survey: State["survey"]): Omit<InvestmentProfile, "profileVersion"> | null {
  const result = diagnose(survey);
  const incomeScore = survey.risk[riskQuestions.findIndex((question) => question.key === "I")];
  if (!survey.completed || !result || incomeScore == null) return null;
  return {
    investmentType: investmentTypes[result.type.rank].code,
    preferenceType: policies[result.preference.code].code,
    incomeStabilityScore: incomeScore,
    preferenceAssessment: result.preference.status === "provisional" ? "BALANCED_UNKNOWN" : "FINAL",
  };
}
