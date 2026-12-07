import { useState } from "react";
import { Icon, SignupField } from "./components";
import { birthOrder, MAX_CHILDREN, type Child } from "./model";
import type { FlowProps } from "./Registration";

const validBirth = (birth: string) => {
  const date = new Date(birth);
  return (
    !!birth && Number.isFinite(date.getTime()) && date <= new Date() && date.getFullYear() >= 1900
  );
};

/** Registration step 3 · 자녀 등록 — name and birthday for every child. */
export default function ChildInformation({ s, update, go, footer, notify, fail, onContinue }:
  FlowProps & { onContinue?: (children: Child[]) => void }) {
  const children: Child[] = s.children.length
    ? s.children
    : [{ id: "child-1", name: s.child.name, birth: s.child.birth }];
  const single = children.length === 1;
  // 화면 전용 상태: 탭에서 지금 입력 중인 자녀 (저장 데이터와 무관해요)
  const [active, setActive] = useState(0);
  const current = Math.min(active, children.length - 1);
  const setChild = (index: number, patch: Partial<Child>) =>
    update(
      {
        children: children.map((c, i) => (i === index ? { ...c, ...patch } : c)),
        child: { ...s.child, saved: false },
      },
      true,
    );
  const year = new Date().getFullYear();
  const samples = [
    { name: "지우", birth: `${year - 8}-01-01` },
    { name: "지안", birth: `${year - 5}-06-15` },
    { name: "지호", birth: `${year - 2}-03-10` },
    { name: "지아", birth: `${year - 1}-09-20` },
    { name: "지원", birth: `${year}-01-05` },
  ];
  return (
    <>
      <h1 className="child-title">
        {single ? "아이에 대해" : "아이들에 대해"}
        <br />
        <span>알려주세요</span>
      </h1>
      {!single && (
        <div className="child-tabs" role="tablist" aria-label="자녀 선택">
          {children.map((c, i) => (
            <button
              key={c.id}
              type="button"
              role="tab"
              aria-selected={current === i}
              className={current === i ? "active" : ""}
              onClick={() => setActive(i)}
            >
              {birthOrder(i)}
              {c.name.trim() ? ` · ${c.name.trim()}` : ""}
            </button>
          ))}
        </div>
      )}
      {children.map((c, i) =>
        i === current ? (
          <div className="child-fields" key={c.id} role={single ? undefined : "tabpanel"}>
            <SignupField
              label="이름 또는 별명"
              value={c.name}
              maxLength={20}
              placeholder={`예: ${samples[i]?.name ?? "지우"}`}
              onChange={(e) => setChild(i, { name: e.target.value })}
            />
            <SignupField
              label="생년월일"
              type="date"
              value={c.birth}
              max={new Date().toISOString().slice(0, 10)}
              onChange={(e) => setChild(i, { birth: e.target.value })}
            />
          </div>
        ) : null,
      )}
      <button
        className="text-link sample-fill"
        onClick={() =>
          update(
            {
              children: children.map((c, i) => ({ ...c, ...(samples[i] ?? samples[0]) })),
              child: { ...s.child, saved: false },
            },
            true,
          )
        }
      >
        예시 정보로 채우기
      </button>
      <div className="child-privacy preview-hidden">
        <Icon name="shield" size={18} />
        <p>
          {onContinue ? "자녀별 목표를 확정할 때 해당 자녀의 정보도 저장해요." : "이 브라우저에만 저장해요."}
          <br />
          주민등록번호나 인증서 정보는 필요하지 않아요.
        </p>
      </div>
      {footer(onContinue ? "다음 · 목표 설정" : s.registrationCompleted ? "저장하고 홈으로" : "등록 마치기", () => {
        if (children.some((c) => !c.name.trim() || !validBirth(c.birth))) {
          fail(
            single
              ? "이름과 올바른 생년월일을 입력해 주세요."
              : "모든 아이의 이름과 올바른 생년월일을 입력해 주세요.",
          );
          return;
        }
        const saved = children.map((c) => ({ ...c, name: c.name.trim() }));
        if (onContinue) {
          onContinue(saved);
          return;
        }
        update({
          children: saved,
          childCount: saved.length,
          // Planning screens still work on one child; the first child is the default.
          child: { name: saved[0].name, birth: saved[0].birth, saved: true },
          registrationCompleted: true,
        });
        go("home");
        notify(
          s.registrationCompleted ? "자녀 정보를 저장했어요." : "가족 등록을 마쳤어요. 환영해요!",
        );
      })}
    </>
  );
}

