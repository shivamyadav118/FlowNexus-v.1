import React, { useEffect, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import {
  ApiError,
  resendVerificationEmail,
  verifyEmail,
  VerifyEmailResponse,
} from '../api/client';

type VerifyViewState = 'PENDING' | 'PROCESSING' | 'SUCCESS' | 'FAILED';

function mapVerificationError(err: unknown): string {
  if (err instanceof ApiError) {
    if (err.status === 404) {
      return 'This verification link is invalid or does not exist.';
    }
    if (err.status === 409) {
      return err.message || 'This verification link has expired or has already been used.';
    }
    if (err.status === 429) {
      return err.message || 'Too many requests. Please wait a moment before trying again.';
    }
    if (err.status === 400) {
      return err.message || 'Verification token is missing or invalid.';
    }
    return 'Unable to verify your email address right now.';
  }
  return 'Unable to reach the server. Please try again.';
}

export function VerifyEmailPage() {
  const [searchParams] = useSearchParams();
  const token = (searchParams.get('token') ?? '').trim();

  const [viewState, setViewState] = useState<VerifyViewState>(token ? 'PROCESSING' : 'PENDING');
  const [result, setResult] = useState<VerifyEmailResponse | null>(null);
  const [error, setError] = useState<string | null>(null);

  const [orgCode, setOrgCode] = useState((searchParams.get('orgCode') ?? '').trim().toUpperCase());
  const [email, setEmail] = useState((searchParams.get('email') ?? '').trim());
  const [resending, setResending] = useState(false);
  const [resendNotice, setResendNotice] = useState<string | null>(null);
  const [resendError, setResendError] = useState<string | null>(null);

  useEffect(() => {
    if (!token) {
      setViewState('PENDING');
      return;
    }

    let cancelled = false;
    async function runVerification() {
      setViewState('PROCESSING');
      setError(null);
      try {
        const res = await verifyEmail(token);
        if (!cancelled) {
          setResult(res);
          setViewState('SUCCESS');
        }
      } catch (err) {
        if (!cancelled) {
          setError(mapVerificationError(err));
          setViewState('FAILED');
        }
      }
    }

    runVerification();
    return () => {
      cancelled = true;
    };
  }, [token]);

  const handleResend = async (e: React.FormEvent) => {
    e.preventDefault();
    setResendNotice(null);
    setResendError(null);
    setResending(true);
    try {
      const res = await resendVerificationEmail(orgCode.trim(), email.trim());
      setResendNotice(res.message);
    } catch (err) {
      setResendError(mapVerificationError(err));
    } finally {
      setResending(false);
    }
  };

  return (
    <div className="login-shell">
      <div className="login-card">
        <div className="login-header">
          <div className="brand-badge">F</div>
          <div>
            <h1 className="login-title">FlowNexus</h1>
            <p className="login-subtitle">Email Address Verification</p>
          </div>
        </div>

        {viewState === 'PROCESSING' && (
          <div className="login-form">
            <p className="muted-copy">Verifying your email address...</p>
          </div>
        )}

        {viewState === 'SUCCESS' && result && (
          <div className="login-form">
            <div className="login-notice" role="status">
              Your email <strong>{result.email}</strong> ({result.orgCode}) has been verified.
            </div>
            <Link to="/login" className="login-submit" style={{ textAlign: 'center', textDecoration: 'none' }}>
              Continue to Sign In
            </Link>
          </div>
        )}

        {viewState === 'PENDING' && (
          <div className="login-form">
            <div className="org-banner">
              <div>
                <div className="org-banner-name">Check your email</div>
                <div className="org-banner-code">
                  Open the verification link sent to your inbox to verify your email address.
                </div>
              </div>
            </div>
          </div>
        )}

        {viewState === 'FAILED' && (
          <div className="login-form" style={{ marginBottom: 16 }}>
            <div className="login-error" role="alert">
              {error ?? 'Email verification failed or the link has expired.'}
            </div>
          </div>
        )}

        {(viewState === 'PENDING' || viewState === 'FAILED') && (
          <form onSubmit={handleResend} className="login-form" style={{ marginTop: 12 }}>
            <p className="muted-copy">Need a new verification link?</p>
            <label htmlFor="verify-org-code" className="form-field">
              <span>Organization Code</span>
              <input
                id="verify-org-code"
                name="orgCode"
                type="text"
                value={orgCode}
                onChange={(e) => setOrgCode(e.target.value.toUpperCase())}
                placeholder="e.g. ORG-8F2K9P1A"
                required
              />
            </label>
            <label htmlFor="verify-email" className="form-field">
              <span>Work Email</span>
              <input
                id="verify-email"
                name="email"
                type="email"
                value={email}
                onChange={(e) => setEmail(e.target.value)}
                placeholder="name@company.com"
                required
              />
            </label>
            {resendNotice && <div className="login-notice">{resendNotice}</div>}
            {resendError && <div className="login-error">{resendError}</div>}
            <button type="submit" className="login-submit" disabled={resending}>
              {resending ? 'Sending...' : 'Resend Verification Email'}
            </button>
            <div className="login-footer-links">
              <Link to="/login" className="link-btn">Back to Sign In</Link>
            </div>
          </form>
        )}
      </div>
    </div>
  );
}
