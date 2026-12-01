import {
  AccentTitle,
  BigNumber,
  Button,
  Card,
  DonutChart,
  Notice,
  OptionCard,
  Pill,
  ProductRow,
} from "./components";
import { money } from "./model";
import type { FlowProps } from "./Registration";
import { designFromPortfolio, wonAmount } from "./plan-calculations";
import { eligibleIncreases, eventIncrease, increasePreview } from "./replan";
import { WonField } from "./PlanControls";
import { directCatalog } from "./plan-catalog";
import { BudgetChart } from "./DirectCharts";

export default function ReplanFlow({
  s,
  update,
  go,
  footer,
  fail,
  save: _save,
  saving: _saving,
}: FlowProps & { save: () => Promise<void>; saving: boolean }) {
  const event = s.surplusEvent,
    plan = s.savedPlan,
    draft = s.replanDraft;
  if (!event || !plan || !draft)
    return (
      <>
        <Notice>저장한 계획에서 제안을 확인해 주세요.</Notice>
        <Button onClick={() => go("home")}>홈으로 돌아가기</Button>
      </>
    );
  const targets = eligibleIncreases(plan, event),
    preview = increasePreview(s);
  const change = (p: Partial<typeof draft>) => update({ replanDraft: { ...draft, ...p } });
  const after = s.draftPortfolio;
  if (s.screen === "replan-products" && after?.design) {
    const before = designFromPortfolio(plan.portfolio);
    const design = after.design;
    const changedIds = directCatalog
      .filter(
        (product) =>
          (before.terms[product.id]?.selected ? before.terms[product.id].monthly : 0) !==
          (design.lines.find((line) => line.productId === product.id)?.monthly ?? 0),
      )
      .map((product) => product.id);
    return (
      <>
        <div className="page-intro">
          <span className="eyebrow">변경 결과 미리보기 · 아직 저장 전</span>
          <h1>
            바뀐 월 납입 구성을
            <br />
            한 번 더 확인해요.
          </h1>
          <p>모든 비중은 변경 후 월 예산을 기준으로 계산했어요.</p>
        </div>
        <BudgetChart amounts={after.amounts} budget={design.budget} />
        <div className="section-heading">
          <h2>변경 후 상품별 구성</h2>
          <span>변경 상품 강조</span>
        </div>
        {design.lines.map((line) => {
          const product = directCatalog.find((item) => item.id === line.productId);
          const changed = changedIds.includes(line.productId);
          return (
            <Card
              className={`readonly-product ${changed ? "replan-changed-product" : ""}`}
              key={line.productId}
            >
              <div className="row">
                <strong>{product?.name ?? line.productId}</strong>
                {changed && <span className="badge push">변경됨</span>}
              </div>
              <div className="summary-line">
                <span>{product?.group ?? "상품"} · 월 예산 대비</span>
                <strong>
                  {wonAmount(line.monthly)} ·{" "}
                  {design.budget
                    ? ((line.monthly / design.budget) * 100).toFixed(1)
                    : "0.0"}
                  %
                </strong>
              </div>
            </Card>
          );
        })}
        <Notice>
          변경 내용은 계획 복사본에만 반영했어요. 최종 확인에서 저장하기 전까지 홈의 기존 계획은
          유지돼요.
        </Notice>
        <Button
          variant="secondary"
          onClick={() => go(draft.mode === "increase" ? "replan-compare" : "products")}
        >
          변경 내용 수정하기
        </Button>
        {footer("계획 한눈에 보기", () => go("approval"))}
      </>
    );
  }
  if (s.screen === "replan-complete") {
    const record = s.changeHistory?.find((h) => h.eventId === event.id);
    const changes = record
      ? directCatalog.filter(
          (p) =>
            (designFromPortfolio(record.after.portfolio).terms[p.id]?.monthly ?? 0) !==
            (designFromPortfolio(record.before.portfolio).terms[p.id]?.monthly ?? 0),
        )
      : [];
    return (
      <>
        <div className="page-intro">
          <span className="eyebrow">모의 변경 완료</span>
          <h1>
            우리 가족의 계획에
            <br />
            새로운 준비를 더했어요.
          </h1>
        </div>
        <Card>
          <h2>월 총 납입액 {money(plan.portfolio.monthly)}</h2>
          {changes.map((p) => (
            <p className="summary-line" key={p.id}>
              {p.name}
              <strong>
                월 {money(designFromPortfolio(plan.portfolio).terms[p.id]?.monthly ?? 0)}
              </strong>
            </p>
          ))}
        </Card>
        <Notice>
          계획만 모의 저장했어요. 실제 상품 가입·납입·거래 또는 공동 승인이 실행된 것은 아니에요.
        </Notice>
        {footer("홈에서 확인하기", () => go("home"))}
      </>
    );
  }
  return (
    <>
      <div className="flow-head">
        <Pill tone="white">잉여자금 변화 · 모의 제안</Pill>
        <AccentTitle
          lines={
            s.screen === "surplus-proposal"
              ? ["늘어난 여유를,", "어떻게 준비해볼까요?"]
              : ["변경 전후를 살펴보고", "추가할 금액을 정해요."]
          }
        />
        <p className="flow-lead">실제 자동 감지가 아닌 시연용 가계 변화예요.</p>
      </div>
      <Card className="flow-card surplus-card">
        <div className="flow-card-head">
          <span>월 잉여액 변화</span>
          <Pill tone="sky">3개월 연속 유지</Pill>
        </div>
        <BigNumber
          size="display"
          value={`+${(eventIncrease(event) / 10000).toLocaleString("ko-KR", { maximumFractionDigits: 2 })}`}
          unit="만 원 / 월"
        />
        <div className="surplus-donut">
          <DonutChart
            label="최근 월 잉여액 중 늘어난 몫"
            size={200}
            thickness={28}
            parts={[
              {
                value: Math.max(0, (event.months[event.months.length - 1]?.amount ?? 0) - event.baseline),
                color: "var(--color-primary)",
                label: "늘어난 여유",
              },
              { value: event.baseline, color: "var(--color-primary-soft)", label: "기존 잉여액" },
            ]}
          >
            <strong className="recommend-donut-value">
              {money(event.months[event.months.length - 1]?.amount ?? 0)}
            </strong>
            <small>최근 월 잉여액</small>
          </DonutChart>
        </div>
        <div className="product-rows">
          <ProductRow
            color="var(--color-primary)"
            name="늘어난 여유"
            description="3개월 중 가장 적게 늘어난 금액"
            amount={`+${money(eventIncrease(event))}`}
          />
          <ProductRow
            color="var(--color-primary-soft)"
            name="기존 잉여액"
            description="직전 확정 분석의 월 잉여액"
            amount={money(event.baseline)}
          />
        </div>
        <div className="surplus-trend">
          {event.months.map((m, n) => (
            <div key={m.label} className={n === event.months.length - 1 ? "is-current" : ""}>
              <small>{m.label}</small>
              <strong>+{money(m.amount - event.baseline)}</strong>
            </div>
          ))}
        </div>
        <p className="flow-card-text">월 20만 원 이상 증가가 3개월 연속 유지된 시연 상황이에요.</p>
      </Card>
      {s.screen === "surplus-proposal" ? (
        <>
          <div className="flow-subheading">
            <h2>두 가지 방법을 준비했어요</h2>
          </div>
          <div className="option-cards">
            <OptionCard
              title="기존 상품에 더 모으기"
              description={`모의 상품의 월 한도·허용 기간을 확인한 결과, 증액 가능한 상품 ${targets.length}개예요. 보험료는 증액 대상에서 제외했어요.`}
              disabled={!targets.length}
              onClick={() => {
                change({
                  mode: "increase",
                  productId: draft.productId || targets[0]?.product.id || "",
                });
                go("replan-compare");
              }}
            />
            <OptionCard
              title="새 상품으로 준비하기"
              description="현재 상품 선택·금액을 유지한 채 기존 3단계에서 추가해요. 예산을 늘리려면 이전 단계에서 직접 변경할 수 있어요."
              onClick={() => {
                if (s.savedPlan?.fingerprint !== draft.baseFingerprint) {
                  fail("기준 계획이 변경됐어요. 홈에서 다시 열어 주세요.");
                  return;
                }
                const copiedDesign = designFromPortfolio(plan.portfolio);
                copiedDesign.budgetInput = String(
                  Number(copiedDesign.budgetInput) + eventIncrease(event),
                );
                copiedDesign.acknowledgedSurplus = null;
                update({
                  goal: { ...plan.goal },
                  planDesign: draft.mode === "new" && s.planDesign ? s.planDesign : copiedDesign,
                  draftPortfolio: null,
                  replanDraft: { ...draft, mode: "new", acknowledged: false },
                });
                go("products");
              }}
            />
          </div>
          <p className="flow-note is-left">
            제안은 참고용이에요. 저장하기 전에는 기존 계획이 바뀌지 않고, 실제 가입·납입·거래도
            일어나지 않아요.
          </p>
          <Button
            variant="text"
            onClick={() => {
              update({
                resolvedSurplusEvents: [...new Set([...(s.resolvedSurplusEvents ?? []), event.id])],
              });
              go("home");
            }}
          >
            지금 계획 유지하기
          </Button>
          {footer("홈으로 돌아가기", () => go("home"))}
        </>
      ) : (
        <>
          <label className="direct-select-label">
            증액할 상품
            <select
              value={draft.productId}
              onChange={(e) =>
                change({ productId: e.target.value, extra: "", acknowledged: false })
              }
            >
              {targets.map((t) => (
                <option key={t.product.id} value={t.product.id}>
                  {t.product.name} · 추가 한도 {wonAmount(t.limit)}
                </option>
              ))}
            </select>
          </label>
          <WonField
            label="추가 월 납입액"
            value={draft.extra}
            onChange={(extra) => change({ extra, acknowledged: false })}
            onError={fail}
          />
          <Notice>
            추가 한도는 상품별 월 납입 상한의 잔여액과 3개월 중 최소 증가액 중 작은 금액이에요. 납입
            가능 여부를 보장하는 추천이 아닌 모의 조건 확인 결과예요.
          </Notice>
          {preview.portfolio && (
            <Card>
              <h2>변경 전후 비교</h2>
              <div className="summary-line">
                <span>총 월 납입액</span>
                <strong>
                  {money(plan.portfolio.monthly)} → {money(preview.portfolio.monthly)}
                </strong>
              </div>
              <div className="summary-line">
                <span>월 설정 예산</span>
                <strong>
                  {money(Number(designFromPortfolio(plan.portfolio).budgetInput))} →{" "}
                  {money(preview.portfolio.design!.budget)}
                </strong>
              </div>
              {directCatalog
                .filter((p) => designFromPortfolio(plan.portfolio).terms[p.id]?.selected)
                .map((p) => (
                  <div className="summary-line" key={p.id}>
                    <span>{p.name}</span>
                    <strong>
                      {money(designFromPortfolio(plan.portfolio).terms[p.id].monthly)} →{" "}
                      {money(preview.prepared!.planDesign!.terms[p.id].monthly)}
                    </strong>
                  </div>
                ))}
            </Card>
          )}
          {preview.error && draft.extra && <Notice warning>{preview.error}</Notice>}
          {preview.validation && (
            <Notice warning>
              {preview.validation}
              <label className="check-label">
                <input
                  type="checkbox"
                  checked={draft.acknowledged}
                  onChange={(e) => change({ acknowledged: e.target.checked })}
                />
                <span>변경 전후 월 예산과 기존 분석 기준 잉여액 초과 여부를 직접 확인했어요.</span>
              </label>
            </Notice>
          )}
          <Button variant="secondary" onClick={() => go("surplus-proposal")}>
            제안 선택으로 돌아가기
          </Button>
          <Notice>
            저장 전에는 기존 계획을 바꾸지 않아요. 모의 저장은 실제 금융 실행이 아니며 공동 승인
            정책도 변경하지 않아요.
          </Notice>
          {footer(
            "변경 결과 미리보기",
            () => {
              if (!preview.portfolio || !preview.prepared || preview.error || preview.validation)
                return;
              update({
                goal: { ...plan.goal },
                planDesign: preview.prepared.planDesign,
                draftPortfolio: preview.portfolio,
              });
              go("replan-products");
            },
            !!preview.error || !!preview.validation,
            "아직 저장하지 않고 변경 후 상품 구성을 확인해요.",
          )}
        </>
      )}
    </>
  );
}
