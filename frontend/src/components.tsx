import { useState, type ButtonHTMLAttributes, type CSSProperties, type InputHTMLAttributes, type ReactNode } from "react";
import { categories, money, type Category, type Parent, type State } from "./model";
import { manWon } from "./man-won";

export function Icon({
  name,
  size = 24,
  ...rest
}: {
  name: string;
  size?: number;
  className?: string;
}) {
  const paths: Record<string, ReactNode> = {
    arrow: <path d="m9 5 7 7-7 7" />,
    back: <path d="m14 5-7 7 7 7M7 12h14" />,
    check: <path d="m5 12 4 4L19 6" />,
    plus: <path d="M12 5v14M5 12h14" />,
    child: (
      <>
        <circle cx="12" cy="9" r="5" />
        <path d="M4 22v-2a8 8 0 0 1 16 0M9 9h.01M15 9h.01M10 12h4M8 5l4-3 4 3" />
      </>
    ),
    family: (
      <>
        <rect x="3" y="5" width="18" height="15" rx="3" />
        <path d="M3 10h18M7 15h4M7 3v4M17 3v4" />
        <circle cx="17" cy="15" r="1" />
      </>
    ),
    chart: (
      <>
        <path d="M4 20v-5M10 20V9M16 20V4M22 20V1M3 10l7-6 5 2 6-5" />
      </>
    ),
    shield: (
      <>
        <path d="m12 2 8 4v6c0 5-8 10-8 10S4 17 4 12V6l8-4Z" />
        <path d="m8 11 3 3 5-5" />
      </>
    ),
    balance: (
      <>
        <path d="M12 3v18M7 21h10M3 7h18M5 7l-4 8h8L5 7Zm14 0-4 8h8l-4-8Z" />
      </>
    ),
    spark: (
      <>
        <path d="m12 2 2.5 7.5L22 12l-7.5 2.5L12 22l-2.5-7.5L2 12l7.5-2.5L12 2ZM20 2v4M18 4h4" />
      </>
    ),
    goal: (
      <>
        <circle cx="12" cy="12" r="9" />
        <circle cx="12" cy="12" r="5" />
        <path d="m12 12 8-8M17 3h4v4" />
      </>
    ),
    book: (
      <>
        <path d="m2 8 10-5 10 5-10 5L2 8Zm4 3v6c4 3 8 3 12 0v-6M22 8v8" />
      </>
    ),
    bank: <path d="M3 21h18M5 21V10m4.5 11V10m5 11V10M19 21V10M12 3l9 5H3l9-5Z" />,
    mail: (
      <>
        <rect x="3" y="5" width="18" height="14" rx="2" />
        <path d="m3 7 9 6 9-6" />
      </>
    ),
    trend: (
      <>
        <path d="m4 17 6-6 4 4 6-7" />
        <path d="M15 8h5v5" />
      </>
    ),
    wallet: (
      <>
        <rect x="3" y="5" width="18" height="15" rx="3" />
        <path d="M3 9h18M17 13h4v4h-4a2 2 0 0 1 0-4Z" />
      </>
    ),
    bell: (
      <>
        <path d="M5 17h14l-2-4V8a5 5 0 0 0-10 0v5l-2 4ZM10 21h4M12 1v2" />
      </>
    ),
    home: (
      <>
        <path d="m3 10 9-8 9 8v11h-7v-7h-4v7H3V10Z" />
      </>
    ),
    info: (
      <>
        <circle cx="12" cy="12" r="9" />
        <path d="M12 11v6M12 7h.01" />
      </>
    ),
    reset: (
      <>
        <path d="M3 10a9 9 0 1 1 2 8M3 3v7h7" />
      </>
    ),
    heart: <path d="M20 4c-3-3-7-1-8 2-1-3-5-5-8-2-5 5 3 12 8 16 5-4 13-11 8-16Z" />,
    lock: (
      <>
        <rect x="5" y="11" width="14" height="9" rx="2" />
        <path d="M8 11V8a4 4 0 0 1 8 0v3" />
      </>
    ),
    edit: <path d="M4 20h4L19 9l-4-4L4 16v4ZM13.5 6.5l4 4" />,
  };
  return (
    <svg
      width={size}
      height={size}
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth="1.8"
      strokeLinecap="round"
      strokeLinejoin="round"
      aria-hidden="true"
      {...rest}
    >
      {paths[name] || paths.wallet}
    </svg>
  );
}
export function Button({
  children,
  variant = "primary",
  ...props
}: ButtonHTMLAttributes<HTMLButtonElement> & { variant?: "primary" | "secondary" | "text" }) {
  return (
    <button className={`button ${variant}`} {...props}>
      {children}
    </button>
  );
}
export function Card({ children, className = "" }: { children: ReactNode; className?: string }) {
  return <div className={`card ${className}`}>{children}</div>;
}
export function Field({
  label,
  suffix,
  hint,
  ...props
}: InputHTMLAttributes<HTMLInputElement> & { label: string; suffix?: string; hint?: string }) {
  return (
    <label className="field">
      <span>{label}</span>
      <div className="input-wrap">
        <input {...props} />
        {suffix && <span className="suffix">{suffix}</span>}
      </div>
      {hint && <small>{hint}</small>}
    </label>
  );
}
export function AmountField({
  label,
  value,
  onChange,
  hint,
}: {
  label: string;
  value: number;
  onChange: (v: number) => void;
  hint?: string;
}) {
  return (
    <Field
      label={label}
      type="number"
      min="0"
      step="0.1"
      inputMode="decimal"
      suffix="만 원"
      value={value === 0 ? "" : value / 10000}
      placeholder="0"
      onChange={(e) => onChange(Math.round(Number(e.target.value) * 10000))}
      hint={hint}
    />
  );
}
export function Choice({
  title,
  description,
  icon,
  selected,
  onClick,
  badge,
}: {
  title: string;
  description: string;
  icon: string;
  selected: boolean;
  onClick: () => void;
  badge?: string;
}) {
  return (
    <button className={`choice ${selected ? "selected" : ""}`} onClick={onClick}>
      <span className="icon-tile">
        <Icon name={icon} />
      </span>
      <span className="choice-content">
        <strong>
          {title}
          {badge && <span className="tiny-badge">{badge}</span>}
        </strong>
        <small>{description}</small>
      </span>
      <span className={`radio ${selected ? "checked" : ""}`}>
        {selected && <Icon name="check" size={13} />}
      </span>
    </button>
  );
}
export function Tabs<T extends string>({
  options,
  value,
  onChange,
}: {
  options: readonly T[];
  value: T;
  onChange: (v: T) => void;
}) {
  return (
    <div className="tabs" role="tablist">
      {options.map((option) => (
        <button
          role="tab"
          aria-selected={value === option}
          key={option}
          className={value === option ? "active" : ""}
          onClick={() => onChange(option)}
        >
          {option}
        </button>
      ))}
    </div>
  );
}
export function Notice({ children, warning = false }: { children: ReactNode; warning?: boolean }) {
  return (
    <div className={`notice ${warning ? "warning" : ""}`}>
      <Icon name="info" size={17} />
      <div>{children}</div>
    </div>
  );
}
export function Switcher({ parent, onChange }: { parent: Parent; onChange: (p: Parent) => void }) {
  return (
    <div className="switcher">
      <span>
        시연용 전환 <small>현재 보호자</small>
      </span>
      <div>
        {(["A", "B"] as Parent[]).map((p) => (
          <button key={p} className={p === parent ? "active" : ""} onClick={() => onChange(p)}>
            부모 {p}
          </button>
        ))}
      </div>
    </div>
  );
}
export const colors: Record<Category, string> = {
  예금: "var(--color-primary)",
  적금: "var(--color-primary-mid)",
  펀드: "var(--color-primary-soft)",
  보험: "var(--color-level-below)",
};
export function Chart({ amounts }: { amounts: State["amounts"] }) {
  const sum = Object.values(amounts).reduce((a, b) => a + b, 0);
  return (
    <div className="chart-row">
      <DonutChart
        parts={categories.map((c) => ({ value: amounts[c], color: colors[c], label: c }))}
        size={148}
        thickness={18}
        label={`월 부담액 ${money(sum)}`}
      >
        <small>전체 월 부담액</small>
        <strong>{money(sum)}</strong>
      </DonutChart>
      <div className="legend">
        {categories.map((c) => (
          <div key={c}>
            <span className="dot" style={{ background: colors[c] }} />
            <span>{c}</span>
            <strong>{money(amounts[c])}</strong>
          </div>
        ))}
      </div>
    </div>
  );
}

