import { AnswerCard, BigNumber, Button, Card, Icon, LevelGrid, Notice, Pill, StepDots } from "./components";
import { memberLabel, type State } from "./model";
import type { FlowProps } from "./Registration";
import {
  QUESTIONS_DRAFT,
  TOTAL_QUESTIONS,
  pairQuestions,
  riskQuestions,
} from "./survey-questions";
import {
  allocationTable,
  assetClasses,
  diagnose,
  investmentTypes,
  policies,
  type PairAnswer,
} from "./investment-policy";

export const surveyScreens = ["survey-intro", "survey", "survey-result"] as const;

const emptySurvey = (s: State): State["survey"] => ({
  risk: riskQuestions.map(() => null),
  pairs: pairQuestions.map(() => null),
  index: 0,
  completed: false,
  by: s.parent,
});

function DraftBadge() {
  return QUESTIONS_DRAFT ? <span className="survey-draft">임시 문구 · 확정 예정</span> : null;
}

/** 질문 문구의 마지막 줄만 블루로 강조해요. */
function QuestionTitle({ text }: { text: string }) {
  const lines = text.split("\n");
  return (
    <h1 className="survey-title">
      {lines.map((line, n) => (
        <span key={n} className={n === lines.length - 1 && lines.length > 1 ? "is-accent" : ""}>
          {line}
          {n < lines.length - 1 && <br />}
        </span>
      ))}
    </h1>
  );
}

