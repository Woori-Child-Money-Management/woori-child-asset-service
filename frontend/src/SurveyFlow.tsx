import { AnswerCard, Notice, SignupProgress, StepDots } from "./components";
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

/** 계획 만들기 3단계 중 2단계 진행 막대 */
function PlanProgress() {
  return (
    <div className="survey-plan-progress">
      <SignupProgress step={2} total={3} label="선호도 확인" name="계획 만들기" />
    </div>
  );
}

export default function SurveyFlow({ s, update, go, footer, fail, onResultContinue, savingResult, respondent }: FlowProps & {
  onResultContinue?: () => void; savingResult?: boolean; respondent?: string;
}) {
  const survey = s.survey;
  const setSurvey = (patch: Partial<State["survey"]>) =>
    update({ survey: { ...survey, ...patch } }, true);

  if (s.screen === "survey-intro")
    return (
      <>
        <PlanProgress />
        <div className="survey-head">
          <h1 className="survey-title survey-intro-title">
            우리 가족 <span className="is-accent">투자 성향</span>을
            <br />
            알아볼게요
          </h1>
          <p className="survey-lead">
            {riskQuestions.length + pairQuestions.length}문항이면 끝나요.
            <br />
            한 번만 하면 다음 아이 계획에도 그대로 써요.
          </p>
        </div>
        <div className="survey-steps">
          <section className="survey-step">
            <span className="survey-step-no">1부</span>
            <div>
              <strong>
                투자유형 <small>{riskQuestions.length}문항</small>
              </strong>
              <p>손실을 견딜 수 있는 정도와 가계 여유를 물어봐요.</p>
            </div>
          </section>
          <section className="survey-step">
            <span className="survey-step-no">2부</span>
            <div>
              <strong>
                상품 고르는 기준 <small>{pairQuestions.length}문항</small>
              </strong>
              <p>안정성·유연성·수익성·유동성 중 무엇이 중요한지 둘씩 비교해요.</p>
            </div>
          </section>
        </div>
        {footer(survey.completed ? "다시 진단하기" : "시작하기", () => {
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
                <div className="survey-head is-left">
                  <span className="survey-eyebrow">1부 · {q.item}</span>
                  <QuestionTitle text={q.question} />
                  {q.guidance && <p className="survey-lead">{q.guidance}</p>}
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
                <div className="survey-head is-left">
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
  const typeName = investmentTypes[type.rank].name;
  const shares = assetClasses
    .map((name, n) => ({ name, n, value: allocationTable[type.rank][preference.code][n] }))
    .filter((share) => share.value > 0);
  const who = respondent ?? (survey.by ? memberLabel(s, survey.by) : "");
  return (
    <>
      <PlanProgress />
      <div className="survey-head survey-result-head">
        <span className="survey-basis">
          {who ? `${who} 응답 기준 · 가족 공통으로 써요` : "가족 공통으로 써요"}
        </span>
        <h1 className="survey-title">
          우리 가족은
          <br />
          <span className="is-accent">{typeName}</span>이에요
        </h1>
        <p className="survey-lead">{investmentTypes[type.rank].description}</p>
      </div>
      <div className="survey-level" role="img" aria-label={`5단계 중 ${type.rank + 1}단계 · ${typeName}`}>
        <div className="survey-level-bars">
          {investmentTypes.map((t, n) => (
            <span key={t.name} className={n === type.rank ? "is-current" : n < type.rank ? "is-below" : ""} />
          ))}
        </div>
        <div className="survey-level-labels">
          {investmentTypes.map((t, n) => (
            <span key={t.name} className={n === type.rank ? "is-current" : ""}>
              {t.name.replace(/투자형$|형$/, "")}
            </span>
          ))}
        </div>
      </div>
      {type.limitedBy.length > 0 && (
        <Notice warning>
          점수로는 {investmentTypes[type.baseRank].name}이지만,{" "}
          {type.limitedBy.map((r) => `'${r}'`).join(", ")} 응답을 고려해{" "}
          {typeName}으로 맞췄어요.
        </Notice>
      )}
      <section className="survey-mix">
        <strong className="survey-mix-title">이렇게 나눠 담을 거예요</strong>
        <div className="survey-mix-bar" aria-hidden="true">
          {shares.map((share, i) => (
            <span key={share.name} className={`tone-${i}`} style={{ flexGrow: share.value }} />
          ))}
        </div>
        <ul className="survey-mix-legend">
          {shares.map((share, i) => (
            <li key={share.name}>
              <i className={`tone-${i}`} />
              <span>{share.name}</span>
              <strong>{share.value}%</strong>
            </li>
          ))}
        </ul>
        <div className="survey-mix-policy">
          <p>
            <span>상품 고르는 기준</span>{" "}
            <strong>{preference.status === "provisional" ? "선택 기준 미확정" : policy.name}</strong>
          </p>
          <small>
            {preference.status === "provisional"
              ? "답변 정보가 부족해 균형형 기준을 임시로 써요."
              : policy.description}
          </small>
        </div>
      </section>
      <p className="survey-fineprint">
        실제 금액은 아이 목표와 함께 계산해요. 목표 기간이 짧거나 꼭 필요한 돈이면 더 안전하게
        추천해요. AI 코치는 설명만 도와드리고, 보호자가 확정하기 전에는 아무것도 실행되지 않아요.
      </p>
      <button type="button" className="survey-retry-link" onClick={() => go("survey-intro")}>
        다시 진단하기
      </button>
      {footer(savingResult ? "설문 결과 저장 중…" : "이 성향으로 계획 만들기",
        onResultContinue ?? (() => go("portfolio")), savingResult)}
    </>
  );
}