/* ───────── WON 톤 공통 컴포넌트 (Figma Components 페이지와 1:1) ───────── */

export type ChartPart = { value: number; color: string; label?: string };

/** 도넛 차트. 조각 사이에 얇은 틈을 두고, 가운데에 children을 보여줘요. */
export function DonutChart({
  parts,
  size = 168,
  thickness = 20,
  label,
  children,
}: {
  parts: ChartPart[];
  size?: number;
  thickness?: number;
  label: string;
  children?: ReactNode;
}) {
  const total = parts.reduce((a, p) => a + Math.max(0, p.value), 0);
  const c = size / 2;
  const r = c - thickness / 2;
  const gap = parts.filter((p) => p.value > 0).length > 1 ? 1.2 : 0;
  let start = 0;
  return (
    <div className="donut-chart" style={{ width: size, height: size }}>
      <svg width={size} height={size} viewBox={`0 0 ${size} ${size}`} role="img" aria-label={label}>
        <circle cx={c} cy={c} r={r} fill="none" stroke="var(--color-gray-bg)" strokeWidth={thickness} />
        {total > 0 &&
          parts.map((p, i) => {
            const pct = (Math.max(0, p.value) / total) * 100;
            const from = start;
            start += pct;
            if (pct <= 0) return null;
            const len = Math.max(pct - gap, 0.5);
            return (
              <circle
                key={p.label ?? i}
                cx={c}
                cy={c}
                r={r}
                fill="none"
                stroke={p.color}
                strokeWidth={thickness}
                pathLength={100}
                strokeDasharray={`${len} ${100 - len}`}
                strokeDashoffset={-from}
                transform={`rotate(-90 ${c} ${c})`}
              />
            );
          })}
      </svg>
      {children && <div className="donut-center">{children}</div>}
    </div>
  );
}

