/** 큰 금액 요약: 만 원 단위로 떨어지면 '75만원', 아니면 '107만 5,000원'. */
export function manWon(krw: number) {
  const sign = krw < 0 ? "-" : "";
  const value = Math.abs(Math.round(krw));
  const man = Math.floor(value / 10000);
  const rest = value % 10000;
  if (!man) return `${sign}${rest.toLocaleString("ko-KR")}원`;
  return rest ? `${sign}${man.toLocaleString("ko-KR")}만 ${rest.toLocaleString("ko-KR")}원` : `${sign}${man.toLocaleString("ko-KR")}만원`;
}
