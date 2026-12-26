import React, { useEffect, useState } from 'react';
import { EmployeePortalData, fetchEmployeePortal } from '../api/client';

interface EmployeePortalModalProps {
  token: string;
  employeeId: string;
  resolveDepartmentName: (deptId?: string | null) => string;
  resolveDesignationLabel: (desigId?: string | null) => string;
  onClose: () => void;
}

function formatTs(v?: string | null): string {
  if (!v) return '—';
  const d = new Date(v);
  return Number.isNaN(d.getTime()) ? '—' : d.toLocaleString();
}

export function EmployeePortalModal({
  token,
  employeeId,
  resolveDepartmentName,
  resolveDesignationLabel,
  onClose,
}: EmployeePortalModalProps) {
  const [data, setData] = useState<EmployeePortalData | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let cancelled = false;
    setLoading(true);
    setError(null);
    fetchEmployeePortal(token, employeeId)
      .then((res) => {
        if (!cancelled) setData(res);
      })
      .catch((err) => {
        if (!cancelled) setError(err instanceof Error ? err.message : 'Failed to load employee details');
      })
      .finally(() => {
        if (!cancelled) setLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [token, employeeId]);

  return (
    <div
      onClick={onClose}
      style={{
        position: 'fixed',
        inset: 0,
        zIndex: 60,
        backgroundColor: 'rgba(15, 23, 42, 0.65)',
        display: 'flex',
        alignItems: 'center',
        justifyContent: 'center',
        padding: 16,
      }}
      role="dialog"
      aria-modal="true"
      aria-label="Employee Performance & Details"
    >
      <div
        onClick={(e) => e.stopPropagation()}
        className="card"
        style={{ width: '100%', maxWidth: 880, maxHeight: '90vh', overflowY: 'auto', margin: 0 }}
      >
        <div className="card-title">
          <span>
            {data ? `${data.employee.displayName} (${data.employee.userCode})` : 'Employee Details & Performance'}
          </span>
          <button type="button" className="btn-secondary" onClick={onClose}>
            Close
          </button>
        </div>

        {loading && <p className="muted-copy">Loading employee performance and activity...</p>}
        {error && <div className="login-error">{error}</div>}

        {data && (
          <div style={{ display: 'grid', gap: 16 }}>
            <div style={{ display: 'flex', flexWrap: 'wrap', gap: 12, justifyContent: 'space-between', padding: '10px 12px', borderRadius: 8, background: '#f8fafc', border: '1px solid #e2e8f0' }}>
              <div>
                <div><strong>Email:</strong> {data.employee.email} ({data.employee.emailVerified ? 'Verified' : 'Unverified'})</div>
                <div><strong>Department:</strong> {resolveDepartmentName(data.employee.primaryDepartmentId)} · <strong>Designation:</strong> {resolveDesignationLabel(data.employee.designationId)}</div>
              </div>
              <div style={{ textAlign: 'right' }}>
                <span className={`status-chip ${data.employee.status === 'ACTIVE' ? '' : 'warn'}`}>{data.employee.status}</span>
                <div className="muted-copy" style={{ fontSize: '0.78rem', marginTop: 4 }}>
                  Last Active: {formatTs(data.metrics.lastActiveAt)}
                </div>
              </div>
            </div>

            <div className="kpi-grid">
              <div className="kpi-card">
                <div className="kpi-label">Workflows Worked / Requested</div>
                <div className="kpi-value">{data.metrics.workflowsRequested}</div>
                <div className="muted-copy" style={{ fontSize: '0.78rem' }}>
                  {data.metrics.workflowsInProgress} active · {data.metrics.workflowsCompleted} completed
                </div>
              </div>
              <div className="kpi-card">
                <div className="kpi-label">Tasks Performance</div>
                <div className="kpi-value">{data.metrics.tasksCompleted} / {data.metrics.tasksAssignedTotal}</div>
                <div className="muted-copy" style={{ fontSize: '0.78rem' }}>
                  {data.metrics.tasksActive} active · {data.metrics.tasksRejected} rejected
                </div>
              </div>
              <div className="kpi-card">
                <div className="kpi-label">Avg Completion Time</div>
                <div className="kpi-value">
                  {data.metrics.avgCompletionMinutes !== null ? `${Math.round(data.metrics.avgCompletionMinutes)}m` : '—'}
                </div>
                <div className="muted-copy" style={{ fontSize: '0.78rem' }}>From claim to completion</div>
              </div>
              <div className="kpi-card">
                <div className="kpi-label">Tracked Attendance / Active Days (30d)</div>
                <div className="kpi-value">{data.metrics.activeDaysLast30} days</div>
                <div className="muted-copy" style={{ fontSize: '0.78rem' }}>
                  {data.metrics.totalTrackedEvents} tracked actions
                </div>
              </div>
            </div>

            <div>
              <h4 style={{ margin: '0 0 8px' }}>Currently Working On ({data.currentTasks.length})</h4>
              {data.currentTasks.length === 0 ? (
                <p className="muted-copy">No active tasks currently assigned.</p>
              ) : (
                <table className="table">
                  <thead>
                    <tr>
                      <th>Instance ID</th>
                      <th>Role</th>
                      <th>Status</th>
                      <th>Claimed At</th>
                    </tr>
                  </thead>
                  <tbody>
                    {data.currentTasks.map((t) => (
                      <tr key={t.id}>
                        <td><code>{t.instanceId.slice(0, 8)}</code></td>
                        <td>{t.targetRoleCode ?? '—'}</td>
                        <td><span className="status-chip warn">{t.status}</span></td>
                        <td>{formatTs(t.claimedAt ?? t.createdAt)}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              )}
            </div>

            <div>
              <h4 style={{ margin: '0 0 8px' }}>Recent Tracked Activity ({data.recentActivity.length})</h4>
              {data.recentActivity.length === 0 ? (
                <p className="muted-copy">No tracked activity events recorded yet.</p>
              ) : (
                <table className="table">
                  <thead>
                    <tr>
                      <th>Action</th>
                      <th>Entity</th>
                      <th>Time</th>
                    </tr>
                  </thead>
                  <tbody>
                    {data.recentActivity.map((ev) => (
                      <tr key={ev.id}>
                        <td><strong>{ev.action}</strong></td>
                        <td>{ev.entityType}</td>
                        <td>{formatTs(ev.occurredAt)}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              )}
            </div>
          </div>
        )}
      </div>
    </div>
  );
}