/** 얇은 비율 막대. 버튼처럼 보이지 않게 정보만 보여줘요. */
export function RatioBar({ parts, label }: { parts: ChartPart[]; label: string }) {
  const total = parts.reduce((a, p) => a + Math.max(0, p.value), 0);
  return (
    <div className="ratio-bar" role="img" aria-label={label}>
      {total > 0 &&
        parts
          .filter((p) => p.value > 0)
          .map((p, i) => (
            <span key={p.label ?? i} style={{ flexGrow: p.value, background: p.color }} />
          ))}
    </div>
  );
}

/** AI 제안 배너. 위계 ①: 하늘(흰 시트 위) 또는 흰색(하늘 바탕 위) 알약 + 블루 화살표. */
export function AiBanner({
  title,
  description,
  onClick,
  onSky = false,
}: {
  title: string;
  description?: string;
  onClick: () => void;
  onSky?: boolean;
}) {
  return (
    <button className={`ai-banner ${onSky ? "on-sky" : ""}`} onClick={onClick}>
      <span className="ai-banner-icon">
        <Icon name="spark" size={16} />
      </span>
      <span className="ai-banner-text">
        <strong>{title}</strong>
        {description && <small>{description}</small>}
      </span>
      <span className="ai-banner-arrow">
        <Icon name="arrow" size={18} />
      </span>
    </button>
  );
}

/** 설문 답변 카드. 선택하면 블루 테두리 + "선택됨" 알약. */
export function AnswerCard({
  index,
  title,
  description,
  selected,
  onClick,
}: {
  index: number;
  title: string;
  description?: string;
  selected: boolean;
  onClick: () => void;
}) {
  return (
    <button
      role="radio"
      aria-checked={selected}
      className={`answer-card ${selected ? "is-selected" : ""}`}
      onClick={onClick}
    >
      <span className="answer-head">
        <span className="answer-no">{String(index + 1).padStart(2, "0")}</span>
        <span className="answer-title">{title}</span>
        <span className="answer-radio" />
      </span>
      {description && <span className="answer-desc">{description}</span>}
      {selected && <span className="answer-picked">선택됨</span>}
    </button>
  );
}

/** 진행 단계 동그라미 (완료 = 블루, 현재 = 흰색 + 블루 테두리, 남음 = 테두리만). */
export function StepDots({ total, current }: { total: number; current: number }) {
  return (
    <div className="step-dots" aria-label={`${total}단계 중 ${current + 1}단계`}>
      {Array.from({ length: total }, (_, i) => (
        <span
          key={i}
          className={i < current ? "done" : i === current ? "current" : ""}
          aria-hidden="true"
        >
          {i + 1}
        </span>
      ))}
    </div>
  );
}

/** 작은 알약 태그. */
export function Pill({
  children,
  tone = "white",
}: {
  children: ReactNode;
  tone?: "white" | "blue" | "sky" | "outline";
}) {
  return <span className={`pill pill-${tone}`}>{children}</span>;
}

/** 큰 숫자 + 작은 단위 ("40" + "만 원 / 월"). */
export function BigNumber({
  value,
  unit,
  size = "number",
}: {
  value: ReactNode;
  unit?: ReactNode;
  size?: "hero" | "display" | "number";
}) {
  return (
    <p className={`big-number big-number-${size}`}>
      <span>{value}</span>
      {unit && <small>{unit}</small>}
    </p>
  );
}

