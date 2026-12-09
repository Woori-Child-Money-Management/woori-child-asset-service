// Replace this boundary with Spring Boot requests when a real API is available.
export type AnalysisMode = "success" | "empty" | "failure";
export const mockApi = {
  async connectFinancials(mode: AnalysisMode): Promise<{ connected: true }> {
    await new Promise((resolve) => setTimeout(resolve, 650));
    if (mode === "failure")
      throw new Error("모의 정보 연결에 실패했어요. 입력과 선택은 유지했으니 다시 시도해 주세요.");
    if (mode === "empty")
      throw new Error("조회된 모의 정보가 없어요. 연결 응답 설정을 확인하고 다시 시도해 주세요.");
    return { connected: true };
  },
  async analyze(mode: AnalysisMode): Promise<{ plans: string[] }> {
    await new Promise((resolve) => setTimeout(resolve, 2400));
    if (mode === "failure")
      throw new Error("모의 분석에 실패했어요. 입력한 정보는 안전하게 남아 있어요.");
    return { plans: mode === "empty" ? [] : ["base", "mix", "protect"] };
  },
  async save(): Promise<{ mock: true }> {
    await new Promise((resolve) => setTimeout(resolve, 700));
    return { mock: true };
  },
};
