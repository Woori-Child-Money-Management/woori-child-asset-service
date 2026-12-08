import { BigNumber, Card, Notice, RatioBar } from "./components";
import { memberLabel, money, type State } from "./model";
import type { FlowProps } from "./Registration";
import { householdAnalysis, parentFinances } from "./plan-household";
import { wonAmount } from "./plan-calculations";
import { analysisConfirmed, confirmAnalysis } from "./household-plans";
import ServerFinanceAnalysis from "./ServerFinanceAnalysis";
import { manWon } from "./man-won";
import type { AnalysisDraft, AnalysisTotals, ConfirmedAnalysis, DashboardSummary, RegisteredChild, ServerFamily } from "./be2FinanceApi";

/** 가구 재무 분석 요약 (design/11-household-analysis.html). 소득 중 지출·여유 막대와 부부 금융자산을 보여줘요. */
export function AnalysisSummaryCard({
  s,
  data,
  badge,
  serverMonths,
}: {
  s: State;
  data: { included: ("A" | "B")[]; assets: number; income: number; expenses: number; surplus: number };
  badge: string;
  serverMonths?: string[];
}) {
  const has = Boolean(serverMonths) || data.included.length > 0;
  return (
    <>
      <section className="analysis-card">
        <span className="analysis-card-label">월 소득 중 지출과 여유</span>
        <div className="analysis-bar">
          <RatioBar
            label={`월 소득 중 지출 ${data.expenses}원, 여유 ${Math.max(0, data.surplus)}원`}
            parts={[
              { value: data.expenses, color: "var(--color-primary-soft)", label: "지출" },
              { value: Math.max(0, data.surplus), color: "var(--color-primary)", label: "여유" },
            ]}
          />
        </div>
        <div className="analysis-rows">
          <div>
            <span>{serverMonths ? "월 고정소득" : "월 소득"}</span>
            <span>{has ? money(data.income) : "—"}</span>
          </div>
          <div>
            <span>
              <i className="analysis-dot is-soft" aria-hidden="true" />월 고정지출
            </span>
            <span>{has ? money(data.expenses) : "—"}</span>
          </div>
          <div className="is-total">
            <span>
              <i className="analysis-dot" aria-hidden="true" />월 가용금액
            </span>
            <strong>{has ? money(data.surplus) : "—"}</strong>
          </div>
        </div>
        <details className="scope-details">
          <summary>집계 기준</summary>
          <p>
            은행 입금은 소득 후보, 은행 출금과 카드 청구 상세는 지출 후보로 분류해요.
            급여·월세·통신비 같은 키워드와 같은 지급처 또는 거래처의 서로 다른 두 달 이상 거래가 모두 확인되면 자동 포함해요.
            내부이체와 중복 거래는 따로 판정해요.
          </p>
          <p className="analysis-mock-note">모의 은행 거래·카드 청구내역 기준이며 실제 금융 데이터가 아니에요.</p>
        </details>
      </section>
      {!serverMonths && <section className="analysis-card analysis-assets">
        <div className="analysis-card-head">
          <span className="analysis-card-label">부부 금융자산</span>
          <span className="analysis-pill">{badge}</span>
        </div>
        <BigNumber value={has ? (data.assets / 10000).toLocaleString("ko-KR") : "—"} unit="만 원" />
        <div className="analysis-owners">
          {data.included.map((p) => (
            <div key={p}>
              <span>{s.members[p].role || memberLabel(s, p)}</span>
              <strong>{money(parentFinances[p].assets)}</strong>
            </div>
          ))}
        </div>
        {has && data.included.length < 2 && (
          <p className="analysis-note">배우자 정보는 공유 동의 후 포함돼요.</p>
        )}
      </section>}
    </>
  );
}

/** 서버 연동 가구 분석 카드 (캔버스 R05·R07): 월 소득, 고정지출·모을 수 있는 돈 막대와 비율. */
export function ServerSummaryCard({ totals }: { totals: AnalysisTotals }) {
  const income = totals.monthlyAvgIncomeKrw;
  const roundToManwon = (amount: number) => Math.round(amount / 10000) * 10000;
  const expense = Math.max(0, roundToManwon(totals.monthlyAvgFixedExpenseKrw));
  const available = Math.max(0, roundToManwon(totals.monthlyAvailableKrw));
  const percent = (value: number) => income > 0 ? `${Math.round((value / income) * 100)}%` : "—";
  return <section className="server-summary-card">
    <div className="server-summary-income"><span>월 소득</span><strong>{manWon(income)}</strong></div>
    <div className="server-summary-bar" role="img"
      aria-label={`월 소득 중 고정지출 ${manWon(expense)}, 모을 수 있는 돈 ${manWon(available)}`}>
      <span style={{ flexGrow: expense }} />
      <span style={{ flexGrow: available }} />
    </div>
    <div className="server-summary-legend">
      <div><span>고정지출</span><b>{manWon(expense)} <small>{percent(expense)}</small></b></div>
      <div className="is-available"><span>모을 수 있는 돈</span><b>{manWon(available)} <small>{percent(available)}</small></b></div>
    </div>
    <details className="server-summary-basis">
      <summary>집계 기준</summary>
      <p>{totals.analysisMonths.join(" · ")} 은행 입금은 소득 후보, 은행 출금과 카드 청구 상세는 지출 후보로 분류해요.
        급여·월세·통신비처럼 두 달 이상 반복된 거래를 자동으로 넣고, 내부이체와 중복 거래는 따로 판정해요.</p>
    </details>
  </section>;
}

