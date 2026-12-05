import { Button, Card, Notice } from './components';
import type { FlowProps } from './Registration';

export default function DemoControl({ go, footer }: Pick<FlowProps, 'go' | 'footer'>) {
  return <>
    <p className="won-detail-sub">시연 관리</p>
    <h1 className="won-detail-title">시연을 다시 시작하거나<br />원하는 화면으로 이동해요</h1>
    <Card className="home-card">
      <h2 className="won-detail-heading">시연 다시 시작</h2>
      <p className="home-card-note">가족·자녀·확정 계획은 유지하고 첫 화면으로 돌아가요.</p>
      <Button onClick={() => go('splash')}>처음부터 다시 보기</Button>
    </Card>
    <Card className="home-card">
      <h2 className="won-detail-heading">주요 화면 바로가기</h2>
      <Button variant="secondary" onClick={() => go('home')}>홈 화면</Button>
      <Button variant="secondary" onClick={() => go('household-analysis')}>가구 재무 분석</Button>
      <Button variant="secondary" onClick={() => go('won-service')}>우리WON 서비스 안내</Button>
      <Button variant="secondary" onClick={() => go('capsule')}>금융 타임캡슐</Button>
    </Card>
    <Notice>이 페이지에서는 서버 데이터와 이 기기의 기록을 삭제하지 않아요.</Notice>
    {footer('홈으로 돌아가기', () => go('home'))}
  </>;
}
