import { useState } from "react";
import type { WonService } from "./model";
import type { FlowProps } from "./Registration";
import type { ServerFamily } from "./be2FinanceApi";
import AllowanceHabit from "./AllowanceHabit";
import AccountPreparation from "./AccountPreparation";
import InvestmentPreparation from "./InvestmentPreparation";

/** 홈 '우리WON과 준비하기' 버튼. 순서대로 홈에 보여요. */
export const wonServices: { key: WonService; label: string; icon: string }[] = [
  { key: "account", label: "아이 계좌 준비", icon: "bank" },
  { key: "teenteen", label: "용돈 습관", icon: "wallet" },
  { key: "invest", label: "투자 준비", icon: "chart" },
];

export function WonServiceGuide({ s, update, go, footer, family, viewPlan }: FlowProps & {
  family?: ServerFamily; viewPlan?: (childId: string) => void;
}) {
  const [serviceChildId, setServiceChildId] = useState<string>();
  const current = s.wonService ?? "account";
  if (current === "account") return <AccountPreparation childOptions={s.children} family={family} parent={s.parent} footer={footer} go={go}
    onAllowance={(childId) => { setServiceChildId(childId); update({ wonService: "teenteen" }); }} />;
  if (current === "teenteen") return <AllowanceHabit childOptions={s.children} family={family} parent={s.parent} footer={footer} go={go} initialChildId={serviceChildId} />;
  return <InvestmentPreparation childOptions={s.children} family={family} parent={s.parent} footer={footer} go={go} viewPlan={viewPlan} />;
}
