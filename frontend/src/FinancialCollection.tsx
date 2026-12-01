import { Button, Card, Icon, Notice, Switcher } from "./components";
import { isMember, memberLabel, type Parent } from "./model";
import { canAnalyzeParent } from "./plan-household";
import type { FlowProps } from "./Registration";

export default function FinancialCollection({ s, update, go, footer, fail }: FlowProps) {
  const invitation = s.invitation;
  const ready = canAnalyzeParent(s, s.parent);
  return (
    <>
      <div className="page-intro compact-intro">
        <span className="eyebrow">가족 · 마이데이터 연결 상태</span>
        <h1>가족·연결 상태</h1>
        <p>가계 분석에 사용할 마이데이터 연결과 공유 범위를 확인해 주세요.</p>
      </div>
      <Card className="direct-household-summary financial-collection">
        <div className="row">
          <h2>금융정보 연결 상태</h2>
          <span className="badge">모의 금융정보</span>
        </div>
        <p className="small muted">
          두 보호자가 각자 금융정보 연결과 분석·공유 동의를 확인해 주세요.
        </p>
        <Switcher parent={s.parent} onChange={(parent) => update({ parent })} />
        {(["A", "B"] as Parent[]).map((p) => {
          const f = s.family[p];
          const own = p === s.parent;
          const member = isMember(s, p);
          const allowed = canAnalyzeParent(s, p);
          return (
            <div className="direct-parent-status" key={p}>
              <div className="row">
                <span className="parent-avatar">
                  <Icon name="child" size={21} />
                </span>
                <strong>
                  {memberLabel(s, p)} {own ? "· 나" : ""}
                </strong>
                <span className={`badge push ${allowed ? "green" : ""}`}>
                  {allowed
                    ? "분석에 포함"
                    : member
                      ? "연결·동의 확인 필요"
                      : invitation.status === "pending"
                        ? "초대 수락 대기"
                        : "초대 필요"}
                </span>
              </div>
              <p>
                금융정보 {member && f.connected ? "연결" : "미연결"} · 분석{" "}
                {member && f.analysis ? "동의" : "미동의"} · 상세 요약{" "}
                {f.share && f.shareDetails ? "공유 허용" : "공유 미허용"}
              </p>
              {own ? (
                <Button variant="secondary" onClick={() => go(member ? "connect" : "invite")}>
                  {member && f.connected && f.analysis
                    ? "내 연결·동의 확인"
                    : member
                      ? "내 금융정보 연결·동의"
                      : "가족 초대 확인·수락"}
                </Button>
              ) : (
                !allowed && (
                  <p className="small muted">
                    {invitation.status === "accepted"
                      ? "상대 보호자가 본인의 연결·분석·공유 동의를 직접 확인해야 해요."
                      : "배우자 초대와 수락 후 각자 정보를 연결해 주세요."}
                  </p>
                )
              )}
            </div>
          );
        })}
        <Button variant="secondary" onClick={() => go("invite")}>
          {invitation.status === "none" ? "배우자 초대하기" : "가족 초대 상태 확인"}
        </Button>
        <p className="small muted">
          연결·동의가 끝나면 03 가구 재무 분석에서 결과를 확인하고 확정해요.
        </p>
      </Card>
      <Card className="analysis-status">
        <div className="row">
          <strong>가구 재무 분석</strong>
          <span className={`badge push ${s.confirmedAnalysis ? "green" : ""}`}>
            {s.confirmedAnalysis
              ? `확정 ${new Date(s.confirmedAnalysis.confirmedAt).toLocaleDateString("ko-KR")}`
              : "확정 전"}
          </span>
        </div>
        <p className="small muted">
          배우자 공유가 늘었거나 금융정보가 바뀌었다면 다시 분석해 확정할 수 있어요. 직전 확정 결과와
          변화량을 함께 보여줘요.
        </p>
        <Button variant="secondary" onClick={() => go("household-analysis")} disabled={!ready}>
          {s.confirmedAnalysis ? "다시 분석하고 확정하기" : "가구 재무 분석 확정하기"}
        </Button>
      </Card>
      <Notice>
        배우자 초대 수락과 금융정보 공유 동의는 별개예요. 동의한 정보만 이후 가계 분석에 사용해요.
      </Notice>
      {footer(
        "금융정보 확인하고 계속하기",
        () => {
          if (!canAnalyzeParent(s, s.parent)) {
            fail("본인의 모의 금융정보 연결과 분석 동의를 먼저 확인해 주세요.");
            return;
          }
          go(s.confirmedAnalysis ? "home" : "household-analysis");
        },
        !ready,
        "본인 연결·분석 동의가 완료되면 계속할 수 있어요. 배우자 정보는 공유 동의 범위에 따라 포함해요.",
      )}
    </>
  );
}
