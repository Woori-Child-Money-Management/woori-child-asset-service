import { AnswerCard, Icon, Notice, SignupField } from "./components";
import { MAX_CHILDREN, roles, type Child } from "./model";
import type { FlowProps } from "./Registration";

/** Registration step 1 · 가족 연결 — 보호자 이름·역할. 로그인 화면을 붙일 때는 이 화면 앞(screen "start" 이전)에 넣으면 돼요. */
export function MyInformation({ s, update, go, footer, notify, fail }: FlowProps) {
  const me = s.parent;
  const member = s.members[me];
  const invited = me !== s.invitation.from && s.invitation.status === "accepted";
  const setMember = (patch: Partial<typeof member>) =>
    update({ members: { ...s.members, [me]: { ...member, ...patch } } });
  return (
    <>
      <h1 className="signup-title">
        {invited ? "함께하게 되어 반가워요." : "먼저 보호자님을"}
        <br />
        <span>{invited ? "보호자님을 알려주세요" : "알려주세요"}</span>
      </h1>
      <p className="signup-lead">
        {invited
          ? "가족 화면에서 이 이름으로 표시돼요."
          : "다음 단계에서 배우자를 초대해 함께 준비할 수 있어요."}
      </p>
      <div className="signup-fields">
        <SignupField
          label="이름"
          value={member.name}
          maxLength={20}
          placeholder="예: 김수연"
          onChange={(e) => setMember({ name: e.target.value })}
        />
        <div className="signup-choice">
          <span className="signup-field-label">아이와의 관계</span>
          <div className="goal-chips" role="radiogroup" aria-label="아이와의 관계">
            {roles.map((role) => (
              <button
                key={role}
                type="button"
                role="radio"
                aria-checked={member.role === role}
                className={member.role === role ? "active" : ""}
                onClick={() => setMember({ role })}
              >
                {role}
              </button>
            ))}
          </div>
        </div>
      </div>
      <div className="signup-info preview-hidden">
        <Icon name="shield" size={18} />
        <p>이 브라우저에만 저장해요. 실제 회원가입이나 본인인증은 진행되지 않아요.</p>
      </div>
      {footer(s.registrationCompleted ? "저장하고 홈으로" : "다음", () => {
        if (!member.name.trim() || !member.role) {
          fail("이름과 아이와의 관계를 선택해 주세요.");
          return;
        }
        setMember({ name: member.name.trim() });
        if (s.registrationCompleted && !invited) {
          go("home");
          notify("보호자 정보를 저장했어요.");
          return;
        }
        // The invited spouse skips inviting and children; the inviter registered those.
        go(invited ? "connect" : "invite");
      })}
    </>
  );
}

/** Registration step 3 · 자녀 등록 — how many children to register. */
export function ChildCount({ s, update, go, footer, fail }: FlowProps) {
  const count = s.childCount;
  const setCount = (n: number) => {
    const next = Math.max(1, Math.min(MAX_CHILDREN, n));
    const children: Child[] = Array.from(
      { length: next },
      (_, i) => s.children[i] ?? { id: `child-${Date.now()}-${i}`, name: "", birth: "" },
    );
    update({ childCount: next, children }, true);
  };
  return (
    <>
      <h1 className="signup-title">
        자녀가
        <br />
        <span>몇 명이세요?</span>
      </h1>
      <p className="signup-lead">함께 준비할 아이 수를 알려주세요. 나중에 바꿀 수 있어요.</p>
      <div className="signup-answers" role="radiogroup" aria-label="자녀 수">
        {Array.from({ length: MAX_CHILDREN }, (_, i) => i + 1).map((n) => (
          <AnswerCard
            key={n}
            index={n - 1}
            title={n === MAX_CHILDREN ? `${n}명 이상` : `${n}명`}
            selected={count === n}
            onClick={() => setCount(n)}
          />
        ))}
      </div>
      {count === MAX_CHILDREN && (
        <Notice>시연에서는 최대 {MAX_CHILDREN}명까지 등록할 수 있어요.</Notice>
      )}
      {footer(
        "다음",
        () => {
          if (!count) {
            fail("자녀 수를 선택해 주세요.");
            return;
          }
          go("child");
        },
        !count,
      )}
    </>
  );
}
