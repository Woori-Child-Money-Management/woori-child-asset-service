import { useEffect, useMemo, useState } from "react";
import { Button, Card, Icon, Notice, Pill } from "./components";
import { financeApi, type ProductAssetClass, type ServerFamily, type ServerProductDetail, type ServerProductPage } from "./be2FinanceApi";
import { money } from "./model";

const assetLabels: Record<ProductAssetClass, string> = {
  CASH: "수시입출금",
  SAVINGS: "예·적금",
  BOND_FUND: "채권형 펀드",
  EQUITY_FUND: "주식형 펀드",
  INSURANCE: "보험",
};

type Api = ReturnType<typeof financeApi>;
type Lookup<T> = { data: T } | { error: string };

function errorText(error: unknown) {
  return error instanceof Error ? error.message : "상품 정보를 조회할 수 없어요.";
}

export default function ServerProductCatalog({ family }: { family: ServerFamily }) {
  const api = useMemo(() => financeApi(family.guardianId, family.familyId), [family.guardianId, family.familyId]);
  const [asset, setAsset] = useState<ProductAssetClass | "">("");
  const [page, setPage] = useState(0);
  const [selected, setSelected] = useState<string | null>(null);

  return (
    <section className="server-catalog" aria-label="상품 둘러보기">
      <div className="page-intro"><span className="eyebrow">우리 아이를 위한 준비</span>
        <h1>예산 안에서,<br />아이의 내일을 직접 그려요.</h1>
        <p>상품별 특징과 납입 조건을 살펴보세요.</p>
      </div>
      {selected ? (
        <>
          <Button variant="text" onClick={() => setSelected(null)}>상품 목록으로 돌아가기</Button>
          <ProductDetail key={selected} id={selected} api={api} />
        </>
      ) : (
        <>
          <div className="section-heading"><h2>상품 선택·납입 조건</h2><span>상품 둘러보기</span></div>
          <label className="direct-select-label">상품군
            <select value={asset} onChange={(event) => {
              setAsset(event.target.value as ProductAssetClass | "");
              setPage(0);
            }}>
              <option value="">전체</option>
              {Object.entries(assetLabels).map(([id, label]) => <option key={id} value={id}>{label}</option>)}
            </select>
          </label>
          <ProductResults key={`${asset}:${page}`} {...{ api, asset, page, setPage, setSelected }} />
        </>
      )}
    </section>
  );
}

function ProductResults({ api, asset, page, setPage, setSelected }: {
  api: Api;
  asset: ProductAssetClass | "";
  page: number;
  setPage: (page: number) => void;
  setSelected: (id: string) => void;
}) {
  const [result, setResult] = useState<Lookup<ServerProductPage>>();
  const [retry, setRetry] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    api.products(asset, page, controller.signal)
      .then((data) => { if (!controller.signal.aborted) setResult({ data }); })
      .catch((error: unknown) => { if (!controller.signal.aborted) setResult({ error: errorText(error) }); });
    return () => controller.abort();
  }, [api, asset, page, retry]);

  if (!result) return <p role="status">상품 목록을 조회하고 있어요.</p>;
  if ("error" in result) return <Card><Notice warning>{result.error}</Notice>
    <Button onClick={() => { setResult(undefined); setRetry(retry + 1); }}>목록 다시 조회하기</Button></Card>;
  const { data } = result;
  if (!data.items.length) return <Notice>이 상품군에서 조회할 상품이 없어요.</Notice>;

  return (
    <>
      <p className="small muted">전체 {data.totalElements}개 상품</p>
      {data.items.map((product) => (
        <Card className="direct-editable-product" key={product.productId}>
          <div className="row"><Pill tone="outline">{assetLabels[product.assetClass]}</Pill><span className="small muted push">{product.providerName}</span></div>
          <h2>{product.productName}</h2>
          <p className="small muted">납입 기간과 금액 조건을 확인해 보세요.</p>
          <Button variant="secondary" onClick={() => setSelected(product.productId)}
            aria-label={`${product.productName} 상세 보기`}>상품 상세 보기</Button>
        </Card>
      ))}
      <div className="row">
        <Button variant="text" disabled={page === 0} onClick={() => setPage(page - 1)}>이전 목록</Button>
        <Button variant="text" disabled={(page + 1) * data.size >= data.totalElements}
          onClick={() => setPage(page + 1)}>다음 목록</Button>
      </div>
    </>
  );
}

function ProductDetail({ id, api }: { id: string; api: Api }) {
  const [result, setResult] = useState<Lookup<ServerProductDetail>>();
  const [retry, setRetry] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    api.productDetail(id, controller.signal)
      .then((data) => { if (!controller.signal.aborted) setResult({ data }); })
      .catch((error: unknown) => { if (!controller.signal.aborted) setResult({ error: errorText(error) }); });
    return () => controller.abort();
  }, [api, id, retry]);

  if (!result) return <p role="status">상품 상세를 조회하고 있어요.</p>;
  if ("error" in result) return <Card><Notice warning>{result.error}</Notice>
    <Button onClick={() => { setResult(undefined); setRetry(retry + 1); }}>상세 다시 조회하기</Button></Card>;

  const { summary, sourceVerified } = result.data;
  const options = summary.options.filter((option) => option.active);
  return (
    <Card className="direct-editable-product">
      <div className="row"><Pill tone="outline">{assetLabels[summary.assetClass]}</Pill><span className="small muted push">{summary.providerName}</span></div>
      <h2>{summary.productName}</h2>
      {!sourceVerified && <Notice>가입 조건을 확인하려면 금융사 안내를 참고해 주세요.</Notice>}
      <h3 className="flow-card-title"><Icon name="wallet" size={16} />납입 조건</h3>
      {options.length === 0 && <p>현재 조회할 수 있는 납입 옵션이 없어요.</p>}
      {options.map((option, index) => (
        <div className="summary-line" key={option.optionCode}>
          <strong>납입 조건 {index + 1}</strong>
          <div>
            {option.termMonths != null && <p>계약 기간 {option.termMonths}개월</p>}
            {option.paymentTermMonths != null && <p>납입 기간 {option.paymentTermMonths}개월</p>}
            {option.minMonthlyKrw != null && <p>월 최소 {money(option.minMonthlyKrw)}</p>}
            {option.maxMonthlyKrw != null && <p>월 최대 {money(option.maxMonthlyKrw)}</p>}
          </div>
        </div>
      ))}
      <details className="scope-details"><summary>상품 정보 확인</summary><p>상품 코드 {summary.productCode}</p><p>시연용 상품 정보예요. 실제 상품 가입·거래는 이루어지지 않아요.</p></details>
    </Card>
  );
}
