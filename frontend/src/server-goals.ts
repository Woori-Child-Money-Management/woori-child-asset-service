import type { DashboardSummary, RegisteredChild } from "./be2FinanceApi";

/** Only a child explicitly reported without an active goal can enter first-plan creation. */
export function childrenWithoutActiveGoal(children: RegisteredChild[], dashboard: DashboardSummary): RegisteredChild[] {
  return children.filter((child) => dashboard.children.some((entry) => entry.childId === child.childId && entry.goal === null));
}