export function ProductCard({
  name,
  description,
  selected,
  onClick,
  onDetail,
}: {
  name: string;
  description: string;
  selected: boolean;
  onClick: () => void;
  onDetail: () => void;
}) {
  return (
    <Card className={`product-card ${selected ? "selected" : ""}`}>
      <span className="eyebrow">모의 상품</span>
      <strong>{name}</strong>
      <p>{description}</p>
      <div className="product-actions">
        <button className="text-link" onClick={onDetail}>
          상세정보 <Icon name="arrow" size={14} />
        </button>
        <button className={`select-button ${selected ? "on" : ""}`} onClick={onClick}>
          {selected ? "선택됨" : "상품 선택"}
          {selected && <Icon name="check" size={13} />}
        </button>
      </div>
    </Card>
  );
}
export function ApprovalCard({
  parent,
  status,
  active,
  onApprove,
  onReject,
}: {
  parent: Parent;
  status: "approved" | "rejected" | "waiting";
  active: boolean;
  onApprove: () => void;
  onReject: () => void;
}) {
  return (
    <Card className="approval-card">
      <div className="row">
        <span className="parent-avatar">
          <Icon name="child" />
        </span>
        <div className="grow">
          <strong>부모 {parent}</strong>
          <small>{active ? "현재 보호자 · 본인" : "다른 보호자"}</small>
        </div>
        <span
          className={`badge ${status === "approved" ? "green" : status === "rejected" ? "red" : ""}`}
        >
          {status === "approved" ? "승인 완료" : status === "rejected" ? "수정 요청" : "승인 대기"}
        </span>
      </div>
      {active && (
        <div className="approval-actions">
          <Button variant="secondary" onClick={onReject}>
            수정 요청
          </Button>
          <Button onClick={onApprove}>이 계획 승인</Button>
        </div>
      )}
    </Card>
  );
}

/* ───────── 홈 (Figma: Chart/Monthly, Notice/Forecast, Legend/Item, Row/Key-value) ───────── */

/**
 * 진행 막대 위를 아이가 걸어가는 모션. ratio(0~1) 위치까지 걸어가서 폴짝 뛰고,
 * 그 뒤에는 흔들흔들 기다려요. 아이를 누르면 다시 폴짝 뛰어요. 정보 표시용이에요.
 */
export function WalkingTrack({
  ratio,
  label,
  start,
  end,
}: {
  ratio: number;
  label: string;
  start?: ReactNode;
  end?: ReactNode;
}) {
  const [hops, setHops] = useState(0);
  const percent = Math.round(Math.min(1, Math.max(0, ratio)) * 1000) / 10;
  return (
    <div className="walking-track" style={{ "--walk-to": `${percent}%` } as CSSProperties}>
      <div className="walking-lane">
        <div className="walking-bar" role="img" aria-label={label}>
          <span />
        </div>
        <span className="walking-goal">
          <svg width="26" height="26" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
            <path d="M2 9l10-5 10 5-10 5z" />
            <path d="M6 11v5c4 2.5 8 2.5 12 0v-5" />
            <path d="M22 9v5" />
          </svg>
        </span>
        <div className="walking-kid">
          <button
            type="button"
            aria-label="아이를 누르면 폴짝 뛰어요"
            onClick={() => setHops((n) => n + 1)}
          >
            <svg
              key={hops}
              className={`walking-body${hops ? " is-hopping" : ""}`}
              width="36"
              height="46"
              viewBox="0 0 36 46"
              aria-hidden="true"
            >
              <path d="M17 4 q2 -4 5 -1" className="walking-hair" />
              <ellipse className="walking-leg-a" cx="12.5" cy="42.5" rx="3.4" ry="2.4" />
              <ellipse className="walking-leg-b" cx="23.5" cy="42.5" rx="3.4" ry="2.4" />
              <rect x="9" y="25" width="18" height="16" rx="8" />
              <ellipse cx="8" cy="28.5" rx="2.6" ry="3.8" transform="rotate(-55 8 28.5)" />
              <g className="walking-arm">
                <ellipse cx="28" cy="28.5" rx="2.6" ry="3.8" transform="rotate(55 28 28.5)" />
              </g>
              <circle cx="18" cy="15" r="12" />
              <g className="walking-eyes">
                <circle cx="13.5" cy="16" r="1.7" />
                <circle cx="22.5" cy="16" r="1.7" />
              </g>
              <circle className="walking-cheek" cx="11" cy="20" r="2.4" />
              <circle className="walking-cheek" cx="25" cy="20" r="2.4" />
              <path d="M16 20.5 q2 2 4 0" className="walking-mouth" />
            </svg>
          </button>
        </div>
      </div>
      {(start || end) && (
        <div className="timeline-labels">
          <span>{start}</span>
          <span>{end}</span>
        </div>
      )}
    </div>
  );
}

