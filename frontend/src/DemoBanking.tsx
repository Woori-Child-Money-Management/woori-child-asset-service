import { useCallback, useEffect, useRef, useState, type CSSProperties } from "react";
import familyServiceBg from "./assets/family-service-bg.jpg";
import "./demo-banking.css";

export type BankView = "home" | "menu" | "family-service" | "family-plan" | "family-invitation";

export function readBankView(): BankView {
  const hash = window.location.hash;
  if (hash === "#menu") return "menu";
  if (hash === "#family-service") return "family-service";
  if (hash === "#family-plan") return "family-plan";
  if (hash === "#family-invitation") return "family-invitation";
  return "home";
}

export function DemoBankLaunch({ onLogin }: { onLogin: () => void }) {
  return <main className="demo-bank demo-bank-launch">
    <header className="demo-bank-launch-header" aria-hidden="true">
      <svg viewBox="0 0 24 24" width="24" height="24" fill="none" stroke="currentColor" strokeWidth="1.9" strokeLinejoin="round">
        <path d="M3.5 7.5V18a2 2 0 0 0 2 2h14V9h-14a2 2 0 0 1-2-2 2 2 0 0 1 2-2H18v4" />
        <circle cx="16.4" cy="14.5" r="1.15" fill="currentColor" stroke="none" />
      </svg>
      <svg viewBox="0 0 28 28" width="28" height="28" fill="none">
        <defs>
          <linearGradient id="launch-ai-star" x1="0" y1="0" x2="1" y2="1">
            <stop offset="0" stopColor="#8a5cf6" /><stop offset="1" stopColor="#2f55ea" />
          </linearGradient>
        </defs>
        <path d="M22.5 13.5A9.5 9.5 0 1 1 13 4.2" stroke="currentColor" strokeWidth="1.9" strokeLinecap="round" />
        <path d="M21.6 18.3c.2 2.6 0 4.6-.5 5.9" stroke="currentColor" strokeWidth="1.9" strokeLinecap="round" />
        <text x="13" y="17.4" textAnchor="middle" fontSize="9.4" fontWeight="800" fill="currentColor" fontFamily="inherit">AI</text>
        <path d="M21.5 1.5c.5 2.6 1.7 3.8 4.3 4.3-2.6.5-3.8 1.7-4.3 4.3-.5-2.6-1.7-3.8-4.3-4.3 2.6-.5 3.8-1.7 4.3-4.3z" fill="url(#launch-ai-star)" />
      </svg>
      <span className="launch-menu"><i /><i /><i /></span>
    </header>
    <div className="demo-bank-launch-art" aria-hidden="true">
      <div className="launch-gem"><div className="launch-gem-face" /></div>
      <div className="launch-mark"><i /><b /></div>
    </div>
    <h1>내 모든 금융생활의 중심<br />우리 WON 뱅킹</h1>
    <div className="demo-bank-launch-dots" aria-hidden="true"><i /><i /><i /><i /><i /></div>
    <button type="button" className="demo-bank-app" onClick={onLogin}>시작하기</button>
    <button type="button" className="launch-direct-login" onClick={onLogin}>바로 로그인</button>
    <svg className="launch-down" viewBox="0 0 44 14" width="44" height="14" aria-hidden="true">
      <path d="M1.5 1.5 22 12 42.5 1.5" fill="none" stroke="#858b91" strokeWidth="2.6" strokeLinecap="round" strokeLinejoin="round" />
    </svg>
    <nav className="launch-tabbar" aria-hidden="true">
      {BANK_TABS.map((tab) => <span key={tab.key} className={tab.key === "home" ? "is-active" : undefined}>{tab.icon}{tab.label}</span>)}
    </nav>
  </main>;
}

const stroke = { fill: "none", stroke: "currentColor", strokeWidth: 1.8, strokeLinecap: "round", strokeLinejoin: "round" } as const;

