import React from "react";
import ReactDOM from "react-dom/client";
import App from "./App";
import "./index.css";
import "./onboarding.css";
import "./planning-ui.css";
import "./direct-plan.css";
import "./design-system.css";
import "./imported-design.css";
import "./phone-layout.css";

document.title = "우리 아이 WON해";

ReactDOM.createRoot(document.getElementById("root")!).render(
  <React.StrictMode>
    <App />
  </React.StrictMode>,
);
