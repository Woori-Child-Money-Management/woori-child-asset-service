import { useEffect, useMemo, useRef, useState, type ReactNode } from "react";
import { BigNumber, Button, Notice } from "./components";
import { money } from "./model";
import FinanceReviewDetails from "./FinanceReviewDetails";
import { needsReview, previewAnalysis } from "./analysis-review";
import type { FlowProps } from "./Registration";
import {
  financeApi,
  FinanceApiError,
  type AnalysisDraft,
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


export default function ServerFinanceAnalysis({ guardianId, familyId, footer, renderSummary, onContinue, detailsOpen, onDetailsChange }: {
  detailsOpen: boolean;
  onDetailsChange: (open: boolean) => void;
  guardianId: string;
  familyId: string;
  footer: FlowProps["footer"];
  renderSummary: (confirmed: ConfirmedAnalysis) => ReactNode;
  onContinue?: (confirmed: ConfirmedAnalysis, children: RegisteredChild[], dashboard: DashboardSummary) => void;
}) {
  const api = useMemo(() => financeApi(guardianId, familyId), [guardianId, familyId]);
  const [period, setPeriod] = useState<"BASELINE" | "FOLLOW_UP">("BASELINE");
  const [canConfirm, setCanConfirm] = useState(false);
  const [confirmed, setConfirmed] = useState<ConfirmedAnalysis | null>(null);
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
    Promise.all([api.latest(controller.signal), api.family(controller.signal)])
      .then(([{ analysis }, family]) => {
        if (!controller.signal.aborted) {
          setConfirmed(analysis);
          setCanConfirm(family.myRole === "OWNER");
        }
      })
      .catch((reason: unknown) => { if (!controller.signal.aborted) setError(message(reason)); })
      .finally(() => { if (!controller.signal.aborted) setBusy(false); });
    return () => {
      active.current = false;
      controller.abort();
    };
  }, [api]);

  useEffect(() => {
    document.querySelector(".phone-display .main")?.scrollTo(0, 0);
  }, [detailsOpen, draft?.analysisId]);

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

  function replaceDraft(value: AnalysisDraft | null) {
    setDraft(value);
    setChoices({});
    setTransactions({});
    setExcludeRemaining(false);
    confirmKey.current = null;
  }

  async function start() {
    const key = startKey.current ??= crypto.randomUUID();
    const result = await api.startPeriod(key, period);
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
    replaceDraft(null);
  }

  const preview = draft ? previewAnalysis(draft, choices) : null;
  const result = draft ? preview : confirmed;
  const pending = draft?.reviewGroups.filter(group => group.category === "FIXED_EXPENSE" && needsReview(group, choices)).length ?? 0;
  if (detailsOpen) return <>
    {error && <div role="alert"><Notice warning>{error}</Notice></div>}
    {draft ? <FinanceReviewDetails groups={draft.reviewGroups} choices={choices} setChoices={setChoices}
      transactions={transactions} busy={busy}
      readTransactions={(group, more) => void execute(() => readTransactions(group, more))}
      release={transfer => void execute(() => release(transfer))} /> : <>
      <h1 className="analysis-title">우리 가족의<br />소득과 지출</h1>
      {confirmed && <section className="analysis-card">
        <div className="summary-line"><span>월 소득</span><strong>{money(confirmed.monthlyAvgIncomeKrw)}</strong></div>
        <div className="summary-line"><span>월 고정지출</span><strong>{money(confirmed.monthlyAvgFixedExpenseKrw)}</strong></div>
        <p className="small muted">확정한 분석이에요. 거래를 다시 검토하려면 새 분석을 시작해 주세요.</p>
      </section>}
    </>}
    <details className="analysis-card scope-details"><summary>시연 분석 기간 선택</summary>
      <label className="direct-select-label">은행·카드 원천 조회 기간<select value={period} disabled={busy || !!draft} onChange={e => { setPeriod(e.target.value as "BASELINE" | "FOLLOW_UP"); startKey.current = null; }}>
        <option value="BASELINE">최초 기준 · 2025년 10~12월</option><option value="FOLLOW_UP">후속 변화 · 2026년 1~3월</option>
      </select></label>
      {!draft && <Button variant="text" disabled={busy} onClick={() => void execute(start)}>새 분석 시작하기</Button>}
    </details>
    {draft && <>
      <label className="check-label server-review-confirm">
        <input type="checkbox" checked={excludeRemaining} disabled={busy} onChange={event => setExcludeRemaining(event.target.checked)} />
        <span>남은 검토 항목을 제외하고 확정할게요</span>
      </label>
    </>}
    {footer("저장하고 돌아가기", () => onDetailsChange(false), busy)}
  </>;

  return <>
    <h1 className="analysis-title">우리 가족이<br />매달 모을 수 있는 돈은</h1>
    <BigNumber size="hero" value={result ? (result.monthlyAvailableKrw / 10000).toLocaleString("ko-KR", { maximumFractionDigits: 2 }) : "—"} unit="만 원 / 월" />
    {result && <section aria-label={draft ? "선택에 따른 예상 결과" : "서버 확정 결과"}>{renderSummary(result)}</section>}
    {draft && <p className="small muted">선택한 내역을 반영한 예상 금액이에요. 최종 금액은 확정할 때 서버에서 검증해요.</p>}
    {draft && !preview && <Notice warning>공개되지 않은 거래 금액이 있어 예상 금액을 계산할 수 없어요.</Notice>}
    {(draft || confirmed) && <div className="finance-review-entry">
      <Button variant="secondary" onClick={() => onDetailsChange(true)}>소득·지출 내역 확인하기</Button>
      {pending > 0 && <span className="finance-review-badge">검토 필요 {pending}건</span>}
    </div>}
    {error && <div role="alert"><Notice warning>{error}</Notice></div>}
    {!draft && (!confirmed || !onContinue) && footer(busy ? "서버 확인 중…" : "가구 재무 분석하기", () => void execute(start), busy)}
    {!draft && confirmed && onContinue && footer("다음", () => void execute(async () => {
      const [{ items }, dashboard] = await Promise.all([api.children(), api.dashboard()]);
      if (active.current) onContinue(confirmed, items, dashboard);
    }), busy)}
    {draft && <>
      {!canConfirm && <Notice>가구 재무 분석은 모임장이 확정할 수 있어요.</Notice>}
      {footer(busy ? "서버 처리 중…" : "이 결과로 확정하기", () => void execute(confirm), busy || !canConfirm)}
    </>}
  </>;
}

function message(error: unknown) {
  if (error instanceof FinanceApiError && ["DRAFT_EXPIRED", "REVISION_CONFLICT", "STALE_CONTEXT"].includes(error.code)) {
    return "검토안이 만료되었거나 권한·버전이 바뀌었어요. 페이지를 새로고침한 뒤 새 분석을 시작해 주세요.";
  }
  return error instanceof Error ? error.message : "서버 요청에 실패했어요.";
}
