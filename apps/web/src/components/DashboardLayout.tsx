import React, { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { useAuth } from '../context/AuthContext';

export interface NavItem {
  id: string;
  label: string;
  badge?: string | number;
  group?: 'WORKSPACE' | 'OPERATIONS' | 'ADMINISTRATION';
}

interface DashboardLayoutProps {
  roleLabel: string;
  navItems: NavItem[];
  activeSection?: string;
  onSelectSection?: (id: string) => void;
  searchQuery?: string;
  onSearchChange?: (q: string) => void;
  children: React.ReactNode;
}

export function DashboardLayout({
  roleLabel,
  navItems,
  activeSection,
  onSelectSection,
  searchQuery,
  onSearchChange,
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

  const groups: Array<'WORKSPACE' | 'OPERATIONS' | 'ADMINISTRATION'> = [
    'WORKSPACE',
    'OPERATIONS',
    'ADMINISTRATION',
  ];
  const hasGroups = navItems.some((i) => i.group);

  const renderButton = (item: NavItem) => {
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
        className={currentSection === item.id ? 'active' : ''}
        onClick={() => handleSelect(item.id)}
      >
        <span>{item.label}</span>
        {showBadge && <span className="badge-pill">{item.badge}</span>}
      </button>
    );
  };

  const initials = (session?.email?.[0] ?? roleLabel[0] ?? 'F').toUpperCase();

  return (
    <div className="fn-shell">
      <aside className="fn-side">
        <div className="fn-brand">
          Flow<b>Nexus</b>
        </div>

        {hasGroups ? (
          groups.map((group) => {
            const items = navItems.filter((i) => (i.group ?? 'WORKSPACE') === group);
            if (items.length === 0) return null;
            return (
              <div key={group}>
                <div className="fn-nav-label">{group}</div>
                <nav className="fn-nav" aria-label={`${group} navigation`}>
                  {items.map(renderButton)}
                </nav>
              </div>
            );
          })
        ) : (
          <nav className="fn-nav" aria-label={`${roleLabel} navigation`}>
            {navItems.map(renderButton)}
          </nav>
        )}
      </aside>

      <div style={{ display: 'flex', flexDirection: 'column', minWidth: 0 }}>
        <header className="fn-top">
          {onSearchChange ? (
            <input
              id="fn-global-search"
              name="globalSearch"
              aria-label="Search tasks, employees, orders"
              className="fn-search"
              placeholder="Search tasks, employees, orders..."
              value={searchQuery ?? ''}
              onChange={(e) => onSearchChange(e.target.value)}
            />
          ) : (
            <div style={{ fontSize: 15, fontWeight: 700, color: 'var(--fn-ink)' }}>
              {navItems.find((i) => i.id === currentSection)?.label ?? roleLabel}
            </div>
          )}

          <div className="fn-profile">
            <div className="user-meta">
              <span className="user-email">{session?.email ?? 'Authenticated User'}</span>
              <span className="user-role-tag">{roleLabel}</span>
            </div>
            <div className="fn-avatar" title={session?.email ?? roleLabel}>
              {initials}
            </div>
            <button
              type="button"
              className="fn-btn fn-btn-small"
              onClick={() => void handleLogout()}
              disabled={loggingOut}
            >
              {loggingOut ? 'Signing out...' : 'Logout'}
            </button>
          </div>
        </header>

        <main className="fn-main">{children}</main>
      </div>
    </div>
  );
}
