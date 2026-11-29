import React, { useEffect, useState } from 'react';
import {
  DepartmentItem,
  fetchDepartments,
  fetchOrgAdminSummary,
  OrgAdminSummary,
} from '../api/client';
import { DashboardLayout, NavItem } from '../components/DashboardLayout';
import { useAuth } from '../context/AuthContext';

const ORG_ADMIN_NAV: NavItem[] = [
  { id: 'overview', label: 'Organization Dashboard' },
  { id: 'departments', label: 'Departments' },
  { id: 'employees', label: 'Employees' },
  { id: 'workflows', label: 'Workflows' },
  { id: 'approvals', label: 'Approvals' },
  { id: 'analytics', label: 'Analytics' },
  { id: 'settings', label: 'Settings' },
];

export function OrgAdminDashboard() {
  const { session } = useAuth();
  const [summary, setSummary] = useState<OrgAdminSummary | null>(null);
  const [departments, setDepartments] = useState<DepartmentItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!session?.accessToken) return;
    let cancelled = false;

    async function load() {
      setLoading(true);
      setError(null);
      try {
        const [sumRes, deptRes] = await Promise.all([
          fetchOrgAdminSummary(session!.accessToken),
          fetchDepartments(session!.accessToken).catch(() => [] as DepartmentItem[]),
        ]);
        if (!cancelled) {
          setSummary(sumRes);
          setDepartments(Array.isArray(deptRes) ? deptRes : []);
        }
      } catch (err) {
        if (!cancelled) {
          setError(err instanceof Error ? err.message : 'Failed to load organization dashboard');
        }
      } finally {
        if (!cancelled) {
          setLoading(false);
        }
      }
    }

    load();
    return () => {
      cancelled = true;
    };
  }, [session?.accessToken]);

  return (
    <DashboardLayout roleLabel="Org Admin" navItems={ORG_ADMIN_NAV}>
      {error && <div className="login-error">{error}</div>}

      <div className="kpi-grid">
        <div className="card">
          <div className="kpi-label">Total Employees</div>
          <div className="kpi-value">{loading ? '—' : summary?.totalEmployees ?? 0}</div>
          <div className="kpi-delta">Active in organization</div>
        </div>
        <div className="card">
          <div className="kpi-label">Departments</div>
          <div className="kpi-value">{loading ? '—' : summary?.departments ?? 0}</div>
          <div className="kpi-delta">Active departments</div>
        </div>
        <div className="card">
          <div className="kpi-label">Workflows Executed</div>
          <div className="kpi-value">{loading ? '—' : summary?.workflowsExecuted ?? 0}</div>
          <div className="kpi-delta">Submitted instances</div>
        </div>
        <div className="card">
          <div className="kpi-label">Pending Approvals</div>
          <div className="kpi-value">{loading ? '—' : summary?.pendingApprovals ?? 0}</div>
          <div className="kpi-delta warn">SLA monitored</div>
        </div>
      </div>

      <div className="panel-grid">
        <div className="card">
          <div className="card-title">
            <span>Organization Departments</span>
            <span className="status-chip">{departments.length} total</span>
          </div>
          {departments.length === 0 ? (
            <p className="muted-copy">No departments created in this tenant yet.</p>
          ) : (
            <table className="table">
              <thead>
                <tr>
                  <th>Department</th>
                  <th>Status</th>
                </tr>
              </thead>
              <tbody>
                {departments.map((dept) => (
                  <tr key={dept.id}>
                    <td>{dept.name}</td>
                    <td>
                      <span className={`status-chip ${dept.status === 'ACTIVE' ? '' : 'warn'}`}>
                        {dept.status}
                      </span>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </div>

        <div className="card">
          <div className="card-title">
            <span>Tenant Runtime Status</span>
            <span className="status-chip">Operational</span>
          </div>
          <p className="muted-copy" style={{ lineHeight: 1.8 }}>
            Paused Instances: {loading ? '—' : summary?.pausedInstances ?? 0}
            <br />
            Tenant Isolation: Enforced
            <br />
            Workflow Engine: Operational
            <br />
            SLA &amp; Outbox: Operational
          </p>
        </div>
      </div>
    </DashboardLayout>
  );
}
