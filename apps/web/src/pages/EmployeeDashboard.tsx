import React, { useCallback, useEffect, useState } from 'react';
import {
  cancelWorkflowInstance,
  claimQueuedTask,
  createWorkflowDraft,
  DesignationHistoryItem,
  DesignationItem,
  EmployeeItem,
  EmployeeSummary,
  fetchDesignations,
  fetchEmployeeById,
  fetchEmployeeDesignationHistory,
  fetchEmployeeSummary,
  fetchNotifications,
  fetchPublishedWorkflows,
  fetchQueuedTasks,
  fetchTenantMe,
  fetchWorkflowFormFields,
  fetchWorkflowInstances,
  NotificationItem,
  resubmitWorkflowInstance,
  submitWorkflowInstance,
  TenantMeResponse,
  updateWorkflowDraft,
  WorkflowDefinitionItem,
  WorkflowFormFieldItem,
  WorkflowInstanceItem,
  WorkflowTaskItem,
} from '../api/client';
import { DashboardLayout, NavItem } from '../components/DashboardLayout';
import { useAuth } from '../context/AuthContext';

export function EmployeeDashboard() {
  const { session } = useAuth();
  const [section, setSection] = useState('overview');
  const [summary, setSummary] = useState<EmployeeSummary | null>(null);
  const [workflows, setWorkflows] = useState<WorkflowDefinitionItem[]>([]);
  const [instances, setInstances] = useState<WorkflowInstanceItem[]>([]);
  const [notifications, setNotifications] = useState<NotificationItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [busyAction, setBusyAction] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  // Start workflow form state
  const [selectedDefId, setSelectedDefId] = useState('');
  const [formFields, setFormFields] = useState<WorkflowFormFieldItem[]>([]);
  const [fieldValues, setFieldValues] = useState<Record<string, string>>({});
  const [rawJsonFallback, setRawJsonFallback] = useState('{}');

  // Edit / Cancel modal-free inline state
  const [editingInstance, setEditingInstance] = useState<WorkflowInstanceItem | null>(null);
  const [editJson, setEditJson] = useState('{}');
  const [cancelTargetId, setCancelTargetId] = useState<string | null>(null);
  const [cancelCategory, setCancelCategory] = useState('NO_LONGER_NEEDED');
  const [cancelExplanation, setCancelExplanation] = useState('');

  // My Tasks & My Profile real state
  const [myTasks, setMyTasks] = useState<WorkflowTaskItem[]>([]);
  const [tasksError, setTasksError] = useState<string | null>(null);
  const [profileMe, setProfileMe] = useState<TenantMeResponse | null>(null);
  const [profileEmployee, setProfileEmployee] = useState<EmployeeItem | null>(null);
  const [profileDesignations, setProfileDesignations] = useState<DesignationItem[]>([]);
  const [profileHistory, setProfileHistory] = useState<DesignationHistoryItem[]>([]);

  const loadTasks = useCallback(async () => {
    if (!session?.accessToken) return;
    setTasksError(null);
    try {
      const list = await fetchQueuedTasks(session.accessToken);
      setMyTasks(Array.isArray(list) ? list : []);
    } catch (err) {
      setMyTasks([]);
      setTasksError(err instanceof Error ? err.message : 'Unable to load queued tasks');
    }
  }, [session?.accessToken]);

  const loadProfile = useCallback(async () => {
    if (!session?.accessToken) return;
    try {
      const me = await fetchTenantMe(session.accessToken);
      setProfileMe(me);
      const [emp, desigs, hist] = await Promise.all([
        fetchEmployeeById(session.accessToken, me.userId).catch(() => null),
        fetchDesignations(session.accessToken, { includeArchived: true, page: 0, size: 200 }).catch(() => null),
        fetchEmployeeDesignationHistory(session.accessToken, me.userId, { page: 0, size: 20 }).catch(() => null),
      ]);
      setProfileEmployee(emp);
      setProfileDesignations(desigs && Array.isArray(desigs.content) ? desigs.content : []);
      setProfileHistory(hist && Array.isArray(hist.content) ? hist.content : []);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to load profile');
    }
  }, [session?.accessToken]);

  useEffect(() => {
    if (section === 'tasks') void loadTasks();
    if (section === 'profile') void loadProfile();
  }, [section, loadTasks, loadProfile]);

  const loadAll = useCallback(async () => {
    if (!session?.accessToken) return;
    setLoading(true);
    setError(null);
    try {
      const [sum, wfs, insts, notifs] = await Promise.all([
        fetchEmployeeSummary(session.accessToken),
        fetchPublishedWorkflows(session.accessToken),
        fetchWorkflowInstances(session.accessToken),
        fetchNotifications(session.accessToken),
      ]);
      setSummary(sum);
      setWorkflows(wfs);
      setInstances(insts);
      setNotifications(notifs);
      if (wfs.length > 0 && !selectedDefId) {
        setSelectedDefId(wfs[0].id);
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to load employee dashboard');
    } finally {
      setLoading(false);
    }
  }, [session?.accessToken, selectedDefId]);

  useEffect(() => {
    void loadAll();
  }, [loadAll]);

  useEffect(() => {
    if (!session?.accessToken || !selectedDefId) {
      setFormFields([]);
      return;
    }
    const wf = workflows.find((w) => w.id === selectedDefId);
    if (!wf?.currentPublishedVersionId) {
      setFormFields([]);
      return;
    }
    fetchWorkflowFormFields(session.accessToken, wf.id, wf.currentPublishedVersionId)
      .then((fields) => {
        setFormFields(fields);
        const defaults: Record<string, string> = {};
        fields.forEach((f) => {
          if (f.defaultValue) defaults[f.fieldKey] = f.defaultValue;
        });
        setFieldValues(defaults);
      })
      .catch(() => setFormFields([]));
  }, [session?.accessToken, selectedDefId, workflows]);

  const buildPayloadJson = () => {
    if (formFields.length === 0) {
      return rawJsonFallback.trim() || '{}';
    }
    return JSON.stringify(fieldValues);
  };

  const handleSaveDraft = async (submitImmediately: boolean) => {
    if (!session?.accessToken || !selectedDefId || busyAction) return;
    setBusyAction(submitImmediately ? 'submit-new' : 'save-new');
    setError(null);
    setNotice(null);
    try {
      const draft = await createWorkflowDraft(session.accessToken, selectedDefId, buildPayloadJson());
      if (submitImmediately) {
        await submitWorkflowInstance(session.accessToken, draft.id, `web-${draft.id}`);
        setNotice('Workflow submitted and pinned to published version.');
      } else {
        setNotice('Draft saved.');
      }
      await loadAll();
      setSection(submitImmediately ? 'approvals' : 'drafts');
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Action failed');
    } finally {
      setBusyAction(null);
    }
  };

  const handleSubmitExistingDraft = async (inst: WorkflowInstanceItem) => {
    if (!session?.accessToken || busyAction) return;
    setBusyAction(`submit-${inst.id}`);
    setError(null);
    setNotice(null);
    try {
      await submitWorkflowInstance(session.accessToken, inst.id, `web-${inst.id}-${Date.now()}`);
      setNotice('Draft submitted.');
      await loadAll();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Submit failed');
    } finally {
      setBusyAction(null);
    }
  };

  const handleSaveEdit = async () => {
    if (!session?.accessToken || !editingInstance || busyAction) return;
    setBusyAction(`edit-${editingInstance.id}`);
    setError(null);
    setNotice(null);
    try {
      if (editingInstance.status === 'SENT_BACK') {
        await resubmitWorkflowInstance(session.accessToken, editingInstance.id, editJson);
        setNotice('Request corrected and resubmitted.');
      } else {
        await updateWorkflowDraft(session.accessToken, editingInstance.id, editJson);
        setNotice('Draft updated.');
      }
      setEditingInstance(null);
      await loadAll();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Update failed');
    } finally {
      setBusyAction(null);
    }
  };

  const handleCancel = async () => {
    if (!session?.accessToken || !cancelTargetId || busyAction) return;
    setBusyAction(`cancel-${cancelTargetId}`);
    setError(null);
    setNotice(null);
    try {
      await cancelWorkflowInstance(session.accessToken, cancelTargetId, cancelCategory, cancelExplanation);
      setCancelTargetId(null);
      setCancelExplanation('');
      setNotice('Workflow instance cancelled.');
      await loadAll();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Cancel failed');
    } finally {
      setBusyAction(null);
    }
  };

  const draftsAndSentBack = instances.filter((i) => i.status === 'DRAFT' || i.status === 'SENT_BACK');
  const activeOrTerminal = instances.filter((i) => i.status !== 'DRAFT');

  const navItems: NavItem[] = [
    { id: 'overview', label: 'My Dashboard' },
    { id: 'tasks', label: 'My Tasks', badge: myTasks.length },
    { id: 'start', label: 'Start Workflow' },
    { id: 'drafts', label: 'My Drafts & Sent Back', badge: draftsAndSentBack.length },
    { id: 'approvals', label: 'Submitted Requests', badge: summary?.myInProgress },
    { id: 'notifications', label: 'Notifications', badge: summary?.unreadNotifications },
    { id: 'profile', label: 'My Profile' },
  ];

  return (
    <DashboardLayout
      roleLabel="Employee"
      navItems={navItems}
      activeSection={section}
      onSelectSection={setSection}
    >
      {error && <div className="login-error">{error}</div>}
      {notice && <div className="card" style={{ borderColor: 'var(--success)', color: '#166534' }}>{notice}</div>}

      {section === 'overview' && (
        <div className="kpi-grid">
          <div className="card">
            <div className="kpi-label">My Drafts</div>
            <div className="kpi-value">{loading ? '—' : summary?.myDrafts ?? 0}</div>
            <div className="kpi-delta">Saved drafts</div>
          </div>
          <div className="card">
            <div className="kpi-label">In Progress</div>
            <div className="kpi-value">{loading ? '—' : summary?.myInProgress ?? 0}</div>
            <div className="kpi-delta">Pinned to published version</div>
          </div>
          <div className="card">
            <div className="kpi-label">Completed</div>
            <div className="kpi-value">{loading ? '—' : summary?.myCompleted ?? 0}</div>
            <div className="kpi-delta">Final status notified</div>
          </div>
          <div className="card">
            <div className="kpi-label">Unread Notifications</div>
            <div className="kpi-value">{loading ? '—' : summary?.unreadNotifications ?? 0}</div>
            <div className="kpi-delta warn">Action or final update</div>
          </div>
        </div>
      )}

      {section === 'start' && (
        <div className="card">
          <div className="card-title">Start Published Workflow</div>
          {workflows.length === 0 ? (
            <p className="muted-copy">No published workflows are available in your organization yet.</p>
          ) : (
            <div style={{ display: 'flex', flexDirection: 'column', gap: 12, maxWidth: 520 }}>
              <label htmlFor="emp-wf-def">
                <div className="kpi-label">Workflow Definition</div>
                <select
                  id="emp-wf-def"
                  name="selectedDefId"
                  className="search-input"
                  style={{ width: '100%' }}
                  value={selectedDefId}
                  onChange={(e) => setSelectedDefId(e.target.value)}
                >
                  {workflows.map((wf) => (
                    <option key={wf.id} value={wf.id}>
                      {wf.name}
                    </option>
                  ))}
                </select>
              </label>

              {formFields.length > 0 ? (
                formFields.map((f) => (
                  <label key={f.id} htmlFor={`emp-wf-field-${f.fieldKey}`}>
                    <div className="kpi-label">
                      {f.label} {f.required ? '*' : ''}
                    </div>
                    <input
                      id={`emp-wf-field-${f.fieldKey}`}
                      name={f.fieldKey}
                      className="search-input"
                      style={{ width: '100%' }}
                      type={f.fieldType === 'number' || f.fieldType === 'amount' ? 'number' : f.fieldType === 'date' ? 'date' : 'text'}
                      value={fieldValues[f.fieldKey] ?? ''}
                      onChange={(e) => setFieldValues((prev) => ({ ...prev, [f.fieldKey]: e.target.value }))}
                    />
                  </label>
                ))
              ) : (
                <label htmlFor="emp-wf-raw-json">
                  <div className="kpi-label">Request Form Data (JSON)</div>
                  <textarea
                    id="emp-wf-raw-json"
                    name="rawJsonFallback"
                    className="search-input"
                    style={{ width: '100%', minHeight: 90 }}
                    value={rawJsonFallback}
                    onChange={(e) => setRawJsonFallback(e.target.value)}
                  />
                </label>
              )}

              <div style={{ display: 'flex', gap: 10 }}>
                <button
                  type="button"
                  className="logout-btn"
                  disabled={busyAction !== null}
                  onClick={() => void handleSaveDraft(false)}
                >
                  {busyAction === 'save-new' ? 'Saving...' : 'Save Draft'}
                </button>
                <button
                  type="button"
                  className="logout-btn"
                  style={{ background: 'var(--accent-blue)', color: '#fff', borderColor: 'var(--accent-blue)' }}
                  disabled={busyAction !== null}
                  onClick={() => void handleSaveDraft(true)}
                >
                  {busyAction === 'submit-new' ? 'Submitting...' : 'Save & Submit'}
                </button>
              </div>
            </div>
          )}
        </div>
      )}

      {section === 'drafts' && (
        <div className="card">
          <div className="card-title">My Drafts & Sent-Back Requests</div>
          {editingInstance && (
            <div style={{ marginBottom: 16, padding: 12, border: '1px solid var(--border)', borderRadius: 8 }}>
              <label htmlFor="emp-draft-edit-json" className="kpi-label">
                Editing {editingInstance.status === 'SENT_BACK' ? 'Sent-Back Request' : 'Draft'} ({editingInstance.id.slice(0, 8)})
              </label>
              <textarea
                id="emp-draft-edit-json"
                name="editJson"
                className="search-input"
                style={{ width: '100%', minHeight: 80, marginBottom: 8 }}
                value={editJson}
                onChange={(e) => setEditJson(e.target.value)}
              />
              <div style={{ display: 'flex', gap: 8 }}>
                <button
                  type="button"
                  className="logout-btn"
                  disabled={busyAction !== null}
                  onClick={() => void handleSaveEdit()}
                >
                  {busyAction === `edit-${editingInstance.id}`
                    ? (editingInstance.status === 'SENT_BACK' ? 'Resubmitting...' : 'Saving...')
                    : (editingInstance.status === 'SENT_BACK' ? 'Resubmit Request' : 'Save Draft')}
                </button>
                <button
                  type="button"
                  className="logout-btn"
                  disabled={busyAction !== null}
                  onClick={() => setEditingInstance(null)}
                >
                  Cancel Edit
                </button>
              </div>
            </div>
          )}

          <table className="table">
            <thead>
              <tr>
                <th>Instance</th>
                <th>Status</th>
                <th>Form Data</th>
                <th>Actions</th>
              </tr>
            </thead>
            <tbody>
              {draftsAndSentBack.map((inst) => (
                <tr key={inst.id}>
                  <td>{inst.id.slice(0, 8)}</td>
                  <td><span className={`status-chip ${inst.status === 'SENT_BACK' ? 'warn' : ''}`}>{inst.status}</span></td>
                  <td><code>{inst.formDataJson ?? '{}'}</code></td>
                  <td style={{ display: 'flex', gap: 8 }}>
                    <button
                      type="button"
                      className="logout-btn"
                      disabled={busyAction !== null}
                      onClick={() => {
                        setEditingInstance(inst);
                        setEditJson(inst.formDataJson ?? '{}');
                      }}
                    >
                      {inst.status === 'SENT_BACK' ? 'Correct & Resubmit' : 'Edit'}
                    </button>
                    {inst.status === 'DRAFT' && (
                      <button
                        type="button"
                        className="logout-btn"
                        disabled={busyAction !== null}
                        onClick={() => void handleSubmitExistingDraft(inst)}
                      >
                        {busyAction === `submit-${inst.id}` ? 'Submitting...' : 'Submit'}
                      </button>
                    )}
                  </td>
                </tr>
              ))}
              {draftsAndSentBack.length === 0 && (
                <tr><td colSpan={4} className="muted-copy">No drafts or sent-back requests.</td></tr>
              )}
            </tbody>
          </table>
        </div>
      )}

      {section === 'approvals' && (
        <div className="card">
          <div className="card-title">Submitted Requests</div>
          {cancelTargetId && (
            <div style={{ marginBottom: 16, padding: 12, border: '1px solid var(--border)', borderRadius: 8 }}>
              <div className="kpi-label">Cancel Request {cancelTargetId.slice(0, 8)}</div>
              <div style={{ display: 'flex', gap: 8, marginBottom: 8 }}>
                <input
                  id="emp-cancel-category"
                  name="cancelCategory"
                  aria-label="Cancellation category"
                  className="search-input"
                  placeholder="Category (e.g. DUPLICATE)"
                  value={cancelCategory}
                  onChange={(e) => setCancelCategory(e.target.value)}
                />
                <input
                  id="emp-cancel-explanation"
                  name="cancelExplanation"
                  aria-label="Cancellation explanation"
                  className="search-input"
                  placeholder="Written explanation (required)"
                  value={cancelExplanation}
                  onChange={(e) => setCancelExplanation(e.target.value)}
                />
              </div>
              <div style={{ display: 'flex', gap: 8 }}>
                <button
                  type="button"
                  className="logout-btn"
                  disabled={busyAction !== null}
                  onClick={() => void handleCancel()}
                >
                  {busyAction === `cancel-${cancelTargetId}` ? 'Cancelling...' : 'Confirm Cancel'}
                </button>
                <button
                  type="button"
                  className="logout-btn"
                  disabled={busyAction !== null}
                  onClick={() => setCancelTargetId(null)}
                >
                  Close
                </button>
              </div>
            </div>
          )}

          <table className="table">
            <thead>
              <tr>
                <th>Instance</th>
                <th>Status</th>
                <th>Version</th>
                <th>Actions</th>
              </tr>
            </thead>
            <tbody>
              {activeOrTerminal.map((inst) => (
                <tr key={inst.id}>
                  <td>{inst.id.slice(0, 8)}</td>
                  <td><span className="status-chip">{inst.status}</span></td>
                  <td>{inst.workflowVersionId ? inst.workflowVersionId.slice(0, 8) : '—'}</td>
                  <td>
                    {(inst.status === 'IN_PROGRESS' || inst.status === 'SENT_BACK') && (
                      <button type="button" className="logout-btn" onClick={() => setCancelTargetId(inst.id)}>
                        Cancel
                      </button>
                    )}
                  </td>
                </tr>
              ))}
              {activeOrTerminal.length === 0 && (
                <tr><td colSpan={4} className="muted-copy">No submitted requests yet.</td></tr>
              )}
            </tbody>
          </table>
        </div>
      )}

      {section === 'notifications' && (
        <div className="card">
          <div className="card-title">Notifications</div>
          <table className="table">
            <thead>
              <tr>
                <th>Title</th>
                <th>Message</th>
                <th>Time</th>
              </tr>
            </thead>
            <tbody>
              {notifications.map((n) => (
                <tr key={n.id}>
                  <td>{n.title}</td>
                  <td>{n.body}</td>
                  <td>{new Date(n.createdAt).toLocaleString()}</td>
                </tr>
              ))}
              {notifications.length === 0 && (
                <tr><td colSpan={3} className="muted-copy">No notifications yet.</td></tr>
              )}
            </tbody>
          </table>
        </div>
      )}

      {section === 'tasks' && (
        <div className="card">
          <div className="card-title">
            <span>My Tasks ({myTasks.length})</span>
            <button type="button" className="btn-secondary" onClick={() => void loadTasks()}>Refresh</button>
          </div>
          {tasksError && <div className="login-error" style={{ marginBottom: 12 }}>{tasksError}</div>}
          <table className="table">
            <thead>
              <tr>
                <th>Task</th>
                <th>Instance</th>
                <th>Target Role</th>
                <th>Status</th>
                <th>Action</th>
              </tr>
            </thead>
            <tbody>
              {myTasks.map((t) => (
                <tr key={t.id}>
                  <td><code>{t.id.slice(0, 8)}</code></td>
                  <td><code>{t.instanceId.slice(0, 8)}</code></td>
                  <td>{t.targetRoleCode ?? 'ANY'}</td>
                  <td><span className="status-chip">{t.status}</span></td>
                  <td>
                    {t.status === 'QUEUED' && (
                      <button
                        type="button"
                        className="btn-secondary"
                        disabled={busyAction !== null}
                        onClick={async () => {
                          if (!session?.accessToken) return;
                          setBusyAction(`claim-${t.id}`);
                          setError(null);
                          try {
                            await claimQueuedTask(session.accessToken, t.id);
                            setNotice(`Claimed task ${t.id.slice(0, 8)}.`);
                            await loadTasks();
                          } catch (err) {
                            setError(err instanceof Error ? err.message : 'Failed to claim task');
                          } finally {
                            setBusyAction(null);
                          }
                        }}
                      >
                        {busyAction === `claim-${t.id}` ? 'Claiming...' : 'Claim'}
                      </button>
                    )}
                  </td>
                </tr>
              ))}
              {myTasks.length === 0 && !tasksError && (
                <tr><td colSpan={5} className="muted-copy">No workflow tasks currently queued for you.</td></tr>
              )}
            </tbody>
          </table>
        </div>
      )}

      {section === 'profile' && (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
          <div className="card">
            <div className="card-title">
              <span>My Profile</span>
              <button type="button" className="btn-secondary" onClick={() => void loadProfile()}>Refresh</button>
            </div>
            <div className="form-grid">
              <div><div className="kpi-label">Display Name</div><strong>{profileEmployee?.displayName ?? '—'}</strong></div>
              <div><div className="kpi-label">Email</div><strong>{profileMe?.email ?? session?.email ?? '—'}</strong></div>
              <div><div className="kpi-label">Status</div><strong>{profileEmployee?.status ?? 'ACTIVE'}</strong></div>
              <div>
                <div className="kpi-label">Current Designation</div>
                <strong>
                  {profileEmployee?.designationId
                    ? (() => {
                        const d = profileDesignations.find((x) => x.id === profileEmployee.designationId);
                        return d ? `${d.name} (${d.code})` : profileEmployee.designationId;
                      })()
                    : 'Unassigned'}
                </strong>
              </div>
              <div style={{ gridColumn: '1 / -1' }}>
                <div className="kpi-label">Assigned Roles</div>
                <div style={{ display: 'flex', flexWrap: 'wrap', gap: 6, marginTop: 4 }}>
                  {(profileMe?.roles ?? session?.roles ?? []).map((r) => (
                    <span key={r} className="status-chip">{r}</span>
                  ))}
                </div>
              </div>
            </div>
          </div>

          <div className="card">
            <div className="card-title"><span>My Designation History</span></div>
            {profileHistory.length === 0 ? (
              <p className="muted-copy">No designation history recorded.</p>
            ) : (
              <table className="table">
                <thead>
                  <tr>
                    <th>Designation</th>
                    <th>Valid From</th>
                    <th>Valid To</th>
                    <th>Reason</th>
                  </tr>
                </thead>
                <tbody>
                  {profileHistory.map((h) => {
                    const d = h.designationId ? profileDesignations.find((x) => x.id === h.designationId) : undefined;
                    return (
                      <tr key={h.id}>
                        <td>{h.designationId ? (d ? `${d.name} (${d.code})` : h.designationId) : 'Cleared (None)'}</td>
                        <td>{new Date(h.validFrom).toLocaleString()}</td>
                        <td>{h.validTo ? new Date(h.validTo).toLocaleString() : 'Current'}</td>
                        <td>{h.reason ?? '—'}</td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            )}
          </div>
        </div>
      )}
    </DashboardLayout>
  );
}
