import { financeApi, type ServerConnection, type ServerConsent } from "./be2FinanceApi";

type Api = Pick<ReturnType<typeof financeApi>, "consents" | "registerConsent" | "revokeConsent">;
export type ConsentSelection = { collection: boolean; analysis: boolean; share: boolean };

export function restoreConsentSelection(items: ServerConsent[], connections: ServerConnection[], partnerId?: string) {
  const active = items.filter((consent) => consent.status === "ACTIVE");
  const collection = active.find((consent) => consent.consentType === "MYDATA_CONNECTION");
  const sharing = partnerId ? active.find((consent) => consent.consentType === "FAMILY_SHARE"
    && consent.scope.recipientGuardianId === partnerId) : undefined;
  const sources = collection?.scope.sources ?? [];
  const matches = (connection: ServerConnection) => sources.some((source) =>
    source.institutionCode === connection.institutionCode && source.sector === connection.sector
    && connection.dataTypes.every((type) => source.dataTypes.includes(type)));
  const restoredSources = connections.filter(matches);
  const selected = {
    collection: Boolean(collection),
    analysis: active.some((consent) => consent.consentType === "ANALYSIS"),
    share: Boolean(sharing),
  };
  return {
    selected,
    sources: restoredSources,
    level: sharing?.scope.level === "DETAIL" ? "DETAIL" as const : "SUMMARY" as const,
    ready: selected.collection && selected.analysis && sources.length > 0
      && sources.every((source) => restoredSources.some((connection) =>
        connection.institutionCode === source.institutionCode && connection.sector === source.sector
        && connection.status === "CONNECTED")),
  };
}

function sourceSignature(sources: ServerConsent["scope"]["sources"] = []) {
  return sources.map(({ institutionCode, sector, dataTypes }) =>
    JSON.stringify([institutionCode, sector, [...dataTypes].sort()])).sort().join("\n");
}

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
  if (selected.collection && !sources.length) throw new Error("조회 가능한 금융정보 연결이 없어요.");
  for (const choice of choices) {
    const previous = active.filter((consent) => consent.consentType === choice.type);
    if (!choice.enabled) {
      for (const consent of previous) await api.revokeConsent(consent.consentId);
    } else if (!previous.length || (choice.type === "MYDATA_CONNECTION"
      && sourceSignature(previous[0]?.scope.sources) !== sourceSignature(choice.scope.sources))
      || (choice.type === "FAMILY_SHARE"
      && !previous.some((consent) => consent.scope.level === level && consent.scope.recipientGuardianId === partnerId))) {
      await api.registerConsent({ consentType: choice.type, policyVersion: choice.version, scope: choice.scope,
        ...(choice.type === "MYDATA_CONNECTION" && !previous.length ? { renew: true } : {}) });
    }
  }
  return (await api.consents()).items;
}
