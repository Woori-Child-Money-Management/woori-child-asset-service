import { useState } from "react";
import {
  AiBanner,
  BigNumber,
  Button,
  Card,
  colors,
  ForecastNotice,
  Icon,
  KeyValueRow,
  LegendItem,
  Pill,
  RatioBar,
  Tabs,
  WalkingTrack,
} from "./components";
import {
  birthOrder,
  categories,
  childNames,
  financialReady,
  isMember,
  memberLabel,
  money,
  type Parent,
  type SavedPlan,
} from "./model";
import { createDecreaseDraft, currentSurplusEvent, hasDecreaseSignal } from "./replan";
import type { FlowProps } from "./Registration";
import { diagnose, investmentTypes, policies } from "./investment-policy";
import { analysisConfirmed, planForChild, plansOf, startPlanFor } from "./household-plans";

const targetDate = (savedAt: string, months: number) => {
  const d = new Date(savedAt);
  d.setMonth(d.getMonth() + months);
  return `${d.getFullYear()}년 ${d.getMonth() + 1}월`;
};

export default function Home({ s, update, go, footer }: FlowProps) {
  const [tab, setTab] = useState("현황");
  const plans = plansOf(s);
  // 변경 제안·한눈에 보기는 지금 선택한 자녀의 계획(없으면 첫 계획)을 기준으로 해요.
  const plan = s.savedPlan ?? plans[0] ?? null;
  const diagnosis = s.survey.completed ? diagnose(s.survey) : null;
  const confirmed = analysisConfirmed(s) ? s.confirmedAnalysis : null;
  const totalMonthly = plans.reduce((sum, p) => sum + p.portfolio.monthly, 0);
  const nextChild = s.children.find((c) => !planForChild(s, c.id));
  const select = (childId: string) => {
    const p = planForChild(s, childId);
    const c = s.children.find((item) => item.id === childId);
    return {
      savedPlan: p,
      planOptions: { ...s.planOptions, childId },
      ...(c ? { child: { name: c.name, birth: c.birth, saved: true } } : {}),
    };
  };
  const viewPlan = (childId: string) => {
    update(select(childId));
    go("dashboard");
  };
  const startGoal = (childId: string) => {
    update(startPlanFor(s, childId), true);
    go("goal");
  };
  const event = currentSurplusEvent(s);
  const resolved = s.resolvedSurplusEvents?.includes(event.id);
  const seen = s.seenSurplusEvents?.includes(event.id);
  const openProposal = () => {
    if (!plan) return;
    update({
      ...(plan.childId ? select(plan.childId) : {}),
      surplusEvent: event,
      seenSurplusEvents: [...new Set([...(s.seenSurplusEvents ?? []), event.id])],
      replanDraft:
        s.replanDraft?.baseFingerprint === plan.fingerprint &&
        s.replanDraft.eventId === event.id && s.replanDraft.mode === "decrease"
          ? s.replanDraft
          : createDecreaseDraft(plan, event),
    });
    go("surplus-proposal");
  };
  return (
    <>
      <section className="home-hero">
        {plan ? (
          <>
            <div className="home-hero-top">
              <div className="home-child-tabs" role="tablist" aria-label="자녀 선택">
                {s.children.map((c) => (
                  <button
                    key={c.id}
                    role="tab"
                    aria-selected={plan.childId === c.id}
                    className={plan.childId === c.id ? "active" : ""}
                    onClick={() =>
                      planForChild(s, c.id) ? update(select(c.id)) : startGoal(c.id)
                    }
                  >
                    {c.name}
                  </button>
                ))}
              </div>
              <div className="home-hero-actions">
                <span className="home-members">
                  {(["A", "B"] as Parent[])
                    .filter((p) => isMember(s, p))
                    .map((p, i) => (
                      <span
                        className={`home-avatar${i > 0 ? " is-second" : ""}`}
                        key={p}
                        title={memberLabel(s, p)}
                      >
                        {s.members[p].role || s.members[p].name.slice(0, 2) || p}
                      </span>
                    ))}
                </span>
                <button
                  className="home-bell"
                  aria-label="알림 보기"
                  onClick={() => {
                    setTab("알림");
                    document.getElementById("home-tabs")?.scrollIntoView({ behavior: "smooth" });
                  }}
                >
                  <Icon name="bell" size={20} />
                </button>
              </div>
            </div>
            <div className="home-goal">
              <span className="preview-hidden"><Pill tone="outline">
                {s.invitation.status === "accepted"
                  ? `${(["A", "B"] as Parent[])
                      .map((p) => s.members[p].role || `부모 ${p}`)
                      .join("·")} 가족 연결됨`
                  : "배우자 초대 대기"}
              </Pill></span>
              <h1>
                {plan.child.name}의
                <br />
                <span className="home-goal-date">
                  {targetDate(plan.savedAt, plan.goal.months)}
                </span>
              </h1>
            </div>
            <WalkingTrack
              ratio={plan.goal.amount > 0 ? plan.goal.current / plan.goal.amount : 0}
              label={`목표의 ${(plan.goal.amount > 0 ? (plan.goal.current / plan.goal.amount) * 100 : 0).toFixed(1)}% 준비`}
              start={`${new Date(plan.savedAt).getFullYear()} · 시작`}
              end={plan.goal.name}
            />
            <div className="home-progress">
              <BigNumber
                size="display"
                value={(plan.goal.amount > 0
                  ? (plan.goal.current / plan.goal.amount) * 100
                  : 0
                ).toFixed(1)}
                unit="% 준비"
              />
              <p>
                {money(plan.goal.current)}
                <br />/ 목표 {money(plan.goal.amount)}
              </p>
            </div>
            <ForecastNotice
              title={
                <>
                  이대로면 {targetDate(plan.savedAt, plan.goal.months)}에{" "}
                  <b>{money(plan.portfolio.result)}</b> 예상
                </>
              }
              description={
                plan.portfolio.result >= plan.goal.amount
                  ? "목표 달성 전망이에요"
                  : `목표의 ${(plan.goal.amount > 0
                      ? (plan.portfolio.result / plan.goal.amount) * 100
                      : 0
                    ).toFixed(1)}% 전망이에요`
              }
            />
          </>
        ) : (
          <div className="home-welcome">
            <span className="eyebrow">WON FAMILY · 우리 가족의 자산</span>
            <h1>
              {s.child.saved ? `${childNames(s)}의 내일,` : "우리 아이의 내일,"}
              <br />
              함께 준비하고 있어요.
            </h1>
            <p>
              {s.registrationCompleted
                ? "작은 준비를 한곳에서 차근차근 살펴보세요."
                : "먼저 가족과 아이를 등록해 주세요."}
            </p>
          </div>
        )}
      </section>

      <section className="home-sheet">
        <HomeTodos
          todos={[
            ...(plan && !resolved && hasDecreaseSignal(event)
              ? [
                  {
                    key: "surplus",
                    ai: true,
                    title: seen ? "검토하던 감액 제안이 있어요" : "최근 3개월, 월 가용금액이 줄었어요",
                    description: seen
                      ? "원할 때 검토를 이어갈 수 있어요"
                      : `${plan.child.name}의 월 납입 부담을 줄여볼까요? (시연용)`,
                    onClick: openProposal,
                  },
                ]
              : []),
            ...(!s.registrationCompleted
              ? [
                  {
                    key: "register",
                    title: "가족 등록을 시작해요",
                    description: "가족 연결, 금융정보 동의, 자녀 등록을 차례로 진행해요.",
                    onClick: () => go("start"),
                  },
                ]
              : []),
            ...(s.registrationCompleted && !confirmed
              ? [
                  {
                    key: "analysis",
                    title: "가구 재무 분석 확정이 필요해요",
                    description: "확정해야 자녀 목표·추천·대시보드를 이용할 수 있어요.",
                    onClick: () => go("household-analysis"),
                  },
                ]
              : []),
            ...(confirmed && nextChild
              ? [
                  {
                    key: "next-child",
                    title: `${nextChild.name} 목표를 세워요`,
                    description: "가용금액을 보면서 목표와 월 납입액을 정해요.",
                    onClick: () => startGoal(nextChild.id),
                  },
                ]
              : []),
          ]}
        />

        {plan && (
          <HomePlanCard
            plan={plan}
            onView={() => viewPlan(plan.childId ?? s.children[0]?.id ?? "")}
          />
        )}

        {confirmed && (
          <Card className="home-card integrated-family-summary">
            <div className="home-card-head">
              <span>우리 가족 전체</span>
              {diagnosis && (
                <Pill tone="sky">{investmentTypes[diagnosis.type.rank].name} · 가족 공통</Pill>
              )}
            </div>
            <div
              className={`home-family-number${confirmed.surplus - totalMonthly < 0 ? " home-negative" : ""}`}
            >
              <BigNumber
                value={((confirmed.surplus - totalMonthly) / 10000).toLocaleString("ko-KR", {
                  maximumFractionDigits: 2,
                })}
                unit="만 원 남은 여유 / 월"
              />
            </div>
            <RatioBar
              label="월 가용금액 중 자녀 계획 비율"
              parts={[
                { value: totalMonthly, color: "var(--color-primary)", label: "자녀 계획" },
                {
                  value: Math.max(0, confirmed.surplus - totalMonthly),
                  color: "var(--color-gray-bg)",
                  label: "남은 여유",
                },
              ]}
            />
            <div className="home-rows">
              <KeyValueRow label="월 가용금액" value={money(confirmed.surplus)} />
              <KeyValueRow
                label={`자녀 계획 합계 (${plans.length}/${s.children.length}명)`}
                value={money(totalMonthly)}
              />
            </div>
            {diagnosis && (
              <p className="small muted integrated-family-diagnosis">
                선호도 · {policies[diagnosis.preference.code].name} · 분석 확정{" "}
                {new Date(confirmed.confirmedAt).toLocaleDateString("ko-KR")}
              </p>
            )}
            <Button variant="text" onClick={() => go("household-analysis")}>
              분석 결과 보기 · 다시 확정
            </Button>
          </Card>
        )}

        <HomeNews
          items={[
            ...(plan
              ? [
                  {
                    key: "ai",
                    icon: "spark",
                    title: "AI 코치가 여윳돈 변화를 발견했어요",
                    meta: resolved ? "반영 완료 · 시연용" : "시연용",
                  },
                ]
              : []),
            ...[...(s.changeHistory ?? [])].reverse().map((record) => ({
              key: record.eventId,
              icon: "reset",
              title: `${record.kind === "decrease" ? "기존 상품 감액" : record.kind === "increase" ? "기존 상품 증액" : "상품 설계 변경"}을 모의 저장했어요`,
              meta: new Date(record.at).toLocaleDateString("ko-KR"),
            })),
            ...plans.map((p) => ({
              key: p.id,
              icon: "check",
              title: `${p.child.name} 계획을 확정했어요`,
              meta: new Date(p.savedAt).toLocaleDateString("ko-KR"),
            })),
          ].slice(0, 3)}
        />
      </section>

      <section className="home-manage">
        <div className="home-manage-heading">
          <h2>가족·계획 관리</h2>
        </div>

        <Card className="home-card">
          <div className="home-card-head">
            <span className="home-card-title">
              <span className="home-news-icon">
                <Icon name="family" size={18} />
              </span>
              우리 가족
            </span>
            <Pill tone={s.registrationCompleted ? "sky" : "outline"}>
              {s.registrationCompleted ? "등록 완료" : "등록 전"}
            </Pill>
          </div>
          {s.registrationCompleted ? (
            <div className="home-rows">
              {(["A", "B"] as Parent[])
                .filter((p) => isMember(s, p) || p === s.invitation.from)
                .map((p) => (
                  <KeyValueRow
                    key={p}
                    label={`보호자 · ${memberLabel(s, p)}`}
                    value={
                      financialReady(s, p) || (p === s.parent && s.family[p].connected)
                        ? "마이데이터 연결"
                        : "연결 전"
                    }
                  />
                ))}
              {s.invitation.status !== "accepted" && (
                <KeyValueRow
                  label="배우자"
                  value={s.invitation.status === "pending" ? "초대 수락 대기" : "초대 전"}
                />
              )}
              {s.children.map((c, i) => (
                <KeyValueRow
                  key={c.id}
                  label={`${s.children.length > 1 ? birthOrder(i) : "자녀"} · ${c.name}`}
                  value={c.birth}
                />
              ))}
            </div>
          ) : (
            <p className="home-card-note">가족 등록, 마이데이터 연결, 자녀 등록을 차례로 진행해요.</p>
          )}
        </Card>

        <div className="home-manage-subheading">
          <h3>자녀별 계획</h3>
          <Pill tone="sky">
            {s.children.length ? `${plans.length}/${s.children.length}명 계획` : "자녀 등록 전"}
          </Pill>
        </div>
        {s.children.length === 0 && (
          <Card className="home-card home-empty">
            <span className="home-news-icon">
              <Icon name="goal" size={18} />
            </span>
            <strong>꿈을 준비할 계획을 만들어볼까요?</strong>
            <p className="home-card-note">
              가족 연결, 금융정보 동의, 가구 분석 확정 뒤에 자녀를 등록하고 목표를 세워요.
            </p>
          </Card>
        )}
        {s.children.map((c, i) => {
          const p = planForChild(s, c.id);
          const ratio = p && p.goal.amount > 0 ? (p.portfolio.result / p.goal.amount) * 100 : 0;
          return (
            <Card className="home-card" key={c.id}>
              <div className="home-card-head">
                <span>
                  {s.children.length > 1 ? `${birthOrder(i)} · ` : ""}
                  {c.name}
                  {p ? ` · ${p.goal.name}` : ""}
                </span>
                <Pill tone={p ? "sky" : "outline"}>{p ? "계획 확정" : "목표 없음"}</Pill>
              </div>
              {p ? (
                <>
                  <BigNumber
                    value={(p.portfolio.monthly / 10000).toLocaleString("ko-KR", {
                      maximumFractionDigits: 2,
                    })}
                    unit="만 원 / 월"
                  />
                  <RatioBar
                    label={`예상 금액이 목표의 ${ratio.toFixed(1)}%`}
                    parts={[
                      { value: Math.min(100, ratio), color: "var(--color-primary)", label: "예상" },
                      {
                        value: Math.max(0, 100 - ratio),
                        color: "var(--color-gray-bg)",
                        label: "남은 목표",
                      },
                    ]}
                  />
                  <div className="home-rows">
                    <KeyValueRow label="목표 금액" value={money(p.goal.amount)} />
                    <KeyValueRow label="목표일" value={targetDate(p.savedAt, p.goal.months)} />
                    <KeyValueRow
                      label={`예상 ${money(p.portfolio.result)}`}
                      value={ratio >= 100 ? "달성 전망" : `${ratio.toFixed(1)}% 전망`}
                      className="is-accent"
                    />
                  </div>
                  <div className="home-card-actions">
                    <Button variant="secondary" onClick={() => viewPlan(c.id)}>
                      계획 보기
                    </Button>
                    <Button variant="text" onClick={() => startGoal(c.id)}>
                      목표 다시 설정
                    </Button>
                  </div>
                </>
              ) : (
                <>
                  <p className="home-card-note">
                    아직 목표가 없어요. 가용금액을 보면서 목표와 월 납입액을 정해요.
                  </p>
                  <Button variant="secondary" onClick={() => startGoal(c.id)}>
                    {c.name} 목표 설정하기
                  </Button>
                </>
              )}
            </Card>
          );
        })}

        <div id="home-tabs" className="home-tabs">
          <Tabs options={["현황", "알림", "AI 코치"]} value={tab} onChange={setTab} />
        </div>
        {tab === "현황" && (
          <Card className="home-card">
            <div className="home-card-head">
              <span className="home-card-title">
                <span className="home-news-icon">
                  <Icon name="chart" size={18} />
                </span>
                적립 현황
              </span>
              <span className="preview-hidden"><Pill tone="outline">실행 내역 없음</Pill></span>
            </div>
            <p className="home-card-note">
              실제 상품 가입·납입·투자 내역은 없어요. 자산은 입력한 금액으로 표시되며 자동으로
              늘어나지 않아요.
            </p>
          </Card>
        )}
        {tab === "알림" && (
          <Card className="home-card">
            <div className="home-card-head">
              <span className="home-card-title">
                <span className="home-news-icon">
                  <Icon name="bell" size={18} />
                </span>
                {plan ? "계획을 모의 저장했어요." : "아직 저장한 계획이 없어요."}
              </span>
            </div>
            <p className="home-card-note">
              {plan
                ? "선택한 포트폴리오를 다시 살펴볼 수 있어요. 실제 가입·거래는 이루어지지 않았어요."
                : "홈의 시작 버튼에서 목표와 적립계획을 만들어보세요."}
            </p>
          </Card>
        )}
        {tab === "AI 코치" && (
          <Card className="home-card">
            <div className="home-card-head">
              <span className="home-card-title">
                <span className="home-news-icon">
                  <Icon name="spark" size={18} />
                </span>
                우리 가족의 속도로 준비해요.
              </span>
            </div>
            <p className="home-card-note">
              {plan
                ? "가족 상황이 달라졌다면 목표와 포트폴리오를 다시 검토해보세요. 검토 중인 내용은 저장하기 전까지 홈에 반영되지 않아요."
                : "먼저 목표금액과 기간을 정해보세요."}{" "}
              실제 AI 상담이 아닌 모의 안내예요.
            </p>
          </Card>
        )}

        {!!s.changeHistory?.length && (
          <details className="home-card home-history">
            <summary>
              계획 변경 이력 <b>{s.changeHistory.length}건</b>
              <Icon name="arrow" size={14} />
            </summary>
            <ul className="home-news">
              {s.changeHistory.map((record) => (
                <li key={record.eventId}>
                  <span className="home-news-icon">
                    <Icon name="reset" size={18} />
                  </span>
                  <span>
                    <strong>
                      {record.kind === "decrease" ? "기존 상품 감액" : record.kind === "increase" ? "기존 상품 증액" : "상품 설계 변경"} · 월{" "}
                      {money(record.before.portfolio.monthly)} →{" "}
                      {money(record.after.portfolio.monthly)}
                    </strong>
                    <small>{new Date(record.at).toLocaleString("ko-KR")} · 모의 저장</small>
                  </span>
                </li>
              ))}
            </ul>
          </details>
        )}

        <div className="home-shortcuts preview-hidden">
          <button onClick={() => go("family")}>
            <Icon name="family" size={18} />
            가족·연결 상태
          </button>
          <button onClick={() => go(s.registrationCompleted ? "child" : "start")}>
            <Icon name="child" size={18} />
            자녀 정보 확인
          </button>
        </div>
        <p className="home-mock-note">
          모의 데이터예요.
          <br />
          실제 상품 가입·납입·거래는 이루어지지 않았어요.
        </p>
      </section>
      {footer(
        !s.registrationCompleted
          ? "가족 등록 시작하기"
          : !confirmed
            ? "가구 재무 분석 확정하기"
            : nextChild
              ? `${nextChild.name} 목표 설정하기`
              : "내 계획 한눈에 보기",
        () => {
          if (!s.registrationCompleted) go("start");
          else if (!confirmed) go("household-analysis");
          else if (nextChild) startGoal(nextChild.id);
          else viewPlan(plan?.childId ?? s.children[0]?.id ?? "");
        },
      )}
    </>
  );
}

