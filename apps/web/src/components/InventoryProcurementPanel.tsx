import React, { useEffect, useState } from 'react';
import {
  fetchMfgInventory,
  fetchMfgProducts,
  fetchMfgSalesOrders,
  MfgInventoryItem,
  MfgProductItem,
  MfgSalesOrderItem,
  seedMfgStock,
  updateMfgProduct,
} from '../api/client';
import { KpiCard } from './ui/KpiCard';
import { Panel } from './ui/Panel';
import { DataTable, ColumnDef } from './ui/DataTable';
import { StatusBadge } from './ui/StatusBadge';
import { DrawerModal } from './ui/DrawerModal';

interface Props {
  token: string;
  searchQuery?: string;
  onNotice: (msg: string) => void;
  onError: (msg: string) => void;
}

interface StockRow {
  productId: string;
  sku: string;
  name: string;
  productType: string;
  availableQty: number;
  reservedQty: number;
  reorderLevel: number;
}

export function InventoryProcurementPanel({ token, searchQuery = '', onNotice, onError }: Props) {
  const [products, setProducts] = useState<MfgProductItem[]>([]);
  const [inventory, setInventory] = useState<MfgInventoryItem[]>([]);
  const [orders, setOrders] = useState<MfgSalesOrderItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [modalOpen, setModalOpen] = useState(false);
  const [seedProdId, setSeedProdId] = useState('');
  const [seedQty, setSeedQty] = useState(500);
  const [editingRow, setEditingRow] = useState<StockRow | null>(null);
  const [editReorderLevel, setEditReorderLevel] = useState(0);
  const [busy, setBusy] = useState(false);

  async function loadAll() {
    setLoading(true);
    try {
      const [p, inv, so] = await Promise.all([
        fetchMfgProducts(token),
        fetchMfgInventory(token),
        fetchMfgSalesOrders(token),
      ]);
      setProducts(p);
      setInventory(inv);
      setOrders(so);
    } catch (err) {
      onError(err instanceof Error ? err.message : 'Failed to load inventory.');
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => {
    void loadAll();
  }, [token]);

  const invByProd = new Map(inventory.map((i) => [i.productId, i]));
  const rows: StockRow[] = products
    .map((p) => {
      const inv = invByProd.get(p.id);
      const reorderLevel = inv?.reorderLevel ?? p.reorderLevel ?? 0;
      return {
        productId: p.id,
        sku: p.sku,
        name: p.name,
        productType: p.productType,
        availableQty: inv?.availableQty ?? 0,
        reservedQty: inv?.reservedQty ?? 0,
        reorderLevel,
      };
    })
    .filter((r) => {
      const q = searchQuery.trim().toLowerCase();
      if (!q) return true;
      return r.sku.toLowerCase().includes(q) || r.name.toLowerCase().includes(q);
    });

  const lowStockCount = rows.filter((r) => r.reorderLevel > 0 && r.availableQty <= r.reorderLevel).length;
  const totalReserved = rows.reduce((acc, r) => acc + r.reservedQty, 0);
  const awaitingProcurement = orders.filter((o) => o.status === 'AWAITING_PROCUREMENT').length;

  const columns: ColumnDef<StockRow>[] = [
    { key: 'material', header: 'Material', render: (r) => <strong>{r.name} ({r.sku})</strong> },
    { key: 'available', header: 'Available', render: (r) => r.availableQty.toLocaleString() },
    { key: 'reserved', header: 'Reserved', render: (r) => r.reservedQty.toLocaleString() },
    { key: 'reorder', header: 'Reorder Level', render: (r) => r.reorderLevel.toLocaleString() },
    {
      key: 'status',
      header: 'Status',
      render: (r) =>
        r.reorderLevel > 0 && r.availableQty <= r.reorderLevel ? (
          <StatusBadge label="Low stock" tone="amber" />
        ) : (
          <StatusBadge label="In stock" tone="green" />
        ),
    },
    {
      key: 'actions',
      header: 'Actions',
      render: (r) => (
        <button
          type="button"
          className="fn-btn fn-btn-small"
          onClick={() => {
            setEditingRow(r);
            setEditReorderLevel(r.reorderLevel);
          }}
        >
          Edit Reorder
        </button>
      ),
    },
  ];

  async function handleSeedStock(e: React.FormEvent) {
    e.preventDefault();
    if (!seedProdId || busy) return;
    setBusy(true);
    try {
      await seedMfgStock(token, { productId: seedProdId, qty: seedQty, referenceNo: `GRN-${Date.now()}` });
      setModalOpen(false);
      onNotice('Stock credited to inventory ledger.');
      await loadAll();
    } catch (err) {
      onError(err instanceof Error ? err.message : 'Failed to credit stock.');
    } finally {
      setBusy(false);
    }
  }

  async function handleSaveReorderLevel(e: React.FormEvent) {
    e.preventDefault();
    if (!editingRow || busy) return;
    setBusy(true);
    try {
      await updateMfgProduct(token, editingRow.productId, { reorderLevel: editReorderLevel });
      onNotice(`Updated reorder level for ${editingRow.sku} to ${editReorderLevel}.`);
      setEditingRow(null);
      await loadAll();
    } catch (err) {
      onError(err instanceof Error ? err.message : 'Failed to update reorder level.');
    } finally {
      setBusy(false);
    }
  }

  return (
    <div>
      <div className="fn-head">
        <div>
          <h1>Inventory &amp; Procurement</h1>
          <p>Track stock, reservations, per-SKU reorder thresholds and material requirements.</p>
        </div>
        <button type="button" className="fn-btn fn-btn-primary" onClick={() => setModalOpen(true)}>
          + Credit Stock / Receive
        </button>
      </div>

      <div className="fn-grid fn-kpis">
        <KpiCard label="Total SKUs" value={products.length} />
        <KpiCard label="Low stock items" value={lowStockCount} />
        <KpiCard label="Reserved materials" value={totalReserved.toLocaleString()} />
        <KpiCard label="Awaiting procurement" value={awaitingProcurement} />
      </div>

      <Panel
        title="Stock Overview"
        actions={
          <button type="button" className="fn-btn fn-btn-small" onClick={() => void loadAll()}>
            Refresh
          </button>
        }
      >
        <DataTable
          columns={columns}
          rows={rows}
          rowKey={(r) => r.productId}
          loading={loading}
          emptyMessage="No SKUs found. Create raw materials or finished goods in Manufacturing."
        />
      </Panel>

      <DrawerModal open={modalOpen} title="Credit Stock to Inventory Ledger" onClose={() => setModalOpen(false)}>
        <form onSubmit={handleSeedStock} style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
          <label htmlFor="inv-seed-product" className="fn-label">SKU / Product</label>
          <select id="inv-seed-product" name="seedProductId" className="fn-input" value={seedProdId} onChange={(e) => setSeedProdId(e.target.value)} required>
            <option value="">Select SKU...</option>
            {products.map((p) => (
              <option key={p.id} value={p.id}>
                {p.sku} — {p.name}
              </option>
            ))}
          </select>
          <label htmlFor="inv-seed-qty" className="fn-label">Quantity</label>
          <input
            id="inv-seed-qty"
            name="seedQty"
            className="fn-input"
            type="number"
            min={1}
            value={seedQty}
            onChange={(e) => setSeedQty(Number(e.target.value))}
            required
          />
          <button type="submit" className="fn-btn fn-btn-primary" disabled={busy}>
            {busy ? 'Crediting...' : 'Credit Stock'}
          </button>
        </form>
      </DrawerModal>

      <DrawerModal
        open={editingRow !== null}
        title={editingRow ? `Edit Reorder Level · ${editingRow.sku}` : 'Edit Reorder Level'}
        onClose={() => setEditingRow(null)}
      >
        <form onSubmit={handleSaveReorderLevel} style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
          <label htmlFor="inv-edit-reorder" className="fn-label">Minimum Reorder Level (Units)</label>
          <input
            id="inv-edit-reorder"
            name="reorderLevel"
            className="fn-input"
            type="number"
            min={0}
            value={editReorderLevel}
            onChange={(e) => setEditReorderLevel(Number(e.target.value))}
            required
          />
          <button type="submit" className="fn-btn fn-btn-primary" disabled={busy}>
            {busy ? 'Saving...' : 'Save Reorder Level'}
          </button>
        </form>
      </DrawerModal>
    </div>
  );
}
