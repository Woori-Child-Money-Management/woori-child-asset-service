import type { ReactNode } from "react";
import { AmountField, Button, Field, Icon, Notice } from "./components";
import { assetTotal, money, type Screen, type State } from "./model";
import { mockChildAssets } from "./portfolio-data";
import { useState } from "react";
import { MyInformation } from "./FamilyRegistration";

export type FlowProps = {
  s: State;
  update: (patch: Partial<State>, affectsPlan?: boolean) => void;
  go: (screen: Screen, patch?: Partial<State>) => void;
  footer: (label: string, action: () => void, disabled?: boolean, subtitle?: string, secondary?: { label: string; action: () => void }) => ReactNode;
  notify: (message: string) => void;
  fail: (message: string) => void;
};
export default function Registration({ s, update, go, footer, notify, fail }: FlowProps) {
  const [tab, setTab] = useState("모의 자산 선택");
  const own = s.family[s.parent];
  const connected = own.connected && own.analysis;
  if (s.screen === "start")
    return (
      <MyInformation s={s} update={update} go={go} footer={footer} notify={notify} fail={fail} />
    );
  return (
    <>
      <h1 className="signup-title">
        아이를 위해 모아둔
        <br />
        <span>자산을 알려주세요</span>
      </h1>
      <p className="signup-lead">부모 {s.parent} 본인 명의의 자산만 선택·등록해요.</p>
      <div className="signup-info asset-connection">
        <Icon name="shield" size={20} />
        <span>
          {connected
            ? "내 모의 정보 연결·분석 동의 완료"
            : "선택 전에 내 정보 연결과 분석 동의가 필요해요."}
        </span>
        <button onClick={() => go("connect")}>{connected ? "확인" : "연결하기"}</button>
      </div>
      {!connected ? (
        <Notice>
          실제 계좌를 조회하지 않아요. 연결 화면에서 본인 정보와 공유 범위를 확인해 주세요.
        </Notice>
      ) : (
        <>
          <div className="goal-chips asset-tabs" role="tablist" aria-label="자산 등록 방법">
            {["모의 자산 선택", "직접 등록"].map((option) => (
              <button
                key={option}
                type="button"
                role="tab"
                aria-selected={tab === option}
                className={tab === option ? "active" : ""}
                onClick={() => setTab(option)}
              >
                {option}
              </button>
            ))}
          </div>
          {tab === "모의 자산 선택" ? (
            <div className="asset-choices">
              {mockChildAssets
                .filter((a) => a.owner === s.parent)
                .map((a) => {
                  const checked = s.assets.some((item) => item.id === a.id);
                  return (
                    <label className={`asset-choice ${checked ? "selected" : ""}`} key={a.id}>
                      <input
                        type="checkbox"
                        checked={checked}
                        onChange={() =>
                          update({
                            assets: checked
                              ? s.assets.filter((item) => item.id !== a.id)
                              : [...s.assets, a],
                          })
                        }
                      />
                      <span>
                        <strong>{a.name}</strong>
                        <small>부모 {a.owner} 명의 · 모의 자산</small>
                      </span>
                      <b>{money(a.amount)}</b>
                    </label>
                  );
                })}
            </div>
          ) : (
            <section className="manual-asset">
              <Field
                label="자산 이름"
                placeholder="예: 아이 교육자금 통장"
                maxLength={30}
                value={s.assetEntry.name}
                onChange={(e) => update({ assetEntry: { ...s.assetEntry, name: e.target.value } })}
              />
              <AmountField
                label="현재 자산 금액"
                value={s.assetEntry.amount}
                onChange={(amount) => update({ assetEntry: { ...s.assetEntry, amount } })}
              />
              <Button
                variant="secondary"
                onClick={() => {
                  if (
                    !s.assetEntry.name.trim() ||
                    !Number.isFinite(s.assetEntry.amount) ||
                    s.assetEntry.amount <= 0
                  ) {
                    fail("자산 이름과 0보다 큰 현재 금액을 입력해 주세요.");
                    return;
                  }
                  update({
                    assets: [
                      ...s.assets,
                      {
                        id: `manual-${Date.now()}`,
                        owner: s.parent,
                        name: s.assetEntry.name.trim(),
                        amount: s.assetEntry.amount,
                        source: "manual",
                      },
                    ],
                    assetEntry: { name: "", amount: 0 },
                  });
                  notify("직접 입력한 자산을 추가했어요.");
                }}
              >
                자산 목록에 추가
              </Button>
            </section>
          )}
          <div className="summary-line">
            <span>선택·등록한 자산 {s.assets.length}개</span>
            <strong>{money(assetTotal(s))}</strong>
          </div>
          {s.assets.some((a) => a.source === "manual" && a.owner === s.parent) && (
            <details className="scope-details">
              <summary>직접 등록한 자산 확인</summary>
              {s.assets
                .filter((a) => a.source === "manual" && a.owner === s.parent)
                .map((a) => (
                  <div className="asset-manual-row" key={a.id}>
                    <span>
                      {a.name} · {money(a.amount)}
                    </span>
                    <button
                      onClick={() =>
                        update({ assets: s.assets.filter((item) => item.id !== a.id) })
                      }
                    >
                      삭제
                    </button>
                  </div>
                ))}
            </details>
          )}
          <p className="disclaimer">
            보유 자산을 아이를 위한 자금으로 분류하는 시연이에요. 상품 가입이나 자금 이동은
            이루어지지 않아요.
          </p>
        </>
      )}
      {footer(
        "등록 마치고 홈으로",
        () => {
          if (!connected || !s.child.saved || !s.assets.length) {
            fail("자녀 정보, 본인 연결·분석 동의와 한 개 이상의 자산을 확인해 주세요.");
            return;
          }
          update(
            { registrationCompleted: true, goal: { ...s.goal, current: assetTotal(s) } },
            true,
          );
          go("home");
          notify("자녀와 자산 정보를 등록했어요.");
        },
        !connected || !s.child.saved || !s.assets.length,
        "입력한 자산을 확인한 뒤 홈으로 돌아가요.",
      )}
    </>
  );
}