export default function SurveyFlow({ s, update, go, footer, fail, onResultContinue, savingResult }: FlowProps & {
  onResultContinue?: () => void; savingResult?: boolean;
}) {
  const survey = s.survey;
  const setSurvey = (patch: Partial<State["survey"]>) =>
    update({ survey: { ...survey, ...patch } }, true);

  if (s.screen === "survey-intro")
    return (
      <>
        <div className="survey-head">
          <Pill tone="white">추천 전 · 가족당 한 번</Pill>
          <QuestionTitle text={"추천 전에\n우리 가족의\n선호도를 알아볼게요"} />
          <p className="survey-lead">
            투자유형과 상품을 고르는 기준을 확인해요. 다음 자녀 계획에도
            그대로 써요.
          </p>
        </div>
        <div className="survey-steps">
          <section className="survey-step">
            <span className="survey-step-no">1부</span>
            <div>
              <strong>
                투자유형 <small>{riskQuestions.length}문항</small>
              </strong>
              <p>손실을 감수할 마음, 가계 여력, 소득 안정성, 투자 경험, 금융 이해도</p>
            </div>
          </section>
          <section className="survey-step is-second">
            <span className="survey-step-no">2부</span>
            <div>
              <strong>
                상품 선택 기준 <small>{pairQuestions.length}문항</small>
              </strong>
              <p>안정성·납입 유연성·수익성·유동성을 두 개씩 비교해요</p>
            </div>
          </section>
        </div>
        <p className="survey-note is-left preview-hidden">
          서비스 안에서 추천에 쓰는 진단이에요. 은행의 공식 투자성향 평가를 대신하지 않아요.
        </p>
        {footer(survey.completed ? "다시 진단하기" : "진단 시작하기", () => {
          update({ survey: emptySurvey(s) }, true);
          go("survey");
        })}
      </>
    );

  if (s.screen === "survey") {
    const i = Math.min(survey.index, TOTAL_QUESTIONS - 1);
    const isRisk = i < riskQuestions.length;
    const answered = isRisk ? survey.risk[i] != null : survey.pairs[i - riskQuestions.length] != null;
    const progress = Math.round((i / TOTAL_QUESTIONS) * 100);
    const next = () => {
      if (!answered) {
        fail("답을 하나 골라 주세요.");
        return;
      }
      if (i < TOTAL_QUESTIONS - 1) {
        setSurvey({ index: i + 1 });
        window.scrollTo(0, 0);
        return;
      }
      if (!diagnose(survey)) {
        fail("답하지 않은 문항이 있어요. 이전 문항을 확인해 주세요.");
        return;
      }
      setSurvey({ completed: true, by: s.parent });
      go("survey-result");
    };
    return (
      <>
        <div
          className="survey-progress-dots"
          aria-label={`${TOTAL_QUESTIONS}문항 중 ${i + 1}번째 · 진행 ${progress}%`}
        >
          <StepDots total={TOTAL_QUESTIONS} current={i} />
        </div>
        {isRisk ? (
          (() => {
            const q = riskQuestions[i];
            return (
              <>
                <div className="survey-head is-center">
                  <span className="survey-eyebrow">1부 · {q.item}</span>
                  <QuestionTitle text={q.question} />
                  <p className="survey-lead">{q.guidance ?? "정답은 없어요."}</p>
                  <DraftBadge />
                </div>
                <div className="survey-answers" role="radiogroup" aria-label={q.item}>
                  {q.options.map((label, score) => (
                    <AnswerCard
                      key={score}
                      index={score}
                      title={label}
                      selected={survey.risk[i] === score}
                      onClick={() =>
                        setSurvey({ risk: survey.risk.map((v, j) => (j === i ? score : v)) })
                      }
                    />
                  ))}
                </div>
              </>
            );
          })()
        ) : (
          (() => {
            const p = i - riskQuestions.length;
            const q = pairQuestions[p];
            const value = survey.pairs[p];
            const pick = (answer: PairAnswer) =>
              setSurvey({ pairs: survey.pairs.map((v, j) => (j === p ? answer : v)) });
            return (
              <>
                <div className="survey-head is-center">
                  <span className="survey-eyebrow">2부 · 상품 선택 기준</span>
                  <QuestionTitle text={q.question} />
                  <p className="survey-lead">{q.context}</p>
                  <DraftBadge />
                </div>
                <div className="survey-answers" role="radiogroup" aria-label="두 기준 비교">
                  {(["a", "b"] as const).map((side, n) => {
                    const factor = q.options[side];
                    return (
                      <AnswerCard
                        key={side}
                        index={n}
                        title={factor.title}
                        description={factor.description}
                        selected={value === side}
                        onClick={() => pick(side)}
                      />
                    );
                  })}
                  <AnswerCard
                    index={2}
                    title={q.options.equal.title}
                    selected={value === "equal"}
                    onClick={() => pick("equal")}
                  />
                  <AnswerCard
                    index={3}
                    title={q.options.unknown.title}
                    selected={value === "unknown"}
                    onClick={() => pick("unknown")}
                  />
                </div>
              </>
            );
          })()
        )}
        {footer(
          i < TOTAL_QUESTIONS - 1 ? "다음" : "결과 보기",
          next,
          !answered,
          "한 분만 응답해도 돼요\n두 분이 응답하면 함께 반영해요",
        )}
      </>
    );
  }

  // survey-result
  const result = diagnose(survey);
  if (!result)
    return (
      <>
        <Notice warning>진단이 끝나지 않았어요. 처음부터 다시 진행해 주세요.</Notice>
        {footer("진단 시작하기", () => go("survey-intro"))}
      </>
    );
  const { type, preference } = result;
  const policy = policies[preference.code];
  return (
    <>
      <div className="survey-head">
        <Pill tone="outline">
          {survey.by ? `${memberLabel(s, survey.by)} 응답 기준` : "가족 공통 결과"}
        </Pill>
        <h1 className="survey-type-title">
          {investmentTypes[type.rank].name.slice(0, 2)}
          <br />
          <span className="is-accent">{investmentTypes[type.rank].name.slice(2)}</span>
        </h1>
        <p className="survey-lead is-strong">{investmentTypes[type.rank].description}</p>
      </div>
      <LevelGrid
        labels={investmentTypes.map((t) => t.name.replace(/투자형$|형$/, ""))}
        level={type.rank}
      />
      {type.limitedBy.length > 0 && (
        <Notice warning>
          점수로는 {investmentTypes[type.baseRank].name}이지만,{" "}
          {type.limitedBy.map((r) => `'${r}'`).join(", ")} 응답을 고려해{" "}
          {investmentTypes[type.rank].name}으로 맞췄어요.
        </Notice>
      )}
      <div className="survey-ratios">
        {assetClasses.map((name, n) =>
          allocationTable[type.rank][preference.code][n] > 0 ? (
            <BigNumber
              key={name}
              size="display"
              value={allocationTable[type.rank][preference.code][n]}
              unit={name}
            />
          ) : null,
        )}
      </div>
      <p className="survey-note is-left">
        권장 구성 비율(%) · {investmentTypes[type.rank].name}·{policy.name} 기본 배분이에요. 실제 금액은
        자녀 목표와 함께 계산해요.
      </p>
      <Card className="survey-card">
        <span className="survey-eyebrow">상품을 고르는 기준</span>
        <strong className="survey-policy">{preference.status === "provisional" ? "선택 기준 미확정" : policy.name}</strong>
        <p className="survey-card-text">{preference.status === "provisional" ? "정보가 부족해 균형형 기준을 임시로 사용해요." : policy.description}</p>
        {preference.status === "provisional" && (
          <Notice warning>
            답변 정보가 부족해 균형형 기준을 잠정 적용했어요. 고객님의 선호가 균형형으로 확정된 결과는 아니에요.
          </Notice>
        )}
      </Card>
      <div className="survey-info">
        <span className="survey-info-icon">
          <Icon name="info" size={16} />
        </span>
        <p>
          목표 기간이 짧거나 꼭 필요한 자금이면, 투자유형과 관계없이 더 안전하게 추천해요. 이 결과는
          가족 공통으로 사용해요.
        </p>
      </div>
      <div className="survey-info survey-ai">
        <span className="survey-info-icon">
          <Icon name="spark" size={14} />
        </span>
        <p>
          <strong>AI 코치는 설명만 도와드려요.</strong> 보호자가 확정하기 전에는 아무것도 실행되지
          않아요.
        </p>
      </div>
      <div className="survey-retry">
        <Button variant="secondary" onClick={() => go("survey-intro")}>
          <Icon name="reset" size={18} />
          다시 진단하기
        </Button>
      </div>
      {footer(savingResult ? "설문 결과 저장 중…" : "이 유형으로 계획 만들기",
        onResultContinue ?? (() => go("portfolio")), savingResult)}
    </>
  );
}
