import React, { useState } from 'react';

type RoleView = 'SUPER_ADMIN' | 'ORG_ADMIN' | 'DEPT_MANAGER' | 'EMPLOYEE';

const NAV_BY_ROLE: Record<RoleView, { label: string; badge?: string }[]> = {
  SUPER_ADMIN: [
    { label: 'Platform Overview' },
    { label: 'Organizations' },
    { label: 'Support Access', badge: '2' },
    { label: 'Audit Logs' },
    { label: 'System Health' },
  ],
  ORG_ADMIN: [
    { label: 'Organization Dashboard' },
    { label: 'Departments' },
    { label: 'Employees' },
    { label: 'Workflows' },
    { label: 'Approvals', badge: '12' },
    { label: 'Analytics' },
    { label: 'Settings' },
  ],
  DEPT_MANAGER: [
    { label: 'Department Dashboard' },
    { label: 'Role Queues', badge: '8' },
    { label: 'Team Members' },
    { label: 'Workflows' },
    { label: 'SLA Monitor' },
  ],
  EMPLOYEE: [
    { label: 'My Dashboard' },
    { label: 'Start Workflow' },
    { label: 'My Drafts' },
    { label: 'My Approvals', badge: '3' },
    { label: 'Notifications' },
  ],
};

export default function App() {
  const [role, setRole] = useState<RoleView>('ORG_ADMIN');
  const [activeNav, setActiveNav] = useState(0);

  return (
    <div className="app-shell">
      <aside className="sidebar">
        <div className="brand">
          <div className="brand-badge">F</div>
          <span>FlowNexus</span>
        </div>
        {NAV_BY_ROLE[role].map((item, idx) => (
          <button
            key={item.label}
            className={`nav-item ${activeNav === idx ? 'active' : ''}`}
            onClick={() => setActiveNav(idx)}
          >
            <span>{item.label}</span>
            {item.badge && <span className="badge-pill">{item.badge}</span>}
          </button>
        ))}
      </aside>

      <div className="main-area">
        <header className="topbar">
          <input className="search-input" placeholder="Search anything... (Ctrl + K)" />
          <div className="role-switcher">
            {(['SUPER_ADMIN', 'ORG_ADMIN', 'DEPT_MANAGER', 'EMPLOYEE'] as RoleView[]).map((r) => (
              <button
                key={r}
                className={`role-btn ${role === r ? 'active' : ''}`}
                onClick={() => { setRole(r); setActiveNav(0); }}
              >
                {r.replace('_', ' ')}
              </button>
            ))}
          </div>
        </header>

        <main className="content">
          {role === 'SUPER_ADMIN' && (
            <>
              <div className="kpi-grid">
                <div className="card"><div className="kpi-label">Total Organizations</div><div className="kpi-value">42</div><div className="kpi-delta">Active tenants</div></div>
                <div className="card"><div className="kpi-label">Active Organizations</div><div className="kpi-value">40</div><div className="kpi-delta">95.2% active</div></div>
                <div className="card"><div className="kpi-label">Suspended Orgs</div><div className="kpi-value">2</div><div className="kpi-delta warn">Billing / review hold</div></div>
                <div className="card"><div className="kpi-label">Support Sessions</div><div className="kpi-value">1</div><div className="kpi-delta">Time-bounded audited</div></div>
              </div>
              <div className="card">
                <div className="card-title"><span>Platform Organizations</span></div>
                <table className="table">
                  <thead><tr><th>Organization</th><th>Status</th><th>Active Workflows</th><th>Support Access</th></tr></thead>
                  <tbody>
                    <tr><td>Acme Corporation</td><td><span className="status-chip">ACTIVE</span></td><td>1,240</td><td>None</td></tr>
                    <tr><td>Northstar Logistics</td><td><span className="status-chip warn">SUSPENDED</span></td><td>18 paused</td><td>Pending Org Approval</td></tr>
                  </tbody>
                </table>
              </div>
            </>
          )}

          {role === 'ORG_ADMIN' && (
            <>
              <div className="kpi-grid">
                <div className="card"><div className="kpi-label">Total Employees</div><div className="kpi-value">2,840</div><div className="kpi-delta">+12% this month</div></div>
                <div className="card"><div className="kpi-label">Departments</div><div className="kpi-value">8</div><div className="kpi-delta">+1 active</div></div>
                <div className="card"><div className="kpi-label">Workflows Executed</div><div className="kpi-value">1,240</div><div className="kpi-delta">+18%</div></div>
                <div className="card"><div className="kpi-label">Pending Approvals</div><div className="kpi-value">72</div><div className="kpi-delta warn">SLA monitored</div></div>
              </div>
              <div className="panel-grid">
                <div className="card">
                  <div className="card-title"><span>Top Departments by Activity</span></div>
                  <table className="table">
                    <thead><tr><th>Department</th><th>Employees</th><th>Workflows</th><th>Success Rate</th></tr></thead>
                    <tbody>
                      <tr><td>Production</td><td>680</td><td>420</td><td>98.5%</td></tr>
                      <tr><td>Quality Control</td><td>520</td><td>310</td><td>97.8%</td></tr>
                      <tr><td>Finance</td><td>390</td><td>210</td><td>97.2%</td></tr>
                    </tbody>
                  </table>
                </div>
                <div className="card">
                  <div className="card-title"><span>System Health</span><span className="status-chip">Healthy</span></div>
                  <p style={{ fontSize: 13, color: '#64748b', lineHeight: 1.8 }}>
                    API Services: Operational<br />
                    Database: Healthy<br />
                    Workflow Engine: Operational<br />
                    Outbox &amp; SLA: Operational
                  </p>
                </div>
              </div>
            </>
          )}

          {role === 'DEPT_MANAGER' && (
            <div className="kpi-grid">
              <div className="card"><div className="kpi-label">Department Queue</div><div className="kpi-value">8</div><div className="kpi-delta">Unclaimed tasks</div></div>
              <div className="card"><div className="kpi-label">Claimed In-Flight</div><div className="kpi-value">14</div><div className="kpi-delta">Assigned to team</div></div>
              <div className="card"><div className="kpi-label">SLA Breaches</div><div className="kpi-value">1</div><div className="kpi-delta warn">Needs reassignment</div></div>
              <div className="card"><div className="kpi-label">Team Members</div><div className="kpi-value">24</div><div className="kpi-delta">Active</div></div>
            </div>
          )}

          {role === 'EMPLOYEE' && (
            <div className="kpi-grid">
              <div className="card"><div className="kpi-label">My Drafts</div><div className="kpi-value">2</div><div className="kpi-delta">Saved locally</div></div>
              <div className="card"><div className="kpi-label">In Progress</div><div className="kpi-value">4</div><div className="kpi-delta">Pinned to published version</div></div>
              <div className="card"><div className="kpi-label">Completed</div><div className="kpi-value">19</div><div className="kpi-delta">Final status notified</div></div>
              <div className="card"><div className="kpi-label">Unread Notifications</div><div className="kpi-value">3</div><div className="kpi-delta warn">Action or final update</div></div>
            </div>
          )}
        </main>
      </div>
    </div>
  );
}
