import React, { act } from "react";
import { createRoot } from "react-dom/client";
import ChatComposer from "../src/ChatComposer";

// Open chat-composer.browser.html through Vite. These tests use actual browser DOM/React events.
Object.assign(globalThis, { IS_REACT_ACT_ENVIRONMENT: true });
const root = createRoot(document.getElementById("fixture")!);
const result = document.getElementById("result")!;
const check = (ok: boolean, message: string) => { if (!ok) throw new Error(message); };
const waitForCommit = () => new Promise((resolve) => setTimeout(resolve, 70));
const setNativeValue = (input: HTMLInputElement, value: string, composing = false) => {
  Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, "value")!.set!.call(input, value);
  input.dispatchEvent(new InputEvent("input", { bubbles: true, data: value, inputType: "insertText", isComposing: composing }));
};
const enter = (input: HTMLInputElement, composing = false, keyCode = 13) => {
  const event = new KeyboardEvent("keydown", { bubbles: true, cancelable: true, key: "Enter", code: "Enter", isComposing: composing, keyCode });
  input.dispatchEvent(event);
  if (!event.defaultPrevented) input.form!.requestSubmit();
  return event.defaultPrevented;
};

document.getElementById("run")!.addEventListener("click", () => void (async () => {
  const sent: string[] = [];
  let accept = true;
  const onSend = (message: string) => { if (accept) sent.push(message); return accept; };
  const render = (disabled = false) => act(() => root.render(<ChatComposer disabled={disabled} onSend={onSend} />));
  const passed: string[] = [];
  try {
    await act(() => root.render(null));
    await render();
    const input = document.querySelector<HTMLInputElement>("input")!;
    input.focus();
    await act(() => input.dispatchEvent(new CompositionEvent("compositionstart", { bubbles: true, data: "" })));
    for (const value of ["ㅎ", "하", "한", "한ㄱ", "한그", "한글"]) {
      await act(() => setNativeValue(input, value, true));
      input.setSelectionRange(value.length, value.length);
      await render();
      check(document.querySelector("input") === input && input.value === value && input.selectionStart === value.length,
        "부모 갱신 중 조합 문자열·커서·입력 노드가 유지돼야 해요.");
    }
    passed.push("PASS 조합 중 부모 갱신에도 문자열·커서·DOM 유지");
    await act(() => {
      check(enter(input, true), "조합 중 Enter가 차단돼야 해요.");
      input.form!.requestSubmit();
    });
    check(sent.length === 0 && input.value === "한글", "조합 중에는 전송·초기화가 없어야 해요.");
    passed.push("PASS 조합 중 Enter와 직접 submit 차단");
    await act(() => {
      input.dispatchEvent(new CompositionEvent("compositionend", { bubbles: true, data: "한글" }));
      check(enter(input), "WebKit 조합 종료 Enter가 차단돼야 해요.");
    });
    check(sent.length === 0, "마지막 음절 확정 시 전송하면 안 돼요.");
    passed.push("PASS WebKit 조합 종료 직후 Enter 차단");
    await waitForCommit();
    await act(() => check(enter(input, false, 229), "IME keyCode 229를 차단해야 해요."));
    check(sent.length === 0, "229 이벤트로 전송하면 안 돼요.");
    passed.push("PASS isComposing=false인 keyCode 229 차단");
    await act(() => enter(input));
    check(sent.length === 1 && sent[0] === "한글" && input.value === "", "완성한 문장만 한 번 전송한 뒤 비워야 해요.");
    passed.push("PASS 완성된 문장 Enter로 1회 전송 및 입력 초기화");
    accept = false;
    await act(() => setNativeValue(input, "월 30만원으로 줄여주세요"));
    await act(() => input.form!.requestSubmit());
    check(input.value === "월 30만원으로 줄여주세요" && sent.length === 1, "전송 거절 시 입력을 보존해야 해요.");
    await render(true);
    await act(() => input.form!.requestSubmit());
    check(sent.length === 1 && input.value === "월 30만원으로 줄여주세요", "잠긴 입력칸에서 전송하면 안 돼요.");
    passed.push("PASS 전송 불가·비활성 상태에서 초안 보존");
    result.textContent = passed.join("\n") + "\n6/6 PASS";
  } catch (error) {
    result.textContent = passed.join("\n") + `\nFAIL ${String(error)}`;
  }
})());
