import { useEffect, useMemo, useState } from "react";
import { Button, Card, Notice } from "./components";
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
    <section aria-label="BE3 상품 탐색">
      <h1>상품 탐색</h1>
      {selected ? (
        <>
          <Button variant="text" onClick={() => setSelected(null)}>상품 목록으로 돌아가기</Button>
          <ProductDetail key={selected} id={selected} api={api} />
        </>
      ) : (
        <>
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
      <p>전체 {data.totalElements}개</p>
      {data.items.map((product) => (
        <Card className="flow-card" key={product.productId}>
          <h2>{product.productName}</h2>
          <p>{product.providerName} · {assetLabels[product.assetClass]}</p>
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
    <Card className="flow-card">
      <h2>{summary.productName}</h2>
      <p>{summary.providerName} · {assetLabels[summary.assetClass]}</p>
      <p>상품 코드 {summary.productCode}</p>
      {!sourceVerified && <Notice>가입 조건을 확인하려면 금융사 안내를 참고해 주세요.</Notice>}
      <h3>납입 조건</h3>
      {options.length === 0 && <p>현재 조회할 수 있는 납입 옵션이 없어요.</p>}
      {options.map((option) => (
        <div className="summary-line" key={option.optionCode}>
          <strong>{option.optionCode}</strong>
          <div>
            {option.termMonths != null && <p>계약 기간 {option.termMonths}개월</p>}
            {option.paymentTermMonths != null && <p>납입 기간 {option.paymentTermMonths}개월</p>}
            {option.minMonthlyKrw != null && <p>월 최소 {money(option.minMonthlyKrw)}</p>}
            {option.maxMonthlyKrw != null && <p>월 최대 {money(option.maxMonthlyKrw)}</p>}
          </div>
        </div>
      ))}
    </Card>
  );
}
