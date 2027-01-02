import React, { useCallback, useEffect, useState } from 'react';
import {
  approveCoreConfiguration,
  approveSupportAccess,
  approveWorkflowTask,
  archiveDepartment,
  archiveTeam,
  archiveWorkflowDefinition,
  AuditEventItem,
  claimQueuedTask,
  CoreConfigurationItem,
  createDepartment,
  createTeam,
  createWorkflowDefinition,
  deactivateEmployee,
  DepartmentItem,
  DesignationItem,
  EmployeeItem,
  fetchAllWorkflows,
  fetchCoreConfiguration,
  fetchDepartmentInvitations,
  fetchDepartmentPerformanceSeries,
  fetchDepartments,
  fetchDesignations,
  fetchEmployees,
  fetchOrgAdminSummary,
  fetchOrganizationSettings,
  fetchQueuedTasks,
  fetchTeams,
  fetchTenantAuditEvents,
  fetchTenantSupportAccess,
  fetchWorkflowInstances,
  InvitationItem,
  inviteEmployee,
  OrgAdminSummary,
  PerformanceSeriesResponse,
  reactivateEmployee,
  rejectCoreConfiguration,
  rejectWorkflowTask,
  renameDepartment,
  resendDepartmentInvitation,
  revokeSupportAccess,
  submitCoreConfiguration,
  SupportAccessSessionItem,
  TeamItem,
  updateCoreConfiguration,
  updateOrganizationSettings,
  WorkflowDefinitionItem,
  WorkflowInstanceItem,
  WorkflowTaskItem,
} from '../api/client';
import { DashboardLayout, NavItem } from '../components/DashboardLayout';
import { DepartmentPortalPanel } from '../components/DepartmentPortalPanel';
import { DesignationManagementPanel } from '../components/DesignationManagementPanel';
import { EmployeeDesignationPanel } from '../components/EmployeeDesignationPanel';
import { EmployeePortalModal } from '../components/EmployeePortalModal';
import { RbacManagementPanel } from '../components/RbacManagementPanel';
import { StructureCatalogPanel } from '../components/StructureCatalogPanel';
import { EmployeeTransferModal } from '../components/EmployeeTransferModal';
import { AiConfiguratorPanel } from '../components/AiConfiguratorPanel';
import { WorkflowDesignerPanel } from '../components/WorkflowDesignerPanel';
import { DynamicDashboardPanel } from '../components/DynamicDashboardPanel';
import { ManufacturingPanel } from '../components/ManufacturingPanel';
import { ReportingPanel } from '../components/ReportingPanel';
import { InventoryProcurementPanel } from '../components/InventoryProcurementPanel';
import { KpiCard } from '../components/ui/KpiCard';
import { StatusBadge, toneFromStatus } from '../components/ui/StatusBadge';
import { useAuth } from '../context/AuthContext';

const ORG_ADMIN_NAV: NavItem[] = [
  { id: 'overview', label: 'Overview', group: 'WORKSPACE' },
  { id: 'structure', label: 'Organization', group: 'WORKSPACE' },
  { id: 'workspace', label: 'My Workspace', group: 'WORKSPACE' },
  { id: 'workflows', label: 'Workflows', group: 'WORKSPACE' },
  { id: 'manufacturing', label: 'Manufacturing', group: 'OPERATIONS' },
  { id: 'inventory', label: 'Inventory', group: 'OPERATIONS' },
  { id: 'ai-configurator', label: 'AI Assistant', group: 'OPERATIONS' },
  { id: 'reports', label: 'Reports & Exports', group: 'OPERATIONS' },
  { id: 'dynamic-dashboards', label: 'Dynamic Dashboards', group: 'OPERATIONS' },
  { id: 'rbac', label: 'Roles & Settings', group: 'ADMINISTRATION' },
  { id: 'departments', label: 'Departments', group: 'ADMINISTRATION' },
  { id: 'designations', label: 'Designations', group: 'ADMINISTRATION' },
  { id: 'employees', label: 'Employees', group: 'ADMINISTRATION' },
  { id: 'approvals', label: 'Approvals', group: 'ADMINISTRATION' },
  { id: 'analytics', label: 'Analytics', group: 'ADMINISTRATION' },
  { id: 'settings', label: 'Org Settings', group: 'ADMINISTRATION' },
];

function formatDate(value?: string | null): string {
  if (!value) return '—';
  const d = new Date(value);
  return Number.isNaN(d.getTime()) ? '—' : d.toLocaleString();
}