const BANK_TABS = [
  { key: "products", label: "상품", icon: <svg viewBox="0 0 24 24" aria-hidden="true" {...stroke}><rect x="3" y="3" width="18" height="18" rx="4.5" /><path d="M9 8.5v1.2a3 3 0 0 0 6 0V8.5" /></svg> },
  { key: "assets", label: "자산·소비", icon: <svg viewBox="0 0 24 24" aria-hidden="true" {...stroke}><path d="M11 4a8.5 8.5 0 1 0 9 9h-9z" /><path d="M14 1.8a8 8 0 0 1 7.6 8H14z" /></svg> },
  { key: "home", label: "홈", icon: <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M10.2 2.9a3 3 0 0 1 3.6 0l6.6 4.9A2.6 2.6 0 0 1 21.5 10v7.6a3.4 3.4 0 0 1-3.4 3.4H5.9a3.4 3.4 0 0 1-3.4-3.4V10a2.6 2.6 0 0 1 1.1-2.2z" fill="currentColor" /><circle cx="12" cy="12.5" r="1.5" fill="#fff" /></svg> },
  { key: "stocks", label: "주식", icon: <svg viewBox="0 0 24 24" aria-hidden="true" {...stroke}><rect x="3" y="3" width="18" height="18" rx="2.5" /><path d="m6.5 15 3.8-4 3 2.6 4.4-5.1" /></svg> },
  { key: "benefits", label: "혜택", icon: <svg viewBox="0 0 24 24" aria-hidden="true" {...stroke}><path d="M3.8 21.5v-5.2a8.2 8.2 0 0 1 16.4 0v5.2" /><path d="M8.6 8.9 7.6 5.4M15.4 8.9l1-3.5" /><circle cx="7.4" cy="3.6" r="1.2" fill="currentColor" stroke="none" /><circle cx="16.6" cy="3.6" r="1.2" fill="currentColor" stroke="none" /><path d="M8.3 15.4h.01M15.7 15.4h.01" strokeWidth="2.4" /><path d="M10 17.3a2.6 2.6 0 0 0 4 0" /></svg> },
] as const;

export function DemoBankHome({ name, animate, onMenu, onService }: {
  name: string;
  animate: boolean;
  onMenu: () => void;
  onService: () => void;
}) {
  const [easyMode, setEasyMode] = useState(false);
  const [balanceHidden, setBalanceHidden] = useState(false);
  const [showEvent, setShowEvent] = useState(true);
  const [showTip, setShowTip] = useState(true);
  const [slide, setSlide] = useState(0);
  const [playing, setPlaying] = useState(() => !window.matchMedia?.("(prefers-reduced-motion: reduce)").matches);
  const [toast, notify] = useToast();
  const [showPopup, setShowPopup] = useState(() => !readPopupHiddenToday());
  const closePopup = useCallback(() => setShowPopup(false), []);
  const scroller = useRef<HTMLDivElement>(null);

  useEffect(() => {
    if (!playing) return;
    const timer = window.setInterval(() => setSlide((index) => (index + 1) % HOME_SLIDES.length), 4500);
    return () => window.clearInterval(timer);
  }, [playing]);

  async function copyAccount() {
    try {
      await navigator.clipboard.writeText(`우리 ${DEMO_ACCOUNT_NUMBER}`);
      notify("계좌번호를 복사했어요");
    } catch {
      notify("계좌번호를 복사하지 못했어요");
    }
  }

  const unsupported = () => notify("시연에서는 제공하지 않는 메뉴예요");
  const current = HOME_SLIDES[slide];

  return <main className={`demo-bank demo-bank-home${easyMode ? " is-easy" : ""}${animate ? " demo-bank-home-enter" : ""}`}
    aria-label={`${name}님의 뱅킹 홈`}>
    <div className="bank-home-scroll" ref={scroller}>
      <div className="bank-home-sky">
        <header className="bank-home-top">
          <div className="bank-home-mode" role="group" aria-label="홈 화면 모드">
            <button type="button" aria-pressed={!easyMode} onClick={() => setEasyMode(false)}>일반홈</button>
            <button type="button" aria-pressed={easyMode} onClick={() => setEasyMode(true)}>쉬운</button>
          </div>
          <div className="bank-home-actions">
            <button type="button" aria-label="지갑" onClick={unsupported}>
              <svg viewBox="0 0 24 24" width="25" height="25" aria-hidden="true" {...stroke} strokeWidth={1.9}><path d="M3.5 7.5V18a2 2 0 0 0 2 2h14V9h-14a2 2 0 0 1-2-2 2 2 0 0 1 2-2H18v4" /><circle cx="16.4" cy="14.5" r="1.15" fill="currentColor" stroke="none" /></svg>
            </button>
            <button type="button" aria-label="AI 상담" onClick={unsupported}>
              <svg viewBox="0 0 28 28" width="27" height="27" aria-hidden="true" fill="none">
                <defs><linearGradient id="home-ai-star" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stopColor="#8a5cf6" /><stop offset="1" stopColor="#2f55ea" /></linearGradient></defs>
                <path d="M22.5 13.5A9.5 9.5 0 1 1 13 4.2" stroke="currentColor" strokeWidth="1.9" strokeLinecap="round" />
                <path d="M21.6 18.3c.2 2.6 0 4.6-.5 5.9" stroke="currentColor" strokeWidth="1.9" strokeLinecap="round" />
                <path d="M21.5 1.5c.5 2.6 1.7 3.8 4.3 4.3-2.6.5-3.8 1.7-4.3 4.3-.5-2.6-1.7-3.8-4.3-4.3 2.6-.5 3.8-1.7 4.3-4.3z" fill="url(#home-ai-star)" />
              </svg>
            </button>
            <button type="button" aria-label="알림" onClick={unsupported}>
              <svg viewBox="0 0 24 24" width="25" height="25" aria-hidden="true" {...stroke} strokeWidth={1.9}><path d="M6 16.5V11a6 6 0 0 1 12 0v5.5l1.5 1.5h-15z" /><path d="M10 20.5a2.2 2.2 0 0 0 4 0" /></svg>
            </button>
            <button type="button" aria-label="전체 메뉴" onClick={onMenu}>
              <span className="launch-menu" aria-hidden="true"><i /><i /><i /></span>
            </button>
          </div>
        </header>

        {showEvent && <section className="bank-home-card bank-home-event">
          <span className="bank-home-gift" aria-hidden="true">
            <svg viewBox="0 0 24 24" width="26" height="26"><rect x="3.5" y="9" width="17" height="4" rx="1" fill="#f0727e" /><rect x="5" y="13" width="14" height="8" rx="1" fill="#f58a94" /><path d="M12 9v12" stroke="#fff" strokeWidth="2" /><path d="M12 9c-1.5-3.5-5-4-5-1.6C7 9 10 9 12 9c2 0 5 0 5-1.6C17 5 13.5 5.5 12 9z" fill="none" stroke="#f0727e" strokeWidth="1.8" /></svg>
          </span>
          <p>크리스마스 트리 꾸미고<br />선물 받아가세요!</p>
          <button type="button" className="bank-home-close" aria-label="이벤트 알림 닫기" onClick={() => setShowEvent(false)}><CloseIcon /></button>
        </section>}
        <div className="demo-bank-launch-dots bank-home-dots" aria-hidden="true"><i /><i /><i /><i /><i /></div>

        <div className="bank-home-hero">
          <span className="bank-home-snow" aria-hidden="true" />
          <ChristmasScene />
          <button type="button" className="bank-home-chip" onClick={unsupported}>
            <svg viewBox="0 0 24 24" width="19" height="19" aria-hidden="true"><path fill="#7b828b" d="M13.6 2.5l.5 2.4a7.6 7.6 0 0 1 2 1.1l2.3-.8 1.6 2.8-1.8 1.6a7.6 7.6 0 0 1 0 2.4l1.8 1.6-1.6 2.8-2.3-.8a7.6 7.6 0 0 1-2 1.1l-.5 2.4h-3.2l-.5-2.4a7.6 7.6 0 0 1-2-1.1l-2.3.8-1.6-2.8 1.8-1.6a7.6 7.6 0 0 1 0-2.4L4 8l1.6-2.8 2.3.8a7.6 7.6 0 0 1 2-1.1l.5-2.4zM12 9a3 3 0 1 0 0 6 3 3 0 0 0 0-6z" /></svg>
            홈계좌설정
          </button>
          <label className="bank-home-chip bank-home-hide">
            잔액숨김
            <input type="checkbox" role="switch" checked={balanceHidden} onChange={(event) => setBalanceHidden(event.target.checked)} />
            <span className="bank-home-switch" aria-hidden="true" />
          </label>
        </div>
      </div>

      <div className="bank-home-body">
        {showTip && <section className="bank-home-card bank-home-tip">
          <div>
            <p>홈 화면에 다른 계좌를 추가하거나<br />계좌 순서를 변경할 수 있어요</p>
            <button type="button" className="bank-home-link" onClick={unsupported}>홈 계좌 설정 <svg viewBox="0 0 24 24" width="18" height="18" aria-hidden="true" {...stroke} strokeWidth={2.2}><path d="m9 5 7 7-7 7" /></svg></button>
          </div>
          <span className="bank-home-tip-art" aria-hidden="true">
            <i style={{ "--dot": "#f5c518" } as CSSProperties} /><i style={{ "--dot": "#4c8ef0" } as CSSProperties} /><i style={{ "--dot": "#8b7a5a" } as CSSProperties} />
          </span>
          <button type="button" className="bank-home-close" aria-label="안내 닫기" onClick={() => setShowTip(false)}><CloseIcon /></button>
        </section>}

        <section className="bank-home-card bank-home-account" aria-labelledby="bank-home-account-name">
          <span className="bank-home-logo" aria-hidden="true">
            <svg viewBox="0 0 40 40" width="40" height="40"><defs><linearGradient id="home-logo" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stopColor="#2d8bdc" /><stop offset="1" stopColor="#0b4fa8" /></linearGradient></defs><path d="M6 22a14 14 0 0 1 28 0z" fill="url(#home-logo)" /><path d="M6.5 24.5h27a14 6 0 0 1-27 0z" fill="#0b4fa8" /><path d="M7 22.4c4.5-3.2 21.5-3.2 26 0" stroke="#fff" strokeWidth="2" fill="none" /></svg>
          </span>
          <div className="bank-home-account-info">
            <h2 id="bank-home-account-name">WON 통장</h2>
            <p className="bank-home-number">우리 {DEMO_ACCOUNT_NUMBER}
              <button type="button" aria-label="계좌번호 복사" onClick={() => void copyAccount()}>
                <svg viewBox="0 0 24 24" width="20" height="20" aria-hidden="true" {...stroke}><rect x="8" y="8" width="12" height="13" rx="2.5" /><path d="M16 5.5A2.5 2.5 0 0 0 13.5 3h-7A2.5 2.5 0 0 0 4 5.5v8A2.5 2.5 0 0 0 6.5 16" /></svg>
              </button>
            </p>
            <span className="bank-home-badge">한도제한</span>
            <div className="bank-home-balance-row">
              <strong aria-live="polite">{balanceHidden ? "잔액숨김" : DEMO_BALANCE}</strong>
              <button type="button" className="bank-home-transfer" onClick={unsupported}>이체</button>
            </div>
          </div>
          <button type="button" className="bank-home-more" aria-label="계좌 더보기" onClick={unsupported}>
            <svg viewBox="0 0 24 24" width="22" height="22" aria-hidden="true" fill="#7b828b"><circle cx="12" cy="5" r="1.8" /><circle cx="12" cy="12" r="1.8" /><circle cx="12" cy="19" r="1.8" /></svg>
          </button>
        </section>

        <button type="button" className="bank-home-all" onClick={onMenu}>전체계좌보기</button>

        <section className={`bank-home-promo is-${current.tone}`} aria-roledescription="배너" aria-label={`${slide + 1} / ${HOME_SLIDES.length}`}>
          <button type="button" className="bank-home-promo-body" onClick={current.service ? onService : () => notify("시연용 이벤트 배너예요")}>
            <strong>{current.title[0]}<br />{current.title[1]}</strong>
            <small>{current.sub[0]}<br />{current.sub[1]}</small>
            <span className="bank-home-promo-art" aria-hidden="true">{current.service ? <ServiceMark /> : <ChristmasTree />}</span>
          </button>
          <div className="bank-home-pager">
            <span className="bank-home-pager-pill">
              <button type="button" aria-label="이전 배너" onClick={() => setSlide((slide + HOME_SLIDES.length - 1) % HOME_SLIDES.length)}><svg viewBox="0 0 24 24" width="18" height="18" aria-hidden="true" {...stroke} strokeWidth={2}><path d="m15 5-7 7 7 7" /></svg></button>
              <span>{slide + 1} / {HOME_SLIDES.length}</span>
              <button type="button" aria-label="다음 배너" onClick={() => setSlide((slide + 1) % HOME_SLIDES.length)}><svg viewBox="0 0 24 24" width="18" height="18" aria-hidden="true" {...stroke} strokeWidth={2}><path d="m9 5 7 7-7 7" /></svg></button>
            </span>
            <button type="button" className="bank-home-pause" aria-label={playing ? "배너 자동 넘김 멈추기" : "배너 자동 넘김 재생"} onClick={() => setPlaying(!playing)}>
              {playing
                ? <svg viewBox="0 0 24 24" width="14" height="14" aria-hidden="true" fill="currentColor"><rect x="6" y="5" width="4" height="14" rx="1" /><rect x="14" y="5" width="4" height="14" rx="1" /></svg>
                : <svg viewBox="0 0 24 24" width="14" height="14" aria-hidden="true" fill="currentColor"><path d="M7 4.5v15l12-7.5z" /></svg>}
            </button>
          </div>
        </section>
      </div>
    </div>

    {toast && <p className="bank-home-toast" role="status">{toast}</p>}

    <nav className="launch-tabbar bank-home-tabbar" aria-label="하단 메뉴">
      {BANK_TABS.map((tab) => <button key={tab.key} type="button" className={tab.key === "home" ? "is-active" : undefined}
        aria-current={tab.key === "home" ? "page" : undefined}
        onClick={tab.key === "home" ? () => scroller.current?.scrollTo({ top: 0, behavior: "smooth" })
          : tab.key === "benefits" ? onService : unsupported}>
        {tab.icon}{tab.label}
      </button>)}
    </nav>

    {showPopup && <FamilyServicePopup onService={onService} onClose={closePopup} />}
  </main>;
}

const DEMO_ACCOUNT_NUMBER = "1002-347-582916";
const DEMO_BALANCE = "1,284,500원";

const HOME_SLIDES = [
  { tone: "green", title: ["크리스마스 트리가", "등장했어요!"], sub: ["트리를 꾸미고", "선물을 받아보세요"], service: false },
  { tone: "lavender", title: ["우리 아이 첫 WON", "지금 시작해 보세요"], sub: ["아이의 자금 마련 계획을", "함께 세워드려요"], service: true },
] as const;

function CloseIcon() {
  return <svg viewBox="0 0 24 24" width="22" height="22" aria-hidden="true" {...stroke} strokeWidth={2}><path d="M6 6l12 12M18 6 6 18" /></svg>;
}

function ChristmasTree() {
  return <svg viewBox="0 0 120 120" aria-hidden="true"><ChristmasTreeShapes /></svg>;
}

function ChristmasScene() {
  return <svg className="bank-home-scene" viewBox="0 0 220 150" aria-hidden="true">
    <g transform="translate(55 6) scale(.95)"><ChristmasTreeShapes /></g>
    <rect x="46" y="112" width="32" height="28" rx="3" fill="#f2b52c" /><rect x="44" y="106" width="36" height="9" rx="2" fill="#f6c84f" />
    <path d="M62 106v34" stroke="#e65766" strokeWidth="5" /><path d="M62 106c-6-9-14-6-10 0M62 106c6-9 14-6 10 0" stroke="#e65766" strokeWidth="3" fill="none" />
    <rect x="140" y="108" width="34" height="32" rx="3" fill="#e65766" /><rect x="137" y="102" width="40" height="9" rx="2" fill="#f07b87" />
    <path d="M157 102v38" stroke="#fff" strokeWidth="5" /><path d="M157 102c-7-10-16-6-11 0M157 102c7-10 16-6 11 0" stroke="#fff" strokeWidth="3" fill="none" />
    <rect x="80" y="124" width="22" height="16" rx="2" fill="#4a8df0" /><path d="M91 124v16" stroke="#fff" strokeWidth="3" />
    <circle cx="30" cy="34" r="2" fill="#fff" /><circle cx="196" cy="24" r="9" fill="#fff" opacity=".85" /><circle cx="14" cy="70" r="3" fill="#fff" />
    <path d="M206 60l1.3 3 3 1.3-3 1.3-1.3 3-1.3-3-3-1.3 3-1.3z M24 10l1 2.3 2.3 1-2.3 1-1 2.3-1-2.3-2.3-1 2.3-1z" fill="#fff" />
  </svg>;
}

function ChristmasTreeShapes() {
  return <>
    <path d="M60 14 86 52H74l20 28H80l22 30H18l22-30H26l20-28H34z" fill="#1f7a46" />
    <path d="M60 14 86 52H74l20 28H80l22 30H60z" fill="#17673a" />
    <path d="M38 62c14 8 32 8 46-2M30 92c20 10 44 10 64-2" stroke="#f4e7b5" strokeWidth="1.6" strokeDasharray="2 4" fill="none" />
    <circle cx="48" cy="72" r="5" fill="#e65766" /><circle cx="72" cy="66" r="5" fill="#4a8df0" /><circle cx="62" cy="96" r="5.5" fill="#f2b52c" />
    <circle cx="40" cy="100" r="4.5" fill="#b17be8" /><circle cx="84" cy="98" r="4.5" fill="#e65766" /><circle cx="58" cy="44" r="4" fill="#f2b52c" />
    <path d="M60 3l3.2 6.6 7.2 1-5.2 5 1.3 7.2L60 19.4l-6.5 3.4 1.3-7.2-5.2-5 7.2-1z" fill="#ffd23f" stroke="#e7ab12" strokeWidth="1" />
  </>;
}

function ServiceMark() {
  return <svg viewBox="0 0 120 120" aria-hidden="true">
    <rect x="22" y="22" width="76" height="76" rx="24" transform="rotate(45 60 60)" fill="#fff" opacity=".9" />
    <rect x="58" y="47" width="34" height="26" rx="13" fill="#6cc6e6" />
    <circle cx="54" cy="60" r="17" fill="#3338d8" />
  </svg>;
}

const POPUP_HIDDEN_KEY = "demo-bank:family-popup-hidden-on";
const todayKey = () => new Date().toLocaleDateString("sv-SE");

function readPopupHiddenToday() {
  try { return window.localStorage.getItem(POPUP_HIDDEN_KEY) === todayKey(); } catch { return false; }
}

function FamilyServicePopup({ onService, onClose }: { onService: () => void; onClose: () => void }) {
  const dialog = useRef<HTMLElement>(null);

  useEffect(() => {
    dialog.current?.focus();
    const onKey = (event: globalThis.KeyboardEvent) => { if (event.key === "Escape") onClose(); };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [onClose]);

  function hideToday() {
    try { window.localStorage.setItem(POPUP_HIDDEN_KEY, todayKey()); } catch { /* storage unavailable: just close */ }
    onClose();
  }

  return <div className="bank-home-popup-backdrop" onClick={(event) => { if (event.target === event.currentTarget) onClose(); }}>
    <section className="bank-home-popup" role="dialog" aria-modal="true" aria-labelledby="bank-home-popup-title" ref={dialog} tabIndex={-1}>
      <div className="bank-home-popup-art" style={{ backgroundImage: `url(${familyServiceBg})` }} aria-hidden="true" />
      <div className="bank-home-popup-body">
        <span className="bank-home-popup-tag">새로 나온 서비스</span>
        <h2 id="bank-home-popup-title" className="bank-home-popup-title">우리 아이 <span>첫 WON</span></h2>
        <p className="bank-home-popup-lead">아이의 첫 자금 계획,<br />가족이 함께 시작해요</p>
        <button type="button" className="bank-home-popup-start" onClick={onService}>
          시작하기
          <svg viewBox="0 0 24 24" width="18" height="18" aria-hidden="true" {...stroke} strokeWidth={2.4}><path d="m9 5 7 7-7 7" /></svg>
        </button>
      </div>
      <div className="bank-home-popup-actions">
        <button type="button" onClick={hideToday}>오늘 하루 보지 않기</button>
        <button type="button" onClick={onClose}>닫기</button>
      </div>
    </section>
  </div>;
}

function useToast() {
  const [toast, setToast] = useState("");
  const timer = useRef<number | undefined>(undefined);
  useEffect(() => () => window.clearTimeout(timer.current), []);
  const notify = useCallback((message: string) => {
    setToast(message);
    window.clearTimeout(timer.current);
    timer.current = window.setTimeout(() => setToast(""), 2200);
  }, []);
  return [toast, notify] as const;
}

const FAMILY_SERVICE = "우리 아이 첫 WON";

const MENU_SECTIONS = [
  { key: "transfer", label: "이체/출금", icon: <span className="bank-menu-glyph is-blue">₩</span>,
    items: ["즉시/예약이체", "다건이체", "자동이체 등록/관리", "이체내역조회", "이체관리", "더치페이", "ATM/영업점 출금"] },
  { key: "inquiry", label: "조회", icon: <span className="bank-menu-glyph is-teal">≡</span>,
    items: ["계좌조회", "거래내역조회", "해지계좌조회"] },
  { key: "products", label: "금융상품", icon: <span className="bank-menu-glyph is-purple">%</span>,
    items: ["예금·적금", "펀드", "대출"] },
  { key: "benefits", label: "혜택", icon: <span className="bank-menu-glyph is-gold">★</span>,
    items: ["이벤트", "꿀머니 무료 적립", FAMILY_SERVICE] },
];

const compact = (text: string) => text.replace(/[\s/·]/g, "").toLowerCase();

export function DemoBankMenu({ name, onBack, onService, onLogout, ending, error }: {
  name: string;
  onBack: () => void;
  onService: () => void;
  onLogout: () => void;
  ending: boolean;
  error: string;
}) {
  const [query, setQuery] = useState("");
  const [toast, notify] = useToast();
  const unsupported = () => notify("시연에서는 제공하지 않는 메뉴예요");
  const term = compact(query);
  const sections = MENU_SECTIONS
    .map((section) => ({ ...section, items: section.items.filter((item) => !term || compact(item).includes(term)
      || (item === FAMILY_SERVICE && compact("우리 아이 첫 WON 자녀 가족").includes(term))) }))
    .filter((section) => section.items.length > 0);

  return <main className="demo-bank bank-menu" aria-labelledby="bank-menu-title">
    <div className="bank-menu-scroll">
      <header className="bank-menu-header">
        <button type="button" className="bank-menu-back" aria-label="이전 화면으로" onClick={onBack}>
          <svg viewBox="0 0 24 24" width="26" height="26" aria-hidden="true" {...stroke} strokeWidth={2}><path d="m15 5-7 7 7 7" /></svg>
        </button>
        <h1 id="bank-menu-title">{name}님</h1>
        <button type="button" className="bank-menu-logout" disabled={ending} onClick={onLogout}>{ending ? "로그아웃 중…" : "로그아웃"}</button>
      </header>
      {error && <p role="alert" className="bank-menu-error">{error}</p>}

      <label className="bank-menu-search">
        <svg viewBox="0 0 24 24" width="24" height="24" aria-hidden="true" {...stroke} strokeWidth={2.1}><circle cx="11" cy="11" r="7" /><path d="m20 20-3.8-3.8" /></svg>
        <input type="search" value={query} placeholder="메뉴, 상품 등을 검색해 보세요" aria-label="메뉴 검색"
          enterKeyHint="search" onChange={(event) => setQuery(event.target.value)} />
      </label>

      {!term && <>
        <nav className="bank-menu-quick" aria-label="자주 쓰는 메뉴">
          {QUICK_MENUS.map((menu) => <button key={menu.label} type="button" onClick={unsupported}>{menu.icon}{menu.label}</button>)}
        </nav>

        <section className="bank-menu-feature" aria-label="추천 서비스">
          <button type="button" className="bank-menu-family" style={{ backgroundImage: `url(${familyServiceBg})` }} onClick={onService}>
            <span className="bank-menu-family-glass">
              <span className="bank-menu-family-tag">우리 아이 첫 WON</span>
              <strong>아이의 첫 자금 계획,<br />가족이 함께 시작해요</strong>
              <span className="bank-menu-family-cta" aria-hidden="true">
                <svg viewBox="0 0 24 24" width="20" height="20" {...stroke} strokeWidth={2.4}><path d="m9 5 7 7-7 7" /></svg>
              </span>
            </span>
          </button>
          <button type="button" className="bank-menu-feature-row" onClick={unsupported}>
            <MobileIdIcon />
            <span><strong>모바일 신분증</strong><small>신분증 필요할 땐, 모바일 신분증으로</small></span>
            <em className="is-new">새로나온</em>
          </button>
          <button type="button" className="bank-menu-feature-row" onClick={unsupported}>
            <PointCoinIcon />
            <span><strong>꿀머니 혜택</strong><small>꿀머니 확인하고, 그룹사 혜택도!</small></span>
            <em className="is-popular">자주찾는</em>
          </button>
        </section>
        <div className="bank-menu-band" aria-hidden="true" />
      </>}

      {sections.map((section) => <section key={section.key} className="bank-menu-section" aria-labelledby={`bank-menu-${section.key}`}>
        <h2 id={`bank-menu-${section.key}`}>{section.icon}{section.label}</h2>
        <ul>
          {section.items.map((item) => <li key={item}>
            <button type="button" className={item === FAMILY_SERVICE ? "is-service" : undefined}
              onClick={item === FAMILY_SERVICE ? onService : unsupported}>{item}</button>
          </li>)}
        </ul>
      </section>)}
      {term && sections.length === 0 && <p className="bank-menu-empty">‘{query.trim()}’ 검색 결과가 없어요.</p>}
    </div>
    {toast && <p className="bank-home-toast bank-menu-toast" role="status">{toast}</p>}
  </main>;
}

const QUICK_MENUS = [
  { label: "인증/보안", icon: <svg viewBox="0 0 32 32" aria-hidden="true"><path d="M16 3 27 7v8c0 7-5 11.5-11 14C10 26.5 5 22 5 15V7z" fill="#2f7cf0" /><circle cx="16" cy="14" r="2.6" fill="#fff" /><path d="M16 16v4" stroke="#fff" strokeWidth="2.4" strokeLinecap="round" /></svg> },
  { label: "증명서/서류", icon: <svg viewBox="0 0 32 32" aria-hidden="true"><rect x="5" y="3" width="20" height="25" rx="4" fill="#47c2e6" /><path d="M10 10h10M10 15h7" stroke="#fff" strokeWidth="2" strokeLinecap="round" /><circle cx="24" cy="23" r="6" fill="#16879b" /><path d="m24 19.8.9 1.9 2 .3-1.5 1.4.4 2-1.8-1-1.8 1 .4-2-1.5-1.4 2-.3z" fill="#fff" /></svg> },
  { label: "환전주머니", icon: <svg viewBox="0 0 32 32" aria-hidden="true"><path d="M11 4h10l-2 5h-6z" fill="#8a7be6" /><path d="M13 9h6c5 3 8 8 8 12.5 0 4-3 6.5-11 6.5S5 25.5 5 21.5C5 17 8 12 13 9z" fill="#9b8cf0" /><text x="16" y="24" textAnchor="middle" fontSize="11" fontWeight="800" fill="#fff" fontFamily="inherit">$</text></svg> },
  { label: "전담직원", icon: <svg viewBox="0 0 32 32" aria-hidden="true"><circle cx="16" cy="16" r="13" fill="#91a2c6" /><circle cx="16" cy="13" r="4.4" fill="#fff" /><path d="M8.5 23.5c1.6-3.4 4.4-5 7.5-5s5.9 1.6 7.5 5" fill="#fff" /></svg> },
];

function MobileIdIcon() {
  return <svg className="bank-menu-feature-icon" viewBox="0 0 48 48" aria-hidden="true">
    <rect x="6" y="11" width="36" height="24" rx="3" fill="#eef2fb" stroke="#c9d3ea" />
    <rect x="28" y="15" width="10" height="12" rx="1.5" fill="#8fc0f0" /><circle cx="33" cy="19" r="2.4" fill="#fff" />
    <circle cx="11" cy="18" r="1.6" fill="#3a6fd8" /><circle cx="15" cy="18" r="1.6" fill="#3a6fd8" /><path d="M18 19.5l1.6-2.8 1.6 2.8z" fill="#47c2e6" />
    <rect x="3" y="27" width="11" height="11" rx="3" fill="#fff" stroke="#c9d3ea" />
    <path d="M5.5 33.5 9 30l3 1.5-3.5 3.5z" fill="#e24a4a" /><path d="M5.5 35.5 9 32l3 1.5" stroke="#2d55c8" strokeWidth="1.6" fill="none" />
  </svg>;
}

function PointCoinIcon() {
  return <svg className="bank-menu-feature-icon" viewBox="0 0 48 48" aria-hidden="true">
    <defs><linearGradient id="menu-coin" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stopColor="#ffe08a" /><stop offset="1" stopColor="#e9a521" /></linearGradient></defs>
    <path d="M24 4 41 13.5v21L24 44 7 34.5v-21z" fill="url(#menu-coin)" stroke="#d69318" strokeWidth="1.5" />
    <path d="M24 9 36.5 16v16L24 39 11.5 32V16z" fill="#f6c54a" opacity=".7" />
    <text x="24" y="31" textAnchor="middle" fontSize="17" fontWeight="900" fill="#fff" stroke="#d38a12" strokeWidth=".8" fontFamily="inherit">P</text>
  </svg>;
}
