/** Presentation controls are opt-in in production builds; Vite dev keeps its existing behavior. */
export function isDemoEnabled(dev: boolean, configured?: string): boolean {
  return dev || configured === "true";
}

export const demoEnabled = isDemoEnabled(import.meta.env.DEV, import.meta.env.VITE_DEMO_ENABLED);

/** Require two adjacent, ordered three-month windows, including across a year boundary. */
export function hasConsecutiveDemoPeriods(baseline: readonly string[], followUp: readonly string[]): boolean {
  if (baseline.length !== 3 || followUp.length !== 3) return false;
  const months = [...baseline, ...followUp].map((month) =>
    /^\d{4}-(0[1-9]|1[0-2])$/.test(month) ? Number(month.slice(0, 4)) * 12 + Number(month.slice(5)) - 1 : NaN);
  return months.every((month, index) => Number.isInteger(month) && (index === 0 || month === months[index - 1]! + 1));
}
