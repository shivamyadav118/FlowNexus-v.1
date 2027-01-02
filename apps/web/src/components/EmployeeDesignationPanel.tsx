import React, { useCallback, useEffect, useMemo, useState } from 'react';
import {
  assignEmployeeDesignation,
  DesignationHistoryItem,
  DesignationItem,
  EmployeeItem,
  fetchEmployeeDesignationHistory,
} from '../api/client';

interface EmployeeDesignationPanelProps {
  token: string;
  employee: EmployeeItem;
  designations: DesignationItem[];
  designationEnabled: boolean;
  onClose: () => void;
  onUpdated: () => Promise<void> | void;
  onNotice: (msg: string) => void;
  onError: (msg: string | null) => void;
}

function formatDate(value?: string | null): string {
  if (!value) return 'Current';
  const d = new Date(value);
  return Number.isNaN(d.getTime()) ? '—' : d.toLocaleString();
}

export function EmployeeDesignationPanel({
  token,
  employee,
  designations,
  designationEnabled,
  onClose,
  onUpdated,
  onNotice,
  onError,
}: EmployeeDesignationPanelProps) {
  const [selectedDesigId, setSelectedDesigId] = useState<string>(employee.designationId ?? '');
  const [reason, setReason] = useState('');
  const [saving, setSaving] = useState(false);

  const [history, setHistory] = useState<DesignationHistoryItem[]>([]);
  const [historyLoading, setHistoryLoading] = useState(true);
  const [historyPage, setHistoryPage] = useState(0);
  const [historyTotalPages, setHistoryTotalPages] = useState(0);

  const designationMap = useMemo(() => {
    const map = new Map<string, DesignationItem>();
    designations.forEach((d) => map.set(d.id, d));
    return map;
  }, [designations]);

  const activeDesignations = useMemo(
    () => designations.filter((d) => d.status === 'ACTIVE'),
    [designations]
  );

  useEffect(() => {
    setSelectedDesigId(employee.designationId ?? '');
  }, [employee.id, employee.designationId]);

  const loadHistory = useCallback(async () => {
    setHistoryLoading(true);
    try {
      const res = await fetchEmployeeDesignationHistory(token, employee.id, { page: historyPage, size: 10 });
      setHistory(Array.isArray(res.content) ? res.content : []);
      setHistoryTotalPages(res.totalPages ?? 0);
    } catch (err) {
      onError(err instanceof Error ? err.message : 'Failed to load designation history');
    } finally {
      setHistoryLoading(false);
    }
  }, [token, employee.id, historyPage, onError]);

  useEffect(() => {
    void loadHistory();
  }, [loadHistory]);

  const currentDesignation = employee.designationId ? designationMap.get(employee.designationId) : undefined;
  const currentLabel = employee.designationId
    ? currentDesignation
      ? `${currentDesignation.name} (${currentDesignation.code})${currentDesignation.status === 'ARCHIVED' ? ' [ARCHIVED]' : ''}`
      : employee.designationId
    : 'Unassigned';

  const handleAssignOrChange = async (e: React.FormEvent) => {
    e.preventDefault();
    if (saving || !selectedDesigId) return;
    setSaving(true);
    onError(null);
    try {
      await assignEmployeeDesignation(token, employee.id, {
        designationId: selectedDesigId,
        reason: reason.trim() || undefined,
      });
      setReason('');
      onNotice(`Updated designation for ${employee.displayName}.`);
      await Promise.all([loadHistory(), Promise.resolve(onUpdated())]);
    } catch (err) {
      onError(err instanceof Error ? err.message : 'Failed to assign designation');
    } finally {
      setSaving(false);
    }
  };

  const handleClear = async () => {
    if (saving || !employee.designationId) return;
    setSaving(true);
    onError(null);
    try {
      await assignEmployeeDesignation(token, employee.id, {
        designationId: null,
        reason: reason.trim() || 'Cleared designation',
      });
      setSelectedDesigId('');
      setReason('');
      onNotice(`Cleared designation for ${employee.displayName}.`);
      await Promise.all([loadHistory(), Promise.resolve(onUpdated())]);
    } catch (err) {
      onError(err instanceof Error ? err.message : 'Failed to clear designation');
    } finally {
      setSaving(false);
    }
  };

  return (
    <div className="card" aria-label="Employee Designation Details">
      <div className="card-title">
        <span>Designation &amp; History — {employee.displayName} ({employee.email})</span>
        <button type="button" className="btn-secondary" onClick={onClose}>
          Close
        </button>
      </div>

      <p className="muted-copy" style={{ marginBottom: 12 }}>
        Current Designation: <strong>{currentLabel}</strong>
      </p>

      {!designationEnabled && (
        <div className="login-error" role="status" style={{ marginBottom: 12 }}>
          Designation feature is currently disabled. New assignments are blocked, though existing designations can still be explicitly cleared.
        </div>
      )}

      <form onSubmit={handleAssignOrChange} className="form-grid" style={{ marginBottom: 16 }}>
        <label htmlFor="emp-desig-select" className="form-field">
          <span>Active Designation</span>
          <select
            id="emp-desig-select"
            name="selectedDesigId"
            aria-label="Select employee designation"
            value={selectedDesigId}
            onChange={(e) => setSelectedDesigId(e.target.value)}
            disabled={saving || !designationEnabled || employee.status !== 'ACTIVE'}
          >
            <option value="">Select active designation...</option>
            {activeDesignations.map((d) => (
              <option key={d.id} value={d.id}>
                {d.name} ({d.code})
              </option>
            ))}
          </select>
        </label>
        <label htmlFor="emp-desig-reason" className="form-field">
          <span>Change Reason (optional)</span>
          <input
            id="emp-desig-reason"
            name="designationReason"
            aria-label="Designation change reason"
            placeholder="e.g. Promotion or role update"
            value={reason}
            onChange={(e) => setReason(e.target.value)}
            disabled={saving}
          />
        </label>
        <div className="action-row" style={{ alignItems: 'flex-end', gap: 8 }}>
          <button
            type="submit"
            className="btn-primary"
            disabled={saving || !designationEnabled || !selectedDesigId || employee.status !== 'ACTIVE'}
          >
            {saving ? 'Saving...' : employee.designationId ? 'Change Designation' : 'Assign Designation'}
          </button>
          {employee.designationId && (
            <button
              type="button"
              className="btn-danger"
              disabled={saving || employee.status !== 'ACTIVE'}
              onClick={() => void handleClear()}
            >
              Clear Designation
            </button>
          )}
        </div>
      </form>

      <div className="card-title" style={{ marginTop: 8 }}>
        <span>Designation History</span>
        <button type="button" className="btn-secondary" onClick={() => void loadHistory()} disabled={historyLoading}>
          Refresh History
        </button>
      </div>

      {historyLoading ? (
        <p className="muted-copy">Loading designation history...</p>
      ) : history.length === 0 ? (
        <p className="muted-copy">No designation history recorded for this employee.</p>
      ) : (
        <>
          <table className="table">
            <thead>
              <tr>
                <th>Designation</th>
                <th>Valid From</th>
                <th>Valid To</th>
                <th>Changed By</th>
                <th>Reason</th>
              </tr>
            </thead>
            <tbody>
              {history.map((h) => {
                const desig = h.designationId ? designationMap.get(h.designationId) : undefined;
                return (
                  <tr key={h.id}>
                    <td>
                      {h.designationId
                        ? desig
                          ? `${desig.name} (${desig.code})`
                          : h.designationId
                        : 'Cleared (None)'}
                    </td>
                    <td>{formatDate(h.validFrom)}</td>
                    <td>{formatDate(h.validTo)}</td>
                    <td><code>{h.changedBy.slice(0, 8)}</code></td>
                    <td>{h.reason ?? '—'}</td>
                  </tr>
                );
              })}
            </tbody>
          </table>
          {historyTotalPages > 1 && (
            <div className="action-row" style={{ marginTop: 10, justifyContent: 'flex-end', gap: 8 }}>
              <button
                type="button"
                className="btn-secondary"
                disabled={historyPage <= 0}
                onClick={() => setHistoryPage((p) => Math.max(0, p - 1))}
              >
                Previous
              </button>
              <span className="muted-copy">
                Page {historyPage + 1} of {historyTotalPages}
              </span>
              <button
                type="button"
                className="btn-secondary"
                disabled={historyPage + 1 >= historyTotalPages}
                onClick={() => setHistoryPage((p) => p + 1)}
              >
                Next
              </button>
            </div>
          )}
        </>
      )}
    </div>
  );
}
