import React, { useEffect, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import {
  ApiError,
  CompletedOrganizationActivationResponse,
  completeOrganizationActivation,
  OrganizationActivationValidationResponse,
  validateOrganizationActivation,
} from '../api/client';

type ActivationViewState = 'LOADING' | 'READY' | 'SUCCESS' | 'INVALID';

function mapFriendlyActivationError(err: unknown): string {
  if (err instanceof ApiError) {
    if (err.status === 404) {
      return 'This activation link is invalid or does not exist.';
    }
    if (err.status === 409) {
      return err.message || 'This activation link is no longer valid.';
    }
    if (err.status === 429) {
      return 'Too many attempts. Please wait a minute and try again.';
    }
    if (err.status === 400) {
      return err.message || 'Please check your password and try again.';
    }
    return 'Unable to process organization activation right now.';
  }
  return 'Unable to reach the server. Please try again.';
}

export function ActivateOrganizationPage() {
  const [searchParams] = useSearchParams();
  const token = (searchParams.get('token') ?? '').trim();

  const [viewState, setViewState] = useState<ActivationViewState>('LOADING');
  const [validation, setValidation] = useState<OrganizationActivationValidationResponse | null>(null);
  const [completed, setCompleted] = useState<CompletedOrganizationActivationResponse | null>(null);
  const [showCustomPasswordForm, setShowCustomPasswordForm] = useState(false);
  const [password, setPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [showPassword, setShowPassword] = useState(false);
  const [showConfirmPassword, setShowConfirmPassword] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const handleOneClickVerify = async () => {
    setError(null);
    setSubmitting(true);
    try {
      const res = await completeOrganizationActivation(token);
      setCompleted(res);
      setViewState('SUCCESS');
    } catch (err) {
      setError(mapFriendlyActivationError(err));
    } finally {
      setSubmitting(false);
    }
  };

  useEffect(() => {
    let cancelled = false;

    async function verifyToken() {
      if (!token) {
        setError('Missing activation token. Please open the complete activation link from your email.');
        setViewState('INVALID');
        return;
      }

      setViewState('LOADING');
      setError(null);
      try {
        const res = await validateOrganizationActivation(token);
        if (!cancelled) {
          setValidation(res);
          setViewState('READY');
        }
      } catch (err) {
        if (!cancelled) {
          setError(mapFriendlyActivationError(err));
          setViewState('INVALID');
        }
      }
    }

    verifyToken();
    return () => {
      cancelled = true;
    };
  }, [token]);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);

    if (password.trim().length === 0) {
      setError('Password is required.');
      return;
    }
    if (password.length < 8 || password.length > 128) {
      setError('Password must be between 8 and 128 characters.');
      return;
    }
    if (password !== confirmPassword) {
      setError('Passwords do not match.');
      return;
    }

    setSubmitting(true);
    try {
      const res = await completeOrganizationActivation(token, password);
      setCompleted(res);
      setPassword('');
      setConfirmPassword('');
      setViewState('SUCCESS');
    } catch (err) {
      setError(mapFriendlyActivationError(err));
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
            <p className="login-subtitle">Organization Admin Activation</p>
          </div>
        </div>

        {viewState === 'LOADING' && (
          <div className="login-form">
            <p className="muted-copy">Validating your activation link...</p>
          </div>
        )}

        {viewState === 'INVALID' && (
          <div className="login-form">
            <div className="login-error" role="alert">
              {error ?? 'This activation link is invalid or expired.'}
            </div>
            <Link to="/login" className="login-submit" style={{ textAlign: 'center', textDecoration: 'none' }}>
              Go to Sign In
            </Link>
          </div>
        )}

        {viewState === 'READY' && validation && (
          <div className="login-form">
            <div className="org-banner">
              <div>
                <div className="org-banner-name">{validation.organizationName}</div>
                <div className="org-banner-code">
                  {validation.orgCode} · {validation.adminEmail}
                </div>
              </div>
            </div>

            {error && (
              <div className="login-error" role="alert">
                {error}
              </div>
            )}

            <button
              type="button"
              className="login-submit"
              disabled={submitting}
              onClick={() => void handleOneClickVerify()}
            >
              {submitting ? 'Verifying & Activating...' : 'Verify Email & Activate Organization'}
            </button>

            <div style={{ textAlign: 'center', marginTop: '0.25rem' }}>
              <button
                type="button"
                className="link-btn"
                onClick={() => setShowCustomPasswordForm((prev) => !prev)}
              >
                {showCustomPasswordForm ? 'Hide custom password' : 'Or set a custom password now (optional)'}
              </button>
            </div>

            {showCustomPasswordForm && (
              <form onSubmit={handleSubmit} className="login-form" style={{ marginTop: '0.5rem' }}>
                <label className="form-field">
                  <span>New Password</span>
                  <div style={{ display: 'flex', gap: '0.5rem', alignItems: 'center' }}>
                    <input
                      type={showPassword ? 'text' : 'password'}
                      value={password}
                      onChange={(e) => setPassword(e.target.value)}
                      placeholder="Minimum 8 characters"
                      required
                      minLength={8}
                      maxLength={128}
                      autoComplete="new-password"
                      style={{ flex: 1 }}
                    />
                    <button
                      type="button"
                      className="link-btn"
                      onClick={() => setShowPassword((prev) => !prev)}
                    >
                      {showPassword ? 'Hide' : 'Show'}
                    </button>
                  </div>
                </label>

                <label className="form-field">
                  <span>Confirm Password</span>
                  <div style={{ display: 'flex', gap: '0.5rem', alignItems: 'center' }}>
                    <input
                      type={showConfirmPassword ? 'text' : 'password'}
                      value={confirmPassword}
                      onChange={(e) => setConfirmPassword(e.target.value)}
                      placeholder="Re-enter your password"
                      required
                      minLength={8}
                      maxLength={128}
                      autoComplete="new-password"
                      style={{ flex: 1 }}
                    />
                    <button
                      type="button"
                      className="link-btn"
                      onClick={() => setShowConfirmPassword((prev) => !prev)}
                    >
                      {showConfirmPassword ? 'Hide' : 'Show'}
                    </button>
                  </div>
                </label>

                <button type="submit" className="login-submit" disabled={submitting}>
                  {submitting ? 'Activating Organization...' : 'Set Password & Activate'}
                </button>
              </form>
            )}
          </div>
        )}

        {viewState === 'SUCCESS' && completed && (
          <div className="login-form">
            <div className="login-notice" role="status">
              <strong>{completed.organizationName}</strong> ({completed.orgCode}) is now{' '}
              <strong>{completed.status}</strong>. Your email ({completed.adminEmail}) is verified and your workspace is active.
              {completed.adminUserCode && (
                <div style={{ marginTop: '0.5rem' }}>
                  <strong>User ID:</strong> <code>{completed.adminUserCode}</code>
                </div>
              )}
              {completed.temporaryPassword && (
                <div style={{ marginTop: '0.35rem' }}>
                  <strong>Temporary Password:</strong> <code>{completed.temporaryPassword}</code>
                  <div style={{ fontSize: '0.8rem', opacity: 0.85, marginTop: '0.25rem' }}>
                    Save this password to sign in (you can change it anytime via Forgot Password).
                  </div>
                </div>
              )}
            </div>
            <Link to="/login" className="login-submit" style={{ textAlign: 'center', textDecoration: 'none' }}>
              Sign In to Workspace
            </Link>
          </div>
        )}
      </div>
    </div>
  );
}