/** 목표까지의 준비 막대. ratio(0~1)만큼 앞쪽 칸을 진하게 칠해요. 정보 표시용이에요. */
export function TimelineBars({
  ratio,
  start,
  end,
  count = 44,
}: {
  ratio: number | null;
  start: ReactNode;
  end: ReactNode;
  count?: number;
}) {
  const done = Math.round(Math.min(1, Math.max(0, ratio ?? 0)) * count);
  return (
    <div className="timeline-bars">
      <div className="timeline-labels">
        <span>{start}</span>
        <span>{end}</span>
      </div>
      <div className="timeline-track" role="img" aria-label={ratio === null ? "실제 적립 현황을 확인할 수 없어요" : `목표의 ${Math.round(ratio * 100)}% 준비`}>
        {Array.from({ length: count }, (_, i) => (
          <span key={i} className={i < done ? "done" : ""} />
        ))}
      </div>
    </div>
  );
}

/** 블루 영역의 전망 안내 (체크 원 + 두 줄 문구). */
export function ForecastNotice({ title, description }: { title: ReactNode; description?: ReactNode }) {
  return (
    <div className="forecast-notice">
      <span className="forecast-notice-icon">
        <Icon name="check" size={16} />
      </span>
      <span className="forecast-notice-text">
        <strong>{title}</strong>
        {description && <small>{description}</small>}
      </span>
    </div>
  );
}

/** 비율 범례 한 칸 (이름 + 값). */
export function LegendItem({ label, value }: { label: ReactNode; value: ReactNode }) {
  return (
    <div className="legend-item">
      <span>{label}</span>
      <strong>{value}</strong>
    </div>
  );
}

/** 왼쪽 항목, 오른쪽 값 한 줄. */
export function KeyValueRow({
  label,
  value,
  className = "",
}: {
  label: ReactNode;
  value: ReactNode;
  className?: string;
}) {
  return (
    <div className={`key-value-row ${className}`}>
      <span>{label}</span>
      <strong>{value}</strong>
    </div>
  );
}

/** 투자유형 5단계 표 (Figma: Grid/Level). 내 유형 열은 블루 3칸, 더 안정적인 쪽 열은 연한 블루 2칸이에요. */
export function LevelGrid({ labels, level }: { labels: readonly string[]; level: number }) {
  return (
    <div className="level-grid" role="img" aria-label={`${labels.length}단계 중 ${labels[level]}`}>
      {labels.map((label, col) => (
        <div key={label} className={`level-col ${col === level ? "is-current" : col < level ? "is-below" : ""}`}>
          <span>{label}</span>
          {[0, 1, 2].map((row) => (
            <i key={row} className={col === level || (col < level && row > 0) ? "on" : ""} />
          ))}
        </div>
      ))}
    </div>
  );
}

/** 큰 제목. 마지막 줄을 블루로 강조해요 (Figma 화면 제목 공통). */
export function AccentTitle({
  lines,
  size = "question",
}: {
  lines: ReactNode[];
  size?: "question" | "display" | "hero";
}) {
  return (
    <h1 className={`accent-title accent-title-${size}`}>
      {lines.map((line, n) => (
        <span key={n} className={n === lines.length - 1 && lines.length > 1 ? "is-accent" : ""}>
          {line}
          {n < lines.length - 1 && <br />}
        </span>
      ))}
    </h1>
  );
}

/** 상품(또는 항목) 한 줄: 색 점 · 이름/설명 · 금액/비율 (Figma: Row/Product). */
export function ProductRow({
  color,
  name,
  description,
  amount,
  percent,
}: {
  color: string;
  name: ReactNode;
  description?: ReactNode;
  amount: ReactNode;
  percent?: ReactNode;
}) {
  return (
    <div className="product-row">
      <i style={{ background: color }} />
      <span className="product-row-name">
        <strong>{name}</strong>
        {description && <small>{description}</small>}
      </span>
      <span className="product-row-value">
        <strong>{amount}</strong>
        {percent && <small>{percent}</small>}
      </span>
    </div>
  );
}

/** 선택지 카드 (Figma: Card/Option). 카드 전체가 버튼이고 오른쪽에 블루 화살표 원이 있어요. */
export function OptionCard({
  title,
  description,
  onClick,
  disabled = false,
}: {
  title: ReactNode;
  description?: ReactNode;
  onClick: () => void;
  disabled?: boolean;
}) {
  return (
    <button className="option-card" onClick={onClick} disabled={disabled}>
      <span className="option-card-text">
        <strong>{title}</strong>
        {description && <small>{description}</small>}
      </span>
      <span className="option-card-arrow">
        <Icon name="arrow" size={18} />
      </span>
    </button>
  );
}

