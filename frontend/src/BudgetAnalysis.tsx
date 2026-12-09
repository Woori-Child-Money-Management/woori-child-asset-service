import { Card, Notice } from "./components";
import type { FlowProps } from "./Registration";
import { money } from "./model";
import {
  budgetConfirmation,
  budgetIssue,
  budgetValue,
  currentDesign,
  directMonthly,
  wonAmount,
} from "./plan-calculations";
import { householdAnalysis } from "./plan-household";
import { PlanActions, WonField } from "./PlanControls";

export default function BudgetAnalysis({ s, update, go, fail }: FlowProps) {
  const design = currentDesign(s),
    analysis = householdAnalysis(s),
    budget = budgetValue(design.budgetInput);
  const exceeds = budget > analysis.surplus && budget > 0;
  const acknowledged = design.acknowledgedSurplus === budgetConfirmation(s, design);
  const patch = (p: Partial<typeof design>) => update({ planDesign: { ...design, ...p } }, true);
  return (
    <>
      <div className="page-intro integrated-budget-head">
        <span className="eyebrow">STEP 3 · 가계 분석·예산 입력</span>
        <h1>
          우리 가족의 가계를 살펴보고,
          <br />월 예산을 직접 정해 주세요.
        </h1>
        <p>자녀 정보 입력 후 연결·동의한 금융정보만 분석에 포함해요.</p>
      </div>
      <Card className="direct-financial-totals">
        <div className="row">
          <h2>부부 총 금융자산</h2>
          <span className="badge push integrated-scope-badge">동의 범위</span>
        </div>
        <strong className="direct-assets-amount">
          {analysis.included.length ? money(analysis.assets) : "연결·동의 후 확인"}
        </strong>
        <div className="summary-line">
          <span>월 소득</span>
          <strong>{analysis.included.length ? wonAmount(analysis.income) : "—"}</strong>
        </div>
        <div className="summary-line">
          <span>월 지출</span>
          <strong>{analysis.included.length ? wonAmount(analysis.expenses) : "—"}</strong>
        </div>
        <div className="summary-line border-top">
          <strong>월 잉여액 · 소득 − 지출</strong>
          <b>{analysis.included.length ? wonAmount(analysis.surplus) : "—"}</b>
        </div>
        <p className="small muted integrated-analysis-scope">
          이번 집계: {analysis.included.map((p) => `부모 ${p}`).join("·") || "아직 없음"}
          {!analysis.complete && " · 부부 전체 합산이 아니에요."}
        </p>
        <details className="scope-details">
          <summary>내부 이체 제외 기준</summary>
          <p>
            본인 계좌 간·부부 간 이체로 표시된 모의 거래는 소득·지출에서 모두 제외해요. 동일 거래
            ID는 한 번만 집계해요.
          </p>
          <p>
            확인 범위에서 제외한 이체 출금: {wonAmount(analysis.excludedTransfers)}. 입금·출금
            양쪽을 이체 금액으로 중복 합산하지 않아요.
          </p>
          <p>분류된 모의 원천 거래 기준이며 실제 이체를 자동 판별하는 기능은 아니에요.</p>
        </details>
      </Card>
      <Card className="direct-budget-input">
        <h2>월 납입 예산</h2>
        <WonField
          label="매월 상품에 배분할 총 예산"
          value={design.budgetInput}
          onChange={(budgetInput) => patch({ budgetInput, acknowledgedSurplus: null })}
          onError={fail}
          hint="원 단위의 양의 정수로 직접 입력해 주세요. 입력 예산이 다음 단계의 배분 한도가 돼요."
        />
        <p className="small muted integrated-budget-note">
          보험료를 포함한 총 월 예산이에요. 예산을 전부 사용할 필요는 없어요.
        </p>
      </Card>
      {exceeds && (
        <Notice warning>
          입력 예산이 현재 확인 가능한 월 잉여액보다 {wonAmount(budget - analysis.surplus)} 커요.{" "}
          {analysis.surplus <= 0 ? "현재 집계에서는 양의 잉여액이 없어요." : ""} 계속하기 전에 매월
          부담할 금액을 직접 확인해 주세요.
          <label className="check-label">
            <input
              type="checkbox"
              checked={acknowledged}
              onChange={(e) =>
                patch({
                  acknowledgedSurplus: e.target.checked ? budgetConfirmation(s, design) : null,
                })
              }
            />
            <span>잉여액 초과 경고와 현재 집계 범위를 확인했으며, 입력한 예산으로 진행할게요.</span>
          </label>
        </Notice>
      )}
      {directMonthly(design) > budget && budget > 0 && (
        <Notice warning>
          기존 상품 배분액이 새 예산을 {wonAmount(directMonthly(design) - budget)} 초과해요. 선택은
          유지하며 다음 단계에서 줄이거나 해제할 수 있어요.
        </Notice>
      )}
      <PlanActions
        previous={() => go("goal")}
        next={() => {
          const issue = budgetIssue(s, design);
          if (issue) {
            fail(issue);
            return;
          }
          update({ planDesign: design });
          go("portfolio");
        }}
        label="추천 포트폴리오 보기"
        note="금액을 입력·확인하는 단계이며 저장이나 거래는 실행되지 않아요."
      />
    </>
  );
}
