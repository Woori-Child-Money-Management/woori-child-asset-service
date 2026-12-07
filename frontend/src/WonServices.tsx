import { Card, Notice } from "./components";
import type { WonService } from "./model";
import type { FlowProps } from "./Registration";

/** 홈 '우리WON과 준비하기' 버튼. 순서대로 홈에 보여요. */
export const wonServices: { key: WonService; label: string; icon: string }[] = [
  { key: "account", label: "아이 계좌 준비", icon: "bank" },
  { key: "teenteen", label: "용돈 습관", icon: "wallet" },
  { key: "invest", label: "투자 준비", icon: "chart" },
];

const guides: Record<
  WonService,
  { sub: string; title: string[]; steps: string[]; note: string }
> = {
  account: {
    sub: "우리아이 계좌개설·계좌조회",
    title: ["아이의 첫 계좌,", "계획과 함께 준비해요."],
    steps: [
      "아이 명의 계좌를 준비하는 방법을 확인해요.",
      "우리WON뱅킹에서 개설·조회 절차를 진행해요.",
      "준비한 계좌로 목표를 이어가요.",
    ],
    note: "서비스 안내까지만 보여줘요. 실제 계좌 연결 상태와 잔액은 가져오지 않아요.",
  },
  teenteen: {
    sub: "우리틴틴",
    title: ["미래 자금은 부모가,", "용돈 습관은 아이가."],
    steps: [
      "부모의 장기 자금 계획과 아이의 용돈을 구분해요.",
      "우리틴틴에서 용돈 요청·송금·사용 기능을 살펴봐요.",
      "아이의 동의에 따라 부모와 연결하는 방법을 확인해요.",
    ],
    note: "용돈 잔액·송금·결제 내역은 이 화면에 연동되지 않아요. 우리틴틴은 선불전자지급수단 서비스예요.",
  },
  invest: {
    sub: "우리투자증권 서비스 안내",
    title: ["장기 준비를 위한", "투자도 살펴봐요."],
    steps: [
      "확정한 계획의 투자 상품과 위험을 확인해요.",
      "우리WON뱅킹의 증권 서비스 이용 방법을 살펴봐요.",
      "가입 자격·상품 조건은 해당 서비스에서 확인해요.",
    ],
    note: "계좌 개설·상품 매수·ETF 자동 투자는 실행하지 않아요. 현재 계획의 펀드와 ETF는 서로 다른 상품이에요.",
  },
};

export function WonServiceGuide({ s, update, go, footer }: FlowProps) {
  const current = s.wonService ?? "account";
  const guide = guides[current];
  return (
    <>
      <div className="won-service-tabs" role="tablist" aria-label="서비스 선택">
        {wonServices.map((service) => (
          <button
            key={service.key}
            role="tab"
            aria-selected={service.key === current}
            className={service.key === current ? "active" : ""}
            onClick={() => update({ wonService: service.key })}
          >
            {service.label}
          </button>
        ))}
      </div>
      <p className="won-detail-sub">{guide.sub}</p>
      <h1 className="won-detail-title">
        {guide.title[0]}
        <br />
        {guide.title[1]}
      </h1>
      <Card className="home-card">
        <h2 className="won-detail-heading">이렇게 이어져요</h2>
        <ol className="won-steps">
          {guide.steps.map((step, i) => (
            <li key={step}>
              <span className="won-step-number">{i + 1}</span>
              <span>{step}</span>
            </li>
          ))}
        </ol>
      </Card>
      <Notice>{guide.note}</Notice>
      {footer("홈으로 돌아가기", () => go("home"))}
    </>
  );
}
