import { useEffect, useMemo, useRef, useState, type ReactNode } from "react";
import { BigNumber, Button, Notice } from "./components";
import { money } from "./model";
import type { FlowProps } from "./Registration";
import {
  financeApi,
  FinanceApiError,
  type AnalysisDraft,
  type AnalysisReadiness,
  type ConfirmedAnalysis,
  type DashboardSummary,
  type ReviewGroup,
  type RegisteredChild,
  type Selection,
  type Transactions,
} from "./be2FinanceApi";

const unavailableMessages = {
  NO_CONSENT: "마이데이터 수집·분석 동의가 필요해요.",
  FETCH_FAILED: "마이데이터 서버를 조회하지 못했어요.",
  INCOMPLETE_DATA: "누락된 거래가 있어 분석할 수 없어요.",
  INSUFFICIENT_PERIOD: "최근 완료월 중 분석에 필요한 자료가 부족해요.",
};
const classification = { INCLUDED: "자동 포함", EXCLUDED: "제외", REVIEW_REQUIRED: "검토 필요" };
const reviewCategories = [
  { code: "INCOME", label: "소득", totalLabel: "고정 소득", totalKey: "monthlyAvgIncomeKrw" },
  { code: "FIXED_EXPENSE", label: "고정지출", totalLabel: "고정 지출", totalKey: "monthlyAvgFixedExpenseKrw" },
] as const;

const exclusionReasons: Record<string, string> = {
  CARD_DUPLICATE: "중복",
  DUPLICATE: "중복",
  INTERNAL_TRANSFER: "내부이체",
  FULL_CANCELLATION: "전액 취소",
  REPLACED_BY_ADJUSTED_AMOUNT: "청구액 조정",
  NON_INCOME: "소득 외 입금",
  IRREGULAR_INCOME: "비정기 소득",
  VARIABLE_EXPENSE: "변동 지출",
  NO_RECURRING_MATCH: "정기성 미확인",
  FOREIGN_CURRENCY: "외화",
  DATA_CONFLICT: "데이터 충돌",
};

const reviewReasons: Record<string, string> = {
  CARD_DUPLICATE_SUSPECTED: "카드 청구내역과 중복될 수 있어 은행 출금은 제외만 할 수 있어요.",
  DUPLICATE_SUSPECTED: "같은 거래가 중복 수집됐을 가능성이 있어 제외만 할 수 있어요.",
  CARD_PAYMENT_WITHOUT_STATEMENT: "이 출금과 연결되는 카드 청구내역을 찾지 못했어요. 매달 반영할 지출인지 확인해 주세요.",
  PARTIAL_MATCH: "반복 거래 또는 고정 거래 키워드 중 한 조건만 확인됐어요.",
  UNKNOWN_ORIGIN: "거래처나 지급처를 확인하기 어려워요.",
  UNCLEAR_TRANSACTION: "거래 적요나 거래 유형만으로 판단하기 어려워요.",
  UNCLEAR_CARD_ITEM: "가맹점이나 청구 정보만으로 판단하기 어려워요.",
  GOVERNMENT_SUPPORT: "정기적으로 받는 지원금인지 확인해 주세요.",
  SAVING_OR_INVESTMENT: "저축·투자 납입액을 월 고정지출로 반영할지 확인해 주세요.",
  INTERNAL_TRANSFER_SUSPECTED: "가족 계좌 간 이체일 수 있어요.",
};

type AnalysisTotals = Pick<ConfirmedAnalysis,
  "analysisMonths" | "monthlyAvgIncomeKrw" | "monthlyAvgFixedExpenseKrw" | "monthlyAvailableKrw">;

function reviewSelection(group: ReviewGroup): Selection["action"] | undefined {
  if (group.classification === "INCLUDED") return "INCLUDE";
  if (group.classification === "EXCLUDED") return "EXCLUDE";
}

