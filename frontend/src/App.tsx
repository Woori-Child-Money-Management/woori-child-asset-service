import { duplicateChildName } from "./child-names";
import ServerReviewFlow, { type ServerReviewStage } from "./ServerReviewFlow";
import { useEffect, useRef, useState } from "react";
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
import { duration, initialState, loadState, money, STORAGE_KEY, type Screen, type State } from "./model";
import { applyDraftPatch, createSavedPlan, validPortfolio } from "./planning";
import { createDemoState } from "./demo";
import { mockApi, type AnalysisMode } from "./services";
import { financeApi, FinanceApiError, type AnalysisDraft, type ConfirmedAnalysis, type DashboardSummary, type GoalDraft, type RegisteredChild, type ServerFamily, type InvestmentProfile } from "./be2FinanceApi";
import Onboarding, { onboardingScreens } from "./Onboarding";
import Registration from "./Registration";
import { ChildCount } from "./FamilyRegistration";
import Home from "./Home";
import { Capsule, WonServiceGuide } from "./WonServices";
import ServerCapsule from "./ServerCapsule";
import PlanFlow from "./PlanFlow";
import InitialDraftRecommendation, { type ServerPlanStage } from "./InitialDraftRecommendation";
import ServerProductCatalog from "./ServerProductCatalog";
import ServerOnboarding, { ReceivedFamilyInvitations } from "./ServerOnboarding";
import { childrenWithoutActiveGoal } from "./server-goals";
import { surveyProfileInput } from "./server-survey";
import ReplanFlow from "./ReplanFlow";
import { createDecreaseDraft, decreasePreview, finishReplan, increasePreview, isLegacyIncreaseFixture, mockSurplusEvent } from "./replan";
import { canAnalyzeParent } from "./plan-household";
import HouseholdAnalysis from "./HouseholdAnalysis";
import ChildInformation from "./ChildInformation";
import GoalEntry from "./GoalEntry";
import { ServerDashboard } from "./ServerDashboard";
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
  "won-service": "우리WON과 준비하기",
  capsule: "금융 타임캡슐",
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
function confirmedAnalysisState(analysis: DashboardSummary["financeSummary"]): State["confirmedAnalysis"] {
  return {
    status: "CONFIRMED", version: 1, included: [], assets: 0, confirmedAt: analysis.confirmedAt,
    income: analysis.monthlyAvgIncomeKrw, expenses: analysis.monthlyAvgFixedExpenseKrw,
    surplus: analysis.monthlyAvailableKrw,
  };
}