/** 03 · 가구 재무 분석 확정 */
export default function HouseholdAnalysis({ s, go, footer, notify, serverFamily, startFresh, onServerContinue, onServerViewPlan, followUpDraft, onFollowUpConfirmed }:
  FlowProps & { serverFamily?: ServerFamily; startFresh?: boolean;
    followUpDraft?: AnalysisDraft; onFollowUpConfirmed?: () => void;
    onServerContinue?: (result: ConfirmedAnalysis, children: RegisteredChild[], dashboard: DashboardSummary) => void;
    onServerViewPlan?: (childId: string) => void }) {
  if (serverFamily) {
    return <ServerFinanceAnalysis {...serverFamily} footer={footer} startFresh={startFresh} onContinue={onServerContinue} onViewPlan={onServerViewPlan} followUpDraft={followUpDraft}
      onFollowUpConfirmed={onFollowUpConfirmed} renderSummary={(result) => <ServerSummaryCard totals={result} />} />;
  }
  const live = householdAnalysis(s);
  const confirmed = s.confirmedAnalysis;
  const registering = !s.registrationCompleted && s.parent === s.invitation.from;
  const changed =
    !!confirmed &&
    (confirmed.surplus !== live.surplus ||
      confirmed.income !== live.income ||
      confirmed.expenses !== live.expenses ||
      confirmed.included.join() !== live.included.join());
  const upToDate = analysisConfirmed(s) && !changed;
  return (
    <>
      <h1 className="analysis-title">
        우리 가족이
        <br />
        매달 모을 수 있는 돈은
      </h1>
      <BigNumber
        size="hero"
        value={live.included.length ? (live.surplus / 10000).toLocaleString("ko-KR") : "—"}
        unit="만 원 / 월"
      />
      {!live.included.length ? (
        <>
          <Notice warning>
            아직 분석할 수 있는 금융정보가 없어요. 마이데이터 연결과 분석 동의를 먼저 해주세요.
          </Notice>
          {footer("마이데이터 연결하기", () => go("connect"))}
        </>
      ) : (
        <>
          <AnalysisSummaryCard
            s={s}
            data={live}
            badge={live.complete ? "공유 동의 완료" : "배우자 공유 전"}
          />
          {confirmed && changed && (
            <Card className="analysis-compare">
              <strong>직전 확정 결과와 비교</strong>
              <div className="summary-line">
                <span>월 가용금액</span>
                <strong>
                  {wonAmount(confirmed.surplus)} → {wonAmount(live.surplus)}
                </strong>
              </div>
              <div className="summary-line">
                <span>변화량</span>
                <strong className="purple">
                  {live.surplus - confirmed.surplus >= 0 ? "+" : ""}
                  {wonAmount(live.surplus - confirmed.surplus)}
                </strong>
              </div>
              <p className="small muted">
                직전 확정: {new Date(confirmed.confirmedAt).toLocaleString("ko-KR")} · 확정하면
                이후 목표 설정과 추천에 새 결과를 써요. 저장한 계획은 자동으로 바뀌지 않아요.
              </p>
            </Card>
          )}
          {upToDate && confirmed && (
            <div className="preview-hidden"><Notice>
              {new Date(confirmed.confirmedAt).toLocaleString("ko-KR")}에 확정한 결과예요. 같은 가족
              그룹이 이 결과를 함께 사용해요.
            </Notice></div>
          )}
          {footer(
            upToDate ? (registering ? "다음 · 자녀 등록" : "홈으로") : "이 결과로 확정하기",
            () => {
              // 확정 결과를 화면 이동과 함께 저장해야 이동 조건(분석 확정)이 바로 통과돼요.
              const patch = upToDate ? undefined : { confirmedAnalysis: confirmAnalysis(s) };
              if (registering) {
                go("child-count", patch);
                if (!upToDate) notify("가구 재무 분석을 확정했어요. 이제 자녀를 등록해 주세요.");
              } else {
                go("home", patch);
                if (!upToDate) notify("새 가구 재무 분석을 확정했어요.");
              }
            },
            false,
            "모의 은행 거래·카드 청구내역 기준이에요. 확정 결과는 같은 가족 그룹에서 함께 사용해요.",
          )}
        </>
      )}
    </>
  );
}
