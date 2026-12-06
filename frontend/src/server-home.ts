import type { DashboardChild, DashboardSummary } from './be2FinanceApi';
import type { Child } from './model';

export type ServerHomeChild = { id: string; name: string; plan: DashboardChild | null };
export function serverHomeChildren(summary: DashboardSummary, pending: readonly Child[]): ServerHomeChild[] {
  const saved = summary.children.map(plan => ({ id: plan.childId, name: plan.displayName, plan }));
  const ids = new Set(saved.map(child => child.id));
  return [...saved, ...pending.filter(child => !ids.has(child.id)).map(child => ({ id: child.id, name: child.name, plan: null }))];
}
export function selectedServerHomeChild(children: ServerHomeChild[], selectedId?: string) {
  return children.find(child => child.id === selectedId)
    ?? children.find(child => child.plan?.planId && child.plan.goal) ?? children[0];
}
