import { FinanceApiError, type DashboardSummary } from "./be2FinanceApi";

export async function loadSavedFamilyPlan(
  api: { dashboard: (signal?: AbortSignal) => Promise<DashboardSummary> },
  signal?: AbortSignal,
): Promise<DashboardSummary | null> {
  try {
    const dashboard = await api.dashboard(signal);
    return dashboard.children.some((child) => child.goal && child.planId) ? dashboard : null;
  } catch (error) {
    if (error instanceof FinanceApiError && error.code === "NO_ACCESSIBLE_CONFIRMED") return null;
    throw error;
  }
}
