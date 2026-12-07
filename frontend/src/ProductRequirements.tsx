import type { ServerProductDetail } from "./be2FinanceApi";
import { money } from "./model";

type Requirement = [key: string, label: string, format?: (value: number) => string];

const rate = new Intl.NumberFormat("ko-KR", { style: "percent", maximumFractionDigits: 3 });
const percent = (value: number) => rate.format(value);
const months = (value: number) => `${value}개월`;

const productTerms: Requirement[] = [
  ["description", "상품 설명"], ["baseRate", "기본 금리", percent],
];

const optionTerms: Requirement[] = [
  ["termMonths", "계약 기간", months], ["paymentTermMonths", "납입 기간", months],
  ["minMonthlyKrw", "월 최소 납입액", money], ["maxMonthlyKrw", "월 최대 납입액", money],
  ["baseAnnualRate", "기본 연 금리", percent],
];

function requirementValue(value: unknown, status?: string, format: (value: number) => string = String): string | null {
  if (status === "NA") return null;
  if (status === "UNKNOWN") return "미확인";
  if (status === "UNLIMITED") return "한도 없음";
  if (typeof value === "number") return format(value);
  if (typeof value === "string") return value || null;
  if (typeof value === "object" && value !== null && "raw" in value) return requirementValue(value.raw);
  return null;
}

export function ProductRequirements({ detail, optionCode }: { detail: ServerProductDetail; optionCode?: string }) {
  const option = detail.summary.options.find((item) => item.optionCode === optionCode);
  const rows = productTerms.map(([key, label, format]) => ({
    label, value: requirementValue(detail.terms[key], detail.sourceAttributeStatus[key], format),
  }));
  if (option) {
    const values: Record<string, unknown> = option;
    for (const [key, label, format] of optionTerms) {
      rows.push({ label, value: requirementValue(values[key], option.fieldProvenance[key]?.status, format) });
    }
  }
  return <>
    {optionCode && !option && <p>현재 카탈로그에서 선택 옵션의 조건을 확인할 수 없어요.</p>}
    {rows.map(({ label, value }) => value == null ? null : <p key={label}><strong>{label}</strong> {value}</p>)}
  </>;
}
