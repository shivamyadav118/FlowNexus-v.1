import React, { useEffect, useState } from 'react';
import {
  AuditEventItem,
  fetchPlatformAuditEvents,
  fetchPlatformHealth,
  fetchSuperAdminSummary,
  SuperAdminSummary,
} from '../api/client';
import { DashboardLayout, NavItem } from '../components/DashboardLayout';
import { useAuth } from '../context/AuthContext';

const SUPER_ADMIN_NAV: NavItem[] = [
  { id: 'overview', label: 'Platform Overview' },
  { id: 'organizations', label: 'Organizations' },
  { id: 'subscriptions', label: 'Subscriptions' },
  { id: 'audit', label: 'Audit Logs' },
  { id: 'health', label: 'System Health' },
];

export function SuperAdminDashboard() {
  const { session } = useAuth();
  const [summary, setSummary] = useState<SuperAdminSummary | null>(null);
  const [health, setHealth] = useState<{ status: string; scope: string } | null>(null);
  const [auditEvents, setAuditEvents] = useState<AuditEventItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [activeSection, setActiveSection] = useState('overview');

  useEffect(() => {
    if (!session?.accessToken) return;
    let cancelled = false;

    async function load() {
      setLoading(true);
      setError(null);
      try {
        const [sumRes, healthRes, auditRes] = await Promise.all([
          fetchSuperAdminSummary(session!.accessToken),
          fetchPlatformHealth(session!.accessToken),
          fetchPlatformAuditEvents(session!.accessToken).catch(() => [] as AuditEventItem[]),
        ]);
        if (!cancelled) {
          setSummary(sumRes);
          setHealth(healthRes);
          setAuditEvents(Array.isArray(auditRes) ? auditRes.slice(0, 8) : []);
        }
      } catch (err) {
        if (!cancelled) {
          setError(err instanceof Error ? err.message : 'Failed to load platform summary');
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
    <DashboardLayout
      roleLabel="Super Admin"
      navItems={SUPER_ADMIN_NAV}
      activeSection={activeSection}
      onSelectSection={setActiveSection}
    >
      {error && <div className="login-error">{error}</div>}

      <div className="kpi-grid">
        <div className="card">
          <div className="kpi-label">Total Organizations</div>
          <div className="kpi-value">{loading ? '—' : summary?.totalOrganizations ?? 0}</div>
          <div className="kpi-delta">Registered tenants</div>
        </div>
        <div className="card">
          <div className="kpi-label">Active Organizations</div>
          <div className="kpi-value">{loading ? '—' : summary?.activeOrganizations ?? 0}</div>
          <div className="kpi-delta">Operational tenants</div>
        </div>
        <div className="card">
          <div className="kpi-label">Suspended Orgs</div>
          <div className="kpi-value">{loading ? '—' : summary?.suspendedOrganizations ?? 0}</div>
          <div className="kpi-delta warn">Billing / review hold</div>
        </div>
        <div className="card">
          <div className="kpi-label">Support Sessions</div>
          <div className="kpi-value">{loading ? '—' : summary?.activeSupportSessions ?? 0}</div>
          <div className="kpi-delta">Time-bounded audited</div>
        </div>
      </div>

      <div className="panel-grid">
        <div className="card">
          <div className="card-title">
            <span>Recent Platform Audit Activity</span>
            <span className="status-chip">{auditEvents.length} events</span>
          </div>
          {auditEvents.length === 0 ? (
            <p className="muted-copy">No recent platform audit events returned.</p>
          ) : (
            <table className="table">
              <thead>
                <tr>
                  <th>Action</th>
                  <th>Entity</th>
                  <th>Actor</th>
                  <th>Timestamp</th>
                </tr>
              </thead>
              <tbody>
                {auditEvents.map((ev) => (
                  <tr key={ev.id}>
                    <td>{ev.action}</td>
                    <td>{ev.entityType}</td>
                    <td>{ev.actorEmail ?? ev.actorRole ?? 'System'}</td>
                    <td>{new Date(ev.createdAt).toLocaleString()}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </div>

        <div className="card">
          <div className="card-title">
            <span>System Health</span>
            <span className={`status-chip ${health?.status === 'UP' ? '' : 'warn'}`}>
              {health?.status ?? 'Checking'}
            </span>
          </div>
          <p className="muted-copy" style={{ lineHeight: 1.8 }}>
            Platform API: {health?.status ?? 'Checking'}
            <br />
            Scope: {health?.scope ?? 'PLATFORM'}
            <br />
            Auth &amp; Tenant Isolation: Enforced
            <br />
            Audit &amp; Support Controls: Active
          </p>
        </div>
      </div>
    </DashboardLayout>
  );
}
