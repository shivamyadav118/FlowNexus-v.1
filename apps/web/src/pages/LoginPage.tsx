import React, { useEffect, useState } from 'react';
import { Navigate, useNavigate, useSearchParams } from 'react-router-dom';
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
  const [searchParams] = useSearchParams();
  const urlResetToken = (searchParams.get('token') ?? searchParams.get('resetToken') ?? '').trim();

  const [view, setView] = useState<OrgLoginView>(() => (urlResetToken ? 'RESET_PASSWORD' : 'IDENTIFY_ORG'));
  const [orgCode, setOrgCode] = useState('');
  const [identifiedOrg, setIdentifiedOrg] = useState<IdentifyOrganizationResponse | null>(null);
  const [userId, setUserId] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [resetToken, setResetToken] = useState(urlResetToken);
  const [newPassword, setNewPassword] = useState('');
  const [confirmNewPassword, setConfirmNewPassword] = useState('');
  const [notice, setNotice] = useState<string | null>(() =>
    urlResetToken ? 'Reset link verified. Enter and confirm your new password below.' : null
  );
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  useEffect(() => {
    if (urlResetToken) {
      setResetToken(urlResetToken);
      setView('RESET_PASSWORD');
      setNotice('Reset link verified. Enter and confirm your new password below.');
      setError(null);
    }
  }, [urlResetToken]);

  if (isAuthenticated && session?.scope === 'TENANT' && !urlResetToken) {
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
    if (newPassword !== confirmNewPassword) {
      setError('New password and confirmation do not match.');
      return;
    }
    setSubmitting(true);
    try {
      await resetPassword(resetToken.trim(), newPassword);
      setNotice('Password updated successfully. You may now sign in with your new password.');
      setPassword('');
      setResetToken('');
      setNewPassword('');
      setConfirmNewPassword('');
      setView(identifiedOrg ? 'CREDENTIALS' : 'IDENTIFY_ORG');
      if (urlResetToken) {
        navigate('/login', { replace: true });
      }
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
            <label htmlFor="login-org-code" className="form-field">
              <span>Organization ID</span>
              <input
                id="login-org-code"
                name="orgCode"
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

            <label htmlFor="login-user-id" className="form-field">
              <span>User ID</span>
              <input
                id="login-user-id"
                name="userId"
                type="text"
                value={userId}
                onChange={(e) => setUserId(e.target.value)}
                placeholder="USR-XXXXXXXXXX"
                required
                autoComplete="username"
              />
            </label>

            <label htmlFor="login-password" className="form-field">
              <span>Password</span>
              <input
                id="login-password"
                name="password"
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

            <label htmlFor="forgot-email" className="form-field">
              <span>Work Email</span>
              <input
                id="forgot-email"
                name="forgotEmail"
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

        {view === 'RESET_PASSWORD' && (
          <form onSubmit={handleResetPassword} className="login-form">
            {notice && <div className="login-notice">{notice}</div>}

            {!urlResetToken && (
              <label htmlFor="reset-token" className="form-field">
                <span>Reset Token</span>
                <input
                  id="reset-token"
                  name="resetToken"
                  type="text"
                  value={resetToken}
                  onChange={(e) => setResetToken(e.target.value)}
                  placeholder="Paste reset token"
                  required
                />
              </label>
            )}

            <label htmlFor="reset-new-password" className="form-field">
              <span>New Password</span>
              <input
                id="reset-new-password"
                name="newPassword"
                type="password"
                value={newPassword}
                onChange={(e) => setNewPassword(e.target.value)}
                placeholder="Enter new password"
                minLength={8}
                required
              />
            </label>

            <label htmlFor="reset-confirm-password" className="form-field">
              <span>Confirm New Password</span>
              <input
                id="reset-confirm-password"
                name="confirmNewPassword"
                type="password"
                value={confirmNewPassword}
                onChange={(e) => setConfirmNewPassword(e.target.value)}
                placeholder="Re-enter new password"
                minLength={8}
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
              <button
                type="button"
                className="link-btn"
                onClick={() => {
                  setView(identifiedOrg ? 'CREDENTIALS' : 'IDENTIFY_ORG');
                  if (urlResetToken) {
                    navigate('/login', { replace: true });
                  }
                }}
              >
                Back to sign in
              </button>
            </div>
          </form>
        )}
      </div>
    </div>
  );
}
