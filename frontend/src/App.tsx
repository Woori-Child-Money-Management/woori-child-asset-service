import { useCallback, useEffect, useRef, useState } from "react";
import { createPortal } from "react-dom";
import {
  Button,
  Icon,
  KeyValueRow,
  Notice,
  SignupFooter,
  SignupHeader,
  SignupProgress,
} from "./components";
import { duration, initialState, loadState, money, STORAGE_KEY, type Parent, type Screen, type State } from "./model";
import { applyDraftPatch, createSavedPlan, validPortfolio } from "./planning";
import { createDemoState } from "./demo";
import { be1Enabled, mockApi, type AnalysisMode, type Be1Snapshot } from "./services";
import { be1StatePatch } from "./be1-state";
import Be1Onboarding from "./Be1Onboarding";
import Be2HouseholdAnalysis from "./Be2HouseholdAnalysis";
import { be2Api, be2Enabled, type Be2Analysis, type Be2GoalDraft } from "./be2-api";
import Onboarding, { onboardingScreens } from "./Onboarding";
import Registration from "./Registration";
import Home from "./Home";
import PlanFlow from "./PlanFlow";
import ReplanFlow from "./ReplanFlow";
import { createDecreaseDraft, decreasePreview, finishReplan, increasePreview, isLegacyIncreaseFixture, mockSurplusEvent } from "./replan";
import { canAnalyzeParent } from "./plan-household";
import HouseholdAnalysis from "./HouseholdAnalysis";
import {
  analysisConfirmed,
  plansOf,
  startPlanFor,
  targetChildId,
  upsertPlan,
} from "./household-plans";
import { budgetIssue, budgetValue, currentDesign } from "./plan-calculations";
import SurveyFlow, { surveyScreens } from "./SurveyFlow";

const titles: Record<Screen, string> = {
  "surplus-proposal": "잉여자금 감소 안내",
  "replan-compare": "월 납입 감액 검토",
  "replan-products": "감액 후 상품 구성",
  "replan-complete": "월 납입 조정 완료",
  splash: "우리 아이 WON해",
  home: "우리 아이 WON해",
  start: "가족 등록",
  "child-count": "자녀 등록",
  child: "자녀 등록",
  assets: "자녀 관련 자산 등록",
  connect: "마이데이터 연결",
  "household-analysis": "가구 재무 분석 확정",
  family: "가족·연결 상태",
  invite: "배우자 초대",
  "survey-intro": "고객 선호도 수집",
  survey: "고객 선호도 수집",
  "survey-result": "선호도·투자유형 확인",
  goal: "자녀별 목표 설정",
  "goal-details": "목표금액·기간",
  analysis: "가계 분석·예산 입력",
  recommend: "가계 분석·예산 입력",
  portfolio: "추천 · 계획 확정",
  products: "아이 목표자금 설계",
  approval: "계획 한눈에 보기",
  dashboard: "내 계획 한눈에 보기",
  complete: "모의 저장 결과",
};

