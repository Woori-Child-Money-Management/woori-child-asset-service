import { useRef, useState } from "react";
import { Button, Icon } from "./components";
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

export function DemoBankLaunch({ onOpen }: { onOpen: () => void }) {
  return <main className="demo-bank demo-bank-launch">
    <h1>모의 뱅킹</h1>
    <button type="button" className="demo-bank-app" onClick={onOpen} aria-label="모의 뱅킹 앱 열기">
      <span className="demo-bank-app-icon"><Icon name="spark" size={34} /></span>
      <span>앱 열기</span>
    </button>
  </main>;
}

export function DemoBankHome({ name, animate, onMenu, onService }: {
  name: string;
  animate: boolean;
  onMenu: () => void;
  onService: () => void;
}) {
  const [balanceHidden, setBalanceHidden] = useState(false);
  const home = useRef<HTMLHeadingElement>(null);
  const accounts = useRef<HTMLHeadingElement>(null);
  const services = useRef<HTMLHeadingElement>(null);

  function jumpTo(heading: HTMLHeadingElement | null) {
    heading?.focus({ preventScroll: true });
    heading?.scrollIntoView({ block: "start" });
  }

  return <main className={`demo-bank demo-bank-home${animate ? " demo-bank-home-enter" : ""}`}>
    <header className="demo-bank-header">
      <div className="demo-bank-wordmark"><Icon name="spark" size={20} /><strong>모의 뱅킹</strong></div>
      <button type="button" className="demo-bank-icon-button" aria-label="전체 메뉴" onClick={onMenu}>
        <span aria-hidden="true" className="demo-bank-menu-icon"><i /><i /><i /></span>
      </button>
    </header>

    <section className="demo-bank-winter" aria-labelledby="demo-bank-home-title">
      <div className="demo-bank-winter-copy">
        <h1 id="demo-bank-home-title" ref={home} tabIndex={-1}>{name}님,<br />어서 오세요</h1>
        <button type="button" onClick={() => jumpTo(services.current)}>겨울 추천 서비스 <Icon name="arrow" size={16} /></button>
      </div>
      <div className="demo-bank-winter-art" aria-hidden="true">
        <span className="demo-bank-moon" />
        <span className="demo-bank-mountain" />
        <Icon name="spark" size={26} />
      </div>
    </section>

    <section className="demo-bank-account" aria-labelledby="demo-bank-accounts-title">
      <div className="demo-bank-section-header">
        <h2 id="demo-bank-accounts-title" ref={accounts} tabIndex={-1}>내 계좌</h2>
        <button type="button" className="demo-bank-balance-toggle" onClick={() => setBalanceHidden(!balanceHidden)}>
          {balanceHidden ? "잔액 보기" : "잔액 숨기기"}
        </button>
      </div>
      <div className="demo-bank-account-card">
        <span className="demo-bank-service-icon"><Icon name="family" size={23} /></span>
        <div>
          <h3>입출금 통장</h3>
          <p>시연용 예시 계좌</p>
        </div>
        <strong className="demo-bank-balance">{balanceHidden ? "잔액 숨김" : "125,000원"}</strong>
      </div>
    </section>

    <section className="demo-bank-recommended" aria-labelledby="demo-bank-services-title">
      <h2 id="demo-bank-services-title" ref={services} tabIndex={-1}>추천 서비스</h2>
      <button type="button" className="demo-bank-service demo-bank-home-service" onClick={onService}>
        <span className="demo-bank-service-icon"><Icon name="spark" size={23} /></span>
        <span><strong>우리 아이 첫 WON</strong><small>아이의 자금 마련 계획을 시작해요</small></span>
        <Icon name="arrow" size={18} />
      </button>
    </section>

    <nav className="demo-bank-bottom-nav" aria-label="뱅킹 홈 바로가기">
      <button type="button" onClick={() => jumpTo(home.current)}><Icon name="spark" size={21} />홈</button>
      <button type="button" onClick={() => jumpTo(accounts.current)}><Icon name="family" size={21} />내 계좌</button>
      <button type="button" onClick={() => jumpTo(services.current)}><Icon name="goal" size={21} />서비스</button>
    </nav>
  </main>;
}

export function DemoBankMenu({ name, onBack, onService, onLogout, ending, error }: {
  name: string;
  onBack: () => void;
  onService: () => void;
  onLogout: () => void;
  ending: boolean;
  error: string;
}) {
  const benefits = useRef<HTMLHeadingElement>(null);
  return <main className="demo-bank demo-bank-directory">
    <header className="demo-bank-header">
      <button type="button" className="demo-bank-icon-button" aria-label="이전 화면으로" onClick={onBack}>
        <Icon name="back" size={20} />
      </button>
      <strong className="demo-bank-menu-user">{name}님</strong>
      <Button variant="text" disabled={ending} onClick={onLogout}>{ending ? "로그아웃 중…" : "로그아웃"}</Button>
    </header>
    {error && <p role="alert" className="demo-bank-error">{error}</p>}
    <div className="demo-bank-directory-title">
      <h1>전체 메뉴</h1>
      <Button variant="secondary" onClick={() => {
        benefits.current?.focus({ preventScroll: true });
        benefits.current?.scrollIntoView({ block: "start" });
      }}>혜택 바로가기</Button>
    </div>
    <section className="demo-bank-category">
      <h2>뱅킹</h2>
      <ul><li>계좌 조회</li><li>이체</li><li>자동이체 관리</li></ul>
    </section>
    <section className="demo-bank-category">
      <h2>금융상품</h2>
      <ul><li>예금·적금</li><li>펀드</li><li>보험</li></ul>
    </section>
    <section className="demo-bank-category">
      <h2 ref={benefits} tabIndex={-1}>혜택</h2>
      <ul>
        <li>이벤트</li>
        <li>꿀머니 무료 적립</li>
        <li className="demo-bank-action-row">
          <button type="button" className="demo-bank-menu-entry" onClick={onService}>우리아이첫WON</button>
        </li>
      </ul>
    </section>
  </main>;
}