export default function App({ serverFamily, startAtHome = false, startAtRegistration = false, startAtInvitation = false, receivedInvitation }: {
  serverFamily?: ServerFamily; startAtHome?: boolean; startAtRegistration?: boolean; startAtInvitation?: boolean;
  receivedInvitation?: { invitationId: string; token: string };
}) {
  const [s, setS] = useState<State>(() => serverFamily
    ? { ...structuredClone(initialState), screen: startAtInvitation ? "invite" : startAtHome ? "home" : startAtRegistration ? "start" : "splash" }
    : loadState());
  const [error, setError] = useState("");
  const [analysisDetailsOpen, setAnalysisDetailsOpen] = useState(false);
  const changeAnalysisDetails = (open: boolean) => {
    setAnalysisDetailsOpen(open);
    document.querySelector(".phone-display .main")?.scrollTo(0, 0);
  };
  useEffect(() => {
    document.querySelector(".phone-display .main")?.scrollTo(0, 0);
  }, [analysisDetailsOpen]);
  const [toast, setToast] = useState("");
  const [mode, setMode] = useState<AnalysisMode>("success");
  const [saving, setSaving] = useState(false);
  const [storageFailed, setStorageFailed] = useState(false);
  const [demoOpen, setDemoOpen] = useState(false);
  const [promptOpen, setPromptOpen] = useState(false);
  const [goalReminderPending, setGoalReminderPending] = useState(false);
  const [serverDrafts, setServerDrafts] = useState<Record<string, GoalDraft>>({});
  const [pendingChildren, setPendingChildren] = useState<State["children"]>([]);
  const [serverDashboard, setServerDashboard] = useState<DashboardSummary>();
  const [checkingSavedPlan, setCheckingSavedPlan] = useState(Boolean(serverFamily));
  const [savedPlanCheckError, setSavedPlanCheckError] = useState("");
  const [savedPlanCheckAttempt, setSavedPlanCheckAttempt] = useState(0);
  const [serverReviewStage, setServerReviewStage] = useState<ServerReviewStage>("surplus-proposal");
  const [serverReviewEvent, setServerReviewEvent] = useState<string>();
  const [serverHomeChild, setServerHomeChild] = useState<string>();
  const [serverDetail, setServerDetail] = useState<string>();
  const [serverPlanBusy, setServerPlanBusy] = useState(false);
  const [serverPlanStage, setServerPlanStage] = useState<ServerPlanStage>("portfolio");
  const [serverSaving, setServerSaving] = useState(false);
  const [serverJoining, setServerJoining] = useState(startAtInvitation);
  const [followUpDraft, setFollowUpDraft] = useState<AnalysisDraft>();
  const [reviewWaitUntil, setReviewWaitUntil] = useState(0);
  const [openingFollowUp, setOpeningFollowUp] = useState(false);
  const [serverFreshAnalysis, setServerFreshAnalysis] = useState(false);
  const [serverSurvey, setServerSurvey] = useState<{ signature: string; profile: InvestmentProfile }>();
  const serverChildIds = useRef(new Set<string>());
  const serverRegistered = useRef<State["children"]>([]);
  const serverRequest = useRef<{ signature: string; key: string } | null>(null);
  const savingRef = useRef(false),
    requestId = useRef(0);
  const navigation = useRef<Screen[]>([]);
  const connectionReturn = useRef<Screen>("family");
  const screen = s.screen;
  const displayScreen = serverFamily && screen === "portfolio" ? serverPlanStage
    : serverFamily && screen === "surplus-proposal" ? serverReviewStage : screen;
  useEffect(() => {
    if (!serverFamily) return;
    const controller = new AbortController();
    void financeApi(serverFamily.guardianId, serverFamily.familyId).dashboard(controller.signal)
      .then((dashboard) => {
        if (controller.signal.aborted || !dashboard.children.some((child) => child.goal && child.planId)) return;
        setServerDashboard(dashboard);
        setServerJoining(false);
        setS((state) => ({
          ...state,
          screen: "home",
          registrationCompleted: true,
          confirmedAnalysis: confirmedAnalysisState(dashboard.financeSummary),
        }));
      })
      .catch((reason: unknown) => {
        if (controller.signal.aborted) return;
        if (reason instanceof FinanceApiError && ["NO_ACCESSIBLE_CONFIRMED", "FORBIDDEN"].includes(reason.code)) return;
        setSavedPlanCheckError("저장된 계획을 확인할 수 없어요. 잠시 후 다시 시도해 주세요.");
      })
      .finally(() => {
        if (!controller.signal.aborted) setCheckingSavedPlan(false);
      });
    return () => controller.abort();
  }, [serverFamily, savedPlanCheckAttempt]);

  const update = (patch: Partial<State>, affectsPlan = false) =>
    setS((prev) => applyDraftPatch(prev, patch, affectsPlan));
  /** patch가 있으면 화면 이동과 같이 저장하고, 이동 조건도 그 값을 반영해 검사해요. */
  const go = (requested: Screen, patch?: Partial<State>) => {
    if (serverFamily && !["splash", "start", "invite", "connect", "household-analysis", "child-count", "child", "goal", "home", "dashboard", "products", "survey-intro", "survey", "survey-result", "portfolio", "surplus-proposal", "won-service", "capsule"].includes(requested)) return;
    const view: State = patch ? { ...s, ...patch } : s;
    // 05 자녀별 목표 설정이 가계 분석·예산 입력을 함께 맡아요.
    const wanted: Screen = requested === "recommend" || requested === "analysis" ? "goal" : requested;
    // 확정한 가구 재무 분석이 있어야 자녀 등록·목표·추천·대시보드를 쓸 수 있어요.
    const gated = analysisGatedScreens.includes(wanted);
    let next: Screen = wanted;
    if (gated && !serverFamily && !canAnalyzeParent(view, view.parent)) {
      next = view.registrationCompleted ? "family" : "connect";
      notify("마이데이터 연결과 분석 동의를 먼저 해주세요.");
    } else if (gated && !analysisConfirmed(view) && !(serverFamily && wanted === "dashboard")) {
      next = "household-analysis";
      notify("가구 재무 분석을 먼저 확정해 주세요.");
    }
    if (["connect", "invite"].includes(next) && !["connect", "invite"].includes(screen))
      connectionReturn.current = screen === "assets" ? "assets" : "family";
    // Finish connection/invitation subflows at their hub without keeping them in back history.
    const returnIndex = navigation.current.lastIndexOf(next);
    if (
      ["connect", "invite"].includes(screen) &&
      next === connectionReturn.current &&
      returnIndex >= 0
    )
      navigation.current = navigation.current.slice(0, returnIndex);
    else if (next !== screen) navigation.current.push(screen);
    setError("");
    if (serverFamily && next === "portfolio" && screen !== "portfolio") setServerPlanStage("portfolio");
    if (serverFamily && requested !== "invite") setServerJoining(false);
    if (serverFamily && next === "household-analysis" && screen !== next) setServerFreshAnalysis(screen === "connect");
    setPromptOpen(false);
    if (next !== "household-analysis") setAnalysisDetailsOpen(false);
    update({ ...patch, screen: next });
    window.scrollTo(0, 0);
  };
  const notify = (message: string) => setToast(message);
  const back = () => {
    if (screen === "household-analysis" && analysisDetailsOpen) { changeAnalysisDetails(false); return; }
    if (serverFamily) {
      if (screen === "survey" && s.survey.index > 0) update({ survey: { ...s.survey, index: s.survey.index - 1 } });
      else if (screen === "survey") go("survey-intro");
      else if (screen === "survey-intro" || screen === "survey-result") go("goal");
      else if (screen === "portfolio") {
        if (serverPlanStage === "complete") go("home");
        else if (serverPlanStage === "approval" || serverPlanStage === "products") {
          setServerPlanStage(serverPlanStage === "approval" ? "products" : "portfolio");
          window.scrollTo(0, 0);
        } else go("survey-result");
      }
      else if (screen === "surplus-proposal") {
        if (serverPlanBusy) return;
        if (serverReviewStage === "replan-products" || serverReviewStage === "replan-compare") {
          setServerReviewStage(serverReviewStage === "replan-products" ? "replan-compare" : "surplus-proposal");
          window.scrollTo(0, 0);
        } else go("home");
      }
      else if (screen === "start") go("splash");
      else if (screen === "invite") go("start");
      else if (screen === "connect") go("invite");
      else if (screen === "household-analysis") go(navigation.current.at(-1) === "home" ? "home" : "connect");
      else if (["products", "won-service", "capsule"].includes(screen)) go("home");
      else if (screen === "child-count") go("household-analysis");
      else if (screen === "child" && navigation.current.at(-1) === "child-count") go("child-count");
      else if (["dashboard", "goal", "child"].includes(screen)) go("home");
      else go("household-analysis");
      return;
    }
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
      connect: s.registrationCompleted ? connectionReturn.current : "invite",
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
      "won-service": "home",
      capsule: "home",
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
      if (serverFamily) return;
      localStorage.setItem(STORAGE_KEY, JSON.stringify(s));
      setStorageFailed(false);
    } catch {
      setStorageFailed(true);
    }
  }, [s, serverFamily]);
  useEffect(() => {
    if (!serverFamily || screen !== "home" || !goalReminderPending || !pendingChildren.length) return;
    const timer = setTimeout(() => {
      setGoalReminderPending(false);
      setPromptOpen(true);
    }, 8000);
    return () => clearTimeout(timer);
  }, [serverFamily, screen, goalReminderPending, pendingChildren.length]);
  useEffect(() => {
    if (!toast) return;
    const timer = setTimeout(() => setToast(""), 4000);
    return () => clearTimeout(timer);
  }, [toast]);
  useEffect(() => {
    if (
      !serverFamily &&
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
    serverFamily,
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
  const footer = (label: string, action: () => void, disabled = false, subtitle?: string, secondary?: { label: string; action: () => void }) =>
    createPortal(
      isSignup ? (
        <div className="bottom-bar signup-bottom-bar">
          {secondary && <Button variant="text" disabled={disabled} onClick={secondary.action}>{secondary.label}</Button>}
          <SignupFooter label={label} onClick={action} disabled={disabled} note={subtitle} />
        </div>
      ) : (
      <div className="bottom-bar">
        {secondary && <Button variant="text" disabled={disabled} onClick={secondary.action}>{secondary.label}</Button>}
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
  const serverTarget = serverFamily ? s.children.find((child) => child.id === targetChildId(s)) ?? s.children[0] : undefined;
  const serverDraft = serverTarget ? serverDrafts[serverTarget.id] : undefined;

  function openServerGoal(analysis: ConfirmedAnalysis, registered: RegisteredChild[], dashboard: DashboardSummary) {
    const children = registered.map((child) => ({ id: child.childId, name: child.displayName, birth: child.birthDate }));
    serverChildIds.current = new Set(children.map((child) => child.id));
    serverRegistered.current = children;
    setServerDashboard(dashboard);
    const inputChildren = pendingChildren.length ? pendingChildren : [{ id: crypto.randomUUID(), name: "", birth: "" }];
    go("child-count", {
      children: inputChildren,
      childCount: inputChildren.length,
      registrationCompleted: true,
      planOptions: { ...initialState.planOptions, childId: inputChildren[0]?.id ?? "" },
      goal: { ...initialState.goal },
      planDesign: currentDesign(initialState),
      confirmedAnalysis: confirmedAnalysisState(analysis),
    });

  }

  async function serverAnalysisPatch(): Promise<Partial<State>> {
    if (!serverFamily) return {};
    const { analysis } = await financeApi(serverFamily.guardianId, serverFamily.familyId).latest();
    if (!analysis) throw new Error("가구 재무 분석을 먼저 확정해 주세요.");
    return { confirmedAnalysis: {
      status: "CONFIRMED", version: 1, included: [], assets: 0, confirmedAt: analysis.confirmedAt,
      income: analysis.monthlyAvgIncomeKrw, expenses: analysis.monthlyAvgFixedExpenseKrw,
      surplus: analysis.monthlyAvailableKrw,
    }, registrationCompleted: true };
  }

  async function addServerChildren() {
    try {
      if (!serverFamily) return;
      const [patch, dashboard] = await Promise.all([serverAnalysisPatch(), financeApi(serverFamily.guardianId, serverFamily.familyId).dashboard()]);
      setServerDashboard(dashboard);
      const children = pendingChildren.length ? pendingChildren : [{ id: crypto.randomUUID(), name: "", birth: "" }];
      go("child-count", { ...patch, children, childCount: children.length,
        child: { name: "", birth: "", saved: false }, goal: { ...initialState.goal }, planDesign: currentDesign(initialState) });
    } catch (problem) { setError(problem instanceof Error ? problem.message : "분석 결과를 확인할 수 없어요."); }
  }

  function startPendingGoals(children: State["children"], childId = children[0]?.id, patch: Partial<State> = {}) {
    if (!childId) return;
    const draft = serverDrafts[childId];
    go("goal", {
      ...patch, children, childCount: children.length,
      planOptions: { ...initialState.planOptions, childId },
      goal: draft ? { ...initialState.goal, name: draft.goal.goalName, amount: draft.goal.targetAmountKrw, months: draft.goal.durationMonths }
        : { ...initialState.goal },
      planDesign: { ...currentDesign(initialState), budgetInput: draft ? String(draft.goal.monthlyBudgetKrw) : "" },
    });
  }

  async function selectServerGoal(childId?: string) {
    if (serverFamily && pendingChildren.length && (!childId || pendingChildren.some((child) => child.id === childId))) {
      setError("");
      try {
        setServerDashboard(await financeApi(serverFamily.guardianId, serverFamily.familyId).dashboard());
        startPendingGoals(pendingChildren, childId, await serverAnalysisPatch());
      } catch (problem) {
        setError(problem instanceof Error ? problem.message : "가구 잔여 예산을 확인할 수 없어요.");
      }
      return;
    }
    if (!childId) {
      await addServerChildren();
      return;
    }
    if (!serverFamily) return;
    setError("");
    try {
      const api = financeApi(serverFamily.guardianId, serverFamily.familyId);
      const [{ items }, dashboard, patch] = await Promise.all([api.children(), api.dashboard(), serverAnalysisPatch()]);
      const children = items.map((child) => ({ id: child.childId, name: child.displayName, birth: child.birthDate }));
      serverRegistered.current = children;
      serverChildIds.current = new Set(children.map((child) => child.id));
      setServerDashboard(dashboard);
      if (dashboard.children.some((child) => child.childId === childId && child.goal !== null)) {
        setServerDetail(childId);
        go("dashboard", patch);
        return;
      }
      const eligible = childrenWithoutActiveGoal(items, dashboard);
      if (!eligible.some((child) => child.childId === childId)) {
        setError("자녀의 현재 목표 상태를 확인할 수 없어요. 분석 결과에서 다시 진행해 주세요.");
        return;
      }
      const draft = serverDrafts[childId];
      go("goal", {
        ...patch, children: eligible.map((child) => ({ id: child.childId, name: child.displayName, birth: child.birthDate })),
        planOptions: { ...initialState.planOptions, childId },
        goal: draft ? { ...initialState.goal, name: draft.goal.goalName, amount: draft.goal.targetAmountKrw, months: draft.goal.durationMonths }
          : { ...initialState.goal },
        planDesign: { ...currentDesign(initialState), budgetInput: draft ? String(draft.goal.monthlyBudgetKrw) : "" },
      });
    } catch (problem) {
      setError(problem instanceof Error ? problem.message : "자녀의 목표 상태를 확인할 수 없어요.");
    }
  }

  async function validateServerChildNames(children: State["children"]) {
    if (!serverFamily) return;
    const { items } = await financeApi(serverFamily.guardianId, serverFamily.familyId).children();
    const duplicate = duplicateChildName(children, items.map(child => ({ id: child.childId, name: child.displayName, birth: child.birthDate })));
    if (duplicate) throw new Error(`‘${duplicate}’ 이름은 이미 등록되어 있어요. 다른 이름이나 별명을 입력해 주세요.`);
  }

  async function saveServerGoal() {
    if (!serverFamily || !serverTarget || savingRef.current) return;
    const goal = { goalName: s.goal.name, targetAmountKrw: s.goal.amount,
      durationMonths: s.goal.months, monthlyBudgetKrw: budgetValue(currentDesign(s).budgetInput) };
    const input = serverChildIds.current.has(serverTarget.id)
      ? { existingChildId: serverTarget.id, goal }
      : { child: { displayName: serverTarget.name, birthDate: serverTarget.birth }, goal };
    const existing = serverDrafts[serverTarget.id];
    const api = financeApi(serverFamily.guardianId, serverFamily.familyId);
    savingRef.current = true;
    setServerSaving(true);
    setError("");
    try {
      if (!existing && !serverChildIds.current.has(serverTarget.id)) await validateServerChildNames([serverTarget]);
      if (serverChildIds.current.has(serverTarget.id)) {
        const dashboard = await api.dashboard();
        setServerDashboard(dashboard);
        if (dashboard.children.some((child) => child.childId === serverTarget.id && child.goal !== null)) {
          setServerDetail(serverTarget.id);
          go("dashboard");
          notify("이 자녀에게 이미 활성 목표가 있어요. 저장된 계획을 보여드릴게요.");
          return;
        }
      }
      const signature = JSON.stringify(input);
      if (serverRequest.current?.signature !== signature) serverRequest.current = { signature, key: crypto.randomUUID() };
      const saved = existing ? await api.editGoal(existing, goal)
        : await api.createGoal(input, serverRequest.current.key);
      const reloaded = await api.readGoal(saved.compositionRef);
      setServerDrafts((previous) => ({ ...previous, [serverTarget.id]: reloaded }));
      notify(`목표 작성안을 저장했어요. 버전 ${reloaded.draftVersion}`);
      go(s.survey.completed ? "survey-result" : "survey-intro");
    } catch (problem: unknown) {
      setError(problem instanceof Error ? problem.message : "목표 작성안을 저장할 수 없어요.");
    } finally {
      savingRef.current = false;
      setServerSaving(false);
    }
  }
  async function saveServerSurvey() {
    if (!serverFamily || savingRef.current) return;
    if (!serverDraft) { setError("목표 작성안을 먼저 저장해 주세요."); return; }
    const input = surveyProfileInput(s.survey);
    if (!input) { setError("설문을 끝까지 응답해 주세요."); return; }
    const signature = JSON.stringify(input);
    if (serverSurvey?.signature === signature) { go("portfolio"); return; }
    savingRef.current = true;
    setServerSaving(true);
    setError("");
    try {
      const profile = await financeApi(serverFamily.guardianId, serverFamily.familyId).saveProfile(input);
      setServerSurvey({ signature, profile });
      go("portfolio");
    } catch (problem) {
      setError(problem instanceof Error ? problem.message : "설문 결과를 저장할 수 없어요.");
    } finally {
      savingRef.current = false;
      setServerSaving(false);
    }
  }
  const loadDemo = (demo: "new" | "registered" | "existing") => {
    if (savingRef.current) return;
    requestId.current++;
    navigation.current = [];
    setError("");
    setMode("success");
    setPromptOpen(false);
    setS(createDemoState(demo));
    setDemoOpen(false);
    window.scrollTo(0, 0);
    notify("시연용 모의 상태로 전환했어요.");
  };
  if (checkingSavedPlan || savedPlanCheckError) {
    return (
      <main className="app-shell">
        <div className="main">
          {checkingSavedPlan ? <p role="status">저장된 계획을 확인하고 있어요.</p> : <>
            <Notice warning>{savedPlanCheckError}</Notice>
            <Button onClick={() => {
              setSavedPlanCheckError("");
              setCheckingSavedPlan(true);
              setSavedPlanCheckAttempt((attempt) => attempt + 1);
            }}>다시 조회하기</Button>
          </>}
        </div>
      </main>
    );
  }
  if (screen === "splash") {
    // 09 도입 페이지: 사이트 첫 장면이에요. 버튼을 눌러야 다음으로 넘어가요.
    const startPlan = () => go(s.registrationCompleted ? "home" : "start");
    const joinByInvite = () => {
      if (serverFamily) {
        setServerJoining(true);
        go("invite");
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
          {serverFamily && <ReceivedFamilyInvitations family={serverFamily} linkedInvitation={receivedInvitation} />}
          <Button onClick={startPlan}>우리 아이 계획 시작하기</Button>
          <Button variant="secondary" onClick={joinByInvite}>
            초대 코드로 참여하기
          </Button>
        </div>
      </div>
    );
  }
  return (
    <div className={`app-shell app-screen-${displayScreen}`}>
      {isSignup ? (
        <div className="signup-top">
          <SignupHeader title={screen === "household-analysis" && analysisDetailsOpen ? "소득·지출 내역" : titles[screen]} onBack={back} />
          {((serverFamily && screen === "child-count") ||
            (!s.registrationCompleted && s.parent === s.invitation.from)) &&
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
          <button className="icon-button" aria-label="뒤로 가기" onClick={back} disabled={serverPlanBusy}>
            <Icon name="back" />
          </button>
        )}
        <strong>{screen === "household-analysis" && analysisDetailsOpen ? "소득·지출 내역" : titles[displayScreen]}</strong>
        {screen !== "home" && !serverFamily && <button className="demo-pill" onClick={() => setDemoOpen(true)} disabled={saving}>
          DEMO
        </button>}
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
        className={`main screen-${displayScreen} ${screen === "household-analysis" && analysisDetailsOpen ? "finance-details-screen" : ""} ${[...onboardingScreens, ...surveyScreens, "assets", "household-analysis"].includes(screen) ? "compact-screen" : ""}`}
      >
        {storageFailed && (
          <Notice warning>
            브라우저에 저장할 수 없어 새로고침 시 진행 내용이 사라질 수 있어요.
          </Notice>
        )}
        {screen === "home" && !serverFamily && <Home {...props} />}
        {screen === "won-service" && <WonServiceGuide {...props} />}
        {screen === "capsule" && (serverFamily
          ? <ServerCapsule key={`${serverFamily.familyId}:${serverFamily.guardianId}`} family={serverFamily}
              selectedChildId={serverHomeChild} footer={footer} notify={notify} back={() => go("home")} />
          : <Capsule {...props} />)}
        {serverFamily && (screen === "home" || screen === "dashboard") && (
          <ServerDashboard selectedChildId={serverHomeChild} onSelectChild={setServerHomeChild}
            followUpDraft={followUpDraft} onFollowUpDraft={setFollowUpDraft} reviewWaitUntil={reviewWaitUntil}
            openFollowUp={() => { setOpeningFollowUp(true); changeAnalysisDetails(false); go("household-analysis"); }}
            openService={key => go("won-service", { wonService: key })}
            openCapsule={id => { setServerHomeChild(id); go("capsule"); }} openReview={(id) => { setServerReviewEvent(id); setServerReviewStage("surplus-proposal"); go("surplus-proposal"); }} footer={footer} family={serverFamily} childId={screen === "dashboard" ? serverDetail : undefined}
            openChild={(id) => { setServerDetail(id); go("dashboard"); }} openGoal={selectServerGoal} pendingChildren={pendingChildren}
            openAnalysis={() => { setOpeningFollowUp(false); go("household-analysis"); }}
            back={() => go("home")} />
        )}
        {serverFamily && screen === "products" &&
          <ServerProductCatalog family={serverFamily} />}
        {(surveyScreens as readonly Screen[]).includes(screen) && <SurveyFlow {...props}
          onResultContinue={serverFamily ? () => void saveServerSurvey() : undefined}
          savingResult={serverFamily ? serverSaving : undefined} />}
        {screen === "household-analysis" && <HouseholdAnalysis {...props} detailsOpen={analysisDetailsOpen} onDetailsChange={changeAnalysisDetails} serverFamily={serverFamily}
          followUpDraft={openingFollowUp ? followUpDraft : undefined}
          onFollowUpConfirmed={() => {
            setFollowUpDraft(undefined);
            setOpeningFollowUp(false);
            setReviewWaitUntil(Date.now() + 30_000);
            go("home");
          }}
          startFresh={serverFreshAnalysis} onServerContinue={serverFamily ? openServerGoal : undefined}
          onServerViewPlan={(childId) => { setServerDetail(childId); go("dashboard"); }} />}
        {serverFamily && screen === "surplus-proposal" && serverReviewEvent && (
          <ServerReviewFlow key={serverReviewEvent} family={serverFamily} eventId={serverReviewEvent} footer={footer}
            stage={serverReviewStage} setStage={setServerReviewStage} onBusyChange={setServerPlanBusy} back={() => go("home")} />
        )}
        {!serverFamily && ["surplus-proposal", "replan-compare", "replan-products", "replan-complete"].includes(
          screen,
        ) && <ReplanFlow {...props} save={saveReplan} saving={saving} />}
        {serverFamily && ["start", "invite", "connect"].includes(screen) &&
          <ServerOnboarding {...props} family={serverFamily} joinInvitation={serverJoining} />}
        {!serverFamily && ["start", "assets"].includes(screen) && <Registration {...props} />}
        {serverFamily && screen === "child-count" && <ChildCount {...props} />}
        {serverFamily && screen === "child" && (
          <ChildInformation {...props} validateNames={validateServerChildNames} onLater={(children) => {
            setPendingChildren(children);
            setGoalReminderPending(true);
            go("home", { children, childCount: children.length });
          }} onContinue={(children) => {
            setPendingChildren(children);
            startPendingGoals(children);
          }} />
        )}
        {serverFamily && screen === "goal" && (
          <>
            <GoalEntry {...props} serverSaving={serverSaving} onLater={() => {
              setGoalReminderPending(true);
              go("home");
            }} proceed={() => void saveServerGoal()}
              serverBudget={serverDraft ? { committed: serverDraft.budget.householdMonthlyContributionKrw,
                remaining: serverDraft.budget.remainingKrw } : serverDashboard
                  ? { committed: serverDashboard.householdMonthlyContributionKrw, remaining: serverDashboard.remainingKrw }
                  : undefined} />
          </>
        )}
        {serverFamily && screen === "portfolio" && <>
          {serverDraft && serverSurvey && serverSurvey.signature === JSON.stringify(surveyProfileInput(s.survey))
            ? <InitialDraftRecommendation key={`${serverDraft.compositionRef}:${serverDraft.draftVersion}:${serverSurvey.profile.profileVersion}`}
              draft={serverDraft} family={serverFamily} childName={serverTarget?.name} profile={serverSurvey.profile}
              stage={serverPlanStage} setStage={setServerPlanStage} onBusyChange={setServerPlanBusy} footer={footer} onHome={() => go("home")}
              onPrevious={() => go("survey-result")}
              onConfirmed={() => setPendingChildren((children) => children.filter((child) => child.id !== serverTarget?.id))}
              onNextChild={pendingChildren.some((child) => child.id !== serverTarget?.id) ? () => void selectServerGoal() : undefined} />
            : <><Notice>목표 작성안과 설문 결과 저장을 먼저 마쳐 주세요.</Notice><Button onClick={() => go("goal")}>목표 설정으로 돌아가기</Button></>}
        </>}
        {!serverFamily && onboardingScreens.includes(screen) && !["home", "start"].includes(screen) && (
          <Onboarding
            {...props}
            analyze={beginAnalysis}
            mode={mode}
            setMode={setMode}
            connectionReturn={connectionReturn.current}
          />
        )}
        {!serverFamily && planScreens.includes(screen) && (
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
              나중에 홈의 ‘이번 달 할 일’에서 다시 시작할 수 있어요.
            </p>
            <Button
              onClick={() => {
                if (serverFamily) {
                  startPendingGoals(pendingChildren);
                } else {
                  update(startPlanFor(s, s.children[0]?.id ?? ""), true);
                  go("goal");
                }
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
            <Button variant="text" onClick={() => setDemoOpen(false)}>
              계속 둘러보기
            </Button>
          </section>
        </div>
      )}
    </div>
  );
}
