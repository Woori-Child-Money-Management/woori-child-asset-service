import {
  AiBanner,
  BigNumber,
  Button,
  Card,
  ForecastNotice,
  Icon,
  KeyValueRow,
  Pill,
  RatioBar,
} from "./components";
import { childNames, money } from "./model";
import { createDecreaseDraft, currentSurplusEvent, hasDecreaseSignal } from "./replan";
import type { FlowProps } from "./Registration";
import { diagnose, investmentTypes } from "./investment-policy";
import { analysisConfirmed, planForChild, plansOf, startPlanFor } from "./household-plans";
import { wonServices } from "./WonServices";

const targetDate = (savedAt: string, months: number) => {
  const d = new Date(savedAt);
  d.setMonth(d.getMonth() + months);
  return `${d.getFullYear()}년 ${d.getMonth() + 1}월`;
};

const targetYear = (savedAt: string, months: number) => {
  const d = new Date(savedAt);
  d.setMonth(d.getMonth() + months);
  return d.getFullYear();
};

export default function Home({ s, update, go, footer }: FlowProps) {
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
  const ratio = plan && plan.goal.amount > 0 ? plan.goal.current / plan.goal.amount : 0;
  // 25% 단위로 넘은 준비율을 최근 소식에 보여줘요.
  const milestone = Math.min(100, Math.floor(ratio * 4) * 25);
  const capsuleChild = plan?.child.name ?? s.children[0]?.name;
  const todos: HomeTodo[] = [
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
            icon: "family",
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
            icon: "chart",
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
            icon: "goal",
            title: `${nextChild.name} 목표를 세워요`,
            description: "남은 여유로 월 납입액을 정할 수 있어요.",
            onClick: () => startGoal(nextChild.id),
          },
        ]
      : []),
  ];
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
              <button
                className="home-bell"
                aria-label="최근 소식 보기"
                onClick={() =>
                  document.getElementById("home-news")?.scrollIntoView({ behavior: "smooth" })
                }
              >
                <Icon name="bell" size={20} />
              </button>
            </div>
            <div className="home-goal">
              <p className="home-goal-eyebrow">{plan.child.name}의 빛나는 미래를 위해,</p>
              <h1 className="home-goal-title">
                {targetDate(plan.savedAt, plan.goal.months)}까지
                <br />
                {money(plan.goal.amount)} 모으는 중이에요
              </h1>
            </div>
            <div className="home-progress">
              <BigNumber size="display" value={(ratio * 100).toFixed(1)} unit="% 준비" />
              <p>
                {money(plan.goal.current)}
                <br />/ 목표 {money(plan.goal.amount)}
              </p>
            </div>
            <div
              className="home-goal-bar"
              role="img"
              aria-label={`목표의 ${(ratio * 100).toFixed(1)}% 준비`}
            >
              <span style={{ width: `${Math.min(100, ratio * 100)}%` }} />
            </div>
            <div className="home-goal-ends">
              <span>{new Date(plan.savedAt).getFullYear()} · 시작</span>
              <span>{targetYear(plan.savedAt, plan.goal.months)} · 목표</span>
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
        <HomeTodos todos={todos} />

        {confirmed && (
          <Card className="home-card integrated-family-summary">
            <div className="home-card-head">
              <span className="home-card-heading">매달 모을 수 있는 돈</span>
              {diagnosis && (
                <Pill tone="sky">가족 공통 · {investmentTypes[diagnosis.type.rank].name}</Pill>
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
            <Button variant="text" onClick={() => go("household-analysis")}>
              가구 재무 분석 보기
            </Button>
          </Card>
        )}

        <Card className="home-card">
          <div>
            <h2 className="home-card-heading">우리WON과 준비하기</h2>
            <p className="home-card-note">미래를 위한 계획을, 오늘의 준비로</p>
          </div>
          <div className="home-services">
            {wonServices.map((service) => (
              <button
                key={service.key}
                className="home-service"
                onClick={() => go("won-service", { wonService: service.key })}
              >
                <Icon name={service.icon} size={24} />
                {service.label}
              </button>
            ))}
          </div>
        </Card>

        {capsuleChild && (
          <button className="home-capsule" onClick={() => go("capsule")}>
            <Icon name="mail" size={26} />
            <span>
              <strong>돈과 함께, 마음도 차곡차곡</strong>
              <small>
                {s.capsuleNotes?.[plan?.childId ?? s.children[0]?.id ?? ""]
                  ? `${capsuleChild}에게 남긴 편지가 있어요`
                  : `${capsuleChild}에게 남기는 금융 타임캡슐`}
              </small>
            </span>
            <Icon name="arrow" size={18} />
          </button>
        )}

        <HomeNews
          items={[
            ...(plan && milestone >= 25
              ? [
                  {
                    key: "milestone",
                    icon: "goal",
                    title: `${plan.child.name} 준비율이 ${milestone}%${milestone === 100 ? "에 닿았어요" : "를 넘었어요"}`,
                    meta: "목표 진행",
                  },
                ]
              : []),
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
  icon?: string;
};

function TodoRow({ todo }: { todo: HomeTodo }) {
  return todo.ai ? (
    <AiBanner title={todo.title} description={todo.description} onClick={todo.onClick} />
  ) : (
    <button className="home-todo" onClick={todo.onClick}>
      {todo.icon && (
        <span className="home-todo-icon">
          <Icon name={todo.icon} size={18} />
        </span>
      )}
      <span>
        <strong>{todo.title}</strong>
        <small>{todo.description}</small>
      </span>
      <Icon name="arrow" size={18} />
    </button>
  );
}

export function HomeTodos({ todos }: { todos: HomeTodo[] }) {
  return (
    <div className="home-todos">
      <div className="home-todos-head">
        <h2>
          이번 달 할 일 <b>{todos.length}</b>
        </h2>
        <span>{new Date().getMonth() + 1}월</span>
      </div>
      {todos.length ? (
        todos.map((todo) => <TodoRow todo={todo} key={todo.key} />)
      ) : (
        <p className="small muted">이번 달 할 일을 모두 마쳤어요.</p>
      )}
    </div>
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
      <h2 className="home-card-heading" id="home-news">
        최근 소식
      </h2>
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
