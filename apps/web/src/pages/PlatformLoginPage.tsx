import React, { useState } from 'react';
import { Link, Navigate, useNavigate } from 'react-router-dom';
import { ApiError } from '../api/client';
import { useAuth } from '../context/AuthContext';

export function PlatformLoginPage() {
  const { session, isAuthenticated, homeRoute, loginPlatform } = useAuth();
  const navigate = useNavigate();

  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  if (isAuthenticated && session?.scope === 'PLATFORM') {
    return <Navigate to={homeRoute} replace />;
  }

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    setSubmitting(true);
    try {
      const targetRoute = await loginPlatform(email, password);
      navigate(targetRoute, { replace: true });
    } catch (err) {
      setError(
        err instanceof ApiError || err instanceof Error
          ? err.message
          : 'Unable to authenticate Platform Super Admin credentials.'
      );
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="login-shell">
      <div className="login-card">
        <div className="login-header">
          <div className="brand-badge">F</div>
          <div>
            <h1 className="login-title">FlowNexus Platform</h1>
            <p className="login-subtitle">Super Admin Control Plane</p>
          </div>
        </div>

        <form onSubmit={handleSubmit} className="login-form">
          <label htmlFor="platform-email" className="form-field">
            <span>Platform Admin Email</span>
            <input
              id="platform-email"
              name="email"
              type="email"
              value={email}
              onChange={(e) => setEmail(e.target.value)}
              placeholder="superadmin@flownexus.io"
              required
              autoComplete="email"
            />
          </label>

          <label htmlFor="platform-password" className="form-field">
            <span>Password</span>
            <input
              id="platform-password"
              name="password"
              type="password"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              placeholder="Enter your password"
              required
              autoComplete="current-password"
            />
          </label>

          {error && (
            <div className="login-error" role="alert">
              {error}
            </div>
          )}

          <button type="submit" className="login-submit" disabled={submitting}>
            {submitting ? 'Authenticating...' : 'Sign In to Platform Console'}
          </button>

          <div className="login-footer-links">
            <Link to="/login" className="link-btn">
              Organization Workspace Sign In
            </Link>
          </div>
        </form>
      </div>
    </div>
  );
}