/* ───────── 홈 화면 표시 전용 조각 (상태·계산 로직 없음) ───────── */

type HomeTodo = {
  key: string;
  title: string;
  description: string;
  onClick: () => void;
  ai?: boolean;
};

function TodoRow({ todo }: { todo: HomeTodo }) {
  return todo.ai ? (
    <AiBanner title={todo.title} description={todo.description} onClick={todo.onClick} />
  ) : (
    <button className="home-todo" onClick={todo.onClick}>
      <span>
        <strong>{todo.title}</strong>
        <small>{todo.description}</small>
      </span>
      <Icon name="arrow" size={18} />
    </button>
  );
}

function HomeTodos({ todos }: { todos: HomeTodo[] }) {
  const [first, ...rest] = todos;
  return (
    <div className="home-todos">
      <h2>
        새 제안 <b>{todos.length}</b>
      </h2>
      {first ? <TodoRow todo={first} /> : <p className="small muted">새 제안이 없어요.</p>}
      {rest.length > 0 && (
        <details className="home-todo-more">
          <summary>
            새 제안 {rest.length}개 더 보기 <Icon name="arrow" size={14} />
          </summary>
          <div>
            {rest.map((todo) => (
              <TodoRow todo={todo} key={todo.key} />
            ))}
          </div>
        </details>
      )}
    </div>
  );
}

