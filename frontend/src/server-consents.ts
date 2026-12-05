import { financeApi, type ServerConnection, type ServerConsent } from "./be2FinanceApi";

type Api = Pick<ReturnType<typeof financeApi>, "consents" | "registerConsent" | "revokeConsent">;
export type ConsentSelection = { collection: boolean; analysis: boolean; share: boolean };

export async function saveConsentSelection(api: Api, selected: ConsentSelection, sources: ServerConnection[],
  partnerId: string | undefined, level: "SUMMARY" | "DETAIL"): Promise<ServerConsent[]> {
  // Re-read on every attempt: some writes may already have succeeded before a network failure.
  const { items } = await api.consents();
  const active = items.filter((consent) => consent.status === "ACTIVE");
  const choices = [
    { type: "MYDATA_CONNECTION" as const, enabled: selected.collection, version: "mydata-2026.12",
      // The server exposes only this guardian's connectable sources, including disconnected/expired ones.
      scope: { sources: sources.map(({ institutionCode, sector, dataTypes }) => ({ institutionCode, sector, dataTypes })) } },
    { type: "ANALYSIS" as const, enabled: selected.analysis, version: "analysis-2026.12", scope: {} },
    { type: "FAMILY_SHARE" as const, enabled: selected.share && Boolean(partnerId), version: "share-2026.12",
      scope: { level, recipientGuardianId: partnerId } },
  ];
  if (selected.collection && !active.some((consent) => consent.consentType === "MYDATA_CONNECTION")
    && !sources.length) throw new Error("조회 가능한 금융정보 연결이 없어요.");
  for (const choice of choices) {
    const previous = active.filter((consent) => consent.consentType === choice.type);
    if (!choice.enabled) {
      for (const consent of previous) await api.revokeConsent(consent.consentId);
    } else if (!previous.length || (choice.type === "FAMILY_SHARE"
      && !previous.some((consent) => consent.scope.level === level && consent.scope.recipientGuardianId === partnerId))) {
      await api.registerConsent({ consentType: choice.type, policyVersion: choice.version, scope: choice.scope,
        ...(choice.type === "MYDATA_CONNECTION" ? { renew: true } : {}) });
    }
  }
  return (await api.consents()).items;
}
