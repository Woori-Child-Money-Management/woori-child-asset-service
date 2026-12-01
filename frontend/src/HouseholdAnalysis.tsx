import { Card, Notice } from "./components";
import { memberLabel, type State } from "./model";
import type { FlowProps } from "./Registration";
import { householdAnalysis } from "./plan-household";
import { wonAmount } from "./plan-calculations";
import { analysisConfirmed, confirmAnalysis } from "./household-plans";

/** 가구 재무 분석 요약 (소득·지출·잉여액·자산). 확정 스냅샷 또는 지금 분석을 보여줘요. */
export function AnalysisSummaryCard({
  s,
  data,
  badge,
}: {
  s: State;
  data: { included: ("A" | "B")[]; assets: number; income: number; expenses: number; surplus: number };
  badge: string;
}) {
  const has = data.included.length > 0;
  return (
    <Card className="direct-financial-totals">
      <div className="row">
        <h2>부부 금융자산</h2>
        <span className="badge push">{badge}</span>
      </div>
      <strong className="direct-assets-amount">{has ? wonAmount(data.assets) : "연결·동의 후 확인"}</strong>
      <div className="summary-line">
        <span>월 소득</span>
        <strong>{has ? wonAmount(data.income) : "—"}</strong>
      </div>
      <div className="summary-line">
        <span>월 지출</span>
        <strong>{has ? wonAmount(data.expenses) : "—"}</strong>
      </div>
      <div className="summary-line border-top">
        <strong>월 가용금액 · 소득 − 지출</strong>
        <b>{has ? wonAmount(data.surplus) : "—"}</b>
      </div>
      <p className="small muted">
        분석 범위: {data.included.map((p) => memberLabel(s, p)).join(" · ") || "아직 없음"}
        {has && data.included.length < 2 && " · 배우자 정보는 공유 동의 후 포함돼요."}
      </p>
      <details className="scope-details">
        <summary>집계 기준</summary>
        <p>
          본인 계좌 간·부부 간 이체로 표시된 모의 거래는 소득·지출에서 제외해요. 동일 거래 ID는 한
          번만 집계해요.
        </p>
        <p>모의 은행 거래·카드 청구내역 기준이며 실제 금융 데이터가 아니에요.</p>
      </details>
    </Card>
  );
}

/** 03 · 가구 재무 분석 확정 */
export default function HouseholdAnalysis({ s, update, go, footer, notify }: FlowProps) {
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
      <div className="page-intro compact-intro">
        <span className="eyebrow">STEP 3 · 가구 재무 분석 확정</span>
        <h1>
          공유 권한으로 확인한
          <br />
          우리 가구의 재무 분석이에요.
        </h1>
        <p>
          확정한 분석 결과를 기준으로 자녀 목표와 월 납입액을 정해요. 확정 전에는 자녀 등록·목표·추천을
          진행할 수 없어요.
        </p>
      </div>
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
            badge={upToDate ? "확정됨" : confirmed ? "새 분석 · 확정 전" : "분석 완료 · 확정 전"}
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
            <Notice>
              {new Date(confirmed.confirmedAt).toLocaleString("ko-KR")}에 확정한 결과예요. 같은 가족
              그룹이 이 결과를 함께 사용해요.
            </Notice>
          )}
          {footer(
            upToDate ? (registering ? "다음 · 자녀 등록" : "홈으로") : "이 결과로 확정하기",
            () => {
              if (!upToDate) update({ confirmedAnalysis: confirmAnalysis(s) });
              if (registering) {
                go("child-count");
                if (!upToDate) notify("가구 재무 분석을 확정했어요. 이제 자녀를 등록해 주세요.");
              } else {
                go("home");
                if (!upToDate) notify("새 가구 재무 분석을 확정했어요.");
              }
            },
            false,
            "확정 결과는 같은 가족 그룹에서 함께 사용해요.",
          )}
        </>
      )}
    </>
  );
}