const birthDigits = (birth: string) => birth.replace(/\D/g, "").slice(0, 8);
const birthText = (birth: string) => {
  const digits = birthDigits(birth);
  return [digits.slice(0, 4), digits.slice(4, 6), digits.slice(6, 8)].filter(Boolean).join(".");
};
const isoBirth = (birth: string) => /^\d{4}-\d{2}-\d{2}$/.test(birth) && validBirth(birth);

/** 서버 연동 자녀 등록 (캔버스 S09+S10): 자녀 수를 고르면 아래에 아이 수만큼 이름·생년월일 줄이 나와요. */
export function ServerChildRegistration({ s, update, footer, fail, onContinue }:
  FlowProps & { onContinue: (children: Child[]) => void }) {
  // 자녀 정보 줄이 아직 없으면 처음엔 아무것도 고르지 않은 상태로 보여줘요.
  const count = s.children.length >= s.childCount ? s.childCount : 0;
  const children = s.children.slice(0, count);
  const setCount = (n: number) => {
    const next = Math.max(1, Math.min(MAX_CHILDREN, n));
    update({
      childCount: next,
      children: Array.from({ length: next },
        (_, i) => s.children[i] ?? { id: `child-${Date.now()}-${i}`, name: "", birth: "" }),
    }, true);
  };
  const setChild = (index: number, patch: Partial<Child>) =>
    update({ children: s.children.map((c, i) => (i === index ? { ...c, ...patch } : c)),
      child: { ...s.child, saved: false } }, true);
  const complete = count > 0 && children.length === count
    && children.every((c) => c.name.trim() && isoBirth(c.birth));
  return <>
    <h1 className="signup-title">자녀가<br /><span>몇 명이세요?</span></h1>
    <p className="signup-lead">함께 준비할 아이 수를 알려주세요.</p>
    <div className="child-count-pills" role="radiogroup" aria-label="자녀 수">
      {[1, 2, 3, 4].map((n) => {
        const selected = n === 4 ? count >= 4 : count === n;
        return <button key={n} type="button" role="radio" aria-checked={selected}
          className={selected ? "active" : ""} onClick={() => setCount(n === 4 && count >= 4 ? count : n)}>
          {n === 4 ? "4명 이상" : `${n}명`}
        </button>;
      })}
    </div>
    {count > 0 && <section className="child-rows" aria-label="아이 정보">
      <strong>{count === 1 ? "아이에 대해 알려주세요" : "아이들에 대해 알려주세요"}</strong>
      {children.map((c, i) => <div className="child-row" key={c.id}>
        <span>{birthOrder(i)} 아이</span>
        <div>
          <input aria-label={`${birthOrder(i)} 아이 이름 또는 별명`} placeholder="이름 또는 별명" maxLength={20}
            value={c.name} onChange={(event) => setChild(i, { name: event.target.value })} />
          <input aria-label={`${birthOrder(i)} 아이 생년월일 8자리`} placeholder="생년월일 8자리" inputMode="numeric"
            value={birthText(c.birth)} onChange={(event) => {
              const digits = birthDigits(event.target.value);
              setChild(i, { birth: digits.length === 8
                ? `${digits.slice(0, 4)}-${digits.slice(4, 6)}-${digits.slice(6, 8)}` : digits });
            }} />
        </div>
      </div>)}
      {count >= 4 && count < MAX_CHILDREN && <button type="button" className="child-add"
        onClick={() => setCount(count + 1)}>+ 아이 한 명 더 추가</button>}
    </section>}
    {footer("다음 · 목표 설정", () => {
      if (!complete) {
        fail(count > 1 ? "모든 아이의 이름과 올바른 생년월일을 입력해 주세요." : "이름과 올바른 생년월일을 입력해 주세요.");
        return;
      }
      onContinue(children.map((c) => ({ ...c, name: c.name.trim() })));
    }, !complete)}
  </>;
}
