import React, { useCallback, useEffect, useState } from 'react';
import {
  approveWorkflowTask,
  claimQueuedTask,
  DeptManagerSummary,
  fetchDeptManagerSummary,
  fetchQueuedTasks,
  rejectWorkflowTask,
  sendBackWorkflowTask,
  WorkflowTaskItem,
} from '../api/client';
import { DashboardLayout, NavItem } from '../components/DashboardLayout';
import { useAuth } from '../context/AuthContext';

export function DeptManagerDashboard() {
  const { session } = useAuth();
  const [section, setSection] = useState('overview');
  const [summary, setSummary] = useState<DeptManagerSummary | null>(null);
  const [queuedTasks, setQueuedTasks] = useState<WorkflowTaskItem[]>([]);
  const [claimedTasks, setClaimedTasks] = useState<WorkflowTaskItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [busyTaskKey, setBusyTaskKey] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [actionComment, setActionComment] = useState('');

  const load = useCallback(async () => {
    if (!session?.accessToken) return;
    setLoading(true);
    setError(null);
    try {
      const sum = await fetchDeptManagerSummary(session.accessToken);
      setSummary(sum);
      const tasks = await fetchQueuedTasks(session.accessToken, sum.departmentId || undefined);
      setQueuedTasks(tasks);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to load department dashboard');
    } finally {
      setLoading(false);
    }
  }, [session?.accessToken]);

  useEffect(() => {
    void load();
  }, [load]);

  const handleClaim = async (task: WorkflowTaskItem) => {
    if (!session?.accessToken || busyTaskKey) return;
    setBusyTaskKey(`claim-${task.id}`);
    setError(null);
    setNotice(null);
    try {
      const claimed = await claimQueuedTask(session.accessToken, task.id);
      setClaimedTasks((prev) => [claimed, ...prev.filter((t) => t.id !== claimed.id)]);
      setNotice(`Claimed task ${task.id.slice(0, 8)}.`);
      await load();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Claim failed');
    } finally {
      setBusyTaskKey(null);
    }
  };

  const handleApprove = async (task: WorkflowTaskItem) => {
    if (!session?.accessToken || busyTaskKey) return;
    setBusyTaskKey(`action-${task.id}`);
    setError(null);
    setNotice(null);
    try {
      await approveWorkflowTask(session.accessToken, task.instanceId, task.id, actionComment || 'Approved');
      setClaimedTasks((prev) => prev.filter((t) => t.id !== task.id));
      setActionComment('');
      setNotice(`Approved task ${task.id.slice(0, 8)}.`);
      await load();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Approve failed');
    } finally {
      setBusyTaskKey(null);
    }
  };

  const handleReject = async (task: WorkflowTaskItem) => {
    if (!session?.accessToken || busyTaskKey) return;
    setBusyTaskKey(`action-${task.id}`);
    setError(null);
    setNotice(null);
    try {
      await rejectWorkflowTask(
        session.accessToken,
        task.instanceId,
        task.id,
        'POLICY_REJECTED',
        actionComment || 'Rejected by department manager'
      );
      setClaimedTasks((prev) => prev.filter((t) => t.id !== task.id));
      setActionComment('');
      setNotice(`Rejected task ${task.id.slice(0, 8)}.`);
      await load();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Reject failed');
    } finally {
      setBusyTaskKey(null);
    }
  };

  const handleSendBack = async (task: WorkflowTaskItem) => {
    if (!session?.accessToken || busyTaskKey) return;
    setBusyTaskKey(`action-${task.id}`);
    setError(null);
    setNotice(null);
    try {
      await sendBackWorkflowTask(
        session.accessToken,
        task.instanceId,
        task.id,
        actionComment || 'Please review and update your submission'
      );
      setClaimedTasks((prev) => prev.filter((t) => t.id !== task.id));
      setActionComment('');
      setNotice(`Sent back task ${task.id.slice(0, 8)} for correction.`);
      await load();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Send back failed');
    } finally {
      setBusyTaskKey(null);
    }
  };

  const navItems: NavItem[] = [
    { id: 'overview', label: 'Department Dashboard' },
    { id: 'queues', label: 'Role Queues', badge: summary?.queuedTasks },
    { id: 'team', label: 'Team Members' },
    { id: 'workflows', label: 'Workflows' },
    { id: 'sla', label: 'SLA Monitor', badge: summary?.slaBreachedCount },
  ];

  return (
    <DashboardLayout
      roleLabel="Dept Manager"
      navItems={navItems}
      activeSection={section}
      onSelectSection={setSection}
    >
      {error && <div className="login-error">{error}</div>}
      {notice && <div className="card" style={{ borderColor: 'var(--success)', color: '#166534' }}>{notice}</div>}

      {section === 'overview' && (
        <div className="kpi-grid">
          <div className="card">
            <div className="kpi-label">Department Queue</div>
            <div className="kpi-value">{loading ? '—' : summary?.queuedTasks ?? 0}</div>
            <div className="kpi-delta">Queued tasks</div>
          </div>
          <div className="card">
            <div className="kpi-label">SLA Breaches</div>
            <div className="kpi-value">{loading ? '—' : summary?.slaBreachedCount ?? 0}</div>
            <div className="kpi-delta warn">Requires attention</div>
          </div>
          <div className="card">
            <div className="kpi-label">Department ID</div>
            <div className="kpi-value" style={{ fontSize: 16 }}>
              {loading ? '—' : summary?.departmentId || 'Unassigned'}
            </div>
            <div className="kpi-delta">Primary membership</div>
          </div>
        </div>
      )}

      {section === 'queues' && (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
          <div className="card">
            <div className="card-title">Department Role Queue</div>
            <table className="table">
              <thead>
                <tr>
                  <th>Task</th>
                  <th>Instance</th>
                  <th>Target Role</th>
                  <th>Action</th>
                </tr>
              </thead>
              <tbody>
                {queuedTasks.map((t) => (
                  <tr key={t.id}>
                    <td>{t.id.slice(0, 8)}</td>
                    <td>{t.instanceId.slice(0, 8)}</td>
                    <td>{t.targetRoleCode ?? 'ANY'}</td>
                    <td>
                      <button
                        type="button"
                        className="logout-btn"
                        disabled={busyTaskKey !== null}
                        onClick={() => void handleClaim(t)}
                      >
                        {busyTaskKey === `claim-${t.id}` ? 'Claiming...' : 'Claim'}
                      </button>
                    </td>
                  </tr>
                ))}
                {queuedTasks.length === 0 && (
                  <tr><td colSpan={4} className="muted-copy">No queued tasks in your department.</td></tr>
                )}
              </tbody>
            </table>
          </div>

          {claimedTasks.length > 0 && (
            <div className="card">
              <div className="card-title">My Claimed Tasks</div>
              <input
                className="search-input"
                style={{ width: '100%', marginBottom: 12 }}
                placeholder="Decision comment / rejection or send-back explanation"
                value={actionComment}
                onChange={(e) => setActionComment(e.target.value)}
              />
              <table className="table">
                <thead>
                  <tr>
                    <th>Task</th>
                    <th>Instance</th>
                    <th>Decisions</th>
                  </tr>
                </thead>
                <tbody>
                  {claimedTasks.map((t) => (
                    <tr key={t.id}>
                      <td>{t.id.slice(0, 8)}</td>
                      <td>{t.instanceId.slice(0, 8)}</td>
                      <td style={{ display: 'flex', gap: 8 }}>
                        <button
                          type="button"
                          className="logout-btn"
                          disabled={busyTaskKey !== null}
                          onClick={() => void handleApprove(t)}
                        >
                          {busyTaskKey === `action-${t.id}` ? 'Working...' : 'Approve'}
                        </button>
                        <button
                          type="button"
                          className="logout-btn"
                          disabled={busyTaskKey !== null}
                          onClick={() => void handleSendBack(t)}
                        >
                          Send Back
                        </button>
                        <button
                          type="button"
                          className="logout-btn"
                          disabled={busyTaskKey !== null}
                          onClick={() => void handleReject(t)}
                        >
                          Reject
                        </button>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </div>
      )}

      {section !== 'overview' && section !== 'queues' && (
        <div className="card">
          <div className="card-title">{navItems.find((i) => i.id === section)?.label}</div>
          <p className="muted-copy">Select Role Queues to claim, approve, reject, or send back tasks.</p>
        </div>
      )}
    </DashboardLayout>
  );
}
