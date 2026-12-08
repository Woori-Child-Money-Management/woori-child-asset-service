import React from "react";
import ReactDOM from "react-dom/client";
import App from "./App";
import AuthenticatedApp from "./AuthenticatedApp";
import { authEnabled } from "./authApi";
import "./index.css";
import "./onboarding.css";
import "./planning-ui.css";
import "./direct-plan.css";
import "./design-system.css";
import "./imported-design.css";
import "./phone-layout.css";
import "./agent-flow.css";
import "./won-theme.css";

document.title = "우리 아이 첫 WON";

const guardianId = import.meta.env.VITE_BE2_DEMO_GUARDIAN_ID;
const familyId = import.meta.env.VITE_BE2_DEMO_FAMILY_ID;
const query = new URLSearchParams(window.location.search);
const mode = query.get("be2");
const inviteToken = query.get("invite");
const invitationId = query.get("invitationId");
const receivedInvitation = inviteToken && invitationId && query.get("guardian")
  ? { invitationId, token: inviteToken } : undefined;
const liveRequested = import.meta.env.DEV
  && ["localhost", "127.0.0.1"].includes(window.location.hostname)
  && (mode === "live" || (mode === null && Boolean(guardianId && familyId)));

ReactDOM.createRoot(document.getElementById("root")!).render(
  <React.StrictMode>
    {authEnabled ? <AuthenticatedApp /> : liveRequested
      ? guardianId && familyId
        ? <App startAtHome={query.get("be4") === "home"} startAtRegistration={query.get("joined") === "1"}
            receivedInvitation={receivedInvitation}
            startAtInvitation={Boolean(inviteToken && query.get("guardian") && !receivedInvitation)}
            serverFamily={{ guardianId: query.get("guardian") || guardianId, familyId: query.get("family") || familyId }} />
        : <main className="main"><p>서버 분석을 보려면 로컬 시연 보호자와 가족 ID를 설정해 주세요.</p></main>
      : <App />}
  </React.StrictMode>,
);
