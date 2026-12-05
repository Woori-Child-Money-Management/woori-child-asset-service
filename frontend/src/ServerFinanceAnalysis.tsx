import { useEffect, useMemo, useRef, useState, type ReactNode } from "react";
import { BigNumber, Button, Notice } from "./components";
import { money } from "./model";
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
const classification = { INCLUDED: "포함", EXCLUDED: "제외", REVIEW_REQUIRED: "검토 필요" };

export default function ServerFinanceAnalysis({ guardianId, familyId, footer, renderSummary, onContinue, followUpDraftId, onFollowUpConfirmed }: {
  guardianId: string;
  familyId: string;
  footer: FlowProps["footer"];
  renderSummary: (confirmed: ConfirmedAnalysis) => ReactNode;
  followUpDraftId?: string;
  onFollowUpConfirmed?: (analysisId: string) => void;
  onContinue?: (confirmed: ConfirmedAnalysis, children: RegisteredChild[], dashboard: DashboardSummary) => void;
}) {
  const api = useMemo(() => financeApi(guardianId, familyId), [guardianId, familyId]);
  const [period, setPeriod] = useState<"BASELINE" | "FOLLOW_UP">(followUpDraftId ? "FOLLOW_UP" : "BASELINE");
  const [canConfirm, setCanConfirm] = useState(false);
  const [connectedGuardianCount, setConnectedGuardianCount] = useState<number>();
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
      .then(async ([{ analysis }, family]) => {
        if (!controller.signal.aborted) {
          setConfirmed(analysis);
          setCanConfirm(family.myRole === "OWNER");
          setConnectedGuardianCount(family.members.filter((member) => member.membershipStatus === "ACTIVE").length);
          if (followUpDraftId) {
            const pending = await api.readAnalysisDraft(followUpDraftId, controller.signal);
            if (!controller.signal.aborted) setDraft(pending);
          }
        }
      })
      .catch((reason: unknown) => { if (!controller.signal.aborted) setError(message(reason)); })
      .finally(() => { if (!controller.signal.aborted) setBusy(false); });
    return () => {
      active.current = false;
      controller.abort();
    };
  }, [api, followUpDraftId]);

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
    if (draft.analysisId === followUpDraftId) onFollowUpConfirmed?.(result.analysisId);
  }

  return (
    <>
      <h1 className="analysis-title">우리 가족이<br />매달 모을 수 있는 돈은</h1>
      {!draft && connectedGuardianCount !== undefined && (
        <section className="analysis-card" aria-label="가족 연결 현황">
          <strong>가족에 연결된 보호자 {connectedGuardianCount}명</strong>
          <p>실제 분석 범위는 각 보호자의 마이데이터 수집·분석 및 가족 공유 동의에 따라 달라져요.</p>
        </section>
      )}
      <BigNumber size="hero"
        value={confirmed ? (confirmed.monthlyAvailableKrw / 10000).toLocaleString("ko-KR", { maximumFractionDigits: 2 }) : "—"}
        unit="만 원 / 월" />
      {confirmed && (
        <section aria-label="서버 확정 결과">{renderSummary(confirmed)}</section>
      )}
      <details className="analysis-card scope-details"><summary>시연 분석 기간 선택</summary>
        <label className="direct-select-label">은행·카드 원천 조회 기간<select value={period} disabled={busy || !!draft} onChange={(e) => { setPeriod(e.target.value as "BASELINE" | "FOLLOW_UP"); startKey.current = null; }}>
          <option value="BASELINE">최초 기준 · 2025년 10~12월</option><option value="FOLLOW_UP">후속 변화 · 2026년 1~3월</option>
        </select></label>
        <p>실제 DB의 해당 기간 내역을 다시 수집해요. 후속 관리는 최초 분석·계획 확정 후 다음 기간의 분석을 확정하면 시작해요.</p>
        <p>검토 항목은 포함·제외를 직접 선택해 주세요. 가족 전체 분석에는 각 보호자의 동의와 공유가 필요해요.</p>
        {!draft && confirmed && onContinue && (
          <Button variant="text" disabled={busy} onClick={() => void execute(start)}>새 분석 시작하기</Button>
        )}
      </details>
      {error && <div role="alert"><Notice warning>{error}</Notice></div>}
      {!draft && (!confirmed || !onContinue) && footer(busy ? "서버 확인 중…" : "가구 재무 분석하기", () => void execute(start), busy)}
      {!draft && confirmed && onContinue && footer("다음", () => void execute(async () => {
        const [{ items }, dashboard] = await Promise.all([api.children(), api.dashboard()]);
        if (active.current) onContinue(confirmed, items, dashboard);
      }), busy)}
      {draft && (
        <>
          <div className="section-heading"><h2>우리 가족의 소득과 지출</h2><span>분석 전 확인</span></div>
          <p className="signup-lead">{draft.analysisMonths.join(" · ")} 내역을 확인해 주세요.</p>
          {draft.warnings.length > 0 && <Notice>검토가 필요한 데이터가 있어요. 거래 내역을 확인해 주세요.</Notice>}
          {draft.reviewGroups.map((group) => (
            <details className="analysis-card server-review-group" key={group.groupId} open={group.classification === "REVIEW_REQUIRED" ? true : undefined}>
              <summary><strong>{group.label}</strong><span className="analysis-pill">{classification[group.classification]}</span></summary>
              <p className="small muted">{group.category === "INCOME" ? "소득" : "고정지출"} · {classification[group.classification]}
                {" · "}{group.itemCount}건{group.totalKrw !== null && ` · ${money(group.totalKrw)}`}</p>
              {(group.decisionMode === "INCLUDE_OR_EXCLUDE" || group.decisionMode === "EXCLUDE_ONLY") && (
                <label className="direct-select-label">
                  반영 여부{" "}
                  <select disabled={busy} value={choices[group.groupId] ?? ""} onChange={(event) => {
                    const action = event.target.value;
                    setChoices((current) => {
                      const next = { ...current };
                      if (action === "INCLUDE" || action === "EXCLUDE") next[group.groupId] = action;
                      else delete next[group.groupId];
                      return next;
                    });
                  }}>
                    <option value="">기본 상태 유지</option>
                    {group.decisionMode === "INCLUDE_OR_EXCLUDE" && <option value="INCLUDE">포함</option>}
                    <option value="EXCLUDE">제외</option>
                  </select>
                </label>
              )}
              {group.transferId && group.decisionMode === "RELEASE_TRANSFER" && (
                <Button variant="text" disabled={busy} onClick={() => void execute(() => release(group.transferId!))}>
                  내부이체 판단 해제
                </Button>
              )}
              <Button variant="text" disabled={busy} onClick={() => void execute(() => readTransactions(group, false))}>
                거래 보기
              </Button>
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
            </details>
          ))}
          <label className="check-label server-review-confirm">
            <input type="checkbox" checked={excludeRemaining} disabled={busy}
              onChange={(event) => setExcludeRemaining(event.target.checked)} /><span>남은 검토 항목을 제외하고 확정할게요</span>
          </label>
          {!canConfirm && <Notice>가구 재무 분석은 모임장이 확정할 수 있어요.</Notice>}
          {footer(busy ? "서버 처리 중…" : "가구 재무 분석 확정하기", () => void execute(confirm), busy || !canConfirm)}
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
