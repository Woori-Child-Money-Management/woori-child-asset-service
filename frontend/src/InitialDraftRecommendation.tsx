import { useRef, useState } from "react";
import { Button, Card, Notice } from "./components";
import { financeApi, type AppliedInitialPlan, type DraftCandidate, type DraftPreview, type DraftRecommendation, type GoalDraft, type ServerFamily } from "./be2FinanceApi";
import { money } from "./model";

export default function InitialDraftRecommendation({ draft, family }: { draft: GoalDraft; family: ServerFamily }) {
  const api = financeApi(family.guardianId, family.familyId);
  const [run, setRun] = useState<DraftRecommendation | null>(null);
  const [productNames, setProductNames] = useState<Record<string, string>>({});
  const [preview, setPreview] = useState<DraftPreview | null>(null);
  const [applied, setApplied] = useState<AppliedInitialPlan | null>(null);
  const request = useRef<{ simulationId: string; key: string } | null>(null);
  const [pending, setPending] = useState(false);
  const [error, setError] = useState("");

  async function recommend() {
    setPending(true);
    setError("");
    setRun(null);
    setPreview(null);
    try {
      const result = await api.recommendDraft(draft);
      setRun(result);
      const productIds = [...new Set(result.topPortfolios.flatMap(({ items }) => items.map(({ productId }) => productId)))];
      const details = await Promise.allSettled(productIds.map((id) => api.productDetail(id)));
      setProductNames(Object.fromEntries(details.flatMap((detail) => detail.status === "fulfilled"
        ? [[detail.value.summary.productId, detail.value.summary.productName]] : [])));
    } catch (problem) {
      setError(problem instanceof Error ? problem.message : "추천을 불러올 수 없어요.");
    } finally {
      setPending(false);
    }
  }

  async function compare(result: DraftRecommendation, candidate: DraftCandidate) {
    setPending(true);
    setError("");
    setPreview(null);
    try {
      setPreview(await api.previewDraft(draft, result, candidate));
    } catch (problem) {
      setError(problem instanceof Error ? problem.message : "미리보기를 불러올 수 없어요.");
    } finally {
      setPending(false);
    }
  }

  async function confirm(result: DraftPreview) {
    if (!result.canConfirm || pending || applied) return;
    if (request.current?.simulationId !== result.simulationId) {
      request.current = { simulationId: result.simulationId, key: crypto.randomUUID() };
    }
    setPending(true);
    setError("");
    try {
      setApplied(await api.confirmDraft(draft, result.simulationId, request.current.key));
    } catch (problem) {
      setError(problem instanceof Error ? problem.message : "계획을 확정할 수 없어요.");
    } finally {
      setPending(false);
    }
  }

  if (applied || draft.status === "CONFIRMED") {
    return <Notice>최초 포트폴리오를 확정했어요. 대시보드에서 확인할 수 있어요.</Notice>;
  }

  return (
    <Card className="flow-card">
      <h2>상품 추천·미리보기</h2>
      <Button disabled={pending} onClick={() => void recommend()}>저장한 작성안으로 추천받기</Button>
      {pending && <p role="status">서버에서 계산 중이에요.</p>}
      {error && <Notice warning>{error}</Notice>}
      {run && <h3>추천 상품 목록 · {run.topPortfolios.length}개 안</h3>}
      {run && run.topPortfolios.length === 0 && <Notice>조건에 맞는 추천안이 없어요.</Notice>}
      {run && run.topPortfolios.map((candidate) => (
        <div key={candidate.candidateId}>
          <p>추천 {candidate.rank}안 · 예상 {money(candidate.expectedAmountKrw)}</p>
          <ul>
            {candidate.items.map((item) => <li key={`${item.productId}:${item.optionCode}`}>
              {productNames[item.productId] ?? item.catalogKey} · 월 {money(item.monthlyAmountKrw)}
            </li>)}
          </ul>
          <Button variant="secondary" disabled={pending || !candidate.canApply}
            onClick={() => void compare(run, candidate)}>미리보기</Button>
        </div>
      ))}
      {preview && <div aria-live="polite">
        <p>월 납입액 {money(preview.allocatedKrw)}</p>
        {preview.expectedAmountKrw !== null && <p>목표일 예상액 {money(preview.expectedAmountKrw)}</p>}
        {preview.shortfallKrw !== null && <p>목표 부족액 {money(preview.shortfallKrw)}</p>}
        {preview.canConfirm && <Button disabled={pending} onClick={() => void confirm(preview)}>계획 확정하기</Button>}
        {!preview.canConfirm && <Notice warning>이 미리보기는 확정 조건을 충족하지 않았어요.</Notice>}
      </div>}
    </Card>
  );
}
