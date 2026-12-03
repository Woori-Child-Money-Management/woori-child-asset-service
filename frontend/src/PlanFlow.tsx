import { useState } from "react";
import {
  AccentTitle,
  BigNumber,
  Button,
  Card,
  Chart,
  Icon,
  KeyValueRow,
  Notice,
  Pill,
} from "./components";
import { categories, duration, money, products, productExample, won } from "./model";
import { BASIC_ASSUMPTION, portfolioShare } from "./planning";
import type { FlowProps } from "./Registration";
import BudgetAnalysis from "./BudgetAnalysis";
import DirectProductDesigner from "./DirectProductDesigner";
import DirectPlanSummary, { PlanDashboard } from "./DirectPlanSummary";
import RecommendedPortfolio from "./RecommendedPortfolio";
import { designFromPortfolio } from "./plan-calculations";
import { ForecastChart } from "./DirectCharts";

type Props = FlowProps & { save: () => void; saving: boolean };
export default function PlanFlow({ s, update, go, footer, fail, notify, save, saving }: Props) {
  const [productId, setProductId] = useState<string | null>(null);
  const saved = s.screen === "dashboard" ? s.savedPlan : null;
  const p = saved?.portfolio ?? s.draftPortfolio;
  const child = saved?.child ?? s.child,
    goal = saved?.goal ?? s.goal;
  const product = products.find((item) => item.id === productId);
  const flow = { s, update, go, footer, fail, notify };
  if (s.screen === "recommend" || s.screen === "analysis") return <BudgetAnalysis {...flow} />;
  if (s.screen === "portfolio") return <RecommendedPortfolio {...flow} />;
  if (s.screen === "products") return <DirectProductDesigner {...flow} />;
  if (!p)
    return (
      <>
        <Notice>
          아직 확인할 {s.screen === "dashboard" ? "저장된 계획" : "포트폴리오"}이 없어요. 3단계에서
          상품을 직접 선택해 주세요.
        </Notice>
        {footer("상품 직접 설계하기", () => go("products"))}
      </>
    );
  if (saved && s.screen === "dashboard")
    return (
      <PlanDashboard
        s={s}
        update={update}
        go={go}
        footer={footer}
        portfolio={p}
        goalName={goal.name}
        goalAmount={goal.amount}
        childName={child.name}
      />
    );
  if (p.design) return <DirectPlanSummary {...flow} save={save} saving={saving} portfolio={p} />;
  const summary = s.screen === "approval" || s.screen === "dashboard";
  return (
    <>
      <div className="flow-head">
        <Pill tone="outline">
          {summary
            ? s.screen === "dashboard"
              ? "모의 저장한 계획"
              : "최종 저장 전 · 전체 내용 확인"
            : "선택 포트폴리오 상세"}
        </Pill>
        <AccentTitle
          lines={
            summary
              ? ["우리 아이의 계획을", "한눈에 살펴보세요"]
              : ["선택한 준비 방법을", "차근차근 살펴보세요"]
          }
        />
        <p className="flow-lead">
          {summary
            ? "저장과 실제 금융 실행은 서로 다른 단계예요."
            : "이 화면은 읽기 전용이에요. 변경하려면 3단계 상품 설계로 돌아가 주세요."}
        </p>
      </div>
      <Card className="flow-card plan-summary">
        <div className="flow-card-head">
          <span>
            {child.name}의 {goal.name}
          </span>
          <Pill tone="sky">{s.screen === "dashboard" ? "모의 저장됨" : "아직 저장 전"}</Pill>
        </div>
        <BigNumber
          size="display"
          value={(goal.amount / 10000).toLocaleString("ko-KR", { maximumFractionDigits: 2 })}
          unit={`만 원 · ${duration(p.months)}`}
        />
        <div className="home-rows">
          <KeyValueRow label="현재 준비 자금" value={money(goal.current)} />
        </div>
      </Card>
      <Card className="flow-card readonly-portfolio">
        <div className="flow-card-head">
          <strong className="flow-card-title">{p.name}</strong>
          <Pill tone="sky">시연용 예시</Pill>
        </div>
        <Chart amounts={p.amounts} />
        <div className="home-rows">
          <KeyValueRow label="목표자금에 들어가는 월 적립·투자액" value={money(p.investment)} />
          <KeyValueRow label="보장성 보험료" value={money(p.premium)} />
          <KeyValueRow label="월 총부담액" value={money(p.monthly)} className="is-total" />
        </div>
      </Card>
      <div className="flow-subheading">
        <h2>상품별 구성</h2>
        <Pill tone="white">금액·비율 변경 불가</Pill>
      </div>
      {categories.map((category) => {
        const item = products.find((product) => product.id === p.productIds[category])!;
        return (
          <Card className="flow-card readonly-product" key={category}>
            <div className="row">
              <span className="icon-tile">
                <Icon
                  name={category === "보험" ? "shield" : category === "펀드" ? "chart" : "wallet"}
                />
              </span>
              <div className="grow">
                <strong>{item.name}</strong>
                <small>
                  {category} · 모의 상품 ·{" "}
                  {p.amounts[category] ? `${portfolioShare(p, category)}%` : "미포함"}
                </small>
              </div>
            </div>
            <div className="readonly-product-amount">
              <b>월 {money(p.amounts[category])}</b>
              <button className="text-link" onClick={() => setProductId(item.id)}>
                상품 상세보기
                <Icon name="arrow" size={14} />
              </button>
            </div>
            <p>
              상품 {category === "펀드" ? "예시 운용" : "만기"} {duration(item.months)} · 자녀
              목표기간 {duration(p.months)}
            </p>
          </Card>
        );
      })}
      {summary && <ForecastChart expected={p.result} target={goal.amount} />}
      <Card className="flow-card">
        <strong className="flow-card-title">
          <Icon name="check" size={16} />
          예상 결과와 선택 이유
        </strong>
        <div className="summary-line">
          <span>{duration(p.months)} 뒤 단순 적립 예시</span>
          <strong>{money(p.result)}</strong>
        </div>
        <p>
          {/선호|성향|안정형|균형형|성장형/.test(p.reason)
            ? "선택한 상품과 월 납입액을 기준으로 계산한 예시예요."
            : p.reason}
        </p>
        <details className="explanation-panel">
          <summary>계산식·가정 자세히 보기</summary>
          <p>
            {money(goal.current)} + 월 {money(p.investment)} × {p.months}개월 = {money(p.result)}
          </p>
          <p>{BASIC_ASSUMPTION}</p>
        </details>
      </Card>
      <p className="flow-note is-left">
        모든 상품은 가상이며 펀드 원금 손실이 가능해요. 보험료는 월 부담에만 포함하고 목표자산에는
        더하지 않아요. 공동 승인 방식은 아직 미정이며 이 화면은 실제 승인·가입·거래를 의미하지
        않아요.
      </p>
      <div className="flow-secondary">
        <Button
          variant="secondary"
          onClick={() => {
            if (s.screen === "dashboard" && saved)
              update({
                goal: { ...saved.goal },
                planDesign: designFromPortfolio(p),
                draftPortfolio: structuredClone(p),
                amounts: p.amounts,
                selected: p.productIds,
              });
            go("products");
          }}
        >
          3단계에서 상품 설계 수정하기
        </Button>
      </div>
      {footer(
        summary
          ? s.screen === "dashboard"
            ? "홈으로 돌아가기"
            : saving
              ? "계획 모의 저장 중…"
              : "이 계획 저장하기"
          : "계획 한눈에 보기",
        () => (summary ? (s.screen === "dashboard" ? go("home") : save()) : go("approval")),
        saving,
        summary
          ? "실제 공동 승인·상품 가입·거래는 진행되지 않아요."
          : "선택한 금액을 변경하지 않고 전체 내용을 확인해요.",
      )}
      {product && (
        <div className="modal-backdrop" onClick={() => setProductId(null)}>
          <section
            className="sheet"
            role="dialog"
            aria-modal="true"
            aria-label="상품 상세정보"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="sheet-handle" />
            <div className="row">
              <span className="eyebrow">모의 상품 · 읽기 전용</span>
              <button
                className="close-button push"
                onClick={() => setProductId(null)}
                aria-label="상세 닫기"
              >
                ×
              </button>
            </div>
            <h2>{product.name}</h2>
            <p>{product.subtitle}</p>
            <div className="detail-lines">
              <div>
                <span>가입조건</span>
                <strong>{product.condition}</strong>
              </div>
              <div>
                <span>월 납입 한도</span>
                <strong>{money(product.limit)}</strong>
              </div>
              <div>
                <span>상품 만기·운용기간</span>
                <strong>{duration(product.months)}</strong>
              </div>
              <div>
                <span>자녀 목표기간</span>
                <strong>{duration(p.months)} · 별도</strong>
              </div>
              <div>
                <span>선택한 월 금액</span>
                <strong>{money(p.amounts[product.category])}</strong>
              </div>
            </div>
            <Card className="lavender">
              <small>상품기간 종료 시 예시 · 기본 목표 계산과 별도</small>
              <h2>{won(productExample(product, p.amounts[product.category]))}</h2>
              <p className="small">{product.assumption}</p>
            </Card>
            <Notice>
              {product.category === "펀드"
                ? "수익률 가정에 따른 예시이며 원금·수익을 보장하지 않아요."
                : product.category === "보험"
                  ? "보장성 보험의 만기환급금은 0원으로 가정해요."
                  : "만기 이후 같은 금리의 재가입은 보장되지 않아요."}{" "}
              이 결과를 기본 목표자금 계산에 합산하지 않아요.
            </Notice>
            <Button onClick={() => setProductId(null)}>상세 확인 완료</Button>
          </section>
        </div>
      )}
    </>
  );
}
