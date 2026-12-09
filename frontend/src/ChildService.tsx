import { useEffect, useState, type ReactNode } from "react";
import { Button, Card, Icon, Notice } from "./components";
import { financeApi, type ServerFamily } from "./be2FinanceApi";
import type { Child } from "./model";
import type { FlowProps } from "./Registration";
import "./allowance.css";

/** Both preparation services use the same current-family child lookup and storage scope. */
export default function ChildService({ childOptions, family, parent, footer, go, emptyTitle, render, initialChildId }: {
  childOptions: Child[];
  family?: ServerFamily;
  parent: string;
  footer: FlowProps["footer"];
  go: FlowProps["go"];
  emptyTitle: ReactNode;
  render: (child: Child, scope: string, children: Child[]) => ReactNode;
  initialChildId?: string;
}) {
  const [result, setResult] = useState<{ children: Child[]; error: boolean }>();
  const [attempt, setAttempt] = useState(0);
  const guardianId = family?.guardianId, familyId = family?.familyId;
  useEffect(() => {
    if (!guardianId || !familyId) return;
    let active = true;
    void financeApi(guardianId, familyId).children().then(({ items }) => {
      if (active) setResult({ children: items.map((child) => ({ id: child.childId, name: child.displayName, birth: child.birthDate })), error: false });
    }).catch(() => { if (active) setResult({ children: [], error: true }); });
    return () => { active = false; };
  }, [guardianId, familyId, attempt]);

  const items = family ? result?.children ?? [] : childOptions;
  const child = items.find((item) => item.id === initialChildId) ?? items[0];
  const scope = family ? `${family.guardianId}:${family.familyId}` : `local:${parent}`;
  return <div className="allowance-page">
    {family && !result ? <p role="status">아이 정보를 불러오고 있어요.</p>
      : result?.error ? <Card><Notice warning>아이 정보를 불러오지 못했어요.</Notice>
        <Button variant="secondary" onClick={() => { setResult(undefined); setAttempt((value) => value + 1); }}>다시 불러오기</Button></Card>
      : !child ? <Card className="allowance-empty"><Icon name="heart" size={40} />
        <h1>{emptyTitle}</h1><p>아이를 먼저 등록한 뒤 시작할 수 있어요.</p>
        {footer("아이 등록하기", () => go("child-count"))}</Card>
      : render(child, scope, items)}
  </div>;
}
