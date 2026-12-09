import { createPortal } from "react-dom";
import type { ReactNode } from "react";
import { Button, Field, Icon } from "./components";

export function WonField({
  label,
  value,
  onChange,
  onError,
  hint,
}: {
  label: string;
  value: string;
  onChange: (digits: string) => void;
  onError: (message: string) => void;
  hint?: string;
}) {
  const display =
    /^\d+$/.test(value) && Number.isSafeInteger(Number(value))
      ? Number(value).toLocaleString("ko-KR")
      : value;
  return (
    <Field
      label={label}
      type="text"
      inputMode="numeric"
      suffix="원"
      value={display}
      placeholder="직접 입력해 주세요"
      hint={hint}
      onChange={(e) => {
        const digits = e.target.value.replace(/,/g, "");
        if (!/^\d*$/.test(digits) || (digits && !Number.isSafeInteger(Number(digits)))) {
          onError("금액은 원 단위 정수로 입력해 주세요. 소수·음수·문자는 사용할 수 없어요.");
          return;
        }
        onError("");
        onChange(digits ? String(Number(digits)) : "");
      }}
    />
  );
}
export function PlanActions({
  previous,
  next,
  label,
  note,
  disabled = false,
}: {
  previous: () => void;
  next: () => void;
  label: string;
  note?: string;
  disabled?: boolean;
}) {
  const actions = (
    <div className="bottom-bar direct-plan-actions">
      <div>
        <Button variant="secondary" onClick={previous}>
          이전 단계
        </Button>
        <Button onClick={next} disabled={disabled}>
          {label}
          <Icon name="arrow" size={17} />
        </Button>
      </div>
      {note && <small>{note}</small>}
    </div>
  );
  return typeof document === "undefined"
    ? actions
    : createPortal(actions, document.getElementById("app-actions") ?? document.body);
}
export function PlanDonut({
  parts,
  label,
  children,
  large = false,
}: {
  parts: { value: number; color: string }[];
  label: string;
  children: ReactNode;
  large?: boolean;
}) {
  const total = parts.reduce((n, p) => n + p.value, 0);
  let end = 0;
  const stops = parts
    .map((p) => {
      const start = end;
      end += total ? (p.value / total) * 100 : 0;
      return `${p.color} ${start}% ${end}%`;
    })
    .join(",");
  return (
    <div
      className={`donut direct-donut ${large ? "large" : ""}`}
      role="img"
      aria-label={label}
      style={{ background: total > 0 ? `conic-gradient(${stops})` : "var(--color-chart-empty)" }}
    >
      <div>{children}</div>
    </div>
  );
}
