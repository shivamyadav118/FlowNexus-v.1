import React, { useEffect, useState } from 'react';
import {
  archiveReportDefinition,
  createReportDefinition,
  createReportExportJob,
  downloadReportExportFile,
  executeReportPreview,
  fetchReportCatalog,
  fetchReportDefinitions,
  fetchReportExportJobs,
  fetchReportHistory,
  ReportCatalogItem,
  ReportDefinitionItem,
  ReportExecutionLogItem,
  ReportExportJobItem,
  ReportQueryResult,
} from '../api/client';

interface Props {
  token: string;
  onNotice: (msg: string) => void;
  onError: (msg: string) => void;
}

export const ReportingPanel: React.FC<Props> = ({ token, onNotice, onError }) => {
  const [catalog, setCatalog] = useState<ReportCatalogItem[]>([]);
  const [definitions, setDefinitions] = useState<ReportDefinitionItem[]>([]);
  const [jobs, setJobs] = useState<ReportExportJobItem[]>([]);
  const [history, setHistory] = useState<ReportExecutionLogItem[]>([]);
  const [selectedCategory, setSelectedCategory] = useState('ALL');
  const [selectedKey, setSelectedKey] = useState('');
  const [statusFilter, setStatusFilter] = useState('');
  const [exportFormat, setExportFormat] = useState<'CSV' | 'XLSX' | 'PDF'>('CSV');
  const [preview, setPreview] = useState<ReportQueryResult | null>(null);
  const [busy, setBusy] = useState(false);

  // Admin definition creator
  const [defKey, setDefKey] = useState('');
  const [defName, setDefName] = useState('');
  const [defSource, setDefSource] = useState('MFG_SALES_ORDERS');

  async function loadAll() {
    try {
      const [cat, defs, exp, hist] = await Promise.all([
        fetchReportCatalog(token),
        fetchReportDefinitions(token),
        fetchReportExportJobs(token),
        fetchReportHistory(token),
      ]);
      setCatalog(cat);
      setDefinitions(defs);
      setJobs(exp);
      setHistory(hist);
      if (!selectedKey && cat.length > 0) {
        setSelectedKey(cat[0].reportKey);
      }
    } catch (e: unknown) {
      onError(e instanceof Error ? e.message : 'Failed to load reporting workspace.');
    }
  }

  useEffect(() => {
    void loadAll();
  }, [token]);

  const filteredCatalog = selectedCategory === 'ALL'
    ? catalog
    : catalog.filter((c) => c.category === selectedCategory);

  async function handlePreview() {
    if (!selectedKey || busy) return;
    setBusy(true);
    try {
      const filters: Record<string, string> = {};
      if (statusFilter.trim()) filters.status = statusFilter.trim();
      const res = await executeReportPreview(token, { reportKey: selectedKey, filters, page: 0, size: 25 });
      setPreview(res);
      onNotice(`Executed ${res.reportKey}: ${res.totalRows} rows.`);
      await loadAll();
    } catch (e: unknown) {
      onError(e instanceof Error ? e.message : 'Failed to execute report.');
    } finally {
      setBusy(false);
    }
  }

  async function handleExport() {
    if (!selectedKey || busy) return;
    setBusy(true);
    try {
      const filters: Record<string, string> = {};
      if (statusFilter.trim()) filters.status = statusFilter.trim();
      const idem = `exp-${selectedKey}-${exportFormat}-${Date.now()}`;
      await createReportExportJob(token, { reportKey: selectedKey, outputFormat: exportFormat, filters }, idem);
      onNotice(`Queued ${exportFormat} export job for ${selectedKey}.`);
      await loadAll();
    } catch (e: unknown) {
      onError(e instanceof Error ? e.message : 'Failed to create export job.');
    } finally {
      setBusy(false);
    }
  }

  async function handleCreateDefinition(e: React.FormEvent) {
    e.preventDefault();
    try {
      const spec = catalog.find((c) => c.dataSource === defSource);
      await createReportDefinition(token, {
        reportKey: defKey,
        name: defName,
        dataSource: defSource,
        columns: spec?.defaultColumns ?? [],
        outputFormat: 'CSV',
        visibilityScope: 'ORG_ADMIN',
      });
      setDefKey('');
      setDefName('');
      onNotice('Custom report definition created.');
      await loadAll();
    } catch (err: unknown) {
      onError(err instanceof Error ? err.message : 'Failed to create report definition.');
    }
  }

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: '1.25rem' }}>
      <div className="fn-card" style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: '0.75rem' }}>
        <div>
          <h3 style={{ margin: 0 }}>Enterprise Reporting &amp; Export Center</h3>
          <p className="fn-muted" style={{ margin: '0.25rem 0 0' }}>
            Tenant-isolated, scope-aware reports across Organization, Workflow, Approval, SLA &amp; Manufacturing (CSV / XLSX / PDF)
          </p>
        </div>
        <button type="button" className="fn-btn fn-btn-secondary" onClick={() => void loadAll()}>
          Refresh Jobs &amp; History
        </button>
      </div>

      <div className="fn-card">
        <h4>Report Builder &amp; Export</h4>
        <div style={{ display: 'flex', gap: '0.75rem', flexWrap: 'wrap', alignItems: 'center', marginBottom: '0.75rem' }}>
          <select id="rpt-category" name="selectedCategory" aria-label="Report category filter" className="fn-input" value={selectedCategory} onChange={(e) => setSelectedCategory(e.target.value)}>
            <option value="ALL">All Categories</option>
            <option value="ORGANIZATION">Organization</option>
            <option value="WORKFLOW">Workflow</option>
            <option value="APPROVAL">Approval</option>
            <option value="SLA">SLA</option>
            <option value="MANUFACTURING">Manufacturing</option>
          </select>

          <select id="rpt-key" name="selectedKey" aria-label="Report definition select" className="fn-input" value={selectedKey} onChange={(e) => setSelectedKey(e.target.value)}>
            {filteredCatalog.map((c) => (
              <option key={c.reportKey} value={c.reportKey}>
                [{c.category}] {c.name}
              </option>
            ))}
            {definitions.map((d) => (
              <option key={d.id} value={d.reportKey}>
                [CUSTOM] {d.name}
              </option>
            ))}
          </select>

          <input
            id="rpt-status-filter"
            name="statusFilter"
            aria-label="Status filter"
            className="fn-input"
            placeholder="Status filter (optional)"
            value={statusFilter}
            onChange={(e) => setStatusFilter(e.target.value)}
          />

          <select id="rpt-export-format" name="exportFormat" aria-label="Export file format" className="fn-input" value={exportFormat} onChange={(e) => setExportFormat(e.target.value as 'CSV' | 'XLSX' | 'PDF')}>
            <option value="CSV">CSV</option>
            <option value="XLSX">XLSX</option>
            <option value="PDF">PDF</option>
          </select>

          <button type="button" className="fn-btn fn-btn-primary" disabled={busy} onClick={() => void handlePreview()}>
            Preview Report
          </button>
          <button type="button" className="fn-btn fn-btn-secondary" disabled={busy} onClick={() => void handleExport()}>
            Queue Async Export
          </button>
        </div>

        {preview && (
          <div style={{ overflowX: 'auto', marginTop: '0.75rem' }}>
            <div className="fn-muted" style={{ marginBottom: '0.5rem' }}>
              <strong>{preview.reportName}</strong> — {preview.totalRows} total rows (showing {preview.rows.length})
            </div>
            <table className="fn-table">
              <thead>
                <tr>
                  {preview.columns.map((col) => (
                    <th key={col}>{col}</th>
                  ))}
                </tr>
              </thead>
              <tbody>
                {preview.rows.length === 0 ? (
                  <tr>
                    <td colSpan={preview.columns.length}>No matching records.</td>
                  </tr>
                ) : (
                  preview.rows.map((row, idx) => (
                    <tr key={idx}>
                      {preview.columns.map((col) => (
                        <td key={col}>{String(row[col] ?? '')}</td>
                      ))}
                    </tr>
                  ))
                )}
              </tbody>
            </table>
          </div>
        )}
      </div>

      <div className="fn-card">
        <h4>Asynchronous Export Jobs ({jobs.length})</h4>
        <table className="fn-table">
          <thead>
            <tr>
              <th>Report</th>
              <th>Format</th>
              <th>Status</th>
              <th>Rows</th>
              <th>File</th>
              <th>Action</th>
            </tr>
          </thead>
          <tbody>
            {jobs.map((j) => (
              <tr key={j.id}>
                <td><code>{j.reportKey}</code></td>
                <td>{j.outputFormat}</td>
                <td><span className="fn-badge">{j.status}</span></td>
                <td>{j.rowCount}</td>
                <td>{j.fileName ?? '—'}</td>
                <td>
                  {j.status === 'COMPLETED' ? (
                    <button
                      type="button"
                      className="fn-btn fn-btn-secondary"
                      onClick={() => void downloadReportExportFile(token, j.id, j.fileName ?? `${j.reportKey}.${j.outputFormat.toLowerCase()}`)}
                    >
                      Download
                    </button>
                  ) : (
                    <span>{j.failureReason ?? '—'}</span>
                  )}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>

      <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(300px, 1fr))', gap: '1rem' }}>
        <form onSubmit={handleCreateDefinition} className="fn-card">
          <h4>Save Custom Report Definition</h4>
          <div style={{ display: 'flex', flexDirection: 'column', gap: '0.5rem' }}>
            <label htmlFor="rpt-def-key" className="fn-label">Report Key</label>
            <input id="rpt-def-key" name="defKey" className="fn-input" placeholder="Key (e.g. CUSTOM_SO_RPT)" value={defKey} onChange={(e) => setDefKey(e.target.value)} required />
            <label htmlFor="rpt-def-name" className="fn-label">Display Name</label>
            <input id="rpt-def-name" name="defName" className="fn-input" placeholder="Display Name" value={defName} onChange={(e) => setDefName(e.target.value)} required />
            <label htmlFor="rpt-def-source" className="fn-label">Data Source</label>
            <select id="rpt-def-source" name="defSource" className="fn-input" value={defSource} onChange={(e) => setDefSource(e.target.value)}>
              {catalog.map((c) => (
                <option key={c.dataSource} value={c.dataSource}>{c.dataSource}</option>
              ))}
            </select>
            <button type="submit" className="fn-btn fn-btn-primary">Create Definition</button>
          </div>
          {definitions.length > 0 && (
            <ul style={{ marginTop: '0.75rem', paddingLeft: '1rem' }}>
              {definitions.map((d) => (
                <li key={d.id} style={{ display: 'flex', justifyContent: 'space-between', marginBottom: '0.25rem' }}>
                  <span><code>{d.reportKey}</code> ({d.dataSource})</span>
                  <button
                    type="button"
                    className="fn-btn fn-btn-secondary"
                    onClick={() => void archiveReportDefinition(token, d.id).then(() => loadAll())}
                  >
                    Archive
                  </button>
                </li>
              ))}
            </ul>
          )}
        </form>

        <div className="fn-card">
          <h4>Recent Execution History ({history.length})</h4>
          <table className="fn-table">
            <thead>
              <tr>
                <th>Report</th>
                <th>Rows</th>
                <th>Duration</th>
                <th>Status</th>
              </tr>
            </thead>
            <tbody>
              {history.slice(0, 10).map((h) => (
                <tr key={h.id}>
                  <td><code>{h.reportKey}</code></td>
                  <td>{h.rowCount}</td>
                  <td>{h.durationMs} ms</td>
                  <td>{h.status}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
};
