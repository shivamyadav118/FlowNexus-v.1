import React, { useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { acceptEmployeeInvitation, ApiError } from '../api/client';

export function AcceptInvitationPage() {
  const [searchParams] = useSearchParams();
  const token = (searchParams.get('token') ?? '').trim();

  const [password, setPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [showPassword, setShowPassword] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [accepted, setAccepted] = useState<{ email: string; displayName: string; status: string } | null>(null);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    if (!token) {
      setError('Missing invitation token. Please open the complete invitation link from your email.');
      return;
    }
    if (password.length < 8 || password.length > 72) {
      setError('Password must be between 8 and 72 characters.');
      return;
    }
    if (password !== confirmPassword) {
      setError('Passwords do not match.');
      return;
    }

    setSubmitting(true);
    try {
      const res = await acceptEmployeeInvitation(token, password);
      setAccepted(res);
      setPassword('');
      setConfirmPassword('');
    } catch (err) {
      if (err instanceof ApiError) {
        setError(err.message || 'Unable to accept invitation.');
      } else {
        setError('Unable to reach the server. Please try again.');
      }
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
            <p className="login-subtitle">Accept Workspace Invitation</p>
          </div>
        </div>

        {!token ? (
          <div className="login-form">
            <div className="login-error" role="alert">
              Missing invitation token. Please open the complete invitation link from your email.
            </div>
            <Link to="/login" className="login-submit" style={{ textAlign: 'center', textDecoration: 'none' }}>
              Go to Sign In
            </Link>
          </div>
        ) : accepted ? (
          <div className="login-form">
            <div className="login-notice" role="status">
              Welcome <strong>{accepted.displayName}</strong>! Your account ({accepted.email}) is now{' '}
              <strong>{accepted.status}</strong>.
            </div>
            <Link to="/login" className="login-submit" style={{ textAlign: 'center', textDecoration: 'none' }}>
              Sign In to Workspace
            </Link>
          </div>
        ) : (
          <form onSubmit={handleSubmit} className="login-form">
            <label htmlFor="invite-create-password" className="form-field">
              <span>Create Password</span>
              <div style={{ display: 'flex', gap: '0.5rem', alignItems: 'center' }}>
                <input
                  id="invite-create-password"
                  name="password"
                  type={showPassword ? 'text' : 'password'}
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                  placeholder="Minimum 8 characters"
                  required
                  minLength={8}
                  maxLength={72}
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

            <label htmlFor="invite-confirm-password" className="form-field">
              <span>Confirm Password</span>
              <input
                id="invite-confirm-password"
                name="confirmPassword"
                type={showPassword ? 'text' : 'password'}
                value={confirmPassword}
                onChange={(e) => setConfirmPassword(e.target.value)}
                placeholder="Re-enter your password"
                required
                minLength={8}
                maxLength={72}
                autoComplete="new-password"
              />
            </label>

            {error && (
              <div className="login-error" role="alert">
                {error}
              </div>
            )}

            <button type="submit" className="login-submit" disabled={submitting}>
              {submitting ? 'Activating Account...' : 'Accept Invitation & Activate'}
            </button>
          </form>
        )}
      </div>
    </div>
  );
}