/* ───────── 가입 화면 공통 부품 (design/10-connect.html · 12-child.html) ───────── */

/** 가입 화면 상단: 뒤로 버튼 + 가운데 화면 이름. 오른쪽 빈 칸이 뒤로 버튼과 같은 폭이라 제목이 정확히 가운데 와요. */
export function SignupHeader({ title, onBack }: { title: string; onBack: () => void }) {
  return (
    <header className="signup-header">
      <button type="button" className="signup-back" aria-label="뒤로 가기" onClick={onBack}>
        <Icon name="back" size={20} />
      </button>
      <p className="signup-header-title">{title}</p>
      <span className="signup-header-spacer" aria-hidden="true" />
    </header>
  );
}

/** 가족 등록 진행 막대 + "STEP n · 이름" 라벨. step은 1부터 세요. */
export function SignupProgress({
  step,
  label,
  total = 4,
  name = "가족 등록",
}: {
  step: number;
  label: string;
  total?: number;
  name?: string;
}) {
  return (
    <div className="signup-progress">
      <div className="signup-progress-bars" role="img" aria-label={`${name} ${total}단계 중 ${step}단계`}>
        {Array.from({ length: total }, (_, i) => (
          <span key={i} className={i < step ? "done" : ""} />
        ))}
      </div>
      <p className="signup-progress-label">
        STEP {step} · {label}
      </p>
    </div>
  );
}

/** 가입 화면 입력칸: 라벨 + 56px 입력. 포커스하면 파란 테두리가 생겨요. */
export function SignupField({
  label,
  hint,
  className = "",
  ...props
}: InputHTMLAttributes<HTMLInputElement> & { label: string; hint?: string }) {
  return (
    <label className={`signup-field ${className}`}>
      <span className="signup-field-label">{label}</span>
      <input className="signup-field-input" {...props} />
      {hint && <small className="signup-field-hint">{hint}</small>}
    </label>
  );
}

/** 동의 체크 행: 원형 체크 + 제목 + 설명. all이면 "전체 동의" 모양(제목만 크고 굵게)이에요. */
export function ConsentRow({
  checked,
  onChange,
  title,
  description,
  all = false,
  disabled = false,
}: {
  checked: boolean;
  onChange: (checked: boolean) => void;
  title: ReactNode;
  description?: ReactNode;
  all?: boolean;
  disabled?: boolean;
}) {
  return (
    <button
      type="button"
      role="checkbox"
      aria-checked={checked}
      disabled={disabled}
      className={`consent-row ${all ? "is-all" : ""} ${checked ? "is-checked" : ""}`}
      onClick={() => onChange(!checked)}
    >
      <span className="consent-check" aria-hidden="true">
        {checked && <Icon name="check" size={14} />}
      </span>
      <span className="consent-text">
        <span className="consent-title">{title}</span>
        {description && <span className="consent-desc">{description}</span>}
      </span>
    </button>
  );
}

/** 동의 행 여러 개를 감싸는 테두리 카드. 행 사이에 얇은 구분선이 들어가요. */
export function ConsentGroup({ children }: { children: ReactNode }) {
  return <div className="consent-group">{children}</div>;
}

/** 가입 화면 하단 고정 영역: 안내 문구 + 큰 주요 버튼. */
export function SignupFooter({
  label,
  onClick,
  disabled = false,
  note,
}: {
  label: string;
  onClick: () => void;
  disabled?: boolean;
  note?: ReactNode;
}) {
  return (
    <div className="signup-footer">
      {note && <p className="signup-footer-note">{note}</p>}
      <Button onClick={onClick} disabled={disabled}>
        {label}
      </Button>
    </div>
  );
}

/* ───────── 에이전트 감액 검토 화면 공통 조각 ───────── */
/** 에이전트(월 가용금액 감소 → 감액 검토) 화면의 공통 표시 조각이에요. 로직 없이 모양만 담당해요. */

export function AgentFlow({ children }: { children: ReactNode }) {
  return <div className="agent-flow">{children}</div>;
}

/** 큰 숫자 + 작은 단위. accent면 파란색이에요. */
export function AgentNumber({ value, unit, accent = false, caption, label }: {
  value: string; unit: string; accent?: boolean; caption?: ReactNode; label?: string;
}) {
  return (
    <div className="agent-number-block">
      {label && <span className="agent-caption">{label}</span>}
      <div className={`agent-number${accent ? " is-accent" : ""}`}>
        {value}<span> {unit}</span>
      </div>
      {caption && <span className="agent-caption">{caption}</span>}
    </div>
  );
}