const registrationStep: Partial<Record<Screen, number>> = {
  start: 0,
  invite: 0,
  connect: 1,
  "household-analysis": 2,
  "child-count": 3,
  child: 3,
};
const registrationScreens = Object.keys(registrationStep) as Screen[];
// 가입 화면 공통 부품(SignupHeader·SignupProgress·SignupFooter)을 쓰는 화면. 한 화면씩 늘려가요.
const signupScreens: Screen[] = [
  "start",
  "invite",
  "connect",
  "household-analysis",
  "child-count",
  "child",
  "family",
  "assets",
  "goal",
  "goal-details",
  "dashboard",
];
const signupStepLabels = ["가족 연결", "동의 · 금융정보 수집", "가구 재무 분석 확정", "자녀 등록"];
const planScreens: Screen[] = [
  "analysis",
  "recommend",
  "portfolio",
  "products",
  "approval",
  "dashboard",
];
// 계획 만들기 진행 단계: 자녀별 목표 → 고객 선호도 → 추천·계획 확정
const planStep: Partial<Record<Screen, number>> = {
  goal: 0,
  "goal-details": 0,
  analysis: 0,
  recommend: 0,
  "survey-intro": 1,
  survey: 1,
  "survey-result": 1,
  portfolio: 2,
  products: 2,
  approval: 2,
};
// 확정 분석 없이는 들어갈 수 없는 화면 (흐름도 하단 안내)
const analysisGatedScreens: Screen[] = [
  "child-count",
  "child",
  "goal",
  "goal-details",
  "analysis",
  "recommend",
  "survey-intro",
  "survey",
  "survey-result",
  "portfolio",
  "products",
  "approval",
  "dashboard",
];
export default function App() {
  const [s, setS] = useState<State>(loadState);
  const [error, setError] = useState("");
  const [toast, setToast] = useState("");
  const [mode, setMode] = useState<AnalysisMode>("success");
  const [saving, setSaving] = useState(false);
  const [storageFailed, setStorageFailed] = useState(false);
  const [demoOpen, setDemoOpen] = useState(false);
  const [promptOpen, setPromptOpen] = useState(false);
  const [connectionReturn, setConnectionReturn] = useState<Screen>("family");
  const [be2AnalysisId, setBe2AnalysisId] = useState<{ scope: string; id: string }>();
  const [goalSaving, setGoalSaving] = useState(false);
  const [goalDrafts, setGoalDrafts] = useState<Record<string, { result: Be2GoalDraft; signature: string }>>({});
  const goalAttempt = useRef<{ signature: string; key: string } | undefined>(undefined);
  const savingRef = useRef(false),
    requestId = useRef(0);
  const navigation = useRef<Screen[]>([]);
  const screen = s.screen;
  const update = (patch: Partial<State>, affectsPlan = false) =>
    setS((prev) => applyDraftPatch(prev, patch, affectsPlan));
  const syncBe1 = useCallback((actor: Parent, snapshot: Be1Snapshot) => {
    setS((previous) => {
      if (previous.parent !== actor || previous.be1FamilyId !== snapshot.family.familyId) return previous;
      const patch = be1StatePatch(previous, actor, snapshot);
      return patch.be1FamilyId ? applyDraftPatch(previous, patch, true) : previous;
    });
  }, []);
  const useLiveBe1 = be1Enabled();
  const useLiveBe2 = be2Enabled() && !!s.be1FamilyId;
  const be2Scope = `${s.be1FamilyId}:${s.parent}`;
  const isBe1Screen = useLiveBe1 && ["invite", "connect", "family"].includes(screen);
  /** patch가 있으면 화면 이동과 같이 저장하고, 이동 조건도 그 값을 반영해 검사해요. */
  const go = (requested: Screen, patch?: Partial<State>, freshBe2 = false) => {
    const view: State = patch ? { ...s, ...patch } : s;
    // 05 자녀별 목표 설정이 가계 분석·예산 입력을 함께 맡아요.
    const wanted: Screen = requested === "recommend" || requested === "analysis" ? "goal" : requested;
    // 확정한 가구 재무 분석이 있어야 자녀 등록·목표·추천·대시보드를 쓸 수 있어요.
    const gated = analysisGatedScreens.includes(wanted);
    let next: Screen = wanted;
    if (gated && !canAnalyzeParent(view, view.parent)) {
      next = view.registrationCompleted ? "family" : "connect";
      notify("마이데이터 연결과 분석 동의를 먼저 해주세요.");
    } else if (gated && (!analysisConfirmed(view) || (useLiveBe2 && !freshBe2 && be2AnalysisId?.scope !== be2Scope))) {
      next = "household-analysis";
      notify("가구 재무 분석을 먼저 확정해 주세요.");
    }
    let returnTo = connectionReturn;
    if (["connect", "invite"].includes(next) && !["connect", "invite"].includes(screen)) {
      returnTo = screen === "assets" ? "assets" : "family";
      setConnectionReturn(returnTo);
    }
    // Finish connection/invitation subflows at their hub without keeping them in back history.
    const returnIndex = navigation.current.lastIndexOf(next);
    if (
      ["connect", "invite"].includes(screen) &&
      next === returnTo &&
      returnIndex >= 0
    )
      navigation.current = navigation.current.slice(0, returnIndex);
    else if (next !== screen) navigation.current.push(screen);
    setError("");
    setPromptOpen(false);
    update({ ...patch, screen: next });
    window.scrollTo(0, 0);
  };
  const notify = (message: string) => setToast(message);
  const back = () => {
    setError("");
    if (screen === "survey" && s.survey.index > 0) {
      update({ survey: { ...s.survey, index: s.survey.index - 1 } });
      return;
    }
    const fallback: Partial<Record<Screen, Screen>> = {
      start: s.registrationCompleted ? "home" : "splash",
      "household-analysis": s.registrationCompleted ? "family" : "connect",
      "child-count": "household-analysis",
      child: s.registrationCompleted ? "home" : "child-count",
      assets: "home",
      connect: s.registrationCompleted ? connectionReturn : "invite",
      family: "home",
      invite: s.registrationCompleted ? "family" : "start",
      "survey-intro": "goal",
      survey: "survey-intro",
      "survey-result": "goal",
      goal: "home",
      "goal-details": "goal",
      analysis: "goal",
      recommend: "goal",
      portfolio: "survey-result",
      products: "portfolio",
      approval: "products",
    };
    if (["dashboard", "complete"].includes(screen)) {
      update({ screen: "home" });
      return;
    }
    const previous = navigation.current.pop();
    update({ screen: previous ?? fallback[screen] ?? "home" });
    window.scrollTo(0, 0);
  };
  useEffect(() => {
    try {
      localStorage.setItem(STORAGE_KEY, JSON.stringify(s));
      setStorageFailed(false);
    } catch {
      setStorageFailed(true);
    }
  }, [s]);
  useEffect(() => {
    if (!toast) return;
    const timer = setTimeout(() => setToast(""), 4000);
    return () => clearTimeout(timer);
  }, [toast]);
  useEffect(() => {
    if (
      screen === "home" &&
      s.registrationCompleted &&
      canAnalyzeParent(s, s.parent) &&
      analysisConfirmed(s) &&
      !s.planningPromptSeen &&
      !plansOf(s).length
    ) {
      setPromptOpen(true);
      setS((prev) => ({ ...prev, planningPromptSeen: true }));
    }
  }, [
    screen,
    s.registrationCompleted,
    s.planningPromptSeen,
    s.savedPlan,
    s.plans,
    s.confirmedAnalysis,
    s.parent,
    s.family,
    s.invitation,
  ]);
  useEffect(() => {
    // Only migrate the known frontend increase fixture, including its old export signature.
    const oldIncrease = s.surplusEvent && isLegacyIncreaseFixture(s.surplusEvent);
    if (plansOf(s).length && (!s.surplusEvent || oldIncrease))
      setS((prev) => {
        const event = mockSurplusEvent(prev);
        const oldDraft = !!prev.surplusEvent &&
          prev.replanDraft?.eventId === prev.surplusEvent.id;
        return {
          ...prev,
          surplusEvent: event,
          ...(oldDraft && prev.savedPlan ? {
            replanDraft: createDecreaseDraft(prev.savedPlan, event),
            draftPortfolio: null,
            screen: ["surplus-proposal", "replan-compare", "replan-products", "products", "approval"].includes(prev.screen)
              ? "surplus-proposal" as Screen
              : prev.screen === "replan-complete" ? "home" as Screen : prev.screen,
          } : {}),
        };
      });
  }, [s.savedPlan, s.plans, s.surplusEvent]);
  const saveReplan = async () => {
    if (savingRef.current) return;
    const decreasing = s.replanDraft?.mode === "decrease";
    const preview = decreasing ? decreasePreview(s) : increasePreview(s);
    if (preview.error || preview.validation || !preview.snapshot || !preview.prepared) {
      setError(preview.error || preview.validation || "변경 내용을 확인해 주세요.");
      return;
    }
    savingRef.current = true;
    setSaving(true);
    try {
      await mockApi.save();
      setS((prev) => ({
        ...finishReplan(prev, preview.snapshot!, decreasing ? "decrease" : "increase"),
        planDesign: preview.prepared!.planDesign,
        draftPortfolio: preview.portfolio,
        version: prev.version + 1,
        approvals: { A: null, B: null },
      }));
      window.scrollTo(0, 0);
    } catch {
      setError("모의 저장에 실패했어요. 다시 시도해 주세요.");
    } finally {
      savingRef.current = false;
      setSaving(false);
    }
  };
  const beginAnalysis = () => {
    if (
      !s.goal.name.trim() ||
      !Number.isSafeInteger(s.goal.amount) ||
      s.goal.amount <= 0 ||
      !Number.isInteger(s.goal.months) ||
      s.goal.months <= 0 ||
      s.goal.months > 600
    ) {
      setError("목표금액은 0원보다 큰 정수, 기간은 1~600개월로 입력하고 목적을 확인해 주세요.");
      return;
    }
    if (!canAnalyzeParent(s, s.parent)) {
      go("family");
      notify("금융자산 수집 화면에서 본인의 연결과 분석 동의를 먼저 확인해 주세요.");
      return;
    }
    if (!s.registrationCompleted || !s.child.saved) {
      notify("자녀 정보를 먼저 저장해 주세요.");
      go("start");
      return;
    }
    const issue = budgetIssue(s);
    if (issue) {
      setError(issue);
      return;
    }
    // 추천 전 고객 선호도 수집: 가족당 한 번, 이미 했으면 결과를 확인하고 재사용해요.
    go(s.survey.completed ? "survey-result" : "survey-intro");
  };
  function continueFromBe2(analysis: Be2Analysis) {
    setBe2AnalysisId({ scope: be2Scope, id: analysis.analysisId });
    go(s.registrationCompleted ? "goal" : "child-count", { confirmedAnalysis: {
      status: "CONFIRMED",
      confirmedAt: analysis.confirmedAt,
      version: (s.confirmedAnalysis?.version ?? 0) + 1,
      included: [s.parent],
      assets: 0,
      income: analysis.monthlyAvgIncomeKrw,
      expenses: analysis.monthlyAvgFixedExpenseKrw,
      surplus: analysis.monthlyAvailableKrw,
    } }, true);
  }
  const goalChild = s.children.find((child) => child.id === targetChildId(s));
  const goalDraftKey = `${be2Scope}:${goalChild?.id}`;
  const goalInput = {
    child: { displayName: goalChild?.name ?? "", birthDate: goalChild?.birth ?? "" },
    goal: {
      goalName: s.goal.name.trim(),
      targetAmountKrw: s.goal.amount,
      durationMonths: s.goal.months,
      monthlyBudgetKrw: budgetValue(currentDesign(s).budgetInput),
    },
  };
  const goalSignature = JSON.stringify(goalInput);
  const currentGoalDraft = goalDrafts[goalDraftKey];
  const savedBe2Goal = currentGoalDraft?.signature === goalSignature
    && currentGoalDraft?.result.confirmedAnalysisId === be2AnalysisId?.id;
  async function saveBe2Goal() {
    if (goalSaving || !s.be1FamilyId || !goalChild) return;
    if (be2AnalysisId?.scope !== be2Scope || !s.confirmedAnalysis) {
      go("household-analysis");
      return;
    }
    const target = goalInput.goal;
    const limit = Math.min(s.confirmedAnalysis.surplus, currentGoalDraft?.result.budget.remainingKrw ?? Infinity);
    if (!Number.isSafeInteger(target.monthlyBudgetKrw) || target.monthlyBudgetKrw < 10_000
        || target.monthlyBudgetKrw > limit || target.monthlyBudgetKrw > 100_000_000) {
      setError(`설정 월예산은 1만 원 이상이고 이번 목표에 쓸 수 있는 금액(${money(Math.max(0, limit))}) 이하여야 해요.`);
      return;
    }
    if ([...target.goalName].length > 30 || target.targetAmountKrw < 10_000
        || target.targetAmountKrw > 1_000_000_000 || target.durationMonths > 360) {
      setError("목표 이름은 30자 이하, 목표금액은 1만~10억 원, 목표기간은 1~360개월로 입력해 주세요.");
      return;
    }
    setGoalSaving(true);
    setError("");
    try {
      const signature = JSON.stringify([goalDraftKey, goalSignature, be2AnalysisId.id]);
      if (goalAttempt.current?.signature !== signature) {
        goalAttempt.current = { signature, key: crypto.randomUUID() };
      }
      const result = currentGoalDraft
        ? await be2Api.editGoal(s.parent, s.be1FamilyId, currentGoalDraft.result, goalInput)
        : await be2Api.createGoal(s.parent, s.be1FamilyId, goalInput, goalAttempt.current.key);
      setGoalDrafts((previous) => ({ ...previous, [goalDraftKey]: { result, signature: goalSignature } }));
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "목표 작성안을 저장하지 못했어요.");
    } finally {
      setGoalSaving(false);
    }
  }
  const save = async () => {
    if (savingRef.current || !s.draftPortfolio) return;
    if (!validPortfolio(s, s.draftPortfolio)) {
      setError(
        "3단계에서 예산·상품 조건을 확인하고, 예산이 잉여액을 넘으면 2단계의 확인란도 다시 확인해 주세요.",
      );
      return;
    }
    savingRef.current = true;
    setSaving(true);
    setError("");
    const redesign =
      s.replanDraft?.mode === "new" && !s.resolvedSurplusEvents?.includes(s.replanDraft.eventId);
    if (redesign && s.savedPlan?.fingerprint !== s.replanDraft?.baseFingerprint) {
      savingRef.current = false;
      setSaving(false);
      setError("기준 계획이 변경됐어요. 홈에서 제안을 다시 확인해 주세요.");
      return;
    }
    const snapshot = { ...createSavedPlan(s, s.draftPortfolio), childId: targetChildId(s) };
    snapshot.id = `plan-${snapshot.childId}`;
    try {
      await mockApi.save();
      setS((prev) => ({
        ...(redesign ? finishReplan(prev, snapshot, "new") : prev),
        savedPlan: snapshot,
        plans: upsertPlan(plansOf(prev), snapshot),
        savedVersion: s.version,
        screen: redesign ? "replan-complete" : "complete",
        planningPromptSeen: true,
      }));
      navigation.current = [];
      window.scrollTo(0, 0);
    } catch {
      setError("모의 저장에 실패했어요. 입력한 내용은 남아 있으니 다시 시도해 주세요.");
    } finally {
      savingRef.current = false;
      setSaving(false);
    }
  };
  const isSignup = signupScreens.includes(screen);
  const footer = (label: string, action: () => void, disabled = false, subtitle?: string) =>
    createPortal(
      isSignup ? (
        <div className="bottom-bar signup-bottom-bar">
          <SignupFooter label={label} onClick={action} disabled={disabled} note={subtitle} />
        </div>
      ) : (
      <div className="bottom-bar">
        {subtitle && <small>{subtitle}</small>}
        <Button disabled={disabled} onClick={action}>
          {label}
          <Icon name="arrow" size={18} />
        </Button>
      </div>
      ),
      document.getElementById("app-actions") ?? document.body,
    );
  const props = { s, update, go, footer, notify, fail: setError };
  const loadDemo = (demo: "new" | "registered" | "existing" | "reset") => {
    if (savingRef.current) return;
    requestId.current++;
    navigation.current = [];
    setError("");
    setMode("success");
    setPromptOpen(false);
    setS(demo === "reset" ? structuredClone(initialState) : createDemoState(demo));
    setDemoOpen(false);
    window.scrollTo(0, 0);
    notify("시연용 모의 상태로 전환했어요.");
  };
  if (screen === "splash") {
    // 09 도입 페이지: 사이트 첫 장면이에요. 버튼을 눌러야 다음으로 넘어가요.
    const startPlan = () => go(s.registrationCompleted ? "home" : useLiveBe1 && s.be1FamilyId ? "family" : "start");
    const joinByInvite = () => {
      if (useLiveBe1) {
        go("invite", { parent: "B" });
        return;
      }
      const code = new URLSearchParams(window.location.search).get("invite");
      if (code === s.invitation.code && s.invitation.status !== "none") go("invite");
      else notify("시연용: 배우자가 보낸 초대 링크로 들어오면 참여할 수 있어요.");
    };
    return (
      <div className="app-shell splash-screen">
        <div className="splash-body">
          <h1 className="splash-title">
            우리 아이
            <br />
            <span>WON해</span>
          </h1>
          <p className="splash-lead">
            엄마 아빠가 함께 준비하는
            <br />
            우리 아이의 내일
          </p>
          <ul className="splash-features">
            <li>
              <span className="splash-feature-icon">
                <Icon name="spark" size={20} />
              </span>
              <span>
                <strong>우리 가족에 맞는 계획을 추천해요</strong>
                <small>
                  간단한 질문으로 투자 성향을 파악해
                  <br />
                  아이별 포트폴리오를 짜드려요
                </small>
              </span>
            </li>
            <li>
              <span className="splash-feature-icon">
                <Icon name="bell" size={20} />
              </span>
              <span>
                <strong>여윳돈이 생기면 먼저 알려드려요</strong>
                <small>
                  가계 변화를 살피다가
                  <br />
                  더 나은 방법을 제안해요
                </small>
              </span>
            </li>
          </ul>
        </div>
        <div className="splash-actions">
          <Button onClick={startPlan}>우리 아이 계획 시작하기</Button>
          <Button variant="secondary" onClick={joinByInvite}>
            초대 코드로 참여하기
          </Button>
        </div>
      </div>
    );
  }
  return (
    <div className={`app-shell app-screen-${screen}`}>
      {isSignup ? (
        <div className="signup-top">
          <SignupHeader title={titles[screen]} onBack={back} />
          {!s.registrationCompleted &&
            s.parent === s.invitation.from &&
            registrationStep[screen] !== undefined && (
              <SignupProgress
                step={registrationStep[screen]! + 1}
                label={signupStepLabels[registrationStep[screen]!]}
              />
            )}
        </div>
      ) : (
      <header className={`header ${["home", "start"].includes(screen) ? "start-header" : ""}`}>
        {["home", "start"].includes(screen) ? (
          <button className="brand-mark" aria-label="홈으로 이동" onClick={() => go("home")}>
            <Icon name="spark" size={18} />
          </button>
        ) : (
          <button className="icon-button" aria-label="뒤로 가기" onClick={back}>
            <Icon name="back" />
          </button>
        )}
        <strong>{titles[screen]}</strong>
        <button className="demo-pill" onClick={() => setDemoOpen(true)} disabled={saving}>
          DEMO
        </button>
      </header>
      )}
      {!isSignup &&
        !s.registrationCompleted &&
        s.parent === s.invitation.from &&
        registrationScreens.includes(screen) && (
          <div className="stepper">
            <div>
              {["가족 연결", "동의·금융정보", "재무 분석 확정", "자녀 등록"].map((label, i) => (
                <span className={i <= registrationStep[screen]! ? "done" : ""} key={label}>
                  <i />
                  {label}
                </span>
              ))}
            </div>
          </div>
        )}
      {!isSignup && planStep[screen] !== undefined && (
        <div className="stepper">
          <div>
            {["자녀별 목표", "선호도 확인", "추천·계획 확정"].map((label, i) => (
              <span className={i <= planStep[screen]! ? "done" : ""} key={label}>
                <i />
                {label}
              </span>
            ))}
          </div>
        </div>
      )}
      <main
        key={screen}
        className={`main screen-${screen} ${[...onboardingScreens, ...surveyScreens, "assets", "household-analysis"].includes(screen) ? "compact-screen" : ""}`}
      >
        {storageFailed && (
          <Notice warning>
            브라우저에 저장할 수 없어 새로고침 시 진행 내용이 사라질 수 있어요.
          </Notice>
        )}
        {screen === "home" && <Home {...props} />}
        {(surveyScreens as readonly Screen[]).includes(screen) && <SurveyFlow {...props} />}
        {screen === "household-analysis" && (useLiveBe2 && s.be1FamilyId
          ? <Be2HouseholdAnalysis key={be2Scope} family={s.be1FamilyId} actor={s.parent} onContinue={continueFromBe2} />
          : <HouseholdAnalysis {...props} />)}
        {["surplus-proposal", "replan-compare", "replan-products", "replan-complete"].includes(
          screen,
        ) && <ReplanFlow {...props} save={saveReplan} saving={saving} />}
        {["start", "assets"].includes(screen) && <Registration {...props} />}
        {isBe1Screen && <Be1Onboarding {...props} syncBe1={syncBe1} connectionReturn={connectionReturn} />}
        {!isBe1Screen && onboardingScreens.includes(screen) && !["home", "start"].includes(screen) && (
          <Onboarding
            {...props}
            analyze={useLiveBe2 ? () => void saveBe2Goal() : beginAnalysis}
            liveGoal={useLiveBe2 ? {
              saving: goalSaving,
              saved: !!savedBe2Goal,
              available: Math.min(s.confirmedAnalysis?.surplus ?? 0, currentGoalDraft?.result.budget.remainingKrw ?? Infinity),
            } : undefined}
            mode={mode}
            setMode={setMode}
            connectionReturn={connectionReturn}
          />
        )}
        {planScreens.includes(screen) && (
          <PlanFlow
            {...props}
            save={s.replanDraft && ["increase", "decrease"].includes(s.replanDraft.mode) ? saveReplan : save}
            saving={saving}
          />
        )}
        {screen === "complete" && (
          <div className="save-complete complete-split">
            <section className="complete-hero">
              <span className="pill pill-blue complete-pill">계획 확정 · 모의 저장</span>
              <span className="complete-check">
                <Icon name="check" size={28} />
              </span>
              <h1>
                {s.child.name ? `${s.child.name}의 ` : "아이의 "}계획을
                <br />
                확정했어요
              </h1>
              <p>
                홈 대시보드에서 가구 전체 납입 계획과
                <br />
                자녀별 달성 전망을 확인할 수 있어요.
              </p>
              {s.savedPlan && (
                <div className="complete-timeline">
                  <div>
                    <span>지금 · {new Date(s.savedPlan.savedAt).toLocaleDateString("ko-KR")}</span>
                    <span>
                      {s.savedPlan.goal.name} · {duration(s.savedPlan.goal.months)} 뒤
                    </span>
                  </div>
                  <i />
                </div>
              )}
            </section>
            <section className="complete-sheet">
              {s.savedPlan && (
                <div className="home-rows">
                  <KeyValueRow
                    label="목표"
                    value={`${s.savedPlan.goal.name} ${money(s.savedPlan.goal.amount)}`}
                  />
                  <KeyValueRow label="기간" value={duration(s.savedPlan.goal.months)} />
                  <KeyValueRow
                    label="월 총부담"
                    value={money(s.savedPlan.portfolio.monthly)}
                    className="is-total"
                  />
                </div>
              )}
              <p className="complete-note">
                실제 공동 승인·상품 가입·납입·거래가 완료된 것은 아니에요. 공동 승인 방식은 아직 검토
                중이에요.
              </p>
            </section>
            {footer("홈에서 내 계획 확인하기", () => go("home"))}
          </div>
        )}
      </main>
      {error && (
        <div className="error-message" role="alert">
          <Icon name="info" size={18} />
          {error}
          <button onClick={() => setError("")} aria-label="오류 닫기">
            ×
          </button>
        </div>
      )}

      {promptOpen && (
        <div className="modal-backdrop">
          <section
            className="reset-dialog planning-prompt"
            role="dialog"
            aria-modal="true"
            aria-label="자녀별 목표 설정 시작"
          >
            <span className="icon-tile">
              <Icon name="goal" />
            </span>
            <span className="eyebrow">가족 등록을 마쳤어요</span>
            <h2>
              이제 아이별 목표를 정하고
              <br />
              맞춤 계획을 만들어볼까요?
            </h2>
            <p>
              확정한 가구 분석을 보면서 목표와 월 납입액을 정하면,
              <br />
              선호도에 맞는 포트폴리오를 추천해드려요.
              <br />
              나중에 홈의 자녀별 카드에서 다시 시작할 수 있어요.
            </p>
            <Button
              onClick={() => {
                update(startPlanFor(s, s.children[0]?.id ?? ""), true);
                go("goal");
              }}
            >
              {s.children[0] ? `${s.children[0].name} 목표 설정하기` : "자녀별 목표 설정하기"}
            </Button>
            <Button variant="text" onClick={() => setPromptOpen(false)}>
              나중에 할게요
            </Button>
          </section>
        </div>
      )}
      {demoOpen && (
        <div className="modal-backdrop">
          <section
            className="reset-dialog demo-dialog"
            role="dialog"
            aria-modal="true"
            aria-label="시연 전용 설정"
          >
            <span className="badge">시연 전용 · 일반 사용자 기능 아님</span>
            <h2>어떤 상황을 살펴볼까요?</h2>
            <p>
              선택하면 현재 브라우저의 모의 데이터가 교체돼요.
              <br />
              실제 고객 정보나 거래에는 영향을 주지 않아요.
            </p>
            <Button variant="secondary" onClick={() => loadDemo("new")}>
              최초 가입 과정 시연
            </Button>
            <Button variant="secondary" onClick={() => loadDemo("registered")}>
              가입 직후 홈 시연 · 계획 없음
            </Button>
            <Button onClick={() => loadDemo("existing")}>기존 이용자 홈 시연 · 모의 계획</Button>
            <Button variant="text" onClick={() => loadDemo("reset")}>
              데모 초기화
            </Button>
            <Button variant="text" onClick={() => setDemoOpen(false)}>
              계속 둘러보기
            </Button>
          </section>
        </div>
      )}
    </div>
  );
}