function HomePlanCard({ plan, onView }: { plan: SavedPlan; onView: () => void }) {
  const sum = categories.reduce((a, c) => a + plan.portfolio.amounts[c], 0);
  return (
    <Card className="home-card">
      <div className="home-card-head">
        <span>{plan.child.name}의 포트폴리오</span>
        <span className="muted">{plan.goal.name}</span>
      </div>
      <BigNumber
        value={(plan.portfolio.monthly / 10000).toLocaleString("ko-KR", {
          maximumFractionDigits: 2,
        })}
        unit="만 원 / 월"
      />
      <RatioBar
        label="상품 종류별 월 납입 비율"
        parts={categories.map((c) => ({
          value: plan.portfolio.amounts[c],
          color: colors[c],
          label: c,
        }))}
      />
      <div className="home-legend">
        {categories.map((c) => (
          <LegendItem
            key={c}
            label={c}
            value={`${sum > 0 ? Math.round((plan.portfolio.amounts[c] / sum) * 100) : 0}%`}
          />
        ))}
      </div>
      <Button variant="secondary" onClick={onView}>
        계획 자세히 보기
      </Button>
    </Card>
  );
}

export function HomeNews({
  items,
}: {
  items: { key: string; icon: string; title: string; meta: string }[];
}) {
  if (!items.length) return null;
  return (
    <Card className="home-card">
      <span className="home-card-label">최근 소식</span>
      <ul className="home-news">
        {items.map((item) => (
          <li key={item.key}>
            <span className="home-news-icon">
              <Icon name={item.icon} size={18} />
            </span>
            <span>
              <strong>{item.title}</strong>
              <small>{item.meta}</small>
            </span>
          </li>
        ))}
      </ul>
    </Card>
  );
}