export function AgentCard({ title, aside, children, className = "" }: {
  title?: ReactNode; aside?: ReactNode; children: ReactNode; className?: string;
}) {
  return (
    <Card className={`agent-card ${className}`}>
      {(title || aside) && (
        <div className="agent-card-head">
          {title && <strong>{title}</strong>}
          {aside}
        </div>
      )}
      {children}
    </Card>
  );
}

export function AgentBubble({ children }: { children: ReactNode }) {
  return <div className="agent-bubble">{children}</div>;
}

export function AgentCaption({ children }: { children: ReactNode }) {
  return <p className="agent-note">{children}</p>;
}

export function AgentTag({ children }: { children: ReactNode }) {
  return <span className="agent-tag">{children}</span>;
}

/** "라벨 ……… 이전 → 이후" 한 줄. before가 없으면 값만 보여줘요. */
export function AgentCompareRow({ label, before, after, accent = false }: {
  label: ReactNode; before?: string; after: string; accent?: boolean;
}) {
  return (
    <div className="agent-row">
      <span className="agent-row-label">{label}</span>
      <span className="agent-row-value">
        {before && <span className="agent-row-before">{before} → </span>}
        <b className={accent ? "is-accent" : ""}>{after}</b>
      </span>
    </div>
  );
}

/** 막대그래프: 기준 달과 최근 3개월. 마지막 막대를 강조해요. */
export function AgentTrendBars({ bars, label, compact = false }: {
  bars: { label: string; amount: number }[]; label: string; compact?: boolean;
}) {
  const max = Math.max(1, ...bars.map((bar) => bar.amount));
  return (
    <div className={`agent-bars${compact ? " is-compact" : ""}`} role="img" aria-label={label}>
      {bars.map((bar, index) => {
        const tone = index === 0 ? "is-base" : index === bars.length - 1 ? "is-current" : "";
        return (
          <div className={`agent-bar ${tone}`} key={`${bar.label}-${index}`}>
            <strong>{manWon(bar.amount)}</strong>
            <i style={{ height: `${Math.max(4, (Math.max(0, bar.amount) / max) * (compact ? 50 : 100))}px` }} />
            <span>{bar.label}</span>
          </div>
        );
      })}
    </div>
  );
}

/** 상품군 비율 막대 + 범례 */
export function AgentSplitBar({ parts }: { parts: { label: string; value: number }[] }) {
  const sum = parts.reduce((total, part) => total + part.value, 0);
  if (sum <= 0) return null;
  const tones = ["var(--color-primary)", "var(--color-primary-mid)", "var(--color-primary-soft)"];
  const shares = parts.map((part, index) => ({
    ...part,
    color: tones[index % tones.length],
    percent: Math.round((part.value / sum) * 1000) / 10,
  }));
  return (
    <>
      <div className="agent-split" role="img" aria-label={shares.map((part) => `${part.label} ${part.percent}%`).join(", ")}>
        {shares.map((part) => <i key={part.label} style={{ width: `${part.percent}%`, background: part.color }} />)}
      </div>
      <div className="agent-legend">
        {shares.map((part) => (
          <span key={part.label}><i style={{ background: part.color }} />{part.label} {part.percent}%</span>
        ))}
      </div>
    </>
  );
}

/** 목표 대비 진행 막대 */
export function AgentProgress({ ratio, left, right }: { ratio: number; left: string; right: string }) {
  return (
    <div className="agent-progress">
      <div className="agent-progress-track" role="img" aria-label={left}>
        <span style={{ width: `${Math.min(100, Math.max(0, ratio))}%` }} />
      </div>
      <div className="agent-progress-labels"><span>{left}</span><span>{right}</span></div>
    </div>
  );
}

/** 상품 한 줄 (이름·보조설명 / 금액) */
export function AgentProductRow({ name, description, tag, before, after, accent = false }: {
  name: string; description?: string; tag?: string; before?: string; after: string; accent?: boolean;
}) {
  return (
    <div className="agent-product">
      <span className="agent-product-name">
        <span>{name}{tag && <AgentTag>{tag}</AgentTag>}</span>
        {description && <small>{description}</small>}
      </span>
      <span className={`agent-product-amount${accent ? " is-accent" : ""}`}>
        {before && `${before} → `}{after}
      </span>
    </div>
  );
}

