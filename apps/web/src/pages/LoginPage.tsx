import React, { useState } from 'react';
import { Navigate, useNavigate } from 'react-router-dom';
import {
  ApiError,
  forgotPassword,
  identifyOrganization,
  IdentifyOrganizationResponse,
  resetPassword,
} from '../api/client';
import { useAuth } from '../context/AuthContext';

type OrgLoginView = 'IDENTIFY_ORG' | 'CREDENTIALS' | 'FORGOT_PASSWORD' | 'RESET_PASSWORD';

export function LoginPage() {
  const { session, isAuthenticated, homeRoute, loginTenant } = useAuth();
  const navigate = useNavigate();

  const [view, setView] = useState<OrgLoginView>('IDENTIFY_ORG');
  const [orgCode, setOrgCode] = useState('');
  const [identifiedOrg, setIdentifiedOrg] = useState<IdentifyOrganizationResponse | null>(null);
  const [userId, setUserId] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [resetToken, setResetToken] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [notice, setNotice] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  if (isAuthenticated && session?.scope === 'TENANT') {
    return <Navigate to={homeRoute} replace />;
  }

  const handleIdentifyOrg = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    setNotice(null);
    setSubmitting(true);
    try {
      const org = await identifyOrganization(orgCode.trim());
      setIdentifiedOrg(org);
      setView('CREDENTIALS');
    } catch (err) {
      setError(err instanceof ApiError || err instanceof Error ? err.message : 'Organization not found or inactive.');
    } finally {
      setSubmitting(false);
    }
  };

  const handleCredentialsSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!identifiedOrg) {
      setView('IDENTIFY_ORG');
      return;
    }
    setError(null);
    setNotice(null);
    setSubmitting(true);
    try {
      const targetRoute = await loginTenant(identifiedOrg.tenantId, userId, password);
      navigate(targetRoute, { replace: true });
    } catch (err) {
      if (err instanceof ApiError && err.status === 403) {
        setError(err.message);
        setNotice('Need a new verification link? Visit /verify-email with your Organization Code and Work Email.');
      } else {
        setError(err instanceof ApiError || err instanceof Error ? err.message : 'Unable to sign in.');
      }
    } finally {
      setSubmitting(false);
    }
  };

  const handleForgotPassword = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!identifiedOrg) return;
    setError(null);
    setSubmitting(true);
    try {
      const res = await forgotPassword(identifiedOrg.orgCode, email.trim());
      setNotice(res.message);
      setView('RESET_PASSWORD');
    } catch (err) {
      setError(err instanceof ApiError || err instanceof Error ? err.message : 'Unable to request password reset.');
    } finally {
      setSubmitting(false);
    }
  };

  const handleResetPassword = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    setSubmitting(true);
    try {
      await resetPassword(resetToken.trim(), newPassword);
      setNotice('Password updated. You may now sign in with your new password.');
      setPassword('');
      setResetToken('');
      setNewPassword('');
      setView('CREDENTIALS');
    } catch (err) {
      setError(err instanceof ApiError || err instanceof Error ? err.message : 'Invalid or expired reset token.');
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
            <h1 className="login-title">FlowNexus</h1>
            <p className="login-subtitle">Organization Workspace Sign In</p>
          </div>
        </div>

        {view === 'IDENTIFY_ORG' && (
          <form onSubmit={handleIdentifyOrg} className="login-form">
            <label className="form-field">
              <span>Organization ID</span>
              <input
                type="text"
                value={orgCode}
                onChange={(e) => setOrgCode(e.target.value.toUpperCase())}
                placeholder="e.g. ORG-8F2K9P1A"
                required
                autoComplete="organization"
              />
            </label>

            {error && (
              <div className="login-error" role="alert">
                {error}
              </div>
            )}

            <button type="submit" className="login-submit" disabled={submitting}>
              {submitting ? 'Verifying...' : 'Continue'}
            </button>
          </form>
        )}

        {view === 'CREDENTIALS' && identifiedOrg && (
          <form onSubmit={handleCredentialsSubmit} className="login-form">
            <div className="org-banner">
              <div>
                <div className="org-banner-name">{identifiedOrg.name}</div>
                <div className="org-banner-code">{identifiedOrg.orgCode}</div>
              </div>
              <button
                type="button"
                className="link-btn"
                onClick={() => {
                  setIdentifiedOrg(null);
                  setError(null);
                  setNotice(null);
                  setView('IDENTIFY_ORG');
                }}
              >
                Change
              </button>
            </div>

            <label className="form-field">
              <span>User ID</span>
              <input
                type="text"
                value={userId}
                onChange={(e) => setUserId(e.target.value)}
                placeholder="USR-XXXXXXXXXX"
                required
                autoComplete="username"
              />
            </label>

            <label className="form-field">
              <span>Password</span>
              <input
                type="password"
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                placeholder="Enter your password"
                required
                autoComplete="current-password"
              />
            </label>

            {notice && <div className="login-notice">{notice}</div>}
            {error && (
              <div className="login-error" role="alert">
                {error}
              </div>
            )}

            <button type="submit" className="login-submit" disabled={submitting}>
              {submitting ? 'Authenticating...' : 'Sign In'}
            </button>

            <div className="login-footer-links">
              <button
                type="button"
                className="link-btn"
                onClick={() => {
                  setError(null);
                  setNotice(null);
                  setView('FORGOT_PASSWORD');
                }}
              >
                Forgot password?
              </button>
            </div>
          </form>
        )}

        {view === 'FORGOT_PASSWORD' && identifiedOrg && (
          <form onSubmit={handleForgotPassword} className="login-form">
            <div className="org-banner">
              <div>
                <div className="org-banner-name">{identifiedOrg.name}</div>
                <div className="org-banner-code">{identifiedOrg.orgCode}</div>
              </div>
              <button type="button" className="link-btn" onClick={() => setView('CREDENTIALS')}>
                Back to sign in
              </button>
            </div>

            <label className="form-field">
              <span>Work Email</span>
              <input
                type="email"
                value={email}
                onChange={(e) => setEmail(e.target.value)}
                placeholder="name@company.com"
                required
              />
            </label>

            {error && (
              <div className="login-error" role="alert">
                {error}
              </div>
            )}

            <button type="submit" className="login-submit" disabled={submitting}>
              {submitting ? 'Sending...' : 'Request Password Reset'}
            </button>
          </form>
        )}

        {view === 'RESET_PASSWORD' && identifiedOrg && (
          <form onSubmit={handleResetPassword} className="login-form">
            {notice && <div className="login-notice">{notice}</div>}

            <label className="form-field">
              <span>Reset Token</span>
              <input
                type="text"
                value={resetToken}
                onChange={(e) => setResetToken(e.target.value)}
                placeholder="Paste reset token"
                required
              />
            </label>

            <label className="form-field">
              <span>New Password</span>
              <input
                type="password"
                value={newPassword}
                onChange={(e) => setNewPassword(e.target.value)}
                placeholder="Enter new password"
                required
              />
            </label>

            {error && (
              <div className="login-error" role="alert">
                {error}
              </div>
            )}

            <button type="submit" className="login-submit" disabled={submitting}>
              {submitting ? 'Updating...' : 'Set New Password'}
            </button>

            <div className="login-footer-links">
              <button type="button" className="link-btn" onClick={() => setView('CREDENTIALS')}>
                Back to sign in
              </button>
            </div>
          </form>
        )}
      </div>
    </div>
  );
}
