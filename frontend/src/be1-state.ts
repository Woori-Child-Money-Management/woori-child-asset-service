import { initialState, type Parent, type State } from "./model";
import { be1GuardianId, type Be1Snapshot, type ShareLevel } from "./services";

export function be1ConsentState(actor: Parent, snapshot: Be1Snapshot) {
  const peer = snapshot.family.members.find((member) =>
    member.guardianId !== be1GuardianId(actor) && member.membershipStatus === "ACTIVE");
  const active = snapshot.consents.filter((consent) => consent.status === "ACTIVE");
  const connection = active.find((consent) => consent.consentType === "MYDATA_CONNECTION");
  const analysis = active.find((consent) => consent.consentType === "ANALYSIS");
  const sharing = active.find((consent) => consent.consentType === "FAMILY_SHARE");
  const matchingShare = peer && sharing?.scope.recipientGuardianId === peer.guardianId ? sharing : undefined;
  const shareLevel: ShareLevel = matchingShare?.scope.level ?? "NONE";
  return { peer, connection, analysis, sharing, shareLevel };
}

export function be1StatePatch(state: State, actor: Parent, snapshot: Be1Snapshot): Partial<State> {
  const sameFamily = state.be1FamilyId === snapshot.family.familyId;
  const owner = snapshot.family.members.find((member) => member.role === "OWNER");
  const from: Parent = owner?.guardianId === be1GuardianId("B") ? "B" : "A";
  const { connection, analysis, shareLevel, peer } = be1ConsentState(actor, snapshot);
  const status = peer ? "accepted" : snapshot.family.pendingInvitation?.status === "PENDING" ? "pending" : "none";
  const flags = {
    connected: !!connection && snapshot.connections.some((item) => item.status === "CONNECTED"),
    analysis: !!analysis,
    share: shareLevel !== "NONE",
    shareDetails: shareLevel === "DETAIL",
  };
  const other: Parent = actor === "A" ? "B" : "A";
  const previous = state.family[actor];
  const peerFlags = sameFamily && peer ? state.family[other] : initialState.family[other];
  const statusesMatch = previous.connected === flags.connected && previous.analysis === flags.analysis
    && previous.share === flags.share && !!previous.shareDetails === flags.shareDetails;
  if (sameFamily && statusesMatch && state.invitation.status === status && state.invitation.from === from
      && state.family[other] === peerFlags) {
    return {};
  }
  return {
    be1FamilyId: snapshot.family.familyId,
    invitation: { ...state.invitation, status, from },
    family: { ...state.family, [actor]: flags, [other]: peerFlags },
  };
}
