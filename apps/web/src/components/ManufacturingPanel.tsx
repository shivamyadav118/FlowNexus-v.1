import React, { useEffect, useState } from 'react';
import {
  createMfgProduct,
  fetchMfgInventory,
  fetchMfgProducts,
  fetchMfgSalesOrders,
  fetchMfgSagas,
  fetchMfgWorkOrders,
  MfgInventoryItem,
  MfgProductItem,
  MfgSalesOrderItem,
  MfgSagaItem,
  MfgWorkOrderItem,
  reconcileMfg,
  seedMfgStock,
  submitMfgSalesOrder,
} from '../api/client';
import { KpiCard } from './ui/KpiCard';
import { StatusBadge, toneFromStatus } from './ui/StatusBadge';

interface Props {
  token: string;
  onNotice: (msg: string) => void;
  onError: (msg: string) => void;
}

export const ManufacturingPanel: React.FC<Props> = ({ token, onNotice, onError }) => {
  const [products, setProducts] = useState<MfgProductItem[]>([]);
  const [inventory, setInventory] = useState<MfgInventoryItem[]>([]);
  const [orders, setOrders] = useState<MfgSalesOrderItem[]>([]);
  const [sagas, setSagas] = useState<MfgSagaItem[]>([]);
  const [workOrders, setWorkOrders] = useState<MfgWorkOrderItem[]>([]);

  const [sku, setSku] = useState('');
  const [prodName, setProdName] = useState('');
  const [prodType, setProdType] = useState('FINISHED_GOOD');
  const [reorderLevel, setReorderLevel] = useState(0);
  const [orderNum, setOrderNum] = useState('');
  const [customerName, setCustomerName] = useState('');
  const [orderProdId, setOrderProdId] = useState('');
  const [orderQty, setOrderQty] = useState(1000);
  const [seedProdId, setSeedProdId] = useState('');
  const [seedQty, setSeedQty] = useState(500);

  async function loadAll() {
    try {
      const [p, inv, so, sg, wo] = await Promise.all([
        fetchMfgProducts(token),
        fetchMfgInventory(token),
        fetchMfgSalesOrders(token),
        fetchMfgSagas(token),
        fetchMfgWorkOrders(token),
      ]);
      setProducts(p);
      setInventory(inv);
      setOrders(so);
      setSagas(sg);
      setWorkOrders(wo);
    } catch (e: unknown) {
      onError(e instanceof Error ? e.message : 'Failed to load manufacturing data.');
    }
  }

  useEffect(() => {
    void loadAll();
  }, [token]);

  async function handleCreateProduct(e: React.FormEvent) {
    e.preventDefault();
    try {
      await createMfgProduct(token, { sku, name: prodName, productType: prodType, uomCode: 'PCS', reorderLevel });
      setSku('');
      setProdName('');
      setReorderLevel(0);
      onNotice('Product created.');
      await loadAll();
    } catch (err: unknown) {
      onError(err instanceof Error ? err.message : 'Failed to create product.');
    }
  }

  async function handleSeedStock(e: React.FormEvent) {
    e.preventDefault();
    if (!seedProdId) return;
    try {
      await seedMfgStock(token, { productId: seedProdId, qty: seedQty, referenceNo: `SEED-${Date.now()}` });
      onNotice('Inventory credited.');
      await loadAll();
    } catch (err: unknown) {
      onError(err instanceof Error ? err.message : 'Failed to seed stock.');
    }
  }

  async function handleSubmitOrder(e: React.FormEvent) {
    e.preventDefault();
    if (!orderProdId) return;
    try {
      const idem = `so-${Date.now()}`;
      await submitMfgSalesOrder(
        token,
        { orderNumber: orderNum, customerName, productId: orderProdId, orderedQty: orderQty },
        idem
      );
      setOrderNum('');
      setCustomerName('');
      onNotice('Sales Order submitted & ManufacturingOrderSaga initiated.');
      await loadAll();
    } catch (err: unknown) {
      onError(err instanceof Error ? err.message : 'Failed to submit Sales Order.');
    }
  }

  async function handleReconcile() {
    try {
      const report = await reconcileMfg(token);
      if (report.balanced) {
        onNotice(`Reconciliation PASSED across ${report.ledgerCount} ledgers.`);
      } else {
        onError(`Reconciliation mismatches: ${report.mismatches.join('; ')}`);
      }
    } catch (err: unknown) {
      onError(err instanceof Error ? err.message : 'Reconciliation failed.');
    }
  }

  const sagaByOrder = new Map(sagas.map((s) => [s.salesOrderId, s]));
  const invByProduct = new Map(inventory.map((i) => [i.productId, i]));

  const activeWorkOrdersCount = workOrders.filter((w) => w.status === 'SCHEDULED' || w.status === 'IN_PROGRESS').length;
  const totalPlannedUnits = workOrders.reduce((acc, w) => acc + w.targetQty, 0);
  const totalCompletedUnits = workOrders.reduce((acc, w) => acc + w.completedQty, 0);
  const passRate = totalPlannedUnits > 0 ? `${Math.round((totalCompletedUnits / totalPlannedUnits) * 100)}%` : '—';
  const latestOrder = orders[0] ?? null;
  const latestSaga = latestOrder ? sagaByOrder.get(latestOrder.id) : null;

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: '1.25rem' }}>
      <div className="fn-head" style={{ marginBottom: 0 }}>
        <div>
          <h1>Manufacturing</h1>
          <p>Plan, track and control production from material availability to dispatch.</p>
        </div>
        <button type="button" className="fn-btn fn-btn-secondary" onClick={handleReconcile}>
          Run Reconciliation Check
        </button>
      </div>

      <div className="fn-grid fn-kpis" style={{ marginBottom: 0 }}>
        <KpiCard label="Active work orders" value={activeWorkOrdersCount} />
        <KpiCard label="Units planned" value={totalPlannedUnits.toLocaleString()} />
        <KpiCard label="Units completed" value={totalCompletedUnits.toLocaleString()} />
        <KpiCard label="Completion / QC rate" value={passRate} />
      </div>

      <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(280px, 1fr))', gap: '1rem' }}>
        <form onSubmit={handleCreateProduct} className="fn-card">
          <h2 className="text-base font-semibold mb-2">Add SKU / Product</h2>
          <div style={{ display: 'flex', flexDirection: 'column', gap: '0.5rem' }}>
            <label htmlFor="mfg-sku" className="fn-label">SKU</label>
            <input id="mfg-sku" name="sku" className="fn-input" placeholder="SKU (e.g. FAN-100)" value={sku} onChange={(e) => setSku(e.target.value)} required />
            <label htmlFor="mfg-prod-name" className="fn-label">Product Name</label>
            <input id="mfg-prod-name" name="productName" className="fn-input" placeholder="Product Name" value={prodName} onChange={(e) => setProdName(e.target.value)} required />
            <label htmlFor="mfg-prod-type" className="fn-label">Product Type</label>
            <select id="mfg-prod-type" name="productType" className="fn-input" value={prodType} onChange={(e) => setProdType(e.target.value)}>
              <option value="FINISHED_GOOD">FINISHED_GOOD</option>
              <option value="RAW_MATERIAL">RAW_MATERIAL</option>
              <option value="SUB_ASSEMBLY">SUB_ASSEMBLY</option>
            </select>
            <label htmlFor="mfg-reorder-level" className="fn-label">Reorder Level</label>
            <input id="mfg-reorder-level" name="reorderLevel" className="fn-input" type="number" min={0} value={reorderLevel} onChange={(e) => setReorderLevel(Number(e.target.value))} required />
            <button type="submit" className="fn-btn fn-btn-primary">Create Product</button>
          </div>
        </form>

        <form onSubmit={handleSeedStock} className="fn-card">
          <h2 className="text-base font-semibold mb-2">Credit Opening Stock</h2>
          <div style={{ display: 'flex', flexDirection: 'column', gap: '0.5rem' }}>
            <label htmlFor="mfg-seed-prod" className="fn-label">Product</label>
            <select id="mfg-seed-prod" name="seedProductId" className="fn-input" value={seedProdId} onChange={(e) => setSeedProdId(e.target.value)} required>
              <option value="">Select product...</option>
              {products.map((p) => (
                <option key={p.id} value={p.id}>{p.sku} — {p.name}</option>
              ))}
            </select>
            <label htmlFor="mfg-seed-qty" className="fn-label">Opening Quantity</label>
            <input id="mfg-seed-qty" name="seedQty" className="fn-input" type="number" min={1} value={seedQty} onChange={(e) => setSeedQty(Number(e.target.value))} required />
            <button type="submit" className="fn-btn fn-btn-primary">Seed Stock</button>
          </div>
        </form>

        <form onSubmit={handleSubmitOrder} className="fn-card">
          <h2 className="text-base font-semibold mb-2">Submit Sales Order</h2>
          <div style={{ display: 'flex', flexDirection: 'column', gap: '0.5rem' }}>
            <label htmlFor="mfg-so-num" className="fn-label">Order Number</label>
            <input id="mfg-so-num" name="orderNumber" className="fn-input" placeholder="Order # (e.g. SO-10000)" value={orderNum} onChange={(e) => setOrderNum(e.target.value)} required />
            <label htmlFor="mfg-so-cust" className="fn-label">Customer Name</label>
            <input id="mfg-so-cust" name="customerName" className="fn-input" placeholder="Customer Name" value={customerName} onChange={(e) => setCustomerName(e.target.value)} required />
            <label htmlFor="mfg-so-prod" className="fn-label">Finished Good</label>
            <select id="mfg-so-prod" name="orderProductId" className="fn-input" value={orderProdId} onChange={(e) => setOrderProdId(e.target.value)} required>
              <option value="">Select finished good...</option>
              {products.filter((p) => p.productType === 'FINISHED_GOOD').map((p) => (
                <option key={p.id} value={p.id}>{p.sku} — {p.name}</option>
              ))}
            </select>
            <label htmlFor="mfg-so-qty" className="fn-label">Quantity</label>
            <input id="mfg-so-qty" name="orderQty" className="fn-input" type="number" min={1} value={orderQty} onChange={(e) => setOrderQty(Number(e.target.value))} required />
            <button type="submit" className="fn-btn fn-btn-primary">Submit Order</button>
          </div>
        </form>
      </div>

      <div className="fn-card">
        <h2 className="text-base font-semibold mb-2">Product Catalog &amp; Inventory ({products.length})</h2>
        <table className="fn-table">
          <thead>
            <tr>
              <th>SKU</th>
              <th>Name</th>
              <th>Type</th>
              <th>Available</th>
              <th>Reserved</th>
              <th>Reorder Level</th>
            </tr>
          </thead>
          <tbody>
            {products.map((p) => {
              const inv = invByProduct.get(p.id);
              return (
                <tr key={p.id}>
                  <td><code>{p.sku}</code></td>
                  <td>{p.name}</td>
                  <td>{p.productType}</td>
                  <td>{inv?.availableQty ?? 0}</td>
                  <td>{inv?.reservedQty ?? 0}</td>
                  <td>{p.reorderLevel ?? 0}</td>
                </tr>
              );
            })}
          </tbody>
        </table>
      </div>

      <div className="fn-card">
        <h2 className="text-base font-semibold mb-2">Sales Orders &amp; Saga States ({orders.length})</h2>
        <table className="fn-table">
          <thead>
            <tr>
              <th>Order #</th>
              <th>Customer</th>
              <th>Ordered</th>
              <th>Dispatched</th>
              <th>Order Status</th>
              <th>Saga State</th>
            </tr>
          </thead>
          <tbody>
            {orders.map((o) => (
              <tr key={o.id}>
                <td><code>{o.orderNumber}</code></td>
                <td>{o.customerName}</td>
                <td>{o.orderedQty}</td>
                <td>{o.dispatchedQty}</td>
                <td>{o.status}</td>
                <td><span className="fn-badge">{sagaByOrder.get(o.id)?.state ?? '—'}</span></td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>

      <div className="fn-panel">
        <div className="fn-panel-head">
          <h2>Production Work Orders ({workOrders.length})</h2>
        </div>
        <table className="fn-table">
          <thead>
            <tr>
              <th>Work Order ID</th>
              <th>Target Qty</th>
              <th>Completed Qty</th>
              <th>Progress</th>
              <th>Rework</th>
              <th>Status</th>
            </tr>
          </thead>
          <tbody>
            {workOrders.length === 0 ? (
              <tr>
                <td colSpan={6} className="fn-empty">No work orders scheduled yet.</td>
              </tr>
            ) : (
              workOrders.map((w) => (
                <tr key={w.id}>
                  <td><code>{w.id.slice(0, 8)}</code></td>
                  <td>{w.targetQty.toLocaleString()}</td>
                  <td>{w.completedQty.toLocaleString()}</td>
                  <td>{w.targetQty > 0 ? `${Math.round((w.completedQty / w.targetQty) * 100)}%` : '0%'}</td>
                  <td>{w.rework ? 'Yes' : 'No'}</td>
                  <td><StatusBadge label={w.status} tone={toneFromStatus(w.status)} /></td>
                </tr>
              ))
            )}
          </tbody>
        </table>
      </div>

      <div className="fn-panel">
        <div className="fn-panel-head">
          <h2>Production Lifecycle {latestOrder ? `· ${latestOrder.orderNumber}` : ''}</h2>
          {latestSaga && <StatusBadge label={latestSaga.state} tone={toneFromStatus(latestSaga.state)} />}
        </div>
        <div className="fn-timeline">
          <div className="fn-step">
            <div className="fn-dot">1</div>
            <div>
              <h3 style={{ margin: 0, fontSize: 14 }}>Sales order confirmed</h3>
              <p className="fn-muted">{latestOrder ? `${latestOrder.orderedQty.toLocaleString()} units (${latestOrder.customerName})` : 'Submit a sales order above to initiate Saga'}</p>
            </div>
          </div>
          <div className="fn-step">
            <div className="fn-dot">2</div>
            <div>
              <h3 style={{ margin: 0, fontSize: 14 }}>Material reservation</h3>
              <p className="fn-muted">{latestSaga ? `Saga state: ${latestSaga.state}` : 'Awaiting BOM stock check & reservation'}</p>
            </div>
          </div>
          <div className="fn-step">
            <div className="fn-dot">3</div>
            <div>
              <h3 style={{ margin: 0, fontSize: 14 }}>Production and assembly</h3>
              <p className="fn-muted">{totalCompletedUnits.toLocaleString()} / {totalPlannedUnits.toLocaleString()} units completed</p>
            </div>
          </div>
          <div className="fn-step">
            <div className="fn-dot">4</div>
            <div>
              <h3 style={{ margin: 0, fontSize: 14 }}>Quality check and dispatch</h3>
              <p className="fn-muted">{latestOrder ? `${latestOrder.dispatchedQty.toLocaleString()} units dispatched` : 'Pending QC & dispatch'}</p>
            </div>
          </div>
        </div>
      </div>
    </div>
  );
};
