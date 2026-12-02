import { initialState, type State } from "./model";
import { calculatePortfolios, createSavedPlan } from "./planning";
import { mockChildAssets } from "./portfolio-data";
import { confirmAnalysis } from "./household-plans";

export function createDemoState(mode: "new" | "registered" | "existing"): State {
  const s = structuredClone(initialState);
  // 최초 가입 시연은 09 도입 페이지(splash)부터 시작해요.
  s.screen = mode === "new" ? "splash" : "home";
  if (mode === "new") return s;
  s.members = { A: { name: "김수연", role: "엄마" }, B: { name: "", role: "" } };
  s.child = { name: "지우", birth: `${new Date().getFullYear() - 8}-01-01`, saved: true };
  s.children = [{ id: "child-1", name: s.child.name, birth: s.child.birth }];
  s.childCount = 1;
  s.family.A = { connected: true, analysis: true, share: false };
  s.assets = structuredClone(mockChildAssets.filter((a) => a.owner === "A"));
  s.registrationCompleted = true;
  s.confirmedAnalysis = confirmAnalysis(s);
  if (mode === "registered") return s;
  s.planningPromptSeen = true;
  s.family.A.share = true;
  s.family.A.shareDetails = true;
  s.family.B = { connected: true, analysis: true, share: true, shareDetails: true };
  s.invitation.status = "accepted";
  // 시연용 진단 결과: 위험중립형 · 균형형
  s.survey = {
    risk: [2, 3, 3, 2, 2],
    pairs: ["equal", "equal", "equal", "equal", "equal", "equal"],
    index: 10,
    completed: true,
    by: "A",
  };
  s.planOptions = { ...s.planOptions, childId: "child-1", liquidityReady: true, insuranceConsent: true };
  s.members.B = { name: "이준호", role: "아빠" };
  // 부부 모두 공유한 상태로 다시 확정하고, 둘째는 아직 목표가 없는 상태로 보여줘요.
  s.confirmedAnalysis = confirmAnalysis(s);
  s.children.push({ id: "child-2", name: "지안", birth: `${new Date().getFullYear() - 5}-06-15` });
  s.childCount = 2;
  // 시연용: 지우 계획에 이미 모아둔 자금이 있어 "% 준비"가 0이 아니게 보여요.
  s.goal = { ...s.goal, current: 5000000 };
  const p = calculatePortfolios(s)[0];
  s.draftPortfolio = p;
  s.amounts = p.amounts;
  s.selected = p.productIds;
  s.savedPlan = { ...createSavedPlan(s, p), id: "plan-child-1", childId: "child-1" };
  s.plans = [s.savedPlan];
  s.savedVersion = s.version;
  return s;
}
