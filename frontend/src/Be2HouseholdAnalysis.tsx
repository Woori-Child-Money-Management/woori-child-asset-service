import { useEffect, useRef, useState } from "react";
import { be2Api, type Be2Analysis, type Be2Decision, type Be2Draft } from "./be2-api";
import { Button, Card, Notice } from "./components";
import { money, type Parent } from "./model";

type Props = {
  family: string;
  actor: Parent;
  onContinue: (analysis: Be2Analysis) => void;
};

export default function Be2HouseholdAnalysis({ family, actor, onContinue }: Props) {
  const [analysis, setAnalysis] = useState<Be2Analysis>();
  const [draft, setDraft] = useState<Be2Draft>();
  const [decisions, setDecisions] = useState<Record<string, Be2Decision>>({});
  const [excludeRemaining, setExcludeRemaining] = useState(false);
  const [error, setError] = useState("");
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const startKey = useRef("");
  const confirmAttempt = useRef<{ signature: string; key: string } | undefined>(undefined);
  const remaining = draft?.reviewGroups.some((group) =>
    group.classification === "REVIEW_REQUIRED" && !decisions[group.groupId]);

  useEffect(() => {
    const abort = new AbortController();
    be2Api.latest(actor, family, abort.signal).then(({ analysis: latest }) => {
      if (!abort.signal.aborted) setAnalysis(latest ?? undefined);
    }).catch((cause: unknown) => {
      if (!abort.signal.aborted) setError(message(cause));
    }).finally(() => {
      if (!abort.signal.aborted) setLoading(false);
    });
    return () => abort.abort();
  }, [actor, family]);

  async function start() {
    setBusy(true);
    setError("");
    try {
      startKey.current ||= crypto.randomUUID();
      const result = await be2Api.start(actor, family, startKey.current);
      startKey.current = "";
      if ("reasonCode" in result) {
        setError(`분석에 필요한 모의 금융정보를 확보하지 못했어요. 동의와 모의 데이터 상태를 확인해 주세요. (${result.reasonCode})`);
        return;
      }
      setDraft(result);
      setAnalysis(undefined);
      setDecisions({});
      setExcludeRemaining(false);
    } catch (cause) {
      setError(message(cause));
    } finally {
      setBusy(false);
    }
  }

  async function confirm() {
    if (!draft) return;
    setBusy(true);
    setError("");
    const signature = JSON.stringify([draft.analysisId, draft.draftVersion, decisions, excludeRemaining]);
    if (confirmAttempt.current?.signature !== signature) {
      confirmAttempt.current = { signature, key: crypto.randomUUID() };
    }
    try {
      setAnalysis(await be2Api.confirm(actor, family, draft, decisions, excludeRemaining, confirmAttempt.current.key));
      setDraft(undefined);
    } catch (cause) {
      setError(message(cause));
    } finally {
      setBusy(false);
    }
  }

  return (
    <>
      <h1 className="analysis-title">가구 재무 분석</h1>
      <p className="signup-lead">동의한 시연용 은행 거래와 카드 청구 자료를 분석해요.</p>
      {loading && <p role="status">확정된 분석을 찾고 있어요.</p>}
      {error && <Notice warning>{error}</Notice>}
      {analysis && (
        <Card className="analysis-card">
          <p>분석 기간 {analysis.analysisMonths.join(" · ")}</p>
          <p>월평균 소득 {money(analysis.monthlyAvgIncomeKrw)}</p>
          <p>월평균 고정지출 {money(analysis.monthlyAvgFixedExpenseKrw)}</p>
          <strong>월 여유액 {money(analysis.monthlyAvailableKrw)}</strong>
        </Card>
      )}
      {draft && (
        <Card className="analysis-card">
          <p>분석 기간 {draft.analysisMonths.join(" · ")}</p>
          {draft.reviewGroups.map((group) => (
            <div key={group.groupId} className="analysis-rows">
              <p>{group.label} · {group.itemCount}건{group.totalKrw === null ? "" : ` · ${money(group.totalKrw)}`}</p>
              {group.totalKrw !== null && ["INCLUDE_OR_EXCLUDE", "EXCLUDE_ONLY"].includes(group.decisionMode) && (
                <label>
                  분석 반영
                  <select disabled={busy} value={decisions[group.groupId] ?? ""}
                    onChange={(event) => {
                      const value = event.target.value as Be2Decision | "";
                      setDecisions((previous) => {
                        const next = { ...previous };
                        if (value) next[group.groupId] = value;
                        else delete next[group.groupId];
                        return next;
                      });
                    }}>
                    <option value="">기본 분류 사용</option>
                    {group.decisionMode === "INCLUDE_OR_EXCLUDE" && <option value="INCLUDE">포함</option>}
                    <option value="EXCLUDE">제외</option>
                  </select>
                </label>
              )}
            </div>
          ))}
          {remaining && <label className="check-label">
            <input type="checkbox" disabled={busy} checked={excludeRemaining}
              onChange={(event) => setExcludeRemaining(event.target.checked)} />
            선택하지 않은 검토 항목은 제외할게요.
          </label>}
        </Card>
      )}
      {!loading && (
        analysis ? <Button onClick={() => onContinue(analysis)}>목표 설정으로</Button>
          : draft ? <Button disabled={busy || (!!remaining && !excludeRemaining)} onClick={() => void confirm()}>분석 확정하기</Button>
            : <Button disabled={busy} onClick={() => void start()}>재무 분석 시작하기</Button>
      )}
      {draft && error && <Button variant="secondary" disabled={busy} onClick={() => void start()}>새로 분석하기</Button>}
    </>
  );
}

function message(cause: unknown) {
  return cause instanceof Error ? cause.message : "재무 분석 요청을 처리하지 못했어요.";
}
