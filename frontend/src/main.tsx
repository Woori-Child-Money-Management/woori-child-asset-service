import React from "react";
import ReactDOM from "react-dom/client";
import App from "./App";
import ServerFinanceAnalysis from "./ServerFinanceAnalysis";
import "./index.css";
import "./onboarding.css";
import "./planning-ui.css";
import "./direct-plan.css";
import "./design-system.css";
import "./imported-design.css";
import "./phone-layout.css";

document.title = "우리 아이 WON해";

const liveRequested = import.meta.env.DEV
  && ["localhost", "127.0.0.1"].includes(window.location.hostname)
  && new URLSearchParams(window.location.search).get("be2") === "live";
const guardianId = import.meta.env.VITE_BE2_DEMO_GUARDIAN_ID;
const familyId = import.meta.env.VITE_BE2_DEMO_FAMILY_ID;

ReactDOM.createRoot(document.getElementById("root")!).render(
  <React.StrictMode>
    {liveRequested
      ? guardianId && familyId
        ? <ServerFinanceAnalysis guardianId={guardianId} familyId={familyId} />
        : <main className="main"><p>서버 분석을 보려면 로컬 시연 보호자와 가족 ID를 설정해 주세요.</p></main>
      : <App />}
  </React.StrictMode>,
);