export function OrgAdminDashboard() {
  const { session } = useAuth();
  const [activeSection, setActiveSection] = useState('overview');
  const [searchQuery, setSearchQuery] = useState('');
  const [summary, setSummary] = useState<OrgAdminSummary | null>(null);
  const [departments, setDepartments] = useState<DepartmentItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  // Departments & Teams tab
  const [newDeptName, setNewDeptName] = useState('');
  const [selectedDeptId, setSelectedDeptId] = useState('');
  const [portalDeptId, setPortalDeptId] = useState<string | null>(null);
  const [portalEmployeeId, setPortalEmployeeId] = useState<string | null>(null);
  const [teams, setTeams] = useState<TeamItem[]>([]);
  const [newTeamName, setNewTeamName] = useState('');

  // Designations & Employees & Invitations tab
  const [designations, setDesignations] = useState<DesignationItem[]>([]);
  const [employees, setEmployees] = useState<EmployeeItem[]>([]);
  const [invitations, setInvitations] = useState<InvitationItem[]>([]);
  const [inviteDeptId, setInviteDeptId] = useState('');
  const [inviteTeams, setInviteTeams] = useState<TeamItem[]>([]);
  const [inviteTeamId, setInviteTeamId] = useState('');
  const [inviteEmail, setInviteEmail] = useState('');
  const [inviteDisplayName, setInviteDisplayName] = useState('');
  const [inviteRoleCode, setInviteRoleCode] = useState('ROLE_TENANT_EMPLOYEE');
  const [inviteDesignationId, setInviteDesignationId] = useState('');
  const [sendingInvite, setSendingInvite] = useState(false);
  const [selectedEmployee, setSelectedEmployee] = useState<EmployeeItem | null>(null);
  const [transferringEmployee, setTransferringEmployee] = useState<EmployeeItem | null>(null);
  const [designingWorkflow, setDesigningWorkflow] = useState<WorkflowDefinitionItem | null>(null);
  const [reactivatingEmployee, setReactivatingEmployee] = useState<EmployeeItem | null>(null);
  const [reactivateVerifiedIdentity, setReactivateVerifiedIdentity] = useState('');
  const [reactivateDeptId, setReactivateDeptId] = useState('');
  const [reactivateTeamId, setReactivateTeamId] = useState('');
  const [reactivateTeams, setReactivateTeams] = useState<TeamItem[]>([]);
  const [reactivateRoleCode, setReactivateRoleCode] = useState('ROLE_TENANT_EMPLOYEE');
  const [reactivateDesigId, setReactivateDesigId] = useState('');
  const [clearReactivateDesig, setClearReactivateDesig] = useState(false);
  const [reactivateReason, setReactivateReason] = useState('');
  const [reactivatingBusy, setReactivatingBusy] = useState(false);

  // Workflows tab
  const [workflows, setWorkflows] = useState<WorkflowDefinitionItem[]>([]);
  const [newWorkflowName, setNewWorkflowName] = useState('');
  const [newWorkflowDesc, setNewWorkflowDesc] = useState('');
  const [newWorkflowDeptId, setNewWorkflowDeptId] = useState('');

  // Approvals tab
  const [queuedTasks, setQueuedTasks] = useState<WorkflowTaskItem[]>([]);
  const [instances, setInstances] = useState<WorkflowInstanceItem[]>([]);

  // Analytics tab
  const [auditEvents, setAuditEvents] = useState<AuditEventItem[]>([]);
  const [perfSeries, setPerfSeries] = useState<PerformanceSeriesResponse | null>(null);
  const [recentOpsError, setRecentOpsError] = useState<string | null>(null);

  // Settings tab
  const [expiryHours, setExpiryHours] = useState(72);
  const [designationEnabled, setDesignationEnabled] = useState(false);
  const [coreConfig, setCoreConfig] = useState<CoreConfigurationItem | null>(null);
  const [rejectReason, setRejectReason] = useState('');
  const [supportSessions, setSupportSessions] = useState<SupportAccessSessionItem[]>([]);
  const [savingSettings, setSavingSettings] = useState(false);
  const [savingCoreConfig, setSavingCoreConfig] = useState(false);

  const loadCore = useCallback(async () => {
    if (!session?.accessToken) return;
    setLoading(true);
    setError(null);
    try {
      const [sumRes, deptRes, coreRes, perfRes, auditRes] = await Promise.all([
        fetchOrgAdminSummary(session.accessToken),
        fetchDepartments(session.accessToken).catch(() => [] as DepartmentItem[]),
        fetchCoreConfiguration(session.accessToken).catch(() => null),
        fetchDepartmentPerformanceSeries(session.accessToken).catch(() => null),
        fetchTenantAuditEvents(session.accessToken)
          .then((list) => {
            setRecentOpsError(null);
            return Array.isArray(list) ? list : [];
          })
          .catch((e) => {
            setRecentOpsError(e instanceof Error ? e.message : 'Unable to load recent operations');
            return [] as AuditEventItem[];
          }),
      ]);
      const deptList = Array.isArray(deptRes) ? deptRes : [];
      setSummary(sumRes);
      setDepartments(deptList);
      setPerfSeries(perfRes);
      setAuditEvents(auditRes);
      if (coreRes) {
        setCoreConfig(coreRes);
        setDesignationEnabled(coreRes.designationEnabled);
      }
      if (deptList.length > 0) {
        setSelectedDeptId((prev) => prev || deptList[0].id);
        setInviteDeptId((prev) => prev || deptList[0].id);
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to load organization dashboard');
    } finally {
      setLoading(false);
    }
  }, [session?.accessToken]);

  const loadTeamsForDept = useCallback(
    async (deptId: string) => {
      if (!session?.accessToken || !deptId) {
        setTeams([]);
        return;
      }
      const res = await fetchTeams(session.accessToken, deptId).catch(() => [] as TeamItem[]);
      setTeams(Array.isArray(res) ? res : []);
    },
    [session?.accessToken]
  );

  const loadDesignationsCatalog = useCallback(async () => {
    if (!session?.accessToken) return;
    const res = await fetchDesignations(session.accessToken, { includeArchived: true, page: 0, size: 200 }).catch(
      () => null
    );
    setDesignations(res && Array.isArray(res.content) ? res.content : []);
  }, [session?.accessToken]);

  const loadEmployeesAndInvites = useCallback(async () => {
    if (!session?.accessToken) return;
    const [empRes, desigRes] = await Promise.all([
      fetchEmployees(session.accessToken).catch(() => [] as EmployeeItem[]),
      fetchDesignations(session.accessToken, { includeArchived: true, page: 0, size: 200 }).catch(() => null),
    ]);
    const empList = Array.isArray(empRes) ? empRes : [];
    setEmployees(empList);
    setSelectedEmployee((prev) => (prev ? empList.find((e) => e.id === prev.id) ?? null : null));
    if (desigRes && Array.isArray(desigRes.content)) {
      setDesignations(desigRes.content);
    }
    if (inviteDeptId) {
      const [tRes, invRes] = await Promise.all([
        fetchTeams(session.accessToken, inviteDeptId).catch(() => [] as TeamItem[]),
        fetchDepartmentInvitations(session.accessToken, inviteDeptId).catch(() => [] as InvitationItem[]),
      ]);
      const tList = Array.isArray(tRes) ? tRes : [];
      setInviteTeams(tList);
      setInviteTeamId((prev) => (tList.some((t) => t.id === prev) ? prev : tList[0]?.id ?? ''));
      setInvitations(Array.isArray(invRes) ? invRes : []);
    }
  }, [session?.accessToken, inviteDeptId]);

  const loadWorkflows = useCallback(async () => {
    if (!session?.accessToken) return;
    const res = await fetchAllWorkflows(session.accessToken).catch(() => [] as WorkflowDefinitionItem[]);
    setWorkflows(Array.isArray(res) ? res : []);
  }, [session?.accessToken]);

  const loadApprovals = useCallback(async () => {
    if (!session?.accessToken) return;
    const [qRes, instRes] = await Promise.all([
      fetchQueuedTasks(session.accessToken).catch(() => [] as WorkflowTaskItem[]),
      fetchWorkflowInstances(session.accessToken).catch(() => [] as WorkflowInstanceItem[]),
    ]);
    setQueuedTasks(Array.isArray(qRes) ? qRes : []);
    setInstances(Array.isArray(instRes) ? instRes : []);
  }, [session?.accessToken]);

  const loadAnalytics = useCallback(async () => {
    if (!session?.accessToken) return;
    const [aRes, instRes] = await Promise.all([
      fetchTenantAuditEvents(session.accessToken).catch(() => [] as AuditEventItem[]),
      fetchWorkflowInstances(session.accessToken).catch(() => [] as WorkflowInstanceItem[]),
    ]);
    setAuditEvents(Array.isArray(aRes) ? aRes : []);
    setInstances(Array.isArray(instRes) ? instRes : []);
  }, [session?.accessToken]);

  const loadSettings = useCallback(async () => {
    if (!session?.accessToken) return;
    const [setRes, coreRes, supRes] = await Promise.all([
      fetchOrganizationSettings(session.accessToken).catch(() => null),
      fetchCoreConfiguration(session.accessToken).catch(() => null),
      fetchTenantSupportAccess(session.accessToken).catch(() => [] as SupportAccessSessionItem[]),
    ]);
    if (setRes) {
      setExpiryHours(setRes.invitationExpiryHours);
      setDesignationEnabled(setRes.designationEnabled);
    }
    if (coreRes) setCoreConfig(coreRes);
    setSupportSessions(Array.isArray(supRes) ? supRes : []);
  }, [session?.accessToken]);

  useEffect(() => {
    loadCore();
  }, [loadCore]);

  useEffect(() => {
    if (activeSection === 'departments') {
      loadCore();
      if (selectedDeptId) void loadTeamsForDept(selectedDeptId);
    } else if (activeSection === 'employees' || activeSection === 'rbac') {
      void loadEmployeesAndInvites();
    } else if (activeSection === 'workflows') {
      void loadWorkflows();
    } else if (activeSection === 'approvals') {
      void loadApprovals();
    } else if (activeSection === 'analytics') {
      void loadAnalytics();
    } else if (activeSection === 'settings') {
      void loadSettings();
    }
  }, [
    activeSection,
    selectedDeptId,
    loadCore,
    loadTeamsForDept,
    loadEmployeesAndInvites,
    loadWorkflows,
    loadApprovals,
    loadAnalytics,
    loadSettings,
  ]);

  const handleCreateDept = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!session?.accessToken || !newDeptName.trim()) return;
    setError(null);
    setNotice(null);
    try {
      const created = await createDepartment(session.accessToken, newDeptName.trim());
      setNewDeptName('');
      setSelectedDeptId(created.id);
      setNotice(`Department "${created.name}" created.`);
      await loadCore();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to create department');
    }
  };

  const handleRenameDept = async (dept: DepartmentItem) => {
    if (!session?.accessToken) return;
    const name = window.prompt('New department name:', dept.name);
    if (!name || !name.trim()) return;
    setError(null);
    try {
      await renameDepartment(session.accessToken, dept.id, name.trim());
      setNotice(`Department renamed to "${name.trim()}".`);
      await loadCore();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to rename department');
    }
  };

  const handleArchiveDept = async (dept: DepartmentItem) => {
    if (!session?.accessToken) return;
    setError(null);
    try {
      await archiveDepartment(session.accessToken, dept.id, 'Archived by Org Admin');
      setNotice(`Department "${dept.name}" archived.`);
      await loadCore();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to archive department');
    }
  };

  const handleCreateTeam = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!session?.accessToken || !selectedDeptId || !newTeamName.trim()) return;
    setError(null);
    try {
      const created = await createTeam(session.accessToken, selectedDeptId, newTeamName.trim());
      setNewTeamName('');
      setNotice(`Team "${created.name}" created.`);
      await loadTeamsForDept(selectedDeptId);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to create team');
    }
  };

  const handleArchiveTeam = async (team: TeamItem) => {
    if (!session?.accessToken) return;
    setError(null);
    try {
      await archiveTeam(session.accessToken, team.departmentId, team.id);
      setNotice(`Team "${team.name}" archived.`);
      await loadTeamsForDept(team.departmentId);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to archive team');
    }
  };

  const handleInviteEmployee = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!session?.accessToken || !inviteDeptId || !inviteTeamId || sendingInvite) return;
    setSendingInvite(true);
    setError(null);
    setNotice(null);
    try {
      const res = await inviteEmployee(session.accessToken, inviteDeptId, {
        email: inviteEmail.trim(),
        displayName: inviteDisplayName.trim(),
        teamId: inviteTeamId,
        roleCode: inviteRoleCode,
        designationId: designationEnabled && inviteDesignationId ? inviteDesignationId : undefined,
      });
      setInviteEmail('');
      setInviteDisplayName('');
      setInviteDesignationId('');
      setNotice(
        res.emailDispatched
          ? `Invitation email sent (expires ${formatDate(res.expiresAt)}).`
          : `Invitation created (expires ${formatDate(res.expiresAt)}), but SMTP email dispatch failed.`
      );
      await loadEmployeesAndInvites();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to send invitation');
    } finally {
      setSendingInvite(false);
    }
  };

  const handleCreateWorkflow = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!session?.accessToken || !newWorkflowName.trim()) return;
    setError(null);
    try {
      const created = await createWorkflowDefinition(session.accessToken, {
        name: newWorkflowName.trim(),
        description: newWorkflowDesc.trim() || undefined,
        departmentId: newWorkflowDeptId || undefined,
      });
      setNewWorkflowName('');
      setNewWorkflowDesc('');
      setNotice(`Draft workflow "${created.name}" created.`);
      await loadWorkflows();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to create workflow');
    }
  };

  const handleClaimAndApprove = async (task: WorkflowTaskItem) => {
    if (!session?.accessToken) return;
    setError(null);
    try {
      await claimQueuedTask(session.accessToken, task.id);
      await approveWorkflowTask(session.accessToken, task.instanceId, task.id, 'Approved by Org Admin');
      setNotice(`Task ${task.id.slice(0, 8)} claimed & approved.`);
      await Promise.all([loadApprovals(), loadCore()]);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to process task');
    }
  };

  const handleRejectTask = async (task: WorkflowTaskItem) => {
    if (!session?.accessToken) return;
    const reason = window.prompt('Rejection explanation:', 'Rejected by Org Admin');
    if (reason === null) return;
    setError(null);
    try {
      await claimQueuedTask(session.accessToken, task.id);
      await rejectWorkflowTask(session.accessToken, task.instanceId, task.id, 'ADMIN_REJECTED', reason);
      setNotice(`Task ${task.id.slice(0, 8)} rejected.`);
      await Promise.all([loadApprovals(), loadCore()]);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to reject task');
    }
  };

  const handleSaveSettings = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!session?.accessToken || savingSettings) return;
    setSavingSettings(true);
    setError(null);
    setNotice(null);
    try {
      const updated = await updateOrganizationSettings(session.accessToken, {
        invitationExpiryHours: expiryHours,
        designationEnabled,
      });
      setExpiryHours(updated.invitationExpiryHours);
      setDesignationEnabled(updated.designationEnabled);
      await Promise.all([loadSettings(), loadCore()]);
      setNotice(
        `Settings saved (Invitation expiry: ${updated.invitationExpiryHours}h, Designations: ${updated.designationEnabled ? 'Enabled' : 'Disabled'}).`
      );
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to update settings');
    } finally {
      setSavingSettings(false);
    }
  };

  const resolveDesignationLabel = (desigId?: string | null): string => {
    if (!desigId) return '—';
    const d = designations.find((item) => item.id === desigId);
    if (!d) return desigId;
    return `${d.name} (${d.code})${d.status === 'ARCHIVED' ? ' [ARCHIVED]' : ''}`;
  };

  const activeDesignations = designations.filter((d) => d.status === 'ACTIVE');

  return (
    <DashboardLayout
      roleLabel="Org Admin"
      navItems={ORG_ADMIN_NAV}
      activeSection={activeSection}
      searchQuery={searchQuery}
      onSearchChange={setSearchQuery}
      onSelectSection={(id) => {
        setError(null);
        setNotice(null);
        setActiveSection(id);
      }}
    >
      {error && <div className="login-error">{error}</div>}
      {notice && <div className="login-notice">{notice}</div>}

      {activeSection === 'overview' && (
        <>
          <div className="fn-head">
            <div>
              <h1>Organization Overview</h1>
              <p>Monitor your organization, workflows and operations in one place.</p>
            </div>
            <div className="fn-actions">
              <button type="button" className="fn-btn" onClick={() => setActiveSection('reports')}>
                Export report
              </button>
              <button type="button" className="fn-btn fn-btn-primary" onClick={() => setActiveSection('structure')}>
                Manage organization
              </button>
            </div>
          </div>

          <div className="fn-grid fn-kpis">
            <KpiCard
              label="Total employees"
              value={loading ? '—' : summary?.totalEmployees ?? 0}
              delta="Active in organization"
            />
            <KpiCard
              label="Active workflows"
              value={loading ? '—' : summary?.workflowsExecuted ?? 0}
              delta="Submitted instances"
            />
            <KpiCard
              label="Pending approvals"
              value={loading ? '—' : summary?.pendingApprovals ?? 0}
              badge={{ label: 'Needs attention', tone: 'amber' }}
            />
            <KpiCard
              label="Active departments"
              value={loading ? '—' : summary?.departments ?? 0}
              delta="Configured units"
            />
          </div>

          <div className="fn-grid fn-two">
            <div className="fn-panel">
              <div className="fn-panel-head">
                <h2>Department Performance</h2>
                <span className="fn-label">
                  {perfSeries ? `Last 7 days (${perfSeries.timezone})` : 'Last 7 days'}
                </span>
              </div>
              {loading ? (
                <div className="fn-empty">Loading 7-day metrics...</div>
              ) : !perfSeries || perfSeries.days.length === 0 ? (
                <div className="fn-empty">No task metrics in the last 7 days.</div>
              ) : (
                <div className="fn-chart" title={perfSeries.metricDefinition}>
                  {perfSeries.days.map((pt) => (
                    <div
                      key={pt.date}
                      className="fn-bar-group"
                      title={`${pt.date}: ${pt.completedCount} completed / ${pt.createdCount} created (${pt.completionRate}%)`}
                    >
                      <div className="fn-bar" style={{ height: `${Math.max(6, pt.completionRate)}%` }} />
                      <span>{pt.dayLabel}</span>
                    </div>
                  ))}
                </div>
              )}
            </div>

            <div className="fn-panel">
              <div className="fn-panel-head">
                <h2>Pending Approvals</h2>
                <span className="fn-label">{summary?.pendingApprovals ?? 0} pending</span>
              </div>
              {queuedTasks.length === 0 ? (
                <div className="fn-empty">No queued approvals right now.</div>
              ) : (
                <div className="fn-list">
                  {queuedTasks.slice(0, 4).map((t) => (
                    <div key={t.id} className="fn-list-item">
                      <div>
                        <h3>{t.targetRoleCode ?? 'Approval Task'}</h3>
                        <p>Instance {t.instanceId.slice(0, 8)}</p>
                      </div>
                      <StatusBadge label={t.status} tone={toneFromStatus(t.status)} />
                    </div>
                  ))}
                </div>
              )}
            </div>
          </div>

          <div className="fn-panel" style={{ marginTop: 16 }}>
            <div className="fn-panel-head">
              <h2>Recent Operations (Tenant Audit)</h2>
              <span className="fn-label">{auditEvents.length} recorded</span>
            </div>
            {loading ? (
              <div className="fn-empty">Loading recent operations...</div>
            ) : recentOpsError ? (
              <div className="fn-notice">{recentOpsError}</div>
            ) : auditEvents.length === 0 ? (
              <div className="fn-empty">No tenant operations audited yet.</div>
            ) : (
              <div className="fn-table-wrap">
                <table className="fn-table">
                  <thead>
                    <tr>
                      <th>Operation</th>
                      <th>Entity</th>
                      <th>Actor Role</th>
                      <th>Channel</th>
                      <th>Timestamp</th>
                    </tr>
                  </thead>
                  <tbody>
                    {auditEvents
                      .filter(
                        (ev) =>
                          !searchQuery.trim() ||
                          ev.action.toLowerCase().includes(searchQuery.trim().toLowerCase()) ||
                          ev.entityType.toLowerCase().includes(searchQuery.trim().toLowerCase())
                      )
                      .slice(0, 8)
                      .map((ev) => (
                        <tr key={ev.id}>
                          <td><StatusBadge label={ev.action} tone={toneFromStatus(ev.action)} /></td>
                          <td><strong>{ev.entityType}</strong></td>
                          <td>{ev.actorRole}</td>
                          <td>{ev.source}</td>
                          <td>{formatDate(ev.occurredAt)}</td>
                        </tr>
                      ))}
                  </tbody>
                </table>
              </div>
            )}
          </div>

          <div className="fn-panel" style={{ marginTop: 16 }}>
            <div className="fn-panel-head">
              <h2>Organization Departments</h2>
              <StatusBadge label={`${departments.length} total`} tone="blue" />
            </div>
            {departments.length === 0 ? (
              <div className="fn-empty">No departments created in this tenant yet.</div>
            ) : (
              <div className="fn-table-wrap">
                <table className="fn-table">
                  <thead>
                    <tr>
                      <th>Department</th>
                      <th>Status</th>
                      <th>Action</th>
                    </tr>
                  </thead>
                  <tbody>
                    {departments
                      .filter((d) => !searchQuery.trim() || d.name.toLowerCase().includes(searchQuery.trim().toLowerCase()))
                      .map((dept) => (
                        <tr key={dept.id}>
                          <td><strong>{dept.name}</strong></td>
                          <td><StatusBadge label={dept.status} tone={toneFromStatus(dept.status)} /></td>
                          <td>
                            <button
                              type="button"
                              className="fn-btn fn-btn-small"
                              onClick={() => {
                                setPortalDeptId(dept.id);
                                setActiveSection('departments');
                              }}
                            >
                              View workspace
                            </button>
                          </td>
                        </tr>
                      ))}
                  </tbody>
                </table>
              </div>
            )}
          </div>
        </>
      )}

      {activeSection === 'workspace' && (
        <div>
          <div className="fn-head">
            <div>
              <h1>Good morning, {session?.email?.split('@')[0] ?? 'Admin'}</h1>
              <p>Personal workspace · Here is what needs your attention today.</p>
            </div>
            <button type="button" className="fn-btn fn-btn-primary" onClick={() => setActiveSection('workflows')}>
              + Open workflows
            </button>
          </div>
          <div className="fn-grid fn-kpis">
            <KpiCard label="Open queued tasks" value={queuedTasks.length} />
            <KpiCard label="Pending approvals" value={summary?.pendingApprovals ?? 0} />
            <KpiCard label="Active instances" value={instances.length} />
            <KpiCard label="Paused instances" value={summary?.pausedInstances ?? 0} />
          </div>
          <div className="fn-grid fn-two">
            <div className="fn-panel">
              <div className="fn-panel-head">
                <h2>My Queued Tasks</h2>
                <button type="button" className="fn-btn fn-btn-small" onClick={() => setActiveSection('approvals')}>
                  View all
                </button>
              </div>
              {queuedTasks.length === 0 ? (
                <div className="fn-empty">No queued tasks in your scope.</div>
              ) : (
                <div className="fn-list">
                  {queuedTasks.slice(0, 5).map((t) => (
                    <div key={t.id} className="fn-list-item">
                      <div>
                        <h3>Task {t.id.slice(0, 8)}</h3>
                        <p>{t.targetRoleCode ?? 'Any role'}</p>
                      </div>
                      <StatusBadge label={t.status} tone={toneFromStatus(t.status)} />
                    </div>
                  ))}
                </div>
              )}
            </div>
            <div className="fn-panel">
              <div className="fn-panel-head"><h2>Quick Actions</h2></div>
              <div className="fn-grid" style={{ gap: 8 }}>
                <button type="button" className="fn-btn" onClick={() => setActiveSection('manufacturing')}>Create work order</button>
                <button type="button" className="fn-btn" onClick={() => setActiveSection('inventory')}>Check inventory</button>
                <button type="button" className="fn-btn" onClick={() => setActiveSection('workflows')}>Open workflows</button>
                <button type="button" className="fn-btn" onClick={() => setActiveSection('ai-configurator')}>Ask AI Assistant</button>
              </div>
            </div>
          </div>
        </div>
      )}

      {activeSection === 'inventory' && session?.accessToken && (
        <InventoryProcurementPanel
          token={session.accessToken}
          searchQuery={searchQuery}
          onNotice={(msg) => setNotice(msg)}
          onError={(msg) => setError(msg)}
        />
      )}

      {activeSection === 'structure' && session?.accessToken && (
        <StructureCatalogPanel
          token={session.accessToken}
          departments={departments}
          onNotice={(msg) => setNotice(msg)}
          onError={(msg) => setError(msg)}
        />
      )}

      {activeSection === 'ai-configurator' && session?.accessToken && (
        <AiConfiguratorPanel
          token={session.accessToken}
          onNotice={(msg) => setNotice(msg)}
          onError={(msg) => setError(msg)}
        />
      )}

      {activeSection === 'dynamic-dashboards' && session?.accessToken && (
        <DynamicDashboardPanel
          token={session.accessToken}
          onNotice={(msg) => setNotice(msg)}
          onError={(msg) => setError(msg)}
        />
      )}

      {activeSection === 'manufacturing' && session?.accessToken && (
        <ManufacturingPanel
          token={session.accessToken}
          onNotice={(msg) => setNotice(msg)}
          onError={(msg) => setError(msg)}
        />
      )}

      {activeSection === 'reports' && session?.accessToken && (
        <ReportingPanel
          token={session.accessToken}
          onNotice={(msg) => setNotice(msg)}
          onError={(msg) => setError(msg)}
        />
      )}

      {activeSection === 'departments' && portalDeptId && session?.accessToken && (
        <DepartmentPortalPanel
          token={session.accessToken}
          departmentId={portalDeptId}
          allDepartments={departments}
          onBack={() => setPortalDeptId(null)}
          onSelectEmployee={(empId) => setPortalEmployeeId(empId)}
          onOpenWorkflowsTab={() => {
            setPortalDeptId(null);
            setActiveSection('workflows');
          }}
          onNotice={(msg) => setNotice(msg)}
          onError={(msg) => setError(msg)}
        />
      )}

      {activeSection === 'departments' && !portalDeptId && (
        <div className="panel-grid">
          <div className="card">
            <div className="card-title">
              <span>Departments</span>
              <span className="status-chip">{departments.length} total</span>
            </div>
            <form onSubmit={handleCreateDept} className="toolbar" style={{ marginBottom: 14 }}>
              <input
                id="org-new-dept-name"
                name="newDeptName"
                aria-label="New department name"
                className="search-input"
                placeholder="New department name..."
                value={newDeptName}
                onChange={(e) => setNewDeptName(e.target.value)}
                required
              />
              <button type="submit" className="btn-primary">
                + Add Department
              </button>
            </form>
            {departments.length === 0 ? (
              <p className="muted-copy">No departments yet. Create your first department above.</p>
            ) : (
              <table className="table">
                <thead>
                  <tr>
                    <th>Name</th>
                    <th>Status</th>
                    <th>Actions</th>
                  </tr>
                </thead>
                <tbody>
                  {departments.map((dept) => (
                    <tr key={dept.id}>
                      <td>
                        <button
                          type="button"
                          className="link-btn"
                          style={{ fontWeight: 700, padding: 0, textAlign: 'left' }}
                          onClick={() => setPortalDeptId(dept.id)}
                        >
                          {dept.name}
                        </button>
                      </td>
                      <td>
                        <span className={`status-chip ${dept.status === 'ACTIVE' ? '' : 'warn'}`}>
                          {dept.status}
                        </span>
                      </td>
                      <td>
                        <div className="action-row">
                          <button type="button" className="btn-primary" onClick={() => setPortalDeptId(dept.id)}>
                            Open Portal
                          </button>
                          <button type="button" className="btn-secondary" onClick={() => setSelectedDeptId(dept.id)}>
                            Teams
                          </button>
                          <button type="button" className="btn-secondary" onClick={() => handleRenameDept(dept)}>
                            Rename
                          </button>
                          {dept.status === 'ACTIVE' && (
                            <button type="button" className="btn-danger" onClick={() => handleArchiveDept(dept)}>
                              Archive
                            </button>
                          )}
                        </div>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </div>

          <div className="card">
            <div className="card-title">
              <span>Teams</span>
              <span className="status-chip">{teams.length} active</span>
            </div>
            {!selectedDeptId ? (
              <p className="muted-copy">Select or create a department to manage its teams.</p>
            ) : (
              <>
                <form onSubmit={handleCreateTeam} className="toolbar" style={{ marginBottom: 12 }}>
                  <input
                    id="org-new-team-name"
                    name="newTeamName"
                    aria-label="New team name"
                    className="search-input"
                    style={{ width: '100%' }}
                    placeholder="New team name..."
                    value={newTeamName}
                    onChange={(e) => setNewTeamName(e.target.value)}
                    required
                  />
                  <button type="submit" className="btn-primary">
                    + Add Team
                  </button>
                </form>
                {teams.length === 0 ? (
                  <p className="muted-copy">No active teams in this department.</p>
                ) : (
                  <table className="table">
                    <thead>
                      <tr>
                        <th>Team</th>
                        <th>Actions</th>
                      </tr>
                    </thead>
                    <tbody>
                      {teams.map((t) => (
                        <tr key={t.id}>
                          <td>{t.name}</td>
                          <td>
                            <button type="button" className="btn-danger" onClick={() => handleArchiveTeam(t)}>
                              Archive
                            </button>
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                )}
              </>
            )}
          </div>
        </div>
      )}

      {activeSection === 'designations' && session?.accessToken && (
        <DesignationManagementPanel
          token={session.accessToken}
          designationEnabled={coreConfig?.designationEnabled ?? designationEnabled}
          onNotice={(msg) => setNotice(msg)}
          onError={(msg) => setError(msg)}
          onCatalogChanged={() => void loadDesignationsCatalog()}
        />
      )}

      {activeSection === 'employees' && (
        <>
          <div className="card">
            <div className="card-title">
              <span>Invite Employee</span>
            </div>
            {coreConfig && !coreConfig.invitationsAllowed ? (
              <div className="login-error" role="alert" style={{ marginBottom: 12 }}>
                Employee invitations are locked until Core Organization Configuration is approved (current status: {coreConfig.status}).{' '}
                <button type="button" className="link-btn" onClick={() => setActiveSection('settings')}>
                  Go to Core Configuration
                </button>
              </div>
            ) : null}
            {departments.length === 0 ? (
              <p className="muted-copy">Create a department and team first before inviting employees.</p>
            ) : (
              <form onSubmit={handleInviteEmployee} className="form-grid">
                <label htmlFor="invite-dept" className="form-field">
                  <span>Department</span>
                  <select id="invite-dept" name="inviteDeptId" value={inviteDeptId} onChange={(e) => setInviteDeptId(e.target.value)} required>
                    {departments.map((d) => (
                      <option key={d.id} value={d.id}>{d.name}</option>
                    ))}
                  </select>
                </label>
                <label htmlFor="invite-team" className="form-field">
                  <span>Team</span>
                  <select id="invite-team" name="inviteTeamId" value={inviteTeamId} onChange={(e) => setInviteTeamId(e.target.value)} required>
                    {inviteTeams.length === 0 && <option value="">No active teams</option>}
                    {inviteTeams.map((t) => (
                      <option key={t.id} value={t.id}>{t.name}</option>
                    ))}
                  </select>
                </label>
                <label htmlFor="invite-display-name" className="form-field">
                  <span>Display Name</span>
                  <input id="invite-display-name" name="inviteDisplayName" value={inviteDisplayName} onChange={(e) => setInviteDisplayName(e.target.value)} required />
                </label>
                <label htmlFor="invite-email" className="form-field">
                  <span>Work Email</span>
                  <input id="invite-email" name="inviteEmail" type="email" value={inviteEmail} onChange={(e) => setInviteEmail(e.target.value)} required />
                </label>
                <label htmlFor="invite-role" className="form-field">
                  <span>Role</span>
                  <select id="invite-role" name="inviteRoleCode" value={inviteRoleCode} onChange={(e) => setInviteRoleCode(e.target.value)}>
                    <option value="ROLE_TENANT_EMPLOYEE">Employee</option>
                    <option value="ROLE_TENANT_DEPT_MANAGER">Department Manager</option>
                    <option value="ROLE_TENANT_ORG_ADMIN">Organization Admin</option>
                  </select>
                </label>
                {(coreConfig?.designationEnabled ?? designationEnabled) && (
                  <label htmlFor="invite-designation" className="form-field">
                    <span>Designation (optional)</span>
                    <select
                      id="invite-designation"
                      name="inviteDesignationId"
                      aria-label="Invite designation"
                      value={inviteDesignationId}
                      onChange={(e) => setInviteDesignationId(e.target.value)}
                    >
                      <option value="">No designation</option>
                      {activeDesignations.map((d) => (
                        <option key={d.id} value={d.id}>
                          {d.name} ({d.code})
                        </option>
                      ))}
                    </select>
                  </label>
                )}
                <div style={{ display: 'flex', alignItems: 'flex-end' }}>
                  <button
                    type="submit"
                    className="btn-primary"
                    disabled={sendingInvite || !inviteTeamId || (coreConfig !== null && !coreConfig.invitationsAllowed)}
                  >
                    {sendingInvite ? 'Sending...' : 'Send Invitation'}
                  </button>
                </div>
              </form>
            )}
          </div>

          <div className="card">
            <div className="card-title">
              <span>Employees ({employees.length})</span>
              <button type="button" className="btn-secondary" onClick={loadEmployeesAndInvites}>Refresh</button>
            </div>
            {employees.length === 0 ? (
              <p className="muted-copy">No employees found.</p>
            ) : (
              <table className="table">
                <thead>
                  <tr>
                    <th>Name</th>
                    <th>Email</th>
                    <th>Designation</th>
                    <th>Status</th>
                    <th>Actions</th>
                  </tr>
                </thead>
                <tbody>
                  {employees.map((emp) => (
                    <tr key={emp.id}>
                      <td>
                        <button
                          type="button"
                          className="link-btn"
                          style={{ fontWeight: 600, padding: 0, textAlign: 'left' }}
                          onClick={() => setPortalEmployeeId(emp.id)}
                        >
                          {emp.displayName}
                        </button>
                      </td>
                      <td>{emp.email}</td>
                      <td>{resolveDesignationLabel(emp.designationId)}</td>
                      <td>
                        <span className={`status-chip ${emp.status === 'ACTIVE' ? '' : 'warn'}`}>{emp.status}</span>
                      </td>
                      <td>
                        <div className="action-row" style={{ gap: 6 }}>
                          <button
                            type="button"
                            className="btn-primary"
                            onClick={() => setPortalEmployeeId(emp.id)}
                          >
                            View Performance
                          </button>
                          <button
                            type="button"
                            className="btn-secondary"
                            onClick={() => {
                              setError(null);
                              setSelectedEmployee(emp);
                            }}
                          >
                            Designation &amp; History
                          </button>
                          {emp.status === 'ACTIVE' ? (
                            <>
                              <button
                                type="button"
                                className="btn-secondary"
                                onClick={() => {
                                  setError(null);
                                  setTransferringEmployee(emp);
                                }}
                              >
                                Transfer
                              </button>
                              <button
                                type="button"
                                className="btn-danger"
                                onClick={async () => {
                                  setError(null);
                                  try {
                                    await deactivateEmployee(session!.accessToken, emp.id, 'Deactivated by Org Admin');
                                    setNotice(`Deactivated ${emp.email}.`);
                                    await loadEmployeesAndInvites();
                                  } catch (err) {
                                    setError(err instanceof Error ? err.message : 'Failed to deactivate employee');
                                  }
                                }}
                              >
                                Deactivate
                              </button>
                            </>
                          ) : (
                            <button
                              type="button"
                              className="btn-secondary"
                              onClick={() => {
                                setError(null);
                                const initialDept = emp.departmentId ?? departments[0]?.id ?? '';
                                setReactivatingEmployee(emp);
                                setReactivateVerifiedIdentity(emp.email);
                                setReactivateDeptId(initialDept);
                                setReactivateTeamId(emp.teamId ?? '');
                                setReactivateRoleCode('ROLE_TENANT_EMPLOYEE');
                                setReactivateDesigId('');
                                setClearReactivateDesig(false);
                                setReactivateReason('');
                                if (initialDept && session?.accessToken) {
                                  void fetchTeams(session.accessToken, initialDept)
                                    .then((tRes) => {
                                      const list = Array.isArray(tRes) ? tRes : [];
                                      setReactivateTeams(list);
                                      setReactivateTeamId((prev) => (list.some((t) => t.id === prev) ? prev : list[0]?.id ?? ''));
                                    })
                                    .catch(() => setReactivateTeams([]));
                                }
                              }}
                            >
                              Reactivate
                            </button>
                          )}
                        </div>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </div>

          {selectedEmployee && session?.accessToken && (
            <EmployeeDesignationPanel
              token={session.accessToken}
              employee={selectedEmployee}
              designations={designations}
              designationEnabled={coreConfig?.designationEnabled ?? designationEnabled}
              onClose={() => setSelectedEmployee(null)}
              onUpdated={loadEmployeesAndInvites}
              onNotice={(msg) => setNotice(msg)}
              onError={(msg) => setError(msg)}
            />
          )}

          {transferringEmployee && session?.accessToken && (
            <EmployeeTransferModal
              token={session.accessToken}
              employee={transferringEmployee}
              departments={departments}
              onClose={() => setTransferringEmployee(null)}
              onTransferred={loadEmployeesAndInvites}
              onNotice={(msg) => setNotice(msg)}
              onError={(msg) => setError(msg)}
            />
          )}

          {reactivatingEmployee && session?.accessToken && (
            <div className="card" aria-label="Reactivate Employee Panel">
              <div className="card-title">
                <span>Reactivate Employee — {reactivatingEmployee.displayName} ({reactivatingEmployee.email})</span>
                <button type="button" className="btn-secondary" onClick={() => setReactivatingEmployee(null)}>
                  Cancel
                </button>
              </div>
              <p className="muted-copy" style={{ marginBottom: 10 }}>
                Existing Designation: <strong>{resolveDesignationLabel(reactivatingEmployee.designationId)}</strong>
              </p>
              {reactivatingEmployee.designationId &&
                designations.find((d) => d.id === reactivatingEmployee.designationId)?.status === 'ARCHIVED' && (
                  <div className="login-error" role="status" style={{ marginBottom: 10 }}>
                    The retained designation is ARCHIVED. Select an active replacement designation or check &quot;Clear existing designation&quot; before reactivating.
                  </div>
                )}
              {!(coreConfig?.designationEnabled ?? designationEnabled) && (
                <div className="login-error" role="status" style={{ marginBottom: 10 }}>
                  Designation management is currently disabled. New designation selection is blocked, though you can explicitly clear the retained designation.
                </div>
              )}
              <form
                onSubmit={async (e) => {
                  e.preventDefault();
                  if (reactivatingBusy) return;
                  setReactivatingBusy(true);
                  setError(null);
                  try {
                    await reactivateEmployee(session.accessToken, reactivatingEmployee.id, {
                      reason: reactivateReason.trim() || undefined,
                      verifiedIdentity: reactivateVerifiedIdentity.trim() || undefined,
                      departmentId: reactivateDeptId || undefined,
                      teamId: reactivateTeamId || undefined,
                      roleCodes: reactivateRoleCode ? [reactivateRoleCode] : undefined,
                      designationId:
                        !clearReactivateDesig && (coreConfig?.designationEnabled ?? designationEnabled) && reactivateDesigId
                          ? reactivateDesigId
                          : undefined,
                      clearDesignation: clearReactivateDesig,
                    });
                    setNotice(`Reactivated ${reactivatingEmployee.email}.`);
                    setReactivatingEmployee(null);
                    await loadEmployeesAndInvites();
                  } catch (err) {
                    setError(err instanceof Error ? err.message : 'Failed to reactivate employee');
                  } finally {
                    setReactivatingBusy(false);
                  }
                }}
                className="form-grid"
              >
                <label htmlFor="reactivate-verified-identity" className="form-field">
                  <span>Verified Identity (Email or User Code) *</span>
                  <input
                    id="reactivate-verified-identity"
                    name="reactivateVerifiedIdentity"
                    aria-label="Verified identity"
                    value={reactivateVerifiedIdentity}
                    onChange={(e) => setReactivateVerifiedIdentity(e.target.value)}
                    disabled={reactivatingBusy}
                    required
                  />
                </label>
                <label htmlFor="reactivate-dept" className="form-field">
                  <span>Department *</span>
                  <select
                    id="reactivate-dept"
                    name="reactivateDeptId"
                    aria-label="Reactivation department"
                    value={reactivateDeptId}
                    onChange={(e) => {
                      const nextDept = e.target.value;
                      setReactivateDeptId(nextDept);
                      if (nextDept && session?.accessToken) {
                        void fetchTeams(session.accessToken, nextDept)
                          .then((tRes) => {
                            const list = Array.isArray(tRes) ? tRes : [];
                            setReactivateTeams(list);
                            setReactivateTeamId(list[0]?.id ?? '');
                          })
                          .catch(() => setReactivateTeams([]));
                      } else {
                        setReactivateTeams([]);
                        setReactivateTeamId('');
                      }
                    }}
                    disabled={reactivatingBusy}
                    required
                  >
                    <option value="">Select department...</option>
                    {departments.map((d) => (
                      <option key={d.id} value={d.id}>{d.name}</option>
                    ))}
                  </select>
                </label>
                <label htmlFor="reactivate-team" className="form-field">
                  <span>Team *</span>
                  <select
                    id="reactivate-team"
                    name="reactivateTeamId"
                    aria-label="Reactivation team"
                    value={reactivateTeamId}
                    onChange={(e) => setReactivateTeamId(e.target.value)}
                    disabled={reactivatingBusy}
                    required
                  >
                    {reactivateTeams.length === 0 && <option value="">No active teams</option>}
                    {reactivateTeams.map((t) => (
                      <option key={t.id} value={t.id}>{t.name}</option>
                    ))}
                  </select>
                </label>
                <label htmlFor="reactivate-role" className="form-field">
                  <span>Assigned Role *</span>
                  <select
                    id="reactivate-role"
                    name="reactivateRoleCode"
                    aria-label="Reactivation role"
                    value={reactivateRoleCode}
                    onChange={(e) => setReactivateRoleCode(e.target.value)}
                    disabled={reactivatingBusy}
                    required
                  >
                    <option value="ROLE_TENANT_EMPLOYEE">Employee</option>
                    <option value="ROLE_TENANT_DEPT_MANAGER">Department Manager</option>
                    <option value="ROLE_TENANT_ORG_ADMIN">Organization Admin</option>
                  </select>
                </label>
                {(coreConfig?.designationEnabled ?? designationEnabled) && (
                  <label htmlFor="reactivate-desig" className="form-field">
                    <span>Replacement Designation (optional)</span>
                    <select
                      id="reactivate-desig"
                      name="reactivateDesigId"
                      aria-label="Replacement designation"
                      value={reactivateDesigId}
                      onChange={(e) => setReactivateDesigId(e.target.value)}
                      disabled={reactivatingBusy || clearReactivateDesig}
                    >
                      <option value="">Keep existing designation</option>
                      {activeDesignations.map((d) => (
                        <option key={d.id} value={d.id}>
                          {d.name} ({d.code})
                        </option>
                      ))}
                    </select>
                  </label>
                )}
                <label htmlFor="reactivate-reason" className="form-field">
                  <span>Reactivation Reason (optional)</span>
                  <input
                    id="reactivate-reason"
                    name="reactivateReason"
                    aria-label="Reactivation reason"
                    value={reactivateReason}
                    onChange={(e) => setReactivateReason(e.target.value)}
                    disabled={reactivatingBusy}
                  />
                </label>
                <label htmlFor="reactivate-clear-desig" style={{ display: 'flex', gap: 8, alignItems: 'center', gridColumn: '1 / -1' }}>
                  <input
                    id="reactivate-clear-desig"
                    name="clearReactivateDesig"
                    type="checkbox"
                    checked={clearReactivateDesig}
                    onChange={(e) => setClearReactivateDesig(e.target.checked)}
                    disabled={reactivatingBusy}
                  />
                  <span>Clear existing designation on reactivation</span>
                </label>
                <div className="action-row" style={{ gap: 8 }}>
                  <button type="submit" className="btn-primary" disabled={reactivatingBusy}>
                    {reactivatingBusy ? 'Reactivating...' : 'Confirm Reactivation'}
                  </button>
                </div>
              </form>
            </div>
          )}

          {invitations.length > 0 && (
            <div className="card">
              <div className="card-title"><span>Department Invitations</span></div>
              <table className="table">
                <thead>
                  <tr>
                    <th>Email</th>
                    <th>Role</th>
                    <th>Designation</th>
                    <th>Status</th>
                    <th>Expires</th>
                    <th>Actions</th>
                  </tr>
                </thead>
                <tbody>
                  {invitations.map((inv) => (
                    <tr key={inv.id}>
                      <td>{inv.email}</td>
                      <td>{inv.roleCode}</td>
                      <td>{resolveDesignationLabel(inv.designationId)}</td>
                      <td><span className="status-chip warn">{inv.status}</span></td>
                      <td>{formatDate(inv.expiresAt)}</td>
                      <td>
                        {inv.status === 'PENDING' && (
                          <button
                            type="button"
                            className="btn-secondary"
                            onClick={async () => {
                              setError(null);
                              try {
                                const res = await resendDepartmentInvitation(session!.accessToken, inv.departmentId, inv.id);
                                setNotice(`Invitation resent (expires ${formatDate(res.expiresAt)}).`);
                                await loadEmployeesAndInvites();
                              } catch (err) {
                                setError(err instanceof Error ? err.message : 'Failed to resend invitation');
                              }
                            }}
                          >
                            Resend
                          </button>
                        )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </>
      )}

      {activeSection === 'rbac' && session?.accessToken && (
        <RbacManagementPanel
          token={session.accessToken}
          employees={employees}
          departments={departments}
          onNotice={(msg) => setNotice(msg)}
          onError={(msg) => setError(msg)}
        />
      )}

      {activeSection === 'workflows' && (
        <>
          <div className="card">
            <div className="card-title"><span>Create Draft Workflow</span></div>
            <form onSubmit={handleCreateWorkflow} className="form-grid">
              <label htmlFor="org-new-wf-name" className="form-field">
                <span>Workflow Name *</span>
                <input id="org-new-wf-name" name="newWorkflowName" value={newWorkflowName} onChange={(e) => setNewWorkflowName(e.target.value)} required />
              </label>
              <label htmlFor="org-new-wf-dept" className="form-field">
                <span>Department (optional)</span>
                <select id="org-new-wf-dept" name="newWorkflowDeptId" value={newWorkflowDeptId} onChange={(e) => setNewWorkflowDeptId(e.target.value)}>
                  <option value="">Organization-wide</option>
                  {departments.map((d) => (
                    <option key={d.id} value={d.id}>{d.name}</option>
                  ))}
                </select>
              </label>
              <label htmlFor="org-new-wf-desc" className="form-field" style={{ gridColumn: '1 / -1' }}>
                <span>Description</span>
                <input id="org-new-wf-desc" name="newWorkflowDesc" value={newWorkflowDesc} onChange={(e) => setNewWorkflowDesc(e.target.value)} />
              </label>
              <div>
                <button type="submit" className="btn-primary">Create Draft</button>
              </div>
            </form>
          </div>

          <div className="card">
            <div className="card-title">
              <span>Organization Workflows ({workflows.length})</span>
              <button type="button" className="btn-secondary" onClick={loadWorkflows}>Refresh</button>
            </div>
            {workflows.length === 0 ? (
              <p className="muted-copy">No workflows created yet.</p>
            ) : (
              <table className="table">
                <thead>
                  <tr>
                    <th>Name</th>
                    <th>Description</th>
                    <th>Status</th>
                    <th>Actions</th>
                  </tr>
                </thead>
                <tbody>
                  {workflows.map((wf) => (
                    <tr key={wf.id}>
                      <td><strong>{wf.name}</strong></td>
                      <td>{wf.description ?? '—'}</td>
                      <td><span className="status-chip">{wf.status}</span></td>
                      <td>
                        <div className="action-row" style={{ gap: 6 }}>
                          <button
                            type="button"
                            className="btn-secondary"
                            onClick={() => setDesigningWorkflow(wf)}
                          >
                            Design
                          </button>
                          {wf.status !== 'ARCHIVED' && (
                            <button
                              type="button"
                              className="btn-danger"
                              onClick={async () => {
                                await archiveWorkflowDefinition(session!.accessToken, wf.id);
                                setNotice(`Workflow "${wf.name}" archived.`);
                                await loadWorkflows();
                              }}
                            >
                              Archive
                            </button>
                          )}
                        </div>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </div>
          {designingWorkflow && session?.accessToken && (
            <WorkflowDesignerPanel
              token={session.accessToken}
              workflow={designingWorkflow}
              departments={departments}
              onClose={() => setDesigningWorkflow(null)}
              onUpdated={loadWorkflows}
              onNotice={(msg) => setNotice(msg)}
              onError={(msg) => setError(msg)}
            />
          )}
        </>
      )}

      {activeSection === 'approvals' && (
        <div className="panel-grid">
          <div className="card">
            <div className="card-title">
              <span>Queued Approval Tasks ({queuedTasks.length})</span>
              <button type="button" className="btn-secondary" onClick={loadApprovals}>Refresh</button>
            </div>
            {queuedTasks.length === 0 ? (
              <p className="muted-copy">No queued tasks waiting for approval.</p>
            ) : (
              <table className="table">
                <thead>
                  <tr>
                    <th>Task</th>
                    <th>Role</th>
                    <th>Status</th>
                    <th>Actions</th>
                  </tr>
                </thead>
                <tbody>
                  {queuedTasks.map((t) => (
                    <tr key={t.id}>
                      <td><code>{t.id.slice(0, 8)}</code></td>
                      <td>{t.targetRoleCode ?? '—'}</td>
                      <td><span className="status-chip warn">{t.status}</span></td>
                      <td>
                        <div className="action-row">
                          <button type="button" className="btn-primary" onClick={() => handleClaimAndApprove(t)}>
                            Claim &amp; Approve
                          </button>
                          <button type="button" className="btn-danger" onClick={() => handleRejectTask(t)}>
                            Reject
                          </button>
                        </div>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </div>

          <div className="card">
            <div className="card-title"><span>Recent Instances ({instances.length})</span></div>
            {instances.length === 0 ? (
              <p className="muted-copy">No workflow instances submitted yet.</p>
            ) : (
              <table className="table">
                <thead>
                  <tr>
                    <th>Instance</th>
                    <th>Status</th>
                    <th>Updated</th>
                  </tr>
                </thead>
                <tbody>
                  {instances.slice(0, 10).map((inst) => (
                    <tr key={inst.id}>
                      <td><code>{inst.id.slice(0, 8)}</code></td>
                      <td><span className="status-chip">{inst.status}</span></td>
                      <td>{formatDate(inst.updatedAt)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </div>
        </div>
      )}

      {activeSection === 'analytics' && (
        <>
          <div className="kpi-grid">
            <div className="card">
              <div className="kpi-label">Total Instances</div>
              <div className="kpi-value">{instances.length}</div>
            </div>
            <div className="card">
              <div className="kpi-label">Completed</div>
              <div className="kpi-value">{instances.filter((i) => i.status === 'COMPLETED').length}</div>
            </div>
            <div className="card">
              <div className="kpi-label">In Progress</div>
              <div className="kpi-value">{instances.filter((i) => i.status === 'IN_PROGRESS').length}</div>
            </div>
            <div className="card">
              <div className="kpi-label">Rejected / Cancelled</div>
              <div className="kpi-value">
                {instances.filter((i) => i.status === 'REJECTED' || i.status === 'CANCELLED').length}
              </div>
            </div>
          </div>

          <div className="card">
            <div className="card-title">
              <span>Tenant Audit Logs</span>
              <button type="button" className="btn-secondary" onClick={loadAnalytics}>Refresh</button>
            </div>
            {auditEvents.length === 0 ? (
              <p className="muted-copy">No tenant audit events recorded yet.</p>
            ) : (
              <table className="table">
                <thead>
                  <tr>
                    <th>Action</th>
                    <th>Entity</th>
                    <th>Actor Role</th>
                    <th>Source</th>
                    <th>Timestamp</th>
                  </tr>
                </thead>
                <tbody>
                  {auditEvents.slice(0, 20).map((ev) => (
                    <tr key={ev.id}>
                      <td>{ev.action}</td>
                      <td>{ev.entityType}</td>
                      <td>{ev.actorRole ?? 'System'}</td>
                      <td>{ev.source ?? '—'}</td>
                      <td>{formatDate(ev.occurredAt ?? ev.createdAt)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </div>
        </>
      )}

      {activeSection === 'settings' && (
        <div className="panel-grid">
          <div className="card">
            <div className="card-title">
              <span>Core Organization Configuration Gate</span>
              {coreConfig && (
                <span className={`status-chip ${coreConfig.invitationsAllowed ? '' : 'warn'}`}>
                  {coreConfig.status}
                </span>
              )}
            </div>
            <p className="muted-copy" style={{ marginBottom: 12 }}>
              Employee invitations remain disabled until all 5 core configuration areas are completed and approved by an Organization Admin.
            </p>
            {coreConfig && (
              <div className="login-form">
                <p className="muted-copy" style={{ marginBottom: 6 }}>
                  Version: <strong>v{coreConfig.currentVersion}</strong>
                  {coreConfig.submittedVersion != null ? ` · Submitted: v${coreConfig.submittedVersion}` : ''}
                  {coreConfig.approvedVersion != null ? ` · Approved: v${coreConfig.approvedVersion}` : ''}
                  {' · '}Designations: <strong>{coreConfig.designationEnabled ? 'Enabled' : 'Disabled'}</strong>
                </p>
                {coreConfig.invalidationReason && (
                  <div className="login-error" role="status" style={{ marginBottom: 8 }}>
                    Approval invalidated: {coreConfig.invalidationReason}. Resubmit and approve Core Configuration to re-enable invitations.
                  </div>
                )}
                <label htmlFor="cfg-org-structure" style={{ display: 'flex', gap: 8, alignItems: 'center' }}>
                  <input
                    id="cfg-org-structure"
                    name="orgStructureConfigured"
                    type="checkbox"
                    checked={coreConfig.orgStructureConfigured}
                    onChange={(e) => setCoreConfig({ ...coreConfig, orgStructureConfigured: e.target.checked })}
                  />
                  <span>Organization Structure (Departments &amp; Teams)</span>
                </label>
                <label htmlFor="cfg-emp-desig" style={{ display: 'flex', gap: 8, alignItems: 'center' }}>
                  <input
                    id="cfg-emp-desig"
                    name="employeeDesignationConfigured"
                    type="checkbox"
                    checked={coreConfig.employeeDesignationConfigured}
                    onChange={(e) => setCoreConfig({ ...coreConfig, employeeDesignationConfigured: e.target.checked })}
                  />
                  <span>Employee &amp; Designation Structure</span>
                </label>
                <label htmlFor="cfg-roles" style={{ display: 'flex', gap: 8, alignItems: 'center' }}>
                  <input
                    id="cfg-roles"
                    name="rolesConfigured"
                    type="checkbox"
                    checked={coreConfig.rolesConfigured}
                    onChange={(e) => setCoreConfig({ ...coreConfig, rolesConfigured: e.target.checked })}
                  />
                  <span>Roles</span>
                </label>
                <label htmlFor="cfg-perms" style={{ display: 'flex', gap: 8, alignItems: 'center' }}>
                  <input
                    id="cfg-perms"
                    name="permissionsConfigured"
                    type="checkbox"
                    checked={coreConfig.permissionsConfigured}
                    onChange={(e) => setCoreConfig({ ...coreConfig, permissionsConfigured: e.target.checked })}
                  />
                  <span>Permissions</span>
                </label>
                <label htmlFor="cfg-scopes" style={{ display: 'flex', gap: 8, alignItems: 'center' }}>
                  <input
                    id="cfg-scopes"
                    name="accessScopesConfigured"
                    type="checkbox"
                    checked={coreConfig.accessScopesConfigured}
                    onChange={(e) => setCoreConfig({ ...coreConfig, accessScopesConfigured: e.target.checked })}
                  />
                  <span>Access Scopes</span>
                </label>
                {coreConfig.rejectionReason && (
                  <div className="login-error">Rejection reason: {coreConfig.rejectionReason}</div>
                )}
                <div className="action-row" style={{ marginTop: 8, flexWrap: 'wrap', gap: 8 }}>
                  <button
                    type="button"
                    className="btn-secondary"
                    disabled={savingCoreConfig}
                    onClick={async () => {
                      setSavingCoreConfig(true);
                      setError(null);
                      try {
                        const updated = await updateCoreConfiguration(session!.accessToken, {
                          orgStructureConfigured: coreConfig.orgStructureConfigured,
                          employeeDesignationConfigured: coreConfig.employeeDesignationConfigured,
                          rolesConfigured: coreConfig.rolesConfigured,
                          permissionsConfigured: coreConfig.permissionsConfigured,
                          accessScopesConfigured: coreConfig.accessScopesConfigured,
                        });
                        setCoreConfig(updated);
                        setNotice('Core configuration checklist saved.');
                      } catch (err) {
                        setError(err instanceof Error ? err.message : 'Failed to save checklist');
                      } finally {
                        setSavingCoreConfig(false);
                      }
                    }}
                  >
                    Save Checklist
                  </button>
                  <button
                    type="button"
                    className="btn-secondary"
                    disabled={savingCoreConfig || !coreConfig.orgStructureConfigured || !coreConfig.employeeDesignationConfigured || !coreConfig.rolesConfigured || !coreConfig.permissionsConfigured || !coreConfig.accessScopesConfigured}
                    onClick={async () => {
                      setSavingCoreConfig(true);
                      setError(null);
                      try {
                        const updated = await submitCoreConfiguration(session!.accessToken);
                        setCoreConfig(updated);
                        setNotice('Core configuration submitted for approval.');
                      } catch (err) {
                        setError(err instanceof Error ? err.message : 'Failed to submit core configuration');
                      } finally {
                        setSavingCoreConfig(false);
                      }
                    }}
                  >
                    Submit for Approval
                  </button>
                  <button
                    type="button"
                    className="btn-primary"
                    disabled={savingCoreConfig || !coreConfig.orgStructureConfigured || !coreConfig.employeeDesignationConfigured || !coreConfig.rolesConfigured || !coreConfig.permissionsConfigured || !coreConfig.accessScopesConfigured}
                    onClick={async () => {
                      setSavingCoreConfig(true);
                      setError(null);
                      try {
                        const updated = await approveCoreConfiguration(session!.accessToken);
                        setCoreConfig(updated);
                        setNotice('Core configuration approved. Employee invitations are now enabled.');
                      } catch (err) {
                        setError(err instanceof Error ? err.message : 'Failed to approve core configuration');
                      } finally {
                        setSavingCoreConfig(false);
                      }
                    }}
                  >
                    Approve Core Configuration
                  </button>
                </div>
                <div className="action-row" style={{ marginTop: 8, gap: 8 }}>
                  <input
                    id="cfg-reject-reason"
                    name="rejectReason"
                    aria-label="Core configuration rejection reason"
                    type="text"
                    placeholder="Rejection reason (optional)"
                    value={rejectReason}
                    onChange={(e) => setRejectReason(e.target.value)}
                    disabled={savingCoreConfig}
                  />
                  <button
                    type="button"
                    className="btn-danger"
                    disabled={savingCoreConfig}
                    onClick={async () => {
                      setSavingCoreConfig(true);
                      setError(null);
                      try {
                        const updated = await rejectCoreConfiguration(session!.accessToken, rejectReason);
                        setCoreConfig(updated);
                        setRejectReason('');
                        setNotice('Core configuration rejected. Invitations remain disabled.');
                      } catch (err) {
                        setError(err instanceof Error ? err.message : 'Failed to reject core configuration');
                      } finally {
                        setSavingCoreConfig(false);
                      }
                    }}
                  >
                    Reject
                  </button>
                </div>
              </div>
            )}
          </div>

          <div className="card">
            <div className="card-title"><span>Organization Settings</span></div>
            <form onSubmit={handleSaveSettings} className="login-form" style={{ maxWidth: 420 }}>
              <label htmlFor="org-invite-expiry" className="form-field">
                <span>Employee Invitation Expiry (hours, 1–720)</span>
                <input
                  id="org-invite-expiry"
                  name="expiryHours"
                  type="number"
                  min={1}
                  max={720}
                  value={expiryHours}
                  onChange={(e) => setExpiryHours(Number(e.target.value))}
                  disabled={savingSettings}
                  required
                />
              </label>
              <label htmlFor="org-desig-enabled" style={{ display: 'flex', gap: 8, alignItems: 'center' }}>
                <input
                  id="org-desig-enabled"
                  name="designationEnabled"
                  type="checkbox"
                  checked={designationEnabled}
                  onChange={(e) => setDesignationEnabled(e.target.checked)}
                  disabled={savingSettings}
                />
                <span>Enable Employee Designation Management</span>
              </label>
              <p className="muted-copy">
                Changing the Designation Management setting invalidates any active Core Organization Configuration approval and requires resubmission and approval before invitations can resume.
              </p>
              <button type="submit" className="btn-primary" disabled={savingSettings}>
                {savingSettings ? 'Saving...' : 'Save Settings'}
              </button>
            </form>
          </div>

          <div className="card">
            <div className="card-title">
              <span>Support Access Requests</span>
              <button type="button" className="btn-secondary" onClick={loadSettings}>Refresh</button>
            </div>
            {supportSessions.length === 0 ? (
              <p className="muted-copy">No platform support access sessions for this organization.</p>
            ) : (
              <table className="table">
                <thead>
                  <tr>
                    <th>Mode</th>
                    <th>Status</th>
                    <th>Reason</th>
                    <th>Actions</th>
                  </tr>
                </thead>
                <tbody>
                  {supportSessions.map((s) => (
                    <tr key={s.id}>
                      <td>{s.accessMode}</td>
                      <td><span className="status-chip warn">{s.status}</span></td>
                      <td>{s.reason ?? '—'}</td>
                      <td>
                        <div className="action-row">
                          {s.status === 'PENDING_ORG_APPROVAL' && (
                            <button
                              type="button"
                              className="btn-primary"
                              onClick={async () => {
                                await approveSupportAccess(session!.accessToken, s.id);
                                setNotice('Support access approved.');
                                await loadSettings();
                              }}
                            >
                              Approve
                            </button>
                          )}
                          {s.status === 'ACTIVE' && (
                            <button
                              type="button"
                              className="btn-danger"
                              onClick={async () => {
                                await revokeSupportAccess(session!.accessToken, s.id);
                                setNotice('Support access revoked.');
                                await loadSettings();
                              }}
                            >
                              Revoke
                            </button>
                          )}
                        </div>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </div>
        </div>
      )}
      {portalEmployeeId && session?.accessToken && (
        <EmployeePortalModal
          token={session.accessToken}
          employeeId={portalEmployeeId}
          resolveDepartmentName={(deptId) =>
            departments.find((d) => d.id === deptId)?.name ?? (deptId ? deptId.slice(0, 8) : 'Unassigned')
          }
          resolveDesignationLabel={resolveDesignationLabel}
          onClose={() => setPortalEmployeeId(null)}
        />
      )}
    </DashboardLayout>
  );
}
