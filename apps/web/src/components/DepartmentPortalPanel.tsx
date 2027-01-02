import React, { useCallback, useEffect, useState } from 'react';
import {
  createWorkflowDefinition,
  DepartmentItem,
  DepartmentPortalData,
  fetchDepartmentPortal,
} from '../api/client';

interface DepartmentPortalPanelProps {
  token: string;
  departmentId: string;
  allDepartments: DepartmentItem[];
  onBack: () => void;
  onSelectEmployee: (employeeId: string) => void;
  onOpenWorkflowsTab: () => void;
  onNotice: (msg: string) => void;
  onError: (msg: string) => void;
}

function formatTs(v?: string | null): string {
  if (!v) return '—';
  const d = new Date(v);
  return Number.isNaN(d.getTime()) ? '—' : d.toLocaleString();
}

export function DepartmentPortalPanel({
  token,
  departmentId,
  allDepartments,
  onBack,
  onSelectEmployee,
  onOpenWorkflowsTab,
  onNotice,
  onError,
}: DepartmentPortalPanelProps) {
  const [data, setData] = useState<DepartmentPortalData | null>(null);
  const [loading, setLoading] = useState(true);
  const [wfName, setWfName] = useState('');
  const [wfDesc, setWfDesc] = useState('');
  const [wfTargetDeptId, setWfTargetDeptId] = useState(departmentId);
  const [creatingWf, setCreatingWf] = useState(false);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const res = await fetchDepartmentPortal(token, departmentId);
      setData(res);
    } catch (err) {
      onError(err instanceof Error ? err.message : 'Failed to load department portal');
    } finally {
      setLoading(false);
    }
  }, [token, departmentId, onError]);

  useEffect(() => {
    setWfTargetDeptId(departmentId);
    void load();
  }, [departmentId, load]);

  const handleCreateDeptWorkflow = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!wfName.trim() || creatingWf) return;
    setCreatingWf(true);
    try {
      const created = await createWorkflowDefinition(token, {
        departmentId: wfTargetDeptId || departmentId,
        name: wfName.trim(),
        description: wfDesc.trim() || undefined,
      });
      setWfName('');
      setWfDesc('');
      onNotice(`Workflow "${created.name}" created in draft. Configure phases & publish in Workflows tab.`);
      await load();
    } catch (err) {
      onError(err instanceof Error ? err.message : 'Failed to create workflow');
    } finally {
      setCreatingWf(false);
    }
  };

  if (loading && !data) {
    return (
      <div className="card">
        <p className="muted-copy">Loading Department Portal...</p>
      </div>
    );
  }

  if (!data) {
    return (
      <div className="card">
        <button type="button" className="btn-secondary" onClick={onBack}>
          ← Back to All Departments
        </button>
      </div>
    );
  }

  return (
    <div style={{ display: 'grid', gap: 16 }}>
      <div className="card">
        <div className="card-title">
          <div style={{ display: 'flex', alignItems: 'center', gap: 12, flexWrap: 'wrap' }}>
            <button type="button" className="btn-secondary" onClick={onBack}>
              ← Back to All Departments
            </button>
            <span style={{ fontSize: '1.1rem', fontWeight: 700 }}>{data.department.name} — Department Portal</span>
            <span className={`status-chip ${data.department.status === 'ACTIVE' ? '' : 'warn'}`}>
              {data.department.status}
            </span>
          </div>
          <button type="button" className="btn-secondary" onClick={() => void load()}>
            Refresh
          </button>
        </div>

        <div className="kpi-grid" style={{ marginTop: 12 }}>
          <div className="kpi-card">
            <div className="kpi-label">Active Employees</div>
            <div className="kpi-value">{data.summary.activeEmployees} / {data.summary.totalEmployees}</div>
          </div>
          <div className="kpi-card">
            <div className="kpi-label">Remaining Workload</div>
            <div className="kpi-value">{data.summary.remainingTasks}</div>
            <div className="muted-copy" style={{ fontSize: '0.78rem' }}>
              {data.summary.queuedTasks} queued · {data.summary.claimedTasks} in progress · {data.summary.sentBackTasks} sent back
            </div>
          </div>
          <div className="kpi-card">
            <div className="kpi-label">Completed Tasks</div>
            <div className="kpi-value">{data.summary.completedTasks}</div>
          </div>
          <div className="kpi-card">
            <div className="kpi-label">Department Workflows</div>
            <div className="kpi-value">{data.summary.workflowsCount}</div>
          </div>
        </div>
      </div>

      <div className="grid-two">
        <div className="card">
          <div className="card-title">
            <span>Employees &amp; Active Work ({data.employees.length})</span>
          </div>
          {data.employees.length === 0 ? (
            <p className="muted-copy">No employees assigned to this department yet.</p>
          ) : (
            <table className="table">
              <thead>
                <tr>
                  <th>Employee</th>
                  <th>Status</th>
                  <th>Open / Done</th>
                  <th>Action</th>
                </tr>
              </thead>
              <tbody>
                {data.employees.map((emp) => (
                  <tr key={emp.id}>
                    <td>
                      <button
                        type="button"
                        className="link-btn"
                        style={{ fontWeight: 600, padding: 0, textAlign: 'left' }}
                        onClick={() => onSelectEmployee(emp.id)}
                      >
                        {emp.displayName}
                      </button>
                      <div className="muted-copy" style={{ fontSize: '0.78rem' }}>
                        {emp.userCode} · {emp.email}
                      </div>
                    </td>
                    <td>
                      <span className={`status-chip ${emp.status === 'ACTIVE' ? '' : 'warn'}`}>{emp.status}</span>
                    </td>
                    <td>
                      <strong>{emp.openTasksCount}</strong> open · <strong>{emp.completedTasksCount}</strong> done
                    </td>
                    <td>
                      <button type="button" className="btn-secondary" onClick={() => onSelectEmployee(emp.id)}>
                        View Profile &amp; Stats
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </div>

        <div className="card">
          <div className="card-title">
            <span>Teams ({data.teams.length})</span>
          </div>
          {data.teams.length === 0 ? (
            <p className="muted-copy">No active teams in this department.</p>
          ) : (
            <table className="table">
              <thead>
                <tr>
                  <th>Team Name</th>
                  <th>Status</th>
                </tr>
              </thead>
              <tbody>
                {data.teams.map((t) => (
                  <tr key={t.id}>
                    <td><strong>{t.name}</strong></td>
                    <td><span className="status-chip">{t.status}</span></td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </div>
      </div>

      <div className="grid-two">
        <div className="card">
          <div className="card-title">
            <span>Department Workflows ({data.workflows.length})</span>
            <button type="button" className="btn-secondary" onClick={onOpenWorkflowsTab}>
              Manage All Workflows
            </button>
          </div>
          <form onSubmit={handleCreateDeptWorkflow} className="form-grid" style={{ marginBottom: 14 }}>
            <label htmlFor="dept-wf-name" className="form-field">
              <span>New Workflow Name *</span>
              <input
                id="dept-wf-name"
                name="wfName"
                value={wfName}
                onChange={(e) => setWfName(e.target.value)}
                placeholder={`e.g. ${data.department.name} Approval`}
                required
              />
            </label>
            <label htmlFor="dept-wf-target" className="form-field">
              <span>Assign / Route Department</span>
              <select id="dept-wf-target" name="wfTargetDeptId" value={wfTargetDeptId} onChange={(e) => setWfTargetDeptId(e.target.value)}>
                {allDepartments.map((d) => (
                  <option key={d.id} value={d.id}>
                    {d.name} {d.id === departmentId ? '(Current)' : '(Nested / Downstream)'}
                  </option>
                ))}
              </select>
            </label>
            <label htmlFor="dept-wf-desc" className="form-field" style={{ gridColumn: '1 / -1' }}>
              <span>Description</span>
              <input
                id="dept-wf-desc"
                name="wfDesc"
                value={wfDesc}
                onChange={(e) => setWfDesc(e.target.value)}
                placeholder="Describe what this department workflow does..."
              />
            </label>
            <div>
              <button type="submit" className="btn-primary" disabled={creatingWf}>
                {creatingWf ? 'Creating...' : '+ Create Department Workflow'}
              </button>
            </div>
          </form>

          {data.workflows.length === 0 ? (
            <p className="muted-copy">No workflows linked to this department yet.</p>
          ) : (
            <table className="table">
              <thead>
                <tr>
                  <th>Workflow</th>
                  <th>Status</th>
                  <th>Created</th>
                </tr>
              </thead>
              <tbody>
                {data.workflows.map((wf) => (
                  <tr key={wf.id}>
                    <td>
                      <strong>{wf.name}</strong>
                      {wf.description && <div className="muted-copy" style={{ fontSize: '0.78rem' }}>{wf.description}</div>}
                    </td>
                    <td><span className={`status-chip ${wf.status === 'PUBLISHED' ? '' : 'warn'}`}>{wf.status}</span></td>
                    <td>{formatTs(wf.createdAt)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </div>

        <div className="card">
          <div className="card-title">
            <span>Remaining &amp; Recent Tasks ({data.tasks.length})</span>
          </div>
          {data.tasks.length === 0 ? (
            <p className="muted-copy">No workflow tasks recorded for this department yet.</p>
          ) : (
            <table className="table">
              <thead>
                <tr>
                  <th>Status</th>
                  <th>Role</th>
                  <th>Assignee</th>
                  <th>Created</th>
                </tr>
              </thead>
              <tbody>
                {data.tasks.slice(0, 20).map((t) => (
                  <tr key={t.id}>
                    <td>
                      <span className={`status-chip ${t.status === 'COMPLETED' ? '' : 'warn'}`}>{t.status}</span>
                    </td>
                    <td>{t.targetRoleCode ?? '—'}</td>
                    <td>
                      {t.assigneeId ? (
                        <button type="button" className="link-btn" onClick={() => onSelectEmployee(t.assigneeId!)}>
                          {t.assigneeName ?? t.assigneeId}
                        </button>
                      ) : (
                        'Unassigned (Queued)'
                      )}
                    </td>
                    <td>{formatTs(t.createdAt)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </div>
      </div>
    </div>
  );
}
