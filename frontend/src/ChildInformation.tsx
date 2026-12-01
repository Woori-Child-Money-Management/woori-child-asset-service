import { Card, Field, Notice } from "./components";
import { birthOrder, type Child } from "./model";
import type { FlowProps } from "./Registration";

const validBirth = (birth: string) => {
  const date = new Date(birth);
  return (
    !!birth && Number.isFinite(date.getTime()) && date <= new Date() && date.getFullYear() >= 1900
  );
};

/** Registration step 3 · 자녀 등록 — name and birthday for every child. */
export default function ChildInformation({ s, update, go, footer, notify, fail }: FlowProps) {
  const children: Child[] = s.children.length
    ? s.children
    : [{ id: "child-1", name: s.child.name, birth: s.child.birth }];
  const single = children.length === 1;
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
      <div className="page-intro compact-intro">
        <span className="eyebrow">STEP 4 · 자녀 등록</span>
        <h1>{single ? "아이에 대해 알려주세요" : "아이들에 대해 알려주세요"}</h1>
        <p>
          {single
            ? "아이의 이름과 생일을 알려주세요."
            : `${children.length}명의 이름과 생일을 알려주세요.`}
        </p>
      </div>
      {children.map((c, i) => (
        <Card className="child-entry" key={c.id}>
          {!single && <span className="eyebrow">{birthOrder(i)}</span>}
          <Field
            label="이름 또는 별명"
            value={c.name}
            maxLength={20}
            placeholder={`예: ${samples[i]?.name ?? "지우"}`}
            onChange={(e) => setChild(i, { name: e.target.value })}
          />
          <Field
            label="생년월일"
            type="date"
            value={c.birth}
            max={new Date().toISOString().slice(0, 10)}
            onChange={(e) => setChild(i, { birth: e.target.value })}
          />
        </Card>
      ))}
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
      <Notice>이 브라우저에만 저장해요. 주민등록번호나 인증서 정보는 필요하지 않아요.</Notice>
      {footer(s.registrationCompleted ? "저장하고 홈으로" : "등록 마치기", () => {
        if (children.some((c) => !c.name.trim() || !validBirth(c.birth))) {
          fail(
            single
              ? "이름과 올바른 생년월일을 입력해 주세요."
              : "모든 아이의 이름과 올바른 생년월일을 입력해 주세요.",
          );
          return;
        }
        const saved = children.map((c) => ({ ...c, name: c.name.trim() }));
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