function previewTotals(draft: AnalysisDraft, choices: Record<string, Selection["action"]>): AnalysisTotals {
  const monthlyAverage = (category: ReviewGroup["category"]) => {
    const total = draft.reviewGroups.reduce((sum, group) =>
      group.category === category && (choices[group.groupId] ?? reviewSelection(group)) === "INCLUDE"
        ? sum + (group.totalKrw ?? 0) : sum, 0);
    return Math.sign(total) * Math.round(Math.abs(total) / draft.analysisMonths.length);
  };
  const monthlyAvgIncomeKrw = monthlyAverage("INCOME");
  const monthlyAvgFixedExpenseKrw = monthlyAverage("FIXED_EXPENSE");
  return { analysisMonths: draft.analysisMonths, monthlyAvgIncomeKrw, monthlyAvgFixedExpenseKrw,
    monthlyAvailableKrw: monthlyAvgIncomeKrw - monthlyAvgFixedExpenseKrw };
}

export default function ServerFinanceAnalysis({ guardianId, familyId, footer, renderSummary, startFresh = false, onContinue, onViewPlan }: {
  guardianId: string;
  familyId: string;
  footer: FlowProps["footer"];
  renderSummary: (totals: AnalysisTotals) => ReactNode;
  startFresh?: boolean;
  onContinue?: (confirmed: ConfirmedAnalysis, children: RegisteredChild[], dashboard: DashboardSummary) => void;
  onViewPlan?: (childId: string) => void;
}) {
  const api = useMemo(() => financeApi(guardianId, familyId), [guardianId, familyId]);
  const [canConfirm, setCanConfirm] = useState(false);
  const [readiness, setReadiness] = useState<AnalysisReadiness>();
  const canStart = Boolean(readiness?.owner && readiness.guardianCount >= 2
    && readiness.readyGuardianCount === readiness.guardianCount);
  const [confirmed, setConfirmed] = useState<ConfirmedAnalysis | null>(null);
  const [period, setPeriod] = useState<"BASELINE" | "FOLLOW_UP">("BASELINE");
  const [draft, setDraft] = useState<AnalysisDraft | null>(null);
  const [choices, setChoices] = useState<Record<string, Selection["action"]>>({});
  const [transactions, setTransactions] = useState<Record<string, Transactions>>({});
  const [excludeRemaining, setExcludeRemaining] = useState(false);
  const [busy, setBusy] = useState(true);
  const [error, setError] = useState("");
  const active = useRef(true);
  const startKey = useRef<string | null>(null);
  const confirmKey = useRef<{ signature: string; key: string } | null>(null);

  useEffect(() => {
    active.current = true;
    const controller = new AbortController();
    Promise.all([api.latest(controller.signal), api.analysisReadiness(controller.signal)])
      .then(([{ analysis }, ready]) => {
        if (!controller.signal.aborted) {
          setConfirmed(startFresh && ready.owner ? null : analysis);
          setPeriod(analysis ? "FOLLOW_UP" : "BASELINE");
          setCanConfirm(ready.owner);
          setReadiness(ready);
        }
      })
      .catch((reason: unknown) => { if (!controller.signal.aborted) setError(message(reason)); })
      .finally(() => { if (!controller.signal.aborted) setBusy(false); });
    return () => {
      active.current = false;
      controller.abort();
    };
  }, [api, startFresh]);

  useEffect(() => {
    if (!readiness?.owner || canStart || draft) return;
    const controller = new AbortController();
    let timer: ReturnType<typeof setTimeout>;
    async function checkConsent() {
      try {
        const updated = await api.analysisReadiness(controller.signal);
        if (!controller.signal.aborted) setReadiness(updated);
      } catch {
        // A transient lookup failure leaves the last known consent status visible.
      } finally {
        if (!controller.signal.aborted) timer = setTimeout(checkConsent, 3000);
      }
    }
    timer = setTimeout(checkConsent, 3000);
    return () => { controller.abort(); clearTimeout(timer); };
  }, [api, readiness?.owner, canStart, draft]);

  async function execute(operation: () => Promise<void>) {
    setBusy(true);
    setError("");
    try {
      await operation();
    } catch (reason: unknown) {
      if (active.current) setError(message(reason));
    } finally {
      if (active.current) setBusy(false);
    }
  }

  async function openConfirmedPlan() {
    try {
      const dashboard = await api.dashboard();
      const child = dashboard.children.find((item) => item.goal && item.planId);
      if (child && active.current) {
        onViewPlan?.(child.childId);
        return;
      }
    } catch (reason) {
      if (!(reason instanceof FinanceApiError) || reason.code !== "NO_ACCESSIBLE_CONFIRMED") throw reason;
    }
    if (active.current) setError("공유된 확정 계획이 아직 없어요. 모임장이 계획을 저장한 뒤 다시 확인해 주세요.");
  }

  function replaceDraft(value: AnalysisDraft | null) {
    setDraft(value);
    setChoices({});
    setTransactions({});
    setExcludeRemaining(false);
    confirmKey.current = null;
  }

  async function refreshReadiness() {
    const updated = await api.analysisReadiness();
    if (active.current) setReadiness(updated);
  }

  async function start() {
    if (!canStart) return;
    const key = startKey.current ??= crypto.randomUUID();
    const result = await (import.meta.env.DEV ? api.startPeriod(key, period) : api.start(key));
    if (!active.current) return;
    startKey.current = null;
    if ("reasonCode" in result) {
      setError(unavailableMessages[result.reasonCode]);
      return;
    }
    replaceDraft(result);
  }

  async function readTransactions(group: ReviewGroup, more: boolean) {
    if (!draft) return;
    const previous = transactions[group.groupId];
    const result = await api.transactions(draft.analysisId, group.groupId, more ? previous?.nextCursor : null);
    if (!active.current) return;
    setTransactions((current) => ({
      ...current,
      [group.groupId]: { ...result, items: more ? [...(previous?.items ?? []), ...result.items] : result.items },
    }));
  }

  async function release(transfer: string) {
    if (!draft) return;
    const updated = await api.release(draft, transfer);
    if (active.current) replaceDraft(updated);
  }

  async function confirm() {
    if (!draft || !canConfirm) return;
    const body = {
      expectedDraftVersion: draft.draftVersion,
      decisions: Object.entries(choices).sort(([a], [b]) => a.localeCompare(b)).map(([groupId, action]) => ({ groupId, action })),
      excludeRemainingReviewRequired: excludeRemaining,
    };
    const signature = JSON.stringify([draft.analysisId, body]);
    if (confirmKey.current?.signature !== signature) {
      confirmKey.current = { signature, key: crypto.randomUUID() };
    }
    const result = await api.confirm(draft.analysisId, confirmKey.current.key, body);
    if (!active.current) return;
    setConfirmed(result);
    setPeriod("FOLLOW_UP");
    replaceDraft(null);
  }

  function renderReviewGroup(group: ReviewGroup) {
    const selected = choices[group.groupId] ?? reviewSelection(group);
    function choose(action: Selection["action"]) {
      setChoices((current) => {
        const updated = { ...current };
        if (reviewSelection(group) === action) delete updated[group.groupId];
        else updated[group.groupId] = action;
        return updated;
      });
    }
    const canSelect = group.totalKrw !== null
      && (group.decisionMode === "INCLUDE_OR_EXCLUDE" || group.decisionMode === "EXCLUDE_ONLY");
    const actions: Selection["action"][] = group.decisionMode === "EXCLUDE_ONLY" ? ["EXCLUDE"] : ["INCLUDE", "EXCLUDE"];
    const reason = group.reasonCodes.map((code) => reviewReasons[code]).find(Boolean)
      ?? (group.decisionMode === "EXCLUDE_ONLY" ? "중복이나 정정 거래로 표시되어 제외만 할 수 있어요." : undefined);
    const exclusion = group.reasonCodes.map((code) => exclusionReasons[code]).find(Boolean);
    const decisionLabel = choices[group.groupId] === "INCLUDE" ? "포함"
      : choices[group.groupId] === "EXCLUDE" ? "제외 (사용자 선택)"
      : group.classification === "EXCLUDED" && exclusion ? `제외 (${exclusion})` : classification[group.classification];
    return <details className="analysis-card server-review-group" key={group.groupId}
      open={group.classification === "REVIEW_REQUIRED" ? true : undefined}>
      <summary><strong>{group.label}</strong><span className="analysis-pill">{decisionLabel}</span></summary>
      <p className="small muted">{group.itemCount}건{group.totalKrw !== null && ` · 기간 합계 ${money(group.totalKrw)}`}</p>
      {group.classification === "REVIEW_REQUIRED" && reason && <p className="small muted">{reason}</p>}
      {group.reasonCodes.includes("CARD_DUPLICATE") &&
        <p className="small muted">카드 청구 상세와 중복되는 은행 출금이에요.</p>}
      {canSelect && <div className="server-review-actions" role="group" aria-label={`${group.label} 반영 여부`}>
        {actions.map((action) => (
          <button key={action} type="button" aria-pressed={selected === action}
            disabled={busy} onClick={() => choose(action)}>
            {action === "INCLUDE" ? "포함" : "제외"}
          </button>
        ))}
      </div>}
      {group.transferId && group.decisionMode === "RELEASE_TRANSFER" && group.totalKrw !== null && (
        <Button variant="text" disabled={busy} onClick={() => void execute(() => release(group.transferId!))}>
          내부이체 판단 해제
        </Button>
      )}
      {group.totalKrw !== null && (
        <Button variant="text" disabled={busy} onClick={() => void execute(() => readTransactions(group, false))}>
          거래 보기
        </Button>
      )}
      {transactions[group.groupId] && (
        <>
          <ul>{transactions[group.groupId].items.map((item) => (
            <li key={item.itemId}>{item.transactionDate} {item.label}
              {" "}{item.amountKrw === null ? "—" : money(item.amountKrw)}</li>
          ))}</ul>
          {transactions[group.groupId].nextCursor && (
            <Button variant="text" disabled={busy} onClick={() => void execute(() => readTransactions(group, true))}>
              거래 더 보기
            </Button>
          )}
        </>
      )}
    </details>;
  }

  if (readiness && !readiness.owner && onViewPlan) {
    return <>
      <h1 className="analysis-title">모임장이 계획을 준비하고 있어요</h1>
      <p>모임장이 분석과 포트폴리오 확정을 마치면 저장된 계획을 볼 수 있어요.</p>
      {error && <div role="alert"><Notice warning>{error}</Notice></div>}
      {footer("확정 포트폴리오 확인", () => void execute(openConfirmedPlan), busy)}
    </>;
  }

  const estimate = draft ? previewTotals(draft, choices) : null;
  const summary = estimate ?? confirmed;
  const pendingReview = draft?.reviewGroups.filter((group) => group.classification === "REVIEW_REQUIRED") ?? [];
  const pendingCount = pendingReview.filter((group) => !choices[group.groupId]).length;

  return (
    <>
      <h1 className="analysis-title">{summary ? <>우리 가족이<br />매달 모을 수 있는 돈은</>
        : readiness?.owner && !canStart ? "보호자의 금융정보 연결을 기다리고 있어요"
          : "가구 재무 분석"}</h1>
      {!summary && (
        <section className="analysis-card" aria-label="가족 연결 현황">
          {readiness && <>
            <strong>수집·분석 동의 완료 {readiness.readyGuardianCount}/{readiness.guardianCount}명</strong>
            <p>{!readiness.owner ? "가구 재무 분석은 모임장이 시작할 수 있어요."
              : !canStart ? "보호자의 금융기관 연결과 수집·분석 동의를 기다리고 있어요."
              : "두 보호자의 금융정보 연결이 완료됐어요. 가구 재무 분석을 시작해 주세요."}</p>
          </>}
          <Button variant="text" disabled={busy} onClick={() => void execute(refreshReadiness)}>동의 상태 다시 확인</Button>
        </section>
      )}
      {summary && <>
        <BigNumber size="hero"
          value={(summary.monthlyAvailableKrw / 10000).toLocaleString("ko-KR", { maximumFractionDigits: 2 })}
          unit="만 원 / 월" />
        <section aria-label={estimate ? "확정 전 월별 예상 집계" : "서버 확정 결과"}
          aria-live={estimate ? "polite" : undefined}>
          {renderSummary(summary)}
        </section>
      </>}
      {import.meta.env.DEV && !draft && readiness?.owner && (
        <section className="analysis-card">
          <label className="direct-select-label">시연 분석 기간
            <select value={period} disabled={busy} onChange={(event) => {
              setPeriod(event.target.value === "FOLLOW_UP" ? "FOLLOW_UP" : "BASELINE");
              startKey.current = null;
            }}>
              <option value="BASELINE">{import.meta.env.VITE_BE2_BASELINE_PERIOD_LABEL || "최초 기준"}</option>
              <option value="FOLLOW_UP">{import.meta.env.VITE_BE2_FOLLOW_UP_PERIOD_LABEL || "후속 분석"}</option>
            </select>
          </label>
        </section>
      )}
      {!draft && confirmed && onContinue && readiness?.owner && (
        <Button variant="text" disabled={busy || !canStart} onClick={() => void execute(start)}>새 분석 시작하기</Button>
      )}
      {error && <div role="alert"><Notice warning>{error}</Notice></div>}
      {!draft && (!confirmed || !onContinue) && footer(busy ? "서버 확인 중…" : "가구 재무 분석하기", () => void execute(start), busy || !canStart)}
      {!draft && confirmed && onContinue && footer("다음", () => void execute(async () => {
        const [{ items }, dashboard] = await Promise.all([api.children(), api.dashboard()]);
        if (active.current) onContinue(confirmed, items, dashboard);
      }), busy)}
      {draft && estimate && (
        <>
          <p className="signup-lead">{draft.analysisMonths.join(" · ")} · 확정 전 집계</p>
          {draft.reviewGroups.some((group) => group.totalKrw === null && group.classification === "INCLUDED") &&
            <p>공유된 거래 금액만 미리보기에 표시됩니다.</p>}
          {reviewCategories.map(({ code, totalLabel, totalKey }) => {
            const included = draft.reviewGroups.filter((group) => group.category === code
              && (choices[group.groupId] ?? reviewSelection(group)) === "INCLUDE");
            return <section key={code} className="analysis-card analysis-breakdown" aria-label={totalLabel}>
              <h2>{totalLabel} <span>월 {money(estimate[totalKey])}</span></h2>
              {included.length ? <ul>{included.map((group) => (
                <li key={group.groupId}>
                  <span>{group.label} <small>{group.itemCount}건</small></span>
                  <strong>{group.totalKrw === null ? "금액 비공개" : money(group.totalKrw)}{group.totalKrw !== null && <small>기간 합계</small>}</strong>
                </li>
              ))}</ul> : <p>현재 반영된 거래가 없어요.</p>}
            </section>;
          })}
          <div className="section-heading"><h2>검토가 필요한 거래</h2></div>
          {reviewCategories.map(({ code, label }) => {
            const items = pendingReview.filter((group) => group.category === code);
            return <section key={code} aria-label={`${label} 검토 필요`} className="server-review-section">
              <h3>{label} 검토 필요 · {items.length}개</h3>
              {items.length ? items.map(renderReviewGroup) : <p>검토할 항목이 없어요.</p>}
            </section>;
          })}
          {pendingCount > 0 && <label className="check-label server-review-confirm">
            <input type="checkbox" checked={excludeRemaining} disabled={busy}
              onChange={(event) => setExcludeRemaining(event.target.checked)} /><span>남은 검토 항목을 제외하고 확정할게요</span>
          </label>}
          {reviewCategories.map(({ code, label }) => (
            <details key={code} className="analysis-card server-review-decided">
              <summary>{label} 분류 내역과 반영 변경</summary>
              {draft.reviewGroups.filter((group) => group.category === code && group.classification !== "REVIEW_REQUIRED")
                .map(renderReviewGroup)}
            </details>
          ))}
          {!canConfirm && <Notice>가구 재무 분석은 모임장이 확정할 수 있어요.</Notice>}
          {footer(busy ? "서버 처리 중…" : "가구 재무 분석 확정하기", () => void execute(confirm), busy || !canConfirm || (pendingCount > 0 && !excludeRemaining))}
        </>
      )}
    </>
  );
}

function message(error: unknown) {
  if (error instanceof FinanceApiError && ["DRAFT_EXPIRED", "REVISION_CONFLICT", "STALE_CONTEXT"].includes(error.code)) {
    return "검토안이 만료되었거나 권한·버전이 바뀌었어요. 페이지를 새로고침한 뒤 새 분석을 시작해 주세요.";
  }
  return error instanceof Error ? error.message : "서버 요청에 실패했어요.";
}
