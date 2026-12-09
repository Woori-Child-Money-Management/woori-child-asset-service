import { demoEnabled } from "./demo-mode";
import { createUuid } from "./uuid";
import { useEffect, useLayoutEffect, useMemo, useRef, useState, type ReactNode } from "react";
import { Button, Icon, Notice } from "./components";
import { money } from "./model";
import { manWon } from "./man-won";
import type { FlowProps } from "./Registration";
import {
  financeApi,
  FinanceApiError,
  previewTotals,
  reviewSelection,
  type AnalysisTotals,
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

export default function ServerFinanceAnalysis({ guardianId, familyId, footer, renderSummary, startFresh = false, onContinue, onViewPlan, followUpDraft, onFollowUpConfirmed }: {
  guardianId: string;
  familyId: string;
  footer: FlowProps["footer"];
  renderSummary: (totals: AnalysisTotals) => ReactNode;
  startFresh?: boolean;
  followUpDraft?: AnalysisDraft;
  onFollowUpConfirmed?: () => void;
  onContinue?: (confirmed: ConfirmedAnalysis, children: RegisteredChild[], dashboard: DashboardSummary) => void;
  onViewPlan?: (childId: string) => void;
}) {
  const api = useMemo(() => financeApi(guardianId, familyId), [guardianId, familyId]);
  const [canConfirm, setCanConfirm] = useState(false);
  const [readiness, setReadiness] = useState<AnalysisReadiness>();
  const canStart = Boolean(readiness?.owner && readiness.guardianCount >= 2
    && readiness.readyGuardianCount === readiness.guardianCount);
  const [confirmed, setConfirmed] = useState<ConfirmedAnalysis | null>(null);
  const [draft, setDraft] = useState<AnalysisDraft | null>(followUpDraft ?? null);
  const [choices, setChoices] = useState<Record<string, Selection["action"]>>({});
  const [transactions, setTransactions] = useState<Record<string, Transactions>>({});
  const [openTransactions, setOpenTransactions] = useState<Record<string, boolean>>({});
  const transactionVersion = useRef(0);
  const [reviewing, setReviewing] = useState(false);
  const reviewStage = useRef<HTMLDivElement>(null);
  useLayoutEffect(() => {
    if (!reviewing) return;
    // The phone's main area scrolls independently of the browser window.
    reviewStage.current?.closest<HTMLElement>(".main")?.scrollTo({ top: 0, left: 0, behavior: "instant" });
  }, [reviewing]);
  const [reviewedGroups, setReviewedGroups] = useState<{ groupId: string; label: string; action: Selection["action"] }[]>([]);
  const [partnerName, setPartnerName] = useState("");
  const [sourceCount, setSourceCount] = useState(0);
  const autoStarted = useRef(false);
  const [busy, setBusy] = useState(true);
  const [error, setError] = useState("");
  const active = useRef(true);
  const startKey = useRef<string | null>(null);
  const confirmKey = useRef<{ signature: string; key: string } | null>(null);

  useEffect(() => {
    active.current = true;
    const controller = new AbortController();
    Promise.all([api.latest(controller.signal), api.analysisReadiness(controller.signal),
      api.family(controller.signal), api.consents(controller.signal)])
      .then(([{ analysis }, ready, family, saved]) => {
        if (!controller.signal.aborted) {
          setPartnerName(family.members.find((member) => member.guardianId !== guardianId)?.displayName ?? "");
          setSourceCount(saved.items.find((consent) => consent.status === "ACTIVE"
            && consent.consentType === "MYDATA_CONNECTION")?.scope.sources?.length ?? 0);
          setConfirmed(startFresh && ready.owner ? null : analysis);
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
  }, [api, guardianId, startFresh]);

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

  useEffect(() => {
    if (autoStarted.current || !readiness?.owner || !canStart || draft || confirmed || busy || error) return;
    autoStarted.current = true;
    void execute(start);
  });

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
    transactionVersion.current++;
    setDraft(value);
    setChoices({});
    setTransactions({});
    setOpenTransactions({});
    setReviewing(false);
    confirmKey.current = null;
  }

  async function refreshReadiness() {
    const updated = await api.analysisReadiness();
    if (active.current) setReadiness(updated);
  }

  async function start() {
    if (!canStart) return;
    const key = startKey.current ??= createUuid();
    const result = await (demoEnabled ? api.startPeriod(key, "BASELINE") : api.start(key));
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
    const version = transactionVersion.current;
    const previous = transactions[group.groupId];
    const result = await api.transactions(draft.analysisId, group.groupId, more ? previous?.nextCursor : null);
    if (!active.current || version !== transactionVersion.current) return;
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
      // 공유되지 않아 고를 수 없는 검토 항목만 남았을 때 제외하고 확정해요.
      excludeRemainingReviewRequired: draft.reviewGroups.some((group) => group.classification === "REVIEW_REQUIRED"
        && !choices[group.groupId]),
    };
    const signature = JSON.stringify([draft.analysisId, body]);
    if (confirmKey.current?.signature !== signature) {
      confirmKey.current = { signature, key: createUuid() };
    }
    const result = await api.confirm(draft.analysisId, confirmKey.current.key, body);
    if (!active.current) return;
    if (followUpDraft?.analysisId === result.analysisId && onFollowUpConfirmed) {
      onFollowUpConfirmed();
      return;
    }
    setReviewedGroups(draft.reviewGroups.filter((group) => group.classification === "REVIEW_REQUIRED" && choices[group.groupId])
      .map((group) => ({ groupId: group.groupId, label: group.label, action: choices[group.groupId] })));
    setConfirmed(result);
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
      <h1 className="analysis-title plan-wait-title"><span>모임장</span>이 <span>계획</span>을<br />준비하고 있어요</h1>
      <p className="plan-wait-description">모임장이 분석과 포트폴리오 확정을 마치면<br />저장된 계획을 볼 수 있어요.</p>
      {error && <div role="alert"><Notice warning>{error}</Notice></div>}
      {footer("확정 포트폴리오 확인", () => void execute(openConfirmedPlan), busy)}
    </>;
  }

  const estimate = draft ? previewTotals(draft, choices) : null;
  const summary = estimate ?? confirmed;
  const pendingReview = draft?.reviewGroups.filter((group) => group.classification === "REVIEW_REQUIRED") ?? [];
  const selectable = (group: ReviewGroup) => group.totalKrw !== null
    && (group.decisionMode === "INCLUDE_OR_EXCLUDE" || group.decisionMode === "EXCLUDE_ONLY");
  const pendingCount = pendingReview.filter((group) => selectable(group) && !choices[group.groupId]).length;
  const alertBox = error && <div role="alert"><Notice warning>{error}</Notice></div>;

  // R04-W: 상대 보호자의 동의를 기다리는 화면 (분석 시작 화면 대신)
  if (!draft && !confirmed && readiness?.owner && !canStart) {
    const partnerReady = readiness.readyGuardianCount >= readiness.guardianCount && readiness.guardianCount >= 2;
    const name = partnerName || "가족";
    return <>
      <h1 className="signup-title">{readiness.guardianCount < 2 ? "가족의 초대 수락을" : "배우자 동의를"}<br />
        <span>기다리고 있어요</span></h1>
      <p className="signup-lead">{name}님이 동의하면 바로 분석 결과를 보여드려요.</p>
      <ul className="consent-wait-list" aria-label="동의 현황">
        <li className="is-done">
          <span className="consent-wait-mark" aria-hidden="true"><Icon name="check" size={14} /></span>
          <span><strong>나</strong><small>{sourceCount ? `은행·카드 ${sourceCount}곳 연결` : "금융정보 연결"}</small></span>
          <b>동의 완료</b>
        </li>
        <li className={partnerReady ? "is-done" : ""}>
          <span className="consent-wait-mark" aria-hidden="true">{partnerReady && <Icon name="check" size={14} />}</span>
          <span><strong>{partnerName || "가족"}</strong><small>배우자</small></span>
          <b>{partnerReady ? "동의 완료" : "기다리는 중"}</b>
        </li>
      </ul>
      <p className="signup-note">두 사람 모두 동의해야 우리 가족의 소득과 지출을 함께 분석할 수 있어요. 동의가 끝나면 이 화면에서 바로 이어져요.</p>
      {alertBox}
      {footer(busy ? "확인 중…" : "동의 상태 다시 확인", () => void execute(refreshReadiness), busy)}
    </>;
  }

  // 둘 다 동의했으면 분석 시작 화면 없이 바로 분석해요.
  if (!draft && !confirmed) {
    return <>
      <h1 className="signup-title">우리 가족의 소득과<br /><span>지출을 분석하고 있어요</span></h1>
      {!error && <p className="signup-lead" role="status">연결한 은행·카드 내역을 정리하고 있어요.</p>}
      {alertBox}
      {error && footer(busy ? "분석 중…" : "다시 분석하기", () => void execute(start), busy || !canStart)}
    </>;
  }

  // R06: 확인이 필요한 내역 검토
  if (draft && reviewing) {
    const autoGroups = draft.reviewGroups.filter((group) => group.classification !== "REVIEW_REQUIRED");
    return <div className="server-review-stage" ref={reviewStage}>
      <h1 className="signup-title">우리 가족의<br />소득과 지출</h1>
      <div className="review-ask-head">
        <strong>확인이 필요해요</strong>
        <strong role="status" className={pendingCount ? "is-left" : ""}>{pendingCount ? `${pendingCount}건 남았어요` : "다 골랐어요"}</strong>
      </div>
      {draft.preview.summaryOnly && <p className="review-ask-sub">
        내 거래의 검토 항목만 선택할 수 있어요. 상대 보호자의 거래는 자동 분류 결과가 반영돼요.
      </p>}
      {pendingReview.map((group) => {
        const income = group.category === "INCOME";
        const selected = choices[group.groupId];
        const canSelect = selectable(group);
        const excludeOnly = group.decisionMode === "EXCLUDE_ONLY";
        const reason = group.reasonCodes.map((code) => reviewReasons[code]).find(Boolean);
        const detailsOpen = Boolean(openTransactions[group.groupId]);
        const detail = transactions[group.groupId];
        const detailId = `review-transactions-${group.groupId}`;
        function choose(action: Selection["action"]) {
          setChoices((current) => ({ ...current, [group.groupId]: action }));
        }
        return <article key={group.groupId} className="review-ask">
          <div className="review-ask-top">
            <span className="review-ask-icon" aria-hidden="true"><Icon name={income ? "spark" : "home"} size={20} /></span>
            <span><strong>{group.label}</strong><small>{income ? "소득" : "고정지출"} · 거래 {group.itemCount}건</small></span>
            <strong>{group.totalKrw === null ? "금액 비공개" : manWon(group.totalKrw)}</strong>
          </div>
          {group.totalKrw !== null ? <>
            <button type="button" className="review-detail-toggle"
              aria-label={`${group.label} ${detailsOpen ? "거래 내역 접기" : "자세히 보기"}`}
              aria-expanded={detailsOpen} aria-controls={detailId} disabled={busy}
              onClick={() => {
                setOpenTransactions((current) => ({ ...current, [group.groupId]: !detailsOpen }));
                if (!detailsOpen) {
                  setTransactions((current) => {
                    const next = { ...current };
                    delete next[group.groupId];
                    return next;
                  });
                  void execute(() => readTransactions(group, false));
                }
              }}>
              {detailsOpen ? "거래 내역 접기" : "자세히 보기"}
              <Icon name="arrow" size={16} />
            </button>
            {detailsOpen && <section className="review-transaction-details" id={detailId}
              aria-label={`${group.label} 거래 내역`} aria-busy={busy}>
              {!detail && busy && <p role="status">거래 내역을 불러오고 있어요.</p>}
              {detail && !detail.items.length && <p>조회된 거래 내역이 없어요.</p>}
              {detail && <ul>{detail.items.map((item) => <li key={item.itemId}>
                <span><time>{item.transactionDate}</time><strong>{item.label}</strong></span>
                <b>{item.amountKrw === null ? "금액 비공개" : money(item.amountKrw)}</b>
              </li>)}</ul>}
              {detail?.nextCursor && <Button variant="text" disabled={busy}
                onClick={() => void execute(() => readTransactions(group, true))}>
                {busy ? "불러오는 중…" : "거래 더 보기"}
              </Button>}
            </section>}
          </> : <p className="review-ask-sub">공유 권한이 없어 거래 상세를 볼 수 없어요.</p>}
          {!canSelect ? <p className="review-ask-sub">공유되지 않은 금액이라 이번 계산에서는 빼고 확정해요.</p>
            : excludeOnly ? <>
              <p className="review-ask-q">빼고 계산할까요?</p>
              <p className="review-ask-sub">{reason ?? "중복이나 정정 거래로 보여서 빼는 것만 할 수 있어요."}</p>
            </> : <>
              <p className="review-ask-q">{income ? "매달 들어오는 소득이 맞나요?" : "매달 나가는 고정지출이 맞나요?"}</p>
              <p className="review-ask-sub">{income ? "맞으면 매달 모을 수 있는 돈에 더해 계산해요." : "맞으면 매달 모을 수 있는 돈에서 빼고 계산해요."}</p>
            </>}
          {canSelect && <div className="review-ask-actions" role="group" aria-label={`${group.label} 반영 여부`}>
            {!excludeOnly && <button type="button" aria-pressed={selected === "INCLUDE"} disabled={busy}
              onClick={() => choose("INCLUDE")}>맞아요</button>}
            <button type="button" aria-pressed={selected === "EXCLUDE"} disabled={busy}
              onClick={() => choose("EXCLUDE")}>{excludeOnly ? "빼기" : "아니에요"}</button>
          </div>}
        </article>;
      })}
      {autoGroups.length > 0 && <details className="review-auto">
        <summary>
          <span><strong>자동으로 정리한 내역 {autoGroups.length}건</strong>
            <small>{autoGroups.map(({ label }) => label).join(" · ")}</small></span>
        </summary>
        {autoGroups.map(renderReviewGroup)}
      </details>}
      {!canConfirm && <Notice>가구 재무 분석은 모임장이 확정할 수 있어요.</Notice>}
      {alertBox}
      {footer(busy ? "확정하는 중…" : "이 결과로 확정하기", () => void execute(confirm), busy || !canConfirm || pendingCount > 0)}
    </div>;
  }

  // R05 분석 결과(예상) · R07 확정 완료
  return (
    <>
      <h1 className="analysis-title">우리 가족이<br />매달 모을 수 있는 돈은</h1>
      {summary && <>
        <p className="analysis-hero">
          <span>{Math.round(summary.monthlyAvailableKrw / 10000).toLocaleString("ko-KR")}</span>
          <small>만 원 / 월</small>
          {estimate && <b>예상</b>}
        </p>
        <section aria-label={estimate ? "선택에 따른 예상 결과" : "확정 결과"} aria-live={estimate ? "polite" : undefined}>
          {renderSummary(summary)}
        </section>
      </>}
      {draft && pendingCount > 0 && <p className="analysis-pending">
        <span aria-hidden="true" />
        <span><strong>확인이 필요한 내역이 {pendingCount}건 있어요.</strong><br />골라 주시면 금액을 확정할 수 있어요.</span>
      </p>}
      {!draft && confirmed && reviewedGroups.length > 0 && <details className="review-auto is-confirmed">
        <summary><span><strong>반영한 내역 다시 보기</strong></span></summary>
        <ul>{reviewedGroups.map((group) => <li key={group.groupId}>
          <span>{group.label}</span><b>{group.action === "INCLUDE" ? "반영" : "제외"}</b>
        </li>)}</ul>
      </details>}
      {!draft && confirmed && onContinue && readiness?.owner && (
        <Button variant="text" disabled={busy || !canStart} onClick={() => void execute(start)}>새 분석 시작하기</Button>
      )}
      {alertBox}
      {draft && footer(pendingReview.length ? `내역 확인하기 (${pendingReview.length}건)` : "내역 확인하기",
        () => setReviewing(true), busy)}
      {!draft && confirmed && !onContinue && footer(busy ? "분석 중…" : "가구 재무 분석하기", () => void execute(start), busy || !canStart)}
      {!draft && confirmed && onContinue && footer("다음", () => void execute(async () => {
        const [{ items }, dashboard] = await Promise.all([api.children(), api.dashboard()]);
        if (active.current) onContinue(confirmed, items, dashboard);
      }), busy)}
    </>
  );
}

function message(error: unknown) {
  if (error instanceof FinanceApiError && ["DRAFT_EXPIRED", "REVISION_CONFLICT", "STALE_CONTEXT"].includes(error.code)) {
    return "검토안이 만료되었거나 권한·버전이 바뀌었어요. 페이지를 새로고침한 뒤 새 분석을 시작해 주세요.";
  }
  return error instanceof Error ? error.message : "서버 요청에 실패했어요.";
}