/** 화면 안에서 고르는 두 버튼(주 버튼 1개 + 흰 버튼 1개) */
export function AgentChoices({ primary, secondary }: {
  primary: { label: string; onClick: () => void; disabled?: boolean };
  secondary: { label: string; onClick: () => void; disabled?: boolean };
}) {
  return (
    <div className="agent-choices">
      <button type="button" className="agent-choice is-primary" onClick={primary.onClick} disabled={primary.disabled}>
        {primary.label}
        <span className="agent-choice-arrow" aria-hidden="true"><Icon name="arrow" size={18} /></span>
      </button>
      <button type="button" className="agent-choice" onClick={secondary.onClick} disabled={secondary.disabled}>
        {secondary.label}
      </button>
    </div>
  );
}

/** "90만원 − 30만원 = 60만원" 식. 마지막 칸(accent)을 파랗게 강조해요. */
export function AgentEquation({ items }: {
  items: ({ value: string; label: string; accent?: boolean } | "−" | "=" | "+")[];
}) {
  return (
    <div className="agent-equation">
      {items.map((item, index) => typeof item === "string"
        ? <span key={index} className="agent-equation-op" aria-hidden="true">{item}</span>
        : (
          <div key={index} className={`agent-equation-cell${item.accent ? " is-accent" : ""}`}>
            <b>{item.value}</b>
            <span>{item.label}</span>
          </div>
        ))}
    </div>
  );
}

/** 금액 −/+ 조정 (P01-2 목표 설정의 금액 조정 틀). 숫자를 누르면 직접 입력해요. 단위는 원이에요. */
export function AmountStepper({ head, value, onChange, step = 10000, min = 0, max, result, disabled = false }: {
  head: ReactNode; value: number; onChange: (krw: number) => void;
  step?: number; min?: number; max?: number; result?: ReactNode; disabled?: boolean;
}) {
  const [editing, setEditing] = useState(false);
  const [draft, setDraft] = useState("");
  const clamp = (krw: number) => Math.max(min, max === undefined ? krw : Math.min(max, krw));
  const finish = () => {
    setEditing(false);
    if (/^\d+$/.test(draft)) onChange(clamp(Number(draft)));
  };
  return (
    <section className="server-goal-card agent-stepper">
      <p className="server-goal-card-head">
        <span>{head}</span>
        <span className={editing ? "is-editing" : ""}>
          {editing ? `입력 중${max !== undefined ? ` · 최대 ${max.toLocaleString("ko-KR")}원` : ""}` : "숫자를 눌러 직접 입력해요"}
        </span>
      </p>
      <div className="server-goal-stepper">
        <button type="button" aria-label={`${(step / 10000).toLocaleString("ko-KR")}만원 줄이기`}
          disabled={disabled || editing || value - step < min} onClick={() => onChange(clamp(value - step))}>−</button>
        {editing ? (
          <label className="server-goal-amount is-editing">
            <input autoFocus value={draft} inputMode="numeric" pattern="[0-9]*" enterKeyHint="done"
              aria-label="금액 직접 입력 (원)" size={Math.max(2, draft.length)}
              onChange={(e) => { if (/^\d{0,9}$/.test(e.target.value)) setDraft(e.target.value); }}
              onBlur={finish} onKeyDown={(e) => { if (e.key === "Enter") e.currentTarget.blur(); }} />
            <span>원</span>
          </label>
        ) : (
          <button type="button" className="server-goal-amount" aria-label="금액 직접 입력" disabled={disabled}
            onClick={() => { setDraft(String(value)); setEditing(true); }}>
            <b>{value.toLocaleString("ko-KR")}</b>
            <span>원</span>
            <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M4 20h4L19 9l-4-4L4 16v4Z M13.5 6.5l4 4" /></svg>
          </button>
        )}
        <button type="button" aria-label={`${(step / 10000).toLocaleString("ko-KR")}만원 늘리기`}
          disabled={disabled || editing || (max !== undefined && value + step > max)} onClick={() => onChange(clamp(value + step))}>+</button>
      </div>
      {result && <p className="server-goal-result">{result}</p>}
    </section>
  );
}

/** 약관 동의 한 줄 (둥근 체크) */
export function AgentCheck({ label, checked, onChange, strong = false, detail }: {
  label: ReactNode; checked: boolean; onChange: (checked: boolean) => void; strong?: boolean; detail?: ReactNode;
}) {
  return (
    <div className={`agent-check${strong ? " is-strong" : ""}`}>
      <label>
        <input type="checkbox" checked={checked} onChange={(e) => onChange(e.target.checked)} />
        <span className="agent-check-box" aria-hidden="true"><Icon name="check" size={12} /></span>
        <span>{label}</span>
      </label>
      {detail && <details><summary>보기</summary><p>{detail}</p></details>}
    </div>
  );
}

