import { useRef, useState } from "react";

/** Keep native IME composition in the input; React must not rewrite its value mid-syllable. */
export default function ChatComposer({ disabled, onSend }: {
  disabled: boolean;
  onSend: (message: string) => boolean;
}) {
  const input = useRef<HTMLInputElement>(null);
  const composing = useRef(false);
  const compositionEndedAt = useRef(-Infinity);
  const [hasText, setHasText] = useState(false);
  // WebKit can end composition just before reporting Enter with isComposing=false.
  const committingComposition = () => composing.current || performance.now() - compositionEndedAt.current < 50;

  return <div className="bottom-bar chat-bar">
    <form onSubmit={(event) => {
      event.preventDefault();
      if (disabled || committingComposition() || !input.current) return;
      const message = input.current.value.trim();
      if (!message || !onSend(message)) return;
      input.current.value = "";
      setHasText(false);
    }}>
      <input ref={input} maxLength={300} placeholder="메시지를 입력해 주세요" aria-label="상담 메시지"
        disabled={disabled}
        onInput={(event) => {
          if (!composing.current) setHasText(Boolean(event.currentTarget.value.trim()));
        }}
        onCompositionStart={() => { composing.current = true; }}
        onCompositionEnd={(event) => {
          composing.current = false;
          compositionEndedAt.current = performance.now();
          setHasText(Boolean(event.currentTarget.value.trim()));
        }}
        onKeyDown={(event) => {
          if (event.key === "Enter" && (committingComposition() || event.nativeEvent.isComposing || event.nativeEvent.keyCode === 229)) {
            event.preventDefault();
          }
        }} />
      <button type="submit" aria-label="보내기" disabled={disabled || !hasText}>
        <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinejoin="round" aria-hidden="true">
          <path d="M21 3 10 14" /><path d="M21 3 14.5 21l-4.5-7-7-4.5z" />
        </svg>
      </button>
    </form>
  </div>;
}
