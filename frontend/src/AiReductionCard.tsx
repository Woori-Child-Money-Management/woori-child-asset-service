import { AgentCard, AgentCompareRow, Button } from "./components";
import type { ReviewOption } from "./be4ReviewApi";
import { manWon, manWonParts } from "./man-won";
import { won } from "./model";

/** Display labels only; the proposal amounts and preview action come from the existing flow. */
function productLabel(name: string) {
  if (name.includes("단기채권")) return { name: "단기채권펀드", description: name };
  if (name === "WON 통장") return { name, description: "입출금" };
  if (name.includes("자유적금")) return { name: "자유적금", description: name };
  return { name, description: "" };
}

export default function AiReductionCard({ option, disabled, onSelect, selectLabel, householdMonthly, showForecast }: {
  option: ReviewOption; disabled?: boolean; onSelect?: () => void; selectLabel: string;
  householdMonthly?: number; showForecast: boolean;
}) {
  const c = option.comparison;
  const [monthly, unit] = manWonParts(c.afterMonthlyKrw);
  const reduction = c.beforeMonthlyKrw - c.afterMonthlyKrw;
  const forecastChange = c.beforeExpectedAmountKrw != null && c.afterExpectedAmountKrw != null
    ? c.afterExpectedAmountKrw - c.beforeExpectedAmountKrw : null;
  // The compact forecast is explicitly approximate. Exact values remain in the preview.
  const forecast = c.afterExpectedAmountKrw == null ? "—"
    : `약 ${manWon(Math.round(c.afterExpectedAmountKrw / 10_000) * 10_000)}`;
  const forecastDelta = forecastChange == null || forecastChange === 0 ? null
    : `${forecastChange < 0 ? "−" : "+"}${manWon(Math.abs(forecastChange) < 10_000
      ? Math.abs(forecastChange) : Math.round(Math.abs(forecastChange) / 10_000) * 10_000)}`;

  return <section className="ai-proposal-frame" aria-label="AI 맞춤 제안">
    <AgentCard className="ai-proposal-card" title="AI 맞춤안">
      <div className="ai-proposal-monthly" aria-label={`현재 ${manWon(c.beforeMonthlyKrw)}에서 ${manWon(c.afterMonthlyKrw)}으로 변경`}>
        <span>매달 넣는 돈</span>
        <div><strong>{monthly}<small>{unit}</small></strong>
          {reduction > 0 && <b className="ai-proposal-reduction">−{manWon(reduction)}</b>}
        </div>
      </div>
      {showForecast && <div className="ai-proposal-forecast">
        <span>목표일 예상</span>
        <div><b title={c.afterExpectedAmountKrw == null ? undefined : manWon(c.afterExpectedAmountKrw)}>{forecast}</b>
          {forecastDelta && <small title={`현재 대비 ${manWon(Math.abs(forecastChange!))} ${forecastChange! < 0 ? "감소" : "증가"}`}>{forecastDelta}</small>}
        </div>
      </div>}
      {householdMonthly != null && householdMonthly > c.beforeMonthlyKrw && <AgentCompareRow label="가구 전체 매달 넣는 돈"
        after={manWon(householdMonthly - c.beforeMonthlyKrw + c.afterMonthlyKrw)} />}
      <div className="ai-proposal-products">
        <details className="ai-proposal-why">
          <summary><span>상품별로 이렇게 나눠요</span><span>나눈 기준 <span aria-hidden="true">›</span></span></summary>
          <p>{c.explanation}</p>
        </details>
        <ul>
          {[...c.changes, ...(c.kept ?? [])].map((item, index) => {
            const label = productLabel(item.productName ?? `상품 ${index + 1}`);
            const cut = item.beforeMonthlyKrw - item.afterMonthlyKrw;
            return <li key={item.planItemId}>
              <div><strong>{label.name}</strong>{label.description && <small title={label.description}>{label.description}</small>}</div>
              <div><b>{won(item.afterMonthlyKrw)}</b><small>{cut > 0 ? `−${won(cut)}` : "유지"}</small></div>
            </li>;
          })}
        </ul>
      </div>
      {onSelect && <Button disabled={disabled || !option.canConfirm} onClick={onSelect}>
        {selectLabel === "이 안으로 결과 미리보기" ? "이 안으로 미리보기" : selectLabel}
      </Button>}
    </AgentCard>
  </section>;
}
