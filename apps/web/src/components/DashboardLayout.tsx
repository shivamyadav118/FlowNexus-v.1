import React, { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { useAuth } from '../context/AuthContext';

export interface NavItem {
  id: string;
  label: string;
  badge?: string | number;
}

interface DashboardLayoutProps {
  roleLabel: string;
  navItems: NavItem[];
  activeSection?: string;
  onSelectSection?: (id: string) => void;
  children: React.ReactNode;
}

export function DashboardLayout({
  roleLabel,
  navItems,
  activeSection,
  onSelectSection,
  children,
}: DashboardLayoutProps) {
  const { session, logout } = useAuth();
  const navigate = useNavigate();
  const [localActive, setLocalActive] = useState(navItems[0]?.id ?? '');
  const [loggingOut, setLoggingOut] = useState(false);

  const currentSection = activeSection ?? localActive;

  const handleSelect = (id: string) => {
    if (onSelectSection) {
      onSelectSection(id);
    } else {
      setLocalActive(id);
    }
  };

  const handleLogout = async () => {
    const targetLogin = session?.scope === 'PLATFORM' ? '/platform-login' : '/login';
    setLoggingOut(true);
    try {
      await logout();
      navigate(targetLogin, { replace: true });
    } finally {
      setLoggingOut(false);
    }
  };

  return (
    <div className="app-shell">
      <aside className="sidebar">
        <div className="brand">
          <div className="brand-badge">F</div>
          <span>FlowNexus</span>
        </div>

        <nav aria-label={`${roleLabel} navigation`}>
          {navItems.map((item) => {
            const showBadge =
              item.badge !== undefined &&
              item.badge !== null &&
              item.badge !== '' &&
              item.badge !== 0 &&
              item.badge !== '0';
            return (
              <button
                key={item.id}
                type="button"
                className={`nav-item ${currentSection === item.id ? 'active' : ''}`}
                onClick={() => handleSelect(item.id)}
              >
                <span>{item.label}</span>
                {showBadge && <span className="badge-pill">{item.badge}</span>}
              </button>
            );
          })}
        </nav>
      </aside>

      <div className="main-area">
        <header className="topbar">
          <div style={{ fontSize: 15, fontWeight: 700, color: 'var(--text-primary)' }}>
            {navItems.find((i) => i.id === currentSection)?.label ?? roleLabel}
          </div>

          <div className="user-bar">
            <div className="user-meta">
              <span className="user-email">{session?.email}</span>
              <span className="user-role-tag">
                {roleLabel}
                {session?.tenantId ? ` · Tenant ${session.tenantId.slice(0, 8)}` : ''}
              </span>
            </div>
            <button
              type="button"
              className="logout-btn"
              onClick={handleLogout}
              disabled={loggingOut}
            >
              {loggingOut ? 'Signing out...' : 'Logout'}
            </button>
          </div>
        </header>

        <main className="content">{children}</main>
      </div>
    </div>
  );
}
