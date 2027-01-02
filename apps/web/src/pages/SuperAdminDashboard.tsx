import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import {
  activatePlatformEmergencySupportAccess,
  activatePlatformOrganization,
  ApiError,
  AuditEventItem,
  BillingStatus,
  configureOrganizationSubscription,
  createPlatformOrganization,
  fetchPlatformAuditEvents,
  fetchPlatformHealth,
  fetchPlatformOrganizationDetail,
  fetchPlatformOrganizationManagementOverview,
  fetchPlatformOrganizations,
  fetchPlatformOrganizationSubscription,
  fetchPlatformSupportSessions,
  fetchPlatformSupportTenantSummary,
  fetchSuperAdminSummary,
  OrganizationDetail,
  setPlatformOrganizationAdminPassword,
  OrganizationManagementOverview,
  OrganizationStatus,
  OrganizationSummary,
  PageResponse,
  requestPlatformNormalSupportAccess,
  resendPlatformOrganizationActivation,
  reviewPlatformSupportAudit,
  SuperAdminSummary,
  SupportAccessSessionItem,
  suspendPlatformOrganization,
  updatePlatformOrganizationProfile,
} from '../api/client';
import { useAuth } from '../context/AuthContext';

type SuperAdminTab = 'overview' | 'organizations' | 'subscriptions' | 'support' | 'audit' | 'health';

function formatDate(value?: string | null): string {
  if (!value) return '—';
  const d = new Date(value);
  return Number.isNaN(d.getTime()) ? '—' : d.toLocaleString();
}

function getInitials(name: string): string {
  const parts = name.trim().split(/\s+/).filter(Boolean);
  if (parts.length === 0) return 'FN';
  if (parts.length === 1) return parts[0].slice(0, 2).toUpperCase();
  return (parts[0][0] + parts[1][0]).toUpperCase();
}

function inferSeverity(action: string): 'INFO' | 'WARN' | 'CRITICAL' | 'SECURITY' {
  const u = action.toUpperCase();
  if (u.includes('SUSPEND') || u.includes('EMERGENCY') || u.includes('FAIL') || u.includes('REVOKE')) return 'CRITICAL';
  if (u.includes('LOGIN') || u.includes('AUTH') || u.includes('SUPPORT') || u.includes('KEY')) return 'SECURITY';
  if (u.includes('RESEND') || u.includes('REJECT')) return 'WARN';
  return 'INFO';
}

function statusBadge(status: OrganizationStatus) {
  if (status === 'ACTIVE') {
    return (
      <span className="inline-flex items-center gap-1.5 px-2.5 py-0.5 rounded-full text-[11px] font-semibold bg-emerald-500/15 text-emerald-400 border border-emerald-500/30">
        <span className="w-1.5 h-1.5 rounded-full bg-emerald-400" />
        ACTIVE
      </span>
    );
  }
  if (status === 'PENDING_ACTIVATION') {
    return (
      <span className="inline-flex items-center gap-1.5 px-2.5 py-0.5 rounded-full text-[11px] font-semibold bg-blue-500/15 text-blue-400 border border-blue-500/30">
        <span className="w-1.5 h-1.5 rounded-full bg-blue-400 sa-pulse-amber" />
        PENDING_ACTIVATION
      </span>
    );
  }
  return (
    <span className="inline-flex items-center gap-1.5 px-2.5 py-0.5 rounded-full text-[11px] font-semibold bg-rose-500/15 text-rose-400 border border-rose-500/30">
      <span className="w-1.5 h-1.5 rounded-full bg-rose-400" />
      SUSPENDED
    </span>
  );
}

function severityBadge(sev: 'INFO' | 'WARN' | 'CRITICAL' | 'SECURITY') {
  const map: Record<string, string> = {
    INFO: 'bg-blue-500/15 text-blue-400 border-blue-500/30',
    WARN: 'bg-amber-500/15 text-amber-300 border-amber-500/30',
    CRITICAL: 'bg-rose-500/15 text-rose-400 border-rose-500/30',
    SECURITY: 'bg-purple-500/15 text-purple-300 border-purple-500/30',
  };
  return (
    <span className={`inline-block px-2 py-0.5 rounded text-[10px] font-mono font-semibold border ${map[sev]}`}>
      {sev}
    </span>
  );
}

function formatShortTenantId(orgName?: string | null, adminName?: string | null, rawTenantId?: string | null): string {
  const cleanAlphaNum = (val?: string | null) => (val ?? '').replace(/[^a-zA-Z0-9]/g, '').toUpperCase();
  const orgPart = (cleanAlphaNum(orgName) + 'FN').slice(0, 2);
  const adminPart = (cleanAlphaNum(adminName) + cleanAlphaNum(orgName) + 'AD').slice(0, 2);
  const idChars = cleanAlphaNum(rawTenantId);
  const digitChar = idChars.match(/[0-9]/)?.[0] ?? idChars.slice(0, 1) ?? '1';
  return `${orgPart}${adminPart}${digitChar}`.slice(0, 5);
}

const COUNTRY_OPTIONS: Array<{ name: string; defaultTimezone: string }> = [
  { name: 'India', defaultTimezone: 'Asia/Kolkata' },
  { name: 'United States', defaultTimezone: 'America/New_York' },
  { name: 'United Kingdom', defaultTimezone: 'Europe/London' },
  { name: 'Germany', defaultTimezone: 'Europe/Berlin' },
  { name: 'Japan', defaultTimezone: 'Asia/Tokyo' },
  { name: 'Singapore', defaultTimezone: 'Asia/Singapore' },
  { name: 'United Arab Emirates', defaultTimezone: 'Asia/Dubai' },
  { name: 'Canada', defaultTimezone: 'America/Toronto' },
  { name: 'Australia', defaultTimezone: 'Australia/Sydney' },
  { name: 'France', defaultTimezone: 'Europe/Paris' },
  { name: 'Netherlands', defaultTimezone: 'Europe/Amsterdam' },
  { name: 'South Korea', defaultTimezone: 'Asia/Seoul' },
  { name: 'Brazil', defaultTimezone: 'America/Sao_Paulo' },
  { name: 'Switzerland', defaultTimezone: 'Europe/Zurich' },
  { name: 'Sweden', defaultTimezone: 'Europe/Stockholm' },
  { name: 'Saudi Arabia', defaultTimezone: 'Asia/Riyadh' },
];

const TIMEZONE_OPTIONS: Array<{ value: string; label: string }> = [
  { value: 'Asia/Kolkata', label: 'India — IST (Asia/Kolkata, UTC+05:30)' },
  { value: 'America/New_York', label: 'United States Eastern (America/New_York, UTC-05:00)' },
  { value: 'America/Chicago', label: 'United States Central (America/Chicago, UTC-06:00)' },
  { value: 'America/Los_Angeles', label: 'United States Pacific (America/Los_Angeles, UTC-08:00)' },
  { value: 'Europe/London', label: 'United Kingdom — GMT/BST (Europe/London, UTC+00:00)' },
  { value: 'Europe/Berlin', label: 'Germany — CET (Europe/Berlin, UTC+01:00)' },
  { value: 'Europe/Paris', label: 'France — CET (Europe/Paris, UTC+01:00)' },
  { value: 'Europe/Amsterdam', label: 'Netherlands — CET (Europe/Amsterdam, UTC+01:00)' },
  { value: 'Europe/Zurich', label: 'Switzerland — CET (Europe/Zurich, UTC+01:00)' },
  { value: 'Europe/Stockholm', label: 'Sweden — CET (Europe/Stockholm, UTC+01:00)' },
  { value: 'Asia/Dubai', label: 'UAE — GST (Asia/Dubai, UTC+04:00)' },
  { value: 'Asia/Riyadh', label: 'Saudi Arabia — AST (Asia/Riyadh, UTC+03:00)' },
  { value: 'Asia/Singapore', label: 'Singapore — SGT (Asia/Singapore, UTC+08:00)' },
  { value: 'Asia/Tokyo', label: 'Japan — JST (Asia/Tokyo, UTC+09:00)' },
  { value: 'Asia/Seoul', label: 'South Korea — KST (Asia/Seoul, UTC+09:00)' },
  { value: 'America/Toronto', label: 'Canada Eastern (America/Toronto, UTC-05:00)' },
  { value: 'Australia/Sydney', label: 'Australia Eastern (Australia/Sydney, UTC+10:00)' },
  { value: 'America/Sao_Paulo', label: 'Brazil — BRT (America/Sao_Paulo, UTC-03:00)' },
  { value: 'UTC', label: 'UTC — Coordinated Universal Time (UTC+00:00)' },
];

const INVITATION_EXPIRY_MINUTE_OPTIONS = [15, 30, 40, 45, 60] as const;

const TAB_LABELS: Record<SuperAdminTab, string> = {
  overview: 'Platform Overview',
  organizations: 'Organizations',
  subscriptions: 'Billing & Subscriptions',
  support: 'Controlled Support Access',
  audit: 'Standardized Audit Logs',
  health: 'System Health',
};

export function SuperAdminDashboard() {
  const { session, logout } = useAuth();
  const navigate = useNavigate();

  const [activeSection, setActiveSection] = useState<SuperAdminTab>('overview');
  const [sidebarOpen, setSidebarOpen] = useState(false);
  const [summary, setSummary] = useState<SuperAdminSummary | null>(null);
  const [health, setHealth] = useState<{ status: string; scope: string } | null>(null);
  const [auditEvents, setAuditEvents] = useState<AuditEventItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  // Organizations tab state
  const [orgsPage, setOrgsPage] = useState<PageResponse<OrganizationSummary> | null>(null);
  const [orgsLoading, setOrgsLoading] = useState(false);
  const [searchTerm, setSearchTerm] = useState('');
  const [statusFilter, setStatusFilter] = useState<OrganizationStatus | ''>('');
  const [industryFilter, setIndustryFilter] = useState('');
  const [pageNumber, setPageNumber] = useState(0);
  const [busyTenantId, setBusyTenantId] = useState<string | null>(null);

  // 4-step Creation Wizard modal
  const [wizardOpen, setWizardOpen] = useState(false);
  const [wizardStep, setWizardStep] = useState<1 | 2 | 3 | 4>(1);
  const [wizardSubmitting, setWizardSubmitting] = useState(false);
  const [wizardError, setWizardError] = useState<string | null>(null);
  const [wizName, setWizName] = useState('');
  const [wizLegalName, setWizLegalName] = useState('');
  const [wizIndustry, setWizIndustry] = useState('');
  const [wizCountry, setWizCountry] = useState('');
  const [wizTimezone, setWizTimezone] = useState('UTC');
  const [wizContactEmail, setWizContactEmail] = useState('');
  const [wizAdminDisplayName, setWizAdminDisplayName] = useState('');
  const [wizAdminEmail, setWizAdminEmail] = useState('');
  const [wizExpiryHours, setWizExpiryHours] = useState(72);

  // Organization Detail / Profile Edit modal
  const [selectedOrg, setSelectedOrg] = useState<OrganizationDetail | null>(null);
  const [orgOverview, setOrgOverview] = useState<OrganizationManagementOverview | null>(null);
  const [orgOverviewLoading, setOrgOverviewLoading] = useState(false);
  const [orgModalTab, setOrgModalTab] = useState<'overview' | 'profile'>('overview');
  const [detailSaving, setDetailSaving] = useState(false);
  const [detailResending, setDetailResending] = useState(false);
  const [detailResettingPassword, setDetailResettingPassword] = useState(false);
  const [showAdminPasswordForm, setShowAdminPasswordForm] = useState(false);
  const [newAdminPassword, setNewAdminPassword] = useState('');
  const [confirmAdminPassword, setConfirmAdminPassword] = useState('');
  const [detailNotice, setDetailNotice] = useState<string | null>(null);
  const [detailError, setDetailError] = useState<string | null>(null);
  const [editName, setEditName] = useState('');
  const [editLegalName, setEditLegalName] = useState('');
  const [editIndustry, setEditIndustry] = useState('');
  const [editCountry, setEditCountry] = useState('');
  const [editTimezone, setEditTimezone] = useState('');
  const [editContactEmail, setEditContactEmail] = useState('');
  const [editAdminEmail, setEditAdminEmail] = useState('');
  const [editAdminDisplayName, setEditAdminDisplayName] = useState('');
  const [editExpiryMinutes, setEditExpiryMinutes] = useState(30);

  // Subscriptions tab
  const [subTenantId, setSubTenantId] = useState('');
  const [subPlanCode, setSubPlanCode] = useState('ENTERPRISE');
  const [subBillingStatus, setSubBillingStatus] = useState<BillingStatus>('ACTIVE');
  const [subExternalRef, setSubExternalRef] = useState('');
  const [subSaving, setSubSaving] = useState(false);
  const [subLoading, setSubLoading] = useState(false);
  const [subInvoices, setSubInvoices] = useState<Array<{
    id: string;
    invoiceNumber: string;
    periodStart: string;
    periodEnd: string;
    currency: string;
    status: string;
    createdAt: string;
  }>>([]);

  // Controlled Support Access tab
  const [supTenantId, setSupTenantId] = useState('');
  const [supMode, setSupMode] = useState<'NORMAL' | 'EMERGENCY'>('NORMAL');
  const [supReason, setSupReason] = useState('');
  const [supIncidentRef, setSupIncidentRef] = useState('');
  const [supDurationHours, setSupDurationHours] = useState(4);
  const [supBusy, setSupBusy] = useState(false);
  const [supSessions, setSupSessions] = useState<SupportAccessSessionItem[]>([]);
  const [supSummary, setSupSummary] = useState<Record<string, unknown> | null>(null);

  // Audit Log filter & drawer
  const [auditSearch, setAuditSearch] = useState('');
  const [auditSeverity, setAuditSeverity] = useState<'ALL' | 'INFO' | 'WARN' | 'CRITICAL' | 'SECURITY'>('ALL');
  const [drawerEvent, setDrawerEvent] = useState<AuditEventItem | null>(null);

  const loadOverview = useCallback(async () => {
    if (!session?.accessToken) return;
    setLoading(true);
    setError(null);
    try {
      const [sumRes, healthRes, auditRes, sessionsRes] = await Promise.all([
        fetchSuperAdminSummary(session.accessToken),
        fetchPlatformHealth(session.accessToken),
        fetchPlatformAuditEvents(session.accessToken).catch(() => [] as AuditEventItem[]),
        fetchPlatformSupportSessions(session.accessToken).catch(() => [] as SupportAccessSessionItem[]),
      ]);
      setSummary(sumRes);
      setHealth(healthRes);
      setAuditEvents(Array.isArray(auditRes) ? auditRes : []);
      setSupSessions(Array.isArray(sessionsRes) ? sessionsRes : []);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to load platform summary');
    } finally {
      setLoading(false);
    }
  }, [session?.accessToken]);

  const loadOrganizations = useCallback(async () => {
    if (!session?.accessToken) return;
    setOrgsLoading(true);
    setError(null);
    try {
      const res = await fetchPlatformOrganizations(session.accessToken, {
        search: searchTerm,
        status: statusFilter,
        industry: industryFilter,
        page: pageNumber,
        size: 10,
      });
      setOrgsPage(res);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to load organizations');
    } finally {
      setOrgsLoading(false);
    }
  }, [session?.accessToken, searchTerm, statusFilter, industryFilter, pageNumber]);

  useEffect(() => {
    void loadOverview();
  }, [loadOverview]);

  useEffect(() => {
    if (activeSection === 'overview') {
      void loadOverview();
    } else if (activeSection === 'organizations') {
      void loadOverview();
      void loadOrganizations();
    } else if (activeSection === 'subscriptions' || activeSection === 'support') {
      void loadOrganizations();
    } else if (activeSection === 'audit' || activeSection === 'health') {
      void loadOverview();
    }
  }, [activeSection, loadOverview, loadOrganizations]);

  const handleLogout = async () => {
    await logout();
    navigate('/platform-login', { replace: true });
  };

  const openWizard = () => {
    setWizardStep(1);
    setWizardError(null);
    setWizName('');
    setWizLegalName('');
    setWizIndustry('');
    setWizCountry('');
    setWizTimezone('UTC');
    setWizContactEmail('');
    setWizAdminDisplayName('');
    setWizAdminEmail('');
    setWizExpiryHours(72);
    setWizardOpen(true);
  };

  const handleCreateOrganization = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!session?.accessToken || wizardSubmitting) return;
    setWizardSubmitting(true);
    setWizardError(null);
    try {
      const created = await createPlatformOrganization(session.accessToken, {
        name: wizName.trim(),
        legalName: wizLegalName.trim() || undefined,
        industry: wizIndustry.trim() || undefined,
        country: wizCountry.trim() || undefined,
        timezone: wizTimezone.trim() || undefined,
        contactEmail: wizContactEmail.trim() || undefined,
        adminEmail: wizAdminEmail.trim(),
        adminDisplayName: wizAdminDisplayName.trim(),
        invitationExpiryHours: wizExpiryHours,
      });
      setWizardOpen(false);
      setNotice(
        `Organization "${created.name}" (${created.orgCode}) provisioned. Activation email ${created.emailDispatched ? 'dispatched' : 'queued'} to ${created.adminEmail}.`
      );
      setActiveSection('organizations');
      await Promise.all([loadOverview(), loadOrganizations()]);
    } catch (err) {
      setWizardError(err instanceof ApiError || err instanceof Error ? err.message : 'Failed to create organization.');
    } finally {
      setWizardSubmitting(false);
    }
  };

  useEffect(() => {
    if (!session?.accessToken || !subTenantId) {
      setSubInvoices([]);
      return;
    }
    let cancelled = false;
    setSubLoading(true);
    fetchPlatformOrganizationSubscription(session.accessToken, subTenantId)
      .then((res) => {
        if (cancelled) return;
        setSubPlanCode(res.subscription.planCode || 'UNCONFIGURED');
        setSubBillingStatus((res.subscription.billingStatus as BillingStatus) || 'PENDING_COMMERCIAL_MODEL');
        setSubExternalRef(res.subscription.externalCustomerRef ?? '');
        setSubInvoices(res.invoices ?? []);
      })
      .catch(() => {
        if (!cancelled) setSubInvoices([]);
      })
      .finally(() => {
        if (!cancelled) setSubLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [session?.accessToken, subTenantId]);

  const openOrgDetailModal = async (orgId: string) => {
    if (!session?.accessToken) return;
    setError(null);
    setDetailNotice(null);
    setDetailError(null);
    setOrgOverview(null);
    setOrgOverviewLoading(true);
    setOrgModalTab('overview');
    try {
      const [detail, overview] = await Promise.all([
        fetchPlatformOrganizationDetail(session.accessToken, orgId),
        fetchPlatformOrganizationManagementOverview(session.accessToken, orgId).catch(() => null),
      ]);
      setSelectedOrg(detail);
      setOrgOverview(overview);
      setEditName(detail.name);
      setEditLegalName(detail.legalName ?? '');
      setEditIndustry(detail.industry ?? '');
      setEditCountry(detail.country ?? '');
      setEditTimezone(detail.timezone ?? '');
      setEditContactEmail(detail.contactEmail ?? '');
      setEditAdminEmail(detail.adminEmail ?? detail.activation?.adminEmail ?? '');
      setEditAdminDisplayName(detail.adminDisplayName ?? detail.activation?.adminDisplayName ?? '');
      setEditExpiryMinutes((detail.invitationExpiryHours ?? 1) <= 1 ? 30 : 45);
      setShowAdminPasswordForm(false);
      setNewAdminPassword('');
      setConfirmAdminPassword('');
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to load organization details');
    } finally {
      setOrgOverviewLoading(false);
    }
  };

  const handleSaveProfile = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!session?.accessToken || !selectedOrg || detailSaving) return;
    setDetailSaving(true);
    setDetailNotice(null);
    setDetailError(null);
    setError(null);
    try {
      const updated = await updatePlatformOrganizationProfile(session.accessToken, selectedOrg.id, {
        name: editName.trim(),
        legalName: editLegalName.trim(),
        industry: editIndustry.trim(),
        country: editCountry.trim(),
        timezone: editTimezone.trim(),
        contactEmail: editContactEmail.trim(),
        adminEmail: editAdminEmail.trim() || undefined,
        adminDisplayName: editAdminDisplayName.trim() || undefined,
        invitationExpiryHours: 1,
      });
      setSelectedOrg(updated);
      setEditAdminEmail(updated.adminEmail ?? updated.activation?.adminEmail ?? '');
      setEditAdminDisplayName(updated.adminDisplayName ?? updated.activation?.adminDisplayName ?? '');
      setEditExpiryMinutes((updated.invitationExpiryHours ?? 1) <= 1 ? editExpiryMinutes : 45);
      setDetailNotice(`Profile & admin details saved for ${updated.name}.`);
      setNotice(`Updated organization & admin details for ${updated.name}.`);
      await loadOrganizations();
    } catch (err) {
      const msg = err instanceof Error ? err.message : 'Failed to update organization profile';
      setDetailError(msg);
      setError(msg);
    } finally {
      setDetailSaving(false);
    }
  };

  const handleResetAdminPassword = async () => {
    if (!session?.accessToken || !selectedOrg || detailResettingPassword) return;
    setDetailNotice(null);
    setDetailError(null);
    setError(null);
    setNotice(null);
    if (selectedOrg.status !== 'ACTIVE') {
      setDetailError('Organization must be ACTIVE before changing admin password directly.');
      return;
    }
    if (newAdminPassword.length < 8) {
      setDetailError('New password must be at least 8 characters.');
      return;
    }
    if (newAdminPassword !== confirmAdminPassword) {
      setDetailError('New password and confirmation do not match.');
      return;
    }
    setDetailResettingPassword(true);
    try {
      const res = await setPlatformOrganizationAdminPassword(
        session.accessToken,
        selectedOrg.tenantId,
        newAdminPassword
      );
      const msg = `Password updated directly for ${res.adminEmail}${res.adminUserCode ? ` (${res.adminUserCode})` : ''}. Admin can sign in immediately with the new password.`;
      setDetailNotice(msg);
      setNotice(msg);
      setNewAdminPassword('');
      setConfirmAdminPassword('');
      setShowAdminPasswordForm(false);
    } catch (err) {
      const msg = err instanceof Error ? err.message : 'Failed to update organization admin password';
      setDetailError(msg);
      setError(msg);
    } finally {
      setDetailResettingPassword(false);
    }
  };

  const handleResendFromModal = async () => {
    if (!session?.accessToken || !selectedOrg || detailResending) return;
    setDetailResending(true);
    setDetailNotice(null);
    setDetailError(null);
    setError(null);
    setNotice(null);
    try {
      const res = await resendPlatformOrganizationActivation(session.accessToken, selectedOrg.tenantId);
      const refreshed = await fetchPlatformOrganizationDetail(session.accessToken, selectedOrg.id).catch(() => selectedOrg);
      setSelectedOrg(refreshed);
      if (res.emailDispatched) {
        const msg = `Activation link resent to ${res.adminEmail} (expires ${formatDate(res.expiresAt)}).`;
        setDetailNotice(msg);
        setNotice(msg);
      } else {
        const msg = `Activation token regenerated for ${res.adminEmail}, but SMTP email dispatch failed. Check backend mail configuration.`;
        setDetailError(msg);
        setError(msg);
      }
      await loadOverview();
    } catch (err) {
      const msg = err instanceof Error ? err.message : 'Failed to resend activation email';
      setDetailError(msg);
      setError(msg);
    } finally {
      setDetailResending(false);
    }
  };

  const handleResendActivation = async (org: OrganizationSummary) => {
    if (!session?.accessToken || busyTenantId) return;
    setBusyTenantId(org.tenantId);
    setError(null);
    setNotice(null);
    try {
      const res = await resendPlatformOrganizationActivation(session.accessToken, org.tenantId);
      if (res.emailDispatched) {
        setNotice(`Activation link resent to ${res.adminEmail} (expires ${formatDate(res.expiresAt)}).`);
      } else {
        setError(`Activation token regenerated for ${res.adminEmail}, but SMTP email dispatch failed. Check backend mail configuration.`);
      }
      await loadOverview();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to resend activation email');
    } finally {
      setBusyTenantId(null);
    }
  };

  const handleSuspend = async (org: OrganizationSummary) => {
    if (!session?.accessToken || busyTenantId) return;
    const reason = window.prompt(`Reason for suspending ${org.name}:`, 'Administrative suspension');
    if (reason === null) return;
    setBusyTenantId(org.tenantId);
    setError(null);
    setNotice(null);
    try {
      await suspendPlatformOrganization(session.accessToken, org.tenantId, reason);
      setNotice(`Suspended ${org.name}.`);
      await Promise.all([loadOverview(), loadOrganizations()]);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to suspend organization');
    } finally {
      setBusyTenantId(null);
    }
  };

  const handleActivate = async (org: OrganizationSummary) => {
    if (!session?.accessToken || busyTenantId) return;
    setBusyTenantId(org.tenantId);
    setError(null);
    setNotice(null);
    try {
      await activatePlatformOrganization(session.accessToken, org.tenantId, 'Reactivated by Super Admin');
      setNotice(`Activated ${org.name}.`);
      await Promise.all([loadOverview(), loadOrganizations()]);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to activate organization');
    } finally {
      setBusyTenantId(null);
    }
  };

  const handleSaveSubscription = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!session?.accessToken || !subTenantId || subSaving) return;
    setSubSaving(true);
    setError(null);
    setNotice(null);
    try {
      await configureOrganizationSubscription(session.accessToken, subTenantId, {
        planCode: subPlanCode.trim(),
        billingStatus: subBillingStatus,
        externalCustomerRef: subExternalRef.trim() || undefined,
      });
      setNotice(`Subscription updated for tenant ${subTenantId.slice(0, 8)} (${subPlanCode} · ${subBillingStatus}).`);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to update subscription');
    } finally {
      setSubSaving(false);
    }
  };

  const filteredAuditEvents = useMemo(() => {
    const q = auditSearch.trim().toLowerCase();
    return auditEvents.filter((ev) => {
      const sev = inferSeverity(ev.action);
      if (auditSeverity !== 'ALL' && sev !== auditSeverity) return false;
      if (!q) return true;
      return (
        ev.action.toLowerCase().includes(q) ||
        ev.entityType.toLowerCase().includes(q) ||
        (ev.actorEmail ?? '').toLowerCase().includes(q) ||
        (ev.actorRole ?? '').toLowerCase().includes(q) ||
        (ev.source ?? '').toLowerCase().includes(q) ||
        (ev.entityId ?? '').toLowerCase().includes(q)
      );
    });
  }, [auditEvents, auditSearch, auditSeverity]);

  const exportAuditCsv = () => {
    const headers = ['Timestamp', 'Severity', 'Action', 'Actor', 'EntityType', 'EntityId', 'Source', 'Reason'];
    const rows = filteredAuditEvents.map((ev) =>
      [
        formatDate(ev.occurredAt ?? ev.createdAt),
        inferSeverity(ev.action),
        ev.action,
        ev.actorEmail ?? ev.actorRole ?? 'System',
        ev.entityType,
        ev.entityId ?? '',
        ev.source ?? '',
        ev.reason ?? '',
      ]
        .map((v) => `"${String(v).replace(/"/g, '""')}"`)
        .join(',')
    );
    const csv = [headers.join(','), ...rows].join('\n');
    const blob = new Blob([csv], { type: 'text/csv;charset=utf-8;' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = 'flownexus_audit_logs.csv';
    a.click();
    URL.revokeObjectURL(url);
    setNotice('Exported audit logs as CSV.');
  };

  const orgs = orgsPage?.content ?? [];
  const totalPages = orgsPage?.totalPages ?? 0;

  const navBtnClass = (tab: SuperAdminTab) =>
    `w-full flex items-center justify-between px-3 py-2.5 rounded-xl text-sm font-medium border border-transparent transition bg-transparent text-slate-400 hover:text-white hover:bg-white/[0.03] ${
      activeSection === tab ? 'sa-nav-active' : ''
    }`;

  return (
    <div className="sa-shell min-h-screen flex bg-[#090d16] text-slate-200 font-sans">
      {sidebarOpen && (
        <div
          onClick={() => setSidebarOpen(false)}
          className="fixed inset-0 bg-black/70 z-30 lg:hidden backdrop-blur-sm"
        />
      )}

      {/* ==================== PERSISTENT LEFT SIDEBAR ==================== */}
      <aside
        className={`fixed lg:sticky top-0 left-0 z-40 h-screen w-64 bg-[#0b101b] border-r border-[#1e293b] flex flex-col justify-between transition-transform duration-200 shrink-0 ${
          sidebarOpen ? 'translate-x-0' : '-translate-x-full lg:translate-x-0'
        }`}
      >
        <div>
          <div className="h-16 px-4 flex items-center justify-between border-b border-[#1e293b]">
            <div className="flex items-center gap-3">
              <div className="w-9 h-9 rounded-xl bg-gradient-to-br from-indigo-500 to-blue-600 flex items-center justify-center shadow-lg shadow-indigo-500/20 text-white font-extrabold text-sm">
                FN
              </div>
              <div>
                <div className="font-bold text-sm tracking-tight text-white">FlowNexus</div>
                <span className="inline-block text-[9px] font-mono font-semibold tracking-wider px-1.5 py-0.5 rounded bg-indigo-500/15 text-indigo-300 border border-indigo-500/30">
                  SUPER ADMIN
                </span>
              </div>
            </div>
            <button
              type="button"
              onClick={() => setSidebarOpen(false)}
              className="lg:hidden text-slate-400 hover:text-white p-1 bg-transparent border-0"
              aria-label="Close navigation"
            >
              ✕
            </button>
          </div>

          <nav className="p-3 space-y-1 mt-1" aria-label="Super Admin navigation">
            <p className="px-3 pt-1 pb-1.5 text-[10px] font-semibold uppercase tracking-wider text-slate-500">
              Control Plane
            </p>
            <button type="button" onClick={() => { setActiveSection('overview'); setSidebarOpen(false); }} className={navBtnClass('overview')}>
              <span>Platform Overview</span>
            </button>
            <button type="button" onClick={() => { setActiveSection('organizations'); setSidebarOpen(false); }} className={navBtnClass('organizations')}>
              <span>Organization Management</span>
              <span className="text-[11px] font-mono px-1.5 py-0.5 rounded bg-slate-800 text-slate-300">
                {summary?.totalOrganizations ?? 0}
              </span>
            </button>

            <p className="px-3 pt-4 pb-1.5 text-[10px] font-semibold uppercase tracking-wider text-slate-500">
              Billing &amp; Support
            </p>
            <button type="button" onClick={() => { setActiveSection('subscriptions'); setSidebarOpen(false); }} className={navBtnClass('subscriptions')}>
              <span>Subscriptions</span>
            </button>
            <button type="button" onClick={() => { setActiveSection('support'); setSidebarOpen(false); }} className={navBtnClass('support')}>
              <span>Support Access</span>
              {(summary?.activeSupportSessions ?? 0) > 0 && (
                <span className="text-[10px] font-mono px-1.5 py-0.5 rounded bg-amber-500/20 text-amber-300">
                  {summary?.activeSupportSessions}
                </span>
              )}
            </button>

            <p className="px-3 pt-4 pb-1.5 text-[10px] font-semibold uppercase tracking-wider text-slate-500">
              Governance
            </p>
            <button type="button" onClick={() => { setActiveSection('audit'); setSidebarOpen(false); }} className={navBtnClass('audit')}>
              <span>Audit Logs</span>
              {auditEvents.length > 0 && (
                <span className="text-[10px] font-mono px-1.5 py-0.5 rounded bg-indigo-500/15 text-indigo-300">
                  {auditEvents.length}
                </span>
              )}
            </button>
            <button type="button" onClick={() => { setActiveSection('health'); setSidebarOpen(false); }} className={navBtnClass('health')}>
              <span>System Health</span>
            </button>
          </nav>
        </div>

        {/* Bottom Profile Card */}
        <div className="p-3.5 border-t border-[#1e293b] bg-[#090d16]/70">
          <div className="flex items-center gap-2.5 mb-2.5">
            <div className="w-8 h-8 rounded-full bg-gradient-to-tr from-indigo-500 to-cyan-500 flex items-center justify-center text-xs font-bold text-white shrink-0">
              {getInitials(session?.email || 'Super Admin')}
            </div>
            <div className="min-w-0">
              <p className="text-xs font-semibold text-white truncate">{session?.email || 'Super Admin'}</p>
              <p className="text-[9px] font-mono text-indigo-400 truncate">ROLE_PLATFORM_SUPER_ADMIN</p>
            </div>
          </div>
          <button
            type="button"
            onClick={() => void handleLogout()}
            className="w-full py-1.5 px-3 rounded-lg bg-[#0f1623] hover:bg-slate-800 border border-[#1e293b] text-xs font-medium text-slate-300 hover:text-white transition"
          >
            Logout
          </button>
        </div>
      </aside>

      {/* ==================== MAIN CONTENT ==================== */}
      <div className="flex-1 flex flex-col min-w-0">
        <header className="sticky top-0 z-20 h-16 bg-[#090d16]/90 backdrop-blur-md border-b border-[#1e293b] px-4 sm:px-6 flex items-center justify-between gap-4">
          <div className="flex items-center gap-3 min-w-0">
            <button
              type="button"
              onClick={() => setSidebarOpen(true)}
              className="lg:hidden px-2.5 py-1.5 rounded-lg bg-[#0f1623] border border-[#1e293b] text-slate-300 text-xs"
              aria-label="Open navigation"
            >
              ☰
            </button>
            <div className="min-w-0">
              <div className="text-[11px] text-slate-400 flex items-center gap-1.5">
                <span>FlowNexus</span>
                <span>/</span>
                <span className="text-indigo-400">{TAB_LABELS[activeSection]}</span>
              </div>
              <h1 className="text-base sm:text-lg font-bold text-white truncate">{TAB_LABELS[activeSection]}</h1>
            </div>
          </div>

          <div className="flex items-center gap-2.5 shrink-0">
            <div className="hidden md:flex items-center gap-2 px-2.5 py-1 rounded-full bg-emerald-500/10 border border-emerald-500/25 text-emerald-400 text-[11px] font-mono">
              <span className="w-1.5 h-1.5 rounded-full bg-emerald-400" />
              API: {health?.status ?? 'OPERATIONAL'}
            </div>
            <button
              type="button"
              onClick={openWizard}
              className="flex items-center gap-1.5 px-3.5 py-2 rounded-lg bg-gradient-to-r from-indigo-600 to-blue-600 hover:from-indigo-500 hover:to-blue-500 text-white text-xs font-semibold shadow-lg shadow-indigo-500/20 border-0 transition"
            >
              + Create Organization
            </button>
          </div>
        </header>

        <main className="flex-1 p-4 sm:p-6 max-w-[1600px] w-full mx-auto space-y-6">
          {!selectedOrg && !wizardOpen && (error || notice) && (
            <div className="fixed bottom-5 right-5 z-[60] max-w-md w-full space-y-2 pointer-events-auto">
              {error && (
                <div className="p-3.5 rounded-xl bg-[#1a0f16] border border-rose-500/60 text-rose-200 text-xs shadow-2xl flex items-start justify-between gap-3">
                  <span>{error}</span>
                  <button type="button" onClick={() => setError(null)} className="text-rose-200 hover:text-white bg-transparent border-0 text-xs shrink-0">✕</button>
                </div>
              )}
              {notice && (
                <div className="p-3.5 rounded-xl bg-[#0c1f1a] border border-emerald-500/60 text-emerald-200 text-xs shadow-2xl flex items-start justify-between gap-3">
                  <span>{notice}</span>
                  <button type="button" onClick={() => setNotice(null)} className="text-emerald-200 hover:text-white bg-transparent border-0 text-xs shrink-0">✕</button>
                </div>
              )}
            </div>
          )}

          {/* ========== TAB 1: PLATFORM OVERVIEW ========== */}
          {activeSection === 'overview' && (
            <div className="space-y-6">
              <div className="grid grid-cols-1 sm:grid-cols-2 xl:grid-cols-4 gap-4">
                <div className="sa-glass-panel rounded-xl p-5 hover:border-indigo-500/40 transition">
                  <div className="text-xs font-medium text-slate-400">Total Organizations</div>
                  <div className="text-3xl font-bold text-white font-mono mt-2">
                    {loading ? '—' : summary?.totalOrganizations ?? 0}
                  </div>
                  <p className="text-[11px] text-slate-400 mt-1.5">Registered SaaS tenants</p>
                </div>

                <div className="sa-glass-panel rounded-xl p-5 hover:border-emerald-500/40 transition">
                  <div className="text-xs font-medium text-slate-400">Active Organizations</div>
                  <div className="text-3xl font-bold text-emerald-400 font-mono mt-2">
                    {loading ? '—' : summary?.activeOrganizations ?? 0}
                  </div>
                  <p className="text-[11px] text-emerald-400/80 mt-1.5">Live &amp; operational</p>
                </div>

                <div className="sa-glass-panel rounded-xl p-5 hover:border-amber-500/40 transition">
                  <div className="text-xs font-medium text-slate-400">Pending Activation</div>
                  <div className="text-3xl font-bold text-amber-400 font-mono mt-2">
                    {loading ? '—' : summary?.pendingActivationOrganizations ?? 0}
                  </div>
                  <p className="text-[11px] text-amber-400/80 mt-1.5">Awaiting admin setup</p>
                </div>

                <div className="sa-glass-panel rounded-xl p-5 hover:border-rose-500/40 transition">
                  <div className="text-xs font-medium text-slate-400">Suspended Orgs</div>
                  <div className="text-3xl font-bold text-rose-400 font-mono mt-2">
                    {loading ? '—' : summary?.suspendedOrganizations ?? 0}
                  </div>
                  <p className="text-[11px] text-rose-400/80 mt-1.5">Billing / review hold</p>
                </div>
              </div>

              <div className="grid grid-cols-1 xl:grid-cols-3 gap-6">
                <div className="xl:col-span-2 sa-glass-panel rounded-xl overflow-hidden">
                  <div className="px-5 py-4 border-b border-[#1e293b] flex items-center justify-between">
                    <div>
                      <h2 className="text-sm font-semibold text-white">Recent Standardized Audit Activity</h2>
                      <p className="text-[11px] text-slate-400">Live platform mutation stream (click any row to inspect details)</p>
                    </div>
                    <button
                      type="button"
                      onClick={() => setActiveSection('audit')}
                      className="text-xs font-medium text-indigo-400 hover:text-indigo-300 bg-transparent border-0"
                    >
                      View All Logs →
                    </button>
                  </div>
                  {auditEvents.length === 0 ? (
                    <p className="p-5 text-xs text-slate-400">No platform audit events recorded yet.</p>
                  ) : (
                    <div className="overflow-x-auto">
                      <table className="w-full text-left border-collapse">
                        <thead>
                          <tr className="text-[10px] font-semibold uppercase tracking-wider text-slate-400 bg-[#0b101b] border-b border-[#1e293b]">
                            <th className="py-2.5 px-4">Timestamp</th>
                            <th className="py-2.5 px-3">Severity</th>
                            <th className="py-2.5 px-3">Event Action</th>
                            <th className="py-2.5 px-3">Target Entity</th>
                            <th className="py-2.5 px-4 text-right">Details</th>
                          </tr>
                        </thead>
                        <tbody className="divide-y divide-[#1e293b]/70 text-xs">
                          {auditEvents.slice(0, 6).map((ev) => (
                            <tr
                              key={ev.id}
                              onClick={() => setDrawerEvent(ev)}
                              className="hover:bg-white/[0.03] cursor-pointer transition"
                            >
                              <td className="py-2.5 px-4 font-mono text-[11px] text-slate-400 whitespace-nowrap">
                                {formatDate(ev.occurredAt ?? ev.createdAt)}
                              </td>
                              <td className="py-2.5 px-3">{severityBadge(inferSeverity(ev.action))}</td>
                              <td className="py-2.5 px-3 font-mono text-[11px] text-slate-200">{ev.action}</td>
                              <td className="py-2.5 px-3 text-slate-300">{ev.entityType}</td>
                              <td className="py-2.5 px-4 text-right text-indigo-400 font-medium">Inspect →</td>
                            </tr>
                          ))}
                        </tbody>
                      </table>
                    </div>
                  )}
                </div>

                <div className="sa-glass-panel rounded-xl p-5 flex flex-col justify-between">
                  <div>
                    <div className="flex items-center justify-between mb-4">
                      <h2 className="text-sm font-semibold text-white">System Health</h2>
                      <span className="px-2 py-0.5 rounded-full text-[10px] font-mono font-semibold bg-emerald-500/15 text-emerald-400 border border-emerald-500/30">
                        {health?.status ?? 'UP'}
                      </span>
                    </div>
                    <div className="space-y-3 text-xs">
                      <div className="flex items-center justify-between py-2 border-b border-[#1e293b]">
                        <span className="text-slate-400">Platform API</span>
                        <span className="font-mono text-emerald-400">{health?.status ?? 'UP'}</span>
                      </div>
                      <div className="flex items-center justify-between py-2 border-b border-[#1e293b]">
                        <span className="text-slate-400">Scope</span>
                        <span className="font-mono text-slate-200">{health?.scope ?? 'PLATFORM'}</span>
                      </div>
                      <div className="flex items-center justify-between py-2">
                        <span className="text-slate-400">Active Support Sessions</span>
                        <span className="font-mono text-slate-200">{summary?.activeSupportSessions ?? 0}</span>
                      </div>
                    </div>
                  </div>
                  <button
                    type="button"
                    onClick={() => setActiveSection('organizations')}
                    className="mt-5 w-full py-2.5 rounded-lg bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-semibold border-0 transition"
                  >
                    Manage Organizations →
                  </button>
                </div>
              </div>
            </div>
          )}

          {/* ========== TAB 2: ORGANIZATIONS ========== */}
          {activeSection === 'organizations' && (
            <div className="space-y-5">
              <div className="grid grid-cols-2 sm:grid-cols-4 gap-3">
                <button
                  type="button"
                  onClick={() => { setStatusFilter(''); setPageNumber(0); }}
                  className={`text-left sa-glass-panel rounded-xl p-3.5 transition ${statusFilter === '' ? 'border-indigo-500/70' : ''}`}
                >
                  <span className="text-[11px] text-slate-400">Total Organizations</span>
                  <div className="text-xl font-bold font-mono text-white mt-0.5">{summary?.totalOrganizations ?? 0}</div>
                </button>
                <button
                  type="button"
                  onClick={() => { setStatusFilter('ACTIVE'); setPageNumber(0); }}
                  className={`text-left sa-glass-panel rounded-xl p-3.5 transition ${statusFilter === 'ACTIVE' ? 'border-emerald-500/70' : ''}`}
                >
                  <span className="text-[11px] text-emerald-400">Active</span>
                  <div className="text-xl font-bold font-mono text-white mt-0.5">{summary?.activeOrganizations ?? 0}</div>
                </button>
                <button
                  type="button"
                  onClick={() => { setStatusFilter('PENDING_ACTIVATION'); setPageNumber(0); }}
                  className={`text-left sa-glass-panel rounded-xl p-3.5 transition ${statusFilter === 'PENDING_ACTIVATION' ? 'border-blue-500/70' : ''}`}
                >
                  <span className="text-[11px] text-blue-400">Pending Activation</span>
                  <div className="text-xl font-bold font-mono text-white mt-0.5">{summary?.pendingActivationOrganizations ?? 0}</div>
                </button>
                <button
                  type="button"
                  onClick={() => { setStatusFilter('SUSPENDED'); setPageNumber(0); }}
                  className={`text-left sa-glass-panel rounded-xl p-3.5 transition ${statusFilter === 'SUSPENDED' ? 'border-rose-500/70' : ''}`}
                >
                  <span className="text-[11px] text-rose-400">Suspended</span>
                  <div className="text-xl font-bold font-mono text-white mt-0.5">{summary?.suspendedOrganizations ?? 0}</div>
                </button>
              </div>

              <div className="sa-glass-panel rounded-xl p-3.5 flex flex-col lg:flex-row lg:items-center justify-between gap-3">
                <input
                  id="sa-org-search"
                  name="searchTerm"
                  aria-label="Search organizations by name, code, or legal name"
                  type="text"
                  placeholder="Search name, org code, or legal name..."
                  value={searchTerm}
                  onChange={(e) => { setSearchTerm(e.target.value); setPageNumber(0); }}
                  className="flex-1 max-w-md px-3 py-2 rounded-lg bg-[#090d16] border border-[#1e293b] text-xs text-white placeholder-slate-500 focus:outline-none focus:border-indigo-500"
                />
                <div className="flex flex-wrap items-center gap-2.5">
                  <select
                    id="sa-org-status-filter"
                    name="statusFilter"
                    aria-label="Filter by status"
                    value={statusFilter}
                    onChange={(e) => { setStatusFilter(e.target.value as OrganizationStatus | ''); setPageNumber(0); }}
                    className="px-3 py-2 rounded-lg bg-[#090d16] border border-[#1e293b] text-xs text-slate-200 focus:outline-none focus:border-indigo-500"
                  >
                    <option value="">All Statuses</option>
                    <option value="ACTIVE">Active</option>
                    <option value="PENDING_ACTIVATION">Pending Activation</option>
                    <option value="SUSPENDED">Suspended</option>
                  </select>
                  <input
                    id="sa-org-industry-filter"
                    name="industryFilter"
                    aria-label="Filter by industry"
                    type="text"
                    placeholder="Filter by industry..."
                    value={industryFilter}
                    onChange={(e) => { setIndustryFilter(e.target.value); setPageNumber(0); }}
                    className="px-3 py-2 rounded-lg bg-[#090d16] border border-[#1e293b] text-xs text-white placeholder-slate-500 focus:outline-none focus:border-indigo-500"
                  />
                  <button
                    type="button"
                    onClick={() => void loadOrganizations()}
                    disabled={orgsLoading}
                    className="px-3 py-2 rounded-lg bg-slate-800 hover:bg-slate-700 border border-slate-700 text-xs text-slate-200"
                  >
                    Refresh
                  </button>
                  <button
                    type="button"
                    onClick={openWizard}
                    className="px-3.5 py-2 rounded-lg bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-semibold border-0"
                  >
                    + Create Organization
                  </button>
                </div>
              </div>

              <div className="sa-glass-panel rounded-xl overflow-hidden">
                {orgsLoading ? (
                  <p className="p-6 text-xs text-slate-400">Loading organizations...</p>
                ) : orgs.length === 0 ? (
                  <p className="p-6 text-xs text-slate-400">No organizations match the current filters.</p>
                ) : (
                  <div className="overflow-x-auto">
                    <table className="w-full text-left border-collapse">
                      <thead>
                        <tr className="text-[10px] font-semibold uppercase tracking-wider text-slate-400 bg-[#0b101b] border-b border-[#1e293b]">
                          <th className="py-3 px-4">Org Code</th>
                          <th className="py-3 px-3">Organization</th>
                          <th className="py-3 px-3">Industry / Country</th>
                          <th className="py-3 px-3">Status</th>
                          <th className="py-3 px-3">Created</th>
                          <th className="py-3 px-4 text-right">Actions</th>
                        </tr>
                      </thead>
                      <tbody className="divide-y divide-[#1e293b]/70 text-xs">
                        {orgs.map((org) => (
                          <tr
                            key={org.id}
                            onClick={() => void openOrgDetailModal(org.id)}
                            className="hover:bg-white/[0.04] transition cursor-pointer"
                          >
                            <td className="py-3.5 px-4 font-mono text-indigo-300">{org.orgCode}</td>
                            <td className="py-3.5 px-3">
                              <div className="flex items-center gap-3">
                                <div className="w-8 h-8 rounded-lg bg-indigo-500/20 border border-indigo-500/30 flex items-center justify-center font-bold text-indigo-300 text-[11px] shrink-0">
                                  {getInitials(org.name)}
                                </div>
                                <div>
                                  <div className="font-semibold text-white">{org.name}</div>
                                  {org.legalName && <div className="text-[11px] text-slate-400">{org.legalName}</div>}
                                </div>
                              </div>
                            </td>
                            <td className="py-3.5 px-3 text-slate-300">
                              {[org.industry, org.country].filter(Boolean).join(' · ') || '—'}
                            </td>
                            <td className="py-3.5 px-3">{statusBadge(org.status)}</td>
                            <td className="py-3.5 px-3 text-slate-400 font-mono text-[11px]">{formatDate(org.createdAt)}</td>
                            <td className="py-3.5 px-4 text-right whitespace-nowrap space-x-1.5" onClick={(e) => e.stopPropagation()}>
                              <button
                                type="button"
                                onClick={() => void openOrgDetailModal(org.id)}
                                className="px-2.5 py-1.5 rounded-lg bg-indigo-600/15 hover:bg-indigo-600 text-indigo-300 hover:text-white border border-indigo-500/30 text-[11px] font-semibold transition"
                              >
                                Manage &amp; Telemetry
                              </button>
                              {org.status === 'PENDING_ACTIVATION' && (
                                <button
                                  type="button"
                                  disabled={busyTenantId === org.tenantId}
                                  onClick={() => void handleResendActivation(org)}
                                  className="px-2.5 py-1.5 rounded-lg bg-slate-800 hover:bg-slate-700 text-slate-200 border border-slate-700 text-[11px] font-medium disabled:opacity-50"
                                >
                                  {busyTenantId === org.tenantId ? 'Sending...' : 'Resend Activation'}
                                </button>
                              )}
                              {org.status === 'ACTIVE' && (
                                <button
                                  type="button"
                                  disabled={busyTenantId === org.tenantId}
                                  onClick={() => void handleSuspend(org)}
                                  className="px-2.5 py-1.5 rounded-lg bg-rose-500/15 hover:bg-rose-500/30 text-rose-300 border border-rose-500/30 text-[11px] font-semibold"
                                >
                                  Suspend
                                </button>
                              )}
                              {org.status === 'SUSPENDED' && (
                                <button
                                  type="button"
                                  disabled={busyTenantId === org.tenantId}
                                  onClick={() => void handleActivate(org)}
                                  className="px-2.5 py-1.5 rounded-lg bg-emerald-500/15 hover:bg-emerald-500/30 text-emerald-300 border border-emerald-500/30 text-[11px] font-semibold"
                                >
                                  Activate
                                </button>
                              )}
                            </td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                )}

                <div className="px-4 py-3 border-t border-[#1e293b] flex items-center justify-between text-xs text-slate-400">
                  <span>
                    Showing page {totalPages === 0 ? 0 : pageNumber + 1} of {totalPages} ({orgsPage?.totalElements ?? 0} total)
                  </span>
                  <div className="space-x-2">
                    <button
                      type="button"
                      disabled={pageNumber <= 0}
                      onClick={() => setPageNumber((p) => Math.max(0, p - 1))}
                      className="px-3 py-1.5 rounded-lg bg-slate-800 hover:bg-slate-700 text-slate-200 border border-slate-700 disabled:opacity-40"
                    >
                      Previous
                    </button>
                    <button
                      type="button"
                      disabled={pageNumber + 1 >= totalPages}
                      onClick={() => setPageNumber((p) => p + 1)}
                      className="px-3 py-1.5 rounded-lg bg-slate-800 hover:bg-slate-700 text-slate-200 border border-slate-700 disabled:opacity-40"
                    >
                      Next
                    </button>
                  </div>
                </div>
              </div>
            </div>
          )}

          {/* ========== TAB 3: SUBSCRIPTIONS ========== */}
          {activeSection === 'subscriptions' && (
            <div className="sa-glass-panel rounded-xl p-6 max-w-2xl space-y-4">
              <h2 className="text-sm font-bold text-white">Configure Organization Subscription</h2>
              <form onSubmit={handleSaveSubscription} className="grid grid-cols-1 sm:grid-cols-2 gap-4 text-xs">
                <label htmlFor="sa-sub-tenant" className="space-y-1.5">
                  <span className="text-slate-300 font-medium block">Organization *</span>
                  <select
                    id="sa-sub-tenant"
                    name="subTenantId"
                    value={subTenantId}
                    onChange={(e) => setSubTenantId(e.target.value)}
                    required
                    className="w-full px-3 py-2 rounded-lg bg-[#090d16] border border-[#1e293b] text-white"
                  >
                    <option value="">Select organization...</option>
                    {orgs.map((o) => (
                      <option key={o.tenantId} value={o.tenantId}>
                        {o.name} ({o.orgCode})
                      </option>
                    ))}
                  </select>
                </label>
                <label htmlFor="sa-sub-plan" className="space-y-1.5">
                  <span className="text-slate-300 font-medium block">Plan Code *</span>
                  <input
                    id="sa-sub-plan"
                    name="subPlanCode"
                    value={subPlanCode}
                    onChange={(e) => setSubPlanCode(e.target.value)}
                    required
                    className="w-full px-3 py-2 rounded-lg bg-[#090d16] border border-[#1e293b] text-white font-mono"
                  />
                </label>
                <label htmlFor="sa-sub-billing-status" className="space-y-1.5">
                  <span className="text-slate-300 font-medium block">Billing Status *</span>
                  <select
                    id="sa-sub-billing-status"
                    name="subBillingStatus"
                    value={subBillingStatus}
                    onChange={(e) => setSubBillingStatus(e.target.value as BillingStatus)}
                    className="w-full px-3 py-2 rounded-lg bg-[#090d16] border border-[#1e293b] text-white"
                  >
                    <option value="PENDING_COMMERCIAL_MODEL">PENDING_COMMERCIAL_MODEL</option>
                    <option value="ACTIVE">ACTIVE</option>
                    <option value="PAST_DUE">PAST_DUE</option>
                    <option value="SUSPENDED">SUSPENDED</option>
                  </select>
                </label>
                <label htmlFor="sa-sub-ext-ref" className="space-y-1.5">
                  <span className="text-slate-300 font-medium block">External Customer Ref</span>
                  <input
                    id="sa-sub-ext-ref"
                    name="subExternalRef"
                    value={subExternalRef}
                    onChange={(e) => setSubExternalRef(e.target.value)}
                    placeholder="Optional Stripe / billing ID"
                    className="w-full px-3 py-2 rounded-lg bg-[#090d16] border border-[#1e293b] text-white"
                  />
                </label>
                <div className="sm:col-span-2 pt-2">
                  <button
                    type="submit"
                    disabled={subSaving}
                    className="px-4 py-2 rounded-lg bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-semibold border-0"
                  >
                    {subSaving ? 'Saving...' : 'Save Subscription'}
                  </button>
                </div>
              </form>
              {subTenantId && (
                <div className="pt-4 border-t border-[#1e293b] space-y-2 text-xs">
                  <div className="font-semibold text-slate-300">
                    {subLoading ? 'Loading current subscription & invoices...' : `Invoices (${subInvoices.length})`}
                  </div>
                  {!subLoading && subInvoices.length === 0 ? (
                    <p className="text-slate-400">No billing invoices recorded yet for this organization.</p>
                  ) : (
                    <div className="space-y-1.5">
                      {subInvoices.map((inv) => (
                        <div key={inv.id} className="p-2.5 rounded-lg bg-[#090d16] border border-[#1e293b] flex items-center justify-between">
                          <span className="font-mono text-indigo-300">{inv.invoiceNumber}</span>
                          <span className="text-slate-400">{inv.currency} · {inv.status}</span>
                        </div>
                      ))}
                    </div>
                  )}
                </div>
              )}
            </div>
          )}

          {/* ========== TAB 4: CONTROLLED SUPPORT ACCESS ========== */}
          {activeSection === 'support' && (
            <div className="space-y-5">
              <div className="sa-glass-panel rounded-xl p-6 space-y-4">
                <div>
                  <h2 className="text-sm font-bold text-white">Controlled Support Access</h2>
                  <p className="text-xs text-slate-400 mt-0.5">
                    Normal support access requires Organization Admin approval before reading tenant summary metadata. Emergency access requires an incident reference and justification and is fully audited.
                  </p>
                </div>
                <form
                  className="grid grid-cols-1 sm:grid-cols-2 gap-4 text-xs"
                  onSubmit={async (e) => {
                    e.preventDefault();
                    if (!session?.accessToken || !supTenantId || !supReason.trim() || supBusy) return;
                    setSupBusy(true);
                    setError(null);
                    setNotice(null);
                    try {
                      const created =
                        supMode === 'NORMAL'
                          ? await requestPlatformNormalSupportAccess(session.accessToken, {
                              tenantId: supTenantId,
                              reason: supReason.trim(),
                              durationHours: Math.max(1, Number(supDurationHours) || 1),
                            })
                          : await activatePlatformEmergencySupportAccess(session.accessToken, {
                              tenantId: supTenantId,
                              incidentReference: supIncidentRef.trim(),
                              reason: supReason.trim(),
                              durationHours: Math.max(1, Number(supDurationHours) || 1),
                            });
                      setSupSessions((prev) => [created, ...prev.filter((s) => s.id !== created.id)]);
                      setSupReason('');
                      setSupIncidentRef('');
                      setNotice(`Support access session ${created.id.slice(0, 8)} (${created.status}) created.`);
                      await loadOverview();
                    } catch (err) {
                      setError(err instanceof Error ? err.message : 'Failed to create support access session');
                    } finally {
                      setSupBusy(false);
                    }
                  }}
                >
                  <label htmlFor="sa-sup-tenant" className="space-y-1.5">
                    <span className="text-slate-300 font-medium block">Organization *</span>
                    <select
                      id="sa-sup-tenant"
                      name="supTenantId"
                      aria-label="Support access organization"
                      value={supTenantId}
                      onChange={(e) => setSupTenantId(e.target.value)}
                      disabled={supBusy}
                      required
                      className="w-full px-3 py-2 rounded-lg bg-[#090d16] border border-[#1e293b] text-white"
                    >
                      <option value="">Select organization...</option>
                      {orgs.map((o) => (
                        <option key={o.tenantId} value={o.tenantId}>
                          {o.name} ({o.orgCode})
                        </option>
                      ))}
                    </select>
                  </label>
                  <label htmlFor="sa-sup-mode" className="space-y-1.5">
                    <span className="text-slate-300 font-medium block">Access Mode *</span>
                    <select
                      id="sa-sup-mode"
                      name="supMode"
                      aria-label="Support access mode"
                      value={supMode}
                      onChange={(e) => setSupMode(e.target.value as 'NORMAL' | 'EMERGENCY')}
                      disabled={supBusy}
                      className="w-full px-3 py-2 rounded-lg bg-[#090d16] border border-[#1e293b] text-white"
                    >
                      <option value="NORMAL">Normal (Requires Org Admin Approval)</option>
                      <option value="EMERGENCY">Emergency (Incident Reference Required)</option>
                    </select>
                  </label>
                  <label htmlFor="sa-sup-duration" className="space-y-1.5">
                    <span className="text-slate-300 font-medium block">Duration (hours, 1–72) *</span>
                    <input
                      id="sa-sup-duration"
                      name="supDurationHours"
                      type="number"
                      min={1}
                      max={72}
                      value={supDurationHours}
                      onChange={(e) => setSupDurationHours(Number(e.target.value))}
                      disabled={supBusy}
                      required
                      className="w-full px-3 py-2 rounded-lg bg-[#090d16] border border-[#1e293b] text-white font-mono"
                    />
                  </label>
                  {supMode === 'EMERGENCY' && (
                    <label htmlFor="sa-sup-incident" className="space-y-1.5">
                      <span className="text-slate-300 font-medium block">Incident Reference *</span>
                      <input
                        id="sa-sup-incident"
                        name="supIncidentRef"
                        aria-label="Incident reference"
                        placeholder="e.g. INC-2026-0042"
                        value={supIncidentRef}
                        onChange={(e) => setSupIncidentRef(e.target.value)}
                        disabled={supBusy}
                        required
                        className="w-full px-3 py-2 rounded-lg bg-[#090d16] border border-[#1e293b] text-white font-mono"
                      />
                    </label>
                  )}
                  <label htmlFor="sa-sup-reason" className="space-y-1.5 sm:col-span-2">
                    <span className="text-slate-300 font-medium block">Justification / Reason *</span>
                    <input
                      id="sa-sup-reason"
                      name="supReason"
                      aria-label="Support access justification"
                      placeholder="Describe why scoped support access is required..."
                      value={supReason}
                      onChange={(e) => setSupReason(e.target.value)}
                      disabled={supBusy}
                      required
                      className="w-full px-3 py-2 rounded-lg bg-[#090d16] border border-[#1e293b] text-white"
                    />
                  </label>
                  <div className="sm:col-span-2">
                    <button
                      type="submit"
                      disabled={supBusy || !supTenantId || !supReason.trim()}
                      className="px-4 py-2 rounded-lg bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-semibold border-0 disabled:opacity-50"
                    >
                      {supBusy ? 'Submitting...' : supMode === 'NORMAL' ? 'Request Support Access' : 'Activate Emergency Access'}
                    </button>
                  </div>
                </form>
              </div>

              <div className="sa-glass-panel rounded-xl overflow-hidden">
                <div className="px-5 py-4 border-b border-[#1e293b] text-sm font-semibold text-white">
                  Sessions Created in This View ({supSessions.length})
                </div>
                {supSessions.length === 0 ? (
                  <p className="p-5 text-xs text-slate-400">
                    No support access sessions created in this session. Note: backend does not yet expose a platform-wide support-session list endpoint.
                  </p>
                ) : (
                  <div className="overflow-x-auto">
                    <table className="w-full text-left border-collapse text-xs">
                      <thead>
                        <tr className="text-[10px] uppercase tracking-wider text-slate-400 bg-[#0b101b] border-b border-[#1e293b]">
                          <th className="py-2.5 px-4">Session</th>
                          <th className="py-2.5 px-3">Mode</th>
                          <th className="py-2.5 px-3">Status</th>
                          <th className="py-2.5 px-3">Reason</th>
                          <th className="py-2.5 px-3">Expires</th>
                          <th className="py-2.5 px-4 text-right">Actions</th>
                        </tr>
                      </thead>
                      <tbody className="divide-y divide-[#1e293b]/70">
                        {supSessions.map((s) => (
                          <tr key={s.id}>
                            <td className="py-3 px-4 font-mono text-indigo-300">{s.id.slice(0, 8)}</td>
                            <td className="py-3 px-3">{s.accessMode}</td>
                            <td className="py-3 px-3">
                              <span className="px-2 py-0.5 rounded-full text-[10px] font-mono bg-amber-500/15 text-amber-300">{s.status}</span>
                            </td>
                            <td className="py-3 px-3 text-slate-300">{s.reason ?? '—'}</td>
                            <td className="py-3 px-3 font-mono text-slate-400">{formatDate(s.expiresAt)}</td>
                            <td className="py-3 px-4 text-right space-x-1.5">
                              {s.status === 'ACTIVE' && (
                                <button
                                  type="button"
                                  onClick={async () => {
                                    setError(null);
                                    try {
                                      const sum = await fetchPlatformSupportTenantSummary(session!.accessToken, s.id);
                                      setSupSummary(sum);
                                    } catch (err) {
                                      setError(err instanceof Error ? err.message : 'Failed to read tenant summary');
                                    }
                                  }}
                                  className="px-2.5 py-1 rounded-lg bg-slate-800 hover:bg-slate-700 text-slate-200 border border-slate-700 text-[11px]"
                                >
                                  Read Summary
                                </button>
                              )}
                              <button
                                type="button"
                                onClick={async () => {
                                  setError(null);
                                  try {
                                    const reviewed = await reviewPlatformSupportAudit(session!.accessToken, s.id);
                                    setSupSessions((prev) => prev.map((x) => (x.id === reviewed.id ? reviewed : x)));
                                    setNotice(`Marked audit reviewed for ${s.id.slice(0, 8)}.`);
                                  } catch (err) {
                                    setError(err instanceof Error ? err.message : 'Failed to mark audit reviewed');
                                  }
                                }}
                                className="px-2.5 py-1 rounded-lg bg-slate-800 hover:bg-slate-700 text-slate-200 border border-slate-700 text-[11px]"
                              >
                                Review Audit
                              </button>
                            </td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                )}
                {supSummary && (
                  <pre className="m-4 p-3 rounded-lg bg-[#05080f] border border-[#1e293b] font-mono text-[11px] text-cyan-300 overflow-x-auto">
                    {JSON.stringify(supSummary, null, 2)}
                  </pre>
                )}
              </div>
            </div>
          )}

          {/* ========== TAB 5: STANDARDIZED AUDIT LOGS ========== */}
          {activeSection === 'audit' && (
            <div className="space-y-4">
              <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
                <div>
                  <h2 className="text-base font-bold text-white flex items-center gap-2">
                    Enterprise Audit Logs
                    <span className="text-[11px] font-mono font-medium px-2 py-0.5 rounded-full bg-indigo-500/15 text-indigo-300 border border-indigo-500/30">
                      {filteredAuditEvents.length} events
                    </span>
                  </h2>
                  <p className="text-xs text-slate-400">
                    Immutable record of all platform &amp; tenant mutations. Click any row to inspect details.
                  </p>
                </div>
                <div className="flex gap-2">
                  <button
                    type="button"
                    onClick={() => void loadOverview()}
                    className="px-3 py-2 rounded-lg bg-[#0f1623] hover:bg-slate-800 border border-[#1e293b] text-xs font-semibold text-slate-200"
                  >
                    Refresh
                  </button>
                  <button
                    type="button"
                    onClick={exportAuditCsv}
                    className="px-3.5 py-2 rounded-lg bg-[#0f1623] hover:bg-slate-800 border border-[#1e293b] text-xs font-semibold text-slate-200"
                  >
                    Export CSV
                  </button>
                </div>
              </div>

              <div className="sa-glass-panel rounded-xl p-3.5 space-y-3">
                <input
                  id="sa-audit-search"
                  name="auditSearch"
                  aria-label="Search audit events"
                  type="text"
                  value={auditSearch}
                  onChange={(e) => setAuditSearch(e.target.value)}
                  placeholder="Search action, actor, entity, source..."
                  className="w-full max-w-md px-3 py-2 rounded-lg bg-[#090d16] border border-[#1e293b] text-xs text-white placeholder-slate-500 focus:outline-none focus:border-indigo-500"
                />
                <div className="flex flex-wrap items-center gap-1.5">
                  {(['ALL', 'INFO', 'WARN', 'CRITICAL', 'SECURITY'] as const).map((sev) => (
                    <button
                      key={sev}
                      type="button"
                      onClick={() => setAuditSeverity(sev)}
                      className={`px-2.5 py-1 rounded-md text-[10px] font-mono font-semibold border ${
                        auditSeverity === sev
                          ? 'bg-indigo-600 text-white border-indigo-500'
                          : 'bg-[#090d16] border-[#1e293b] text-slate-300 hover:bg-slate-800'
                      }`}
                    >
                      {sev}
                    </button>
                  ))}
                </div>
              </div>

              <div className="sa-glass-panel rounded-xl overflow-hidden">
                {filteredAuditEvents.length === 0 ? (
                  <p className="p-6 text-xs text-slate-400">No platform audit events match the current filter.</p>
                ) : (
                  <div className="overflow-x-auto">
                    <table className="w-full text-left border-collapse">
                      <thead>
                        <tr className="text-[10px] font-semibold uppercase tracking-wider text-slate-400 bg-[#0b101b] border-b border-[#1e293b]">
                          <th className="py-3 px-4">Timestamp</th>
                          <th className="py-3 px-3">Severity</th>
                          <th className="py-3 px-3">Action</th>
                          <th className="py-3 px-3">Actor</th>
                          <th className="py-3 px-3">Entity</th>
                          <th className="py-3 px-3">Source</th>
                          <th className="py-3 px-4 text-right">Details</th>
                        </tr>
                      </thead>
                      <tbody className="divide-y divide-[#1e293b]/70 text-xs">
                        {filteredAuditEvents.map((ev) => (
                          <tr
                            key={ev.id}
                            onClick={() => setDrawerEvent(ev)}
                            className="hover:bg-white/[0.03] cursor-pointer transition"
                          >
                            <td className="py-3 px-4 font-mono text-[11px] text-slate-400 whitespace-nowrap">
                              {formatDate(ev.occurredAt ?? ev.createdAt)}
                            </td>
                            <td className="py-3 px-3">{severityBadge(inferSeverity(ev.action))}</td>
                            <td className="py-3 px-3">
                              <span className="font-mono text-[11px] px-2 py-0.5 rounded bg-slate-800/80 text-indigo-300 border border-slate-700/80">
                                {ev.action}
                              </span>
                            </td>
                            <td className="py-3 px-3 text-slate-200">{ev.actorEmail ?? ev.actorRole ?? 'System'}</td>
                            <td className="py-3 px-3 text-slate-300">{ev.entityType}</td>
                            <td className="py-3 px-3 font-mono text-[11px] text-slate-400">{ev.source ?? '—'}</td>
                            <td className="py-3 px-4 text-right text-indigo-400 font-semibold">Inspect</td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                )}
              </div>
            </div>
          )}

          {/* ========== TAB 6: SYSTEM HEALTH ========== */}
          {activeSection === 'health' && (
            <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-4">
              <div className="sa-glass-panel rounded-xl p-4 flex items-center justify-between">
                <div>
                  <p className="text-xs text-slate-400">Platform API</p>
                  <p className="text-sm font-bold text-emerald-400 mt-1">{health?.status ?? 'UP'}</p>
                </div>
                <span className="w-2.5 h-2.5 rounded-full bg-emerald-400" />
              </div>
              <div className="sa-glass-panel rounded-xl p-4 flex items-center justify-between">
                <div>
                  <p className="text-xs text-slate-400">Security Scope</p>
                  <p className="text-sm font-bold text-indigo-400 mt-1">{health?.scope ?? 'PLATFORM'}</p>
                </div>
                <span className="w-2.5 h-2.5 rounded-full bg-indigo-400" />
              </div>
              <div className="sa-glass-panel rounded-xl p-4 flex items-center justify-between">
                <div>
                  <p className="text-xs text-slate-400">Active Support Sessions</p>
                  <p className="text-sm font-bold text-white mt-1">{summary?.activeSupportSessions ?? 0}</p>
                </div>
                <span className="w-2.5 h-2.5 rounded-full bg-cyan-400" />
              </div>
            </div>
          )}
        </main>
      </div>

      {/* ==================== MODAL: 4-STEP CREATE ORGANIZATION WIZARD ==================== */}
      {wizardOpen && (
        <div className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/75 backdrop-blur-sm" role="dialog" aria-modal="true" aria-label="Create Organization">
          <div className="w-full max-w-lg bg-[#0f1623] border border-[#1e293b] rounded-2xl shadow-2xl overflow-hidden">
            <div className="px-5 py-4 border-b border-[#1e293b] flex items-center justify-between">
              <h3 className="text-sm font-bold text-white">Create Organization — Step {wizardStep} of 4</h3>
              <button type="button" onClick={() => setWizardOpen(false)} className="text-slate-400 hover:text-white bg-transparent border-0">✕</button>
            </div>

            <div className="px-5 pt-4 grid grid-cols-4 gap-2 text-[10px] font-semibold text-center">
              {['1. Identity', '2. Profile', '3. Admin', '4. Confirm'].map((label, idx) => {
                const s = (idx + 1) as 1 | 2 | 3 | 4;
                const cls = wizardStep === s
                  ? 'bg-indigo-500/20 text-indigo-300 border-indigo-500/50'
                  : wizardStep > s
                  ? 'bg-emerald-500/15 text-emerald-300 border-emerald-500/40'
                  : 'bg-[#090d16] text-slate-500 border-[#1e293b]';
                return <div key={label} className={`py-1.5 px-2 rounded-lg border ${cls}`}>{label}</div>;
              })}
            </div>

            {wizardError && (
              <div className="mx-5 mt-3 p-3 rounded-lg bg-rose-500/10 border border-rose-500/40 text-rose-300 text-xs">{wizardError}</div>
            )}

            <form onSubmit={handleCreateOrganization} className="p-5 space-y-4 text-xs">
              {wizardStep === 1 && (
                <div className="space-y-3">
                  <label htmlFor="wiz-org-name" className="block space-y-1">
                    <span className="text-slate-300">Organization Name *</span>
                    <input id="wiz-org-name" name="wizName" value={wizName} onChange={(e) => setWizName(e.target.value)} required placeholder="e.g. Acme Manufacturing" className="w-full px-3 py-2 rounded-lg bg-[#090d16] border border-[#1e293b] text-white" />
                  </label>
                  <label htmlFor="wiz-legal-name" className="block space-y-1">
                    <span className="text-slate-300">Legal Entity Name</span>
                    <input id="wiz-legal-name" name="wizLegalName" value={wizLegalName} onChange={(e) => setWizLegalName(e.target.value)} placeholder="Acme Manufacturing Pvt. Ltd." className="w-full px-3 py-2 rounded-lg bg-[#090d16] border border-[#1e293b] text-white" />
                  </label>
                </div>
              )}

              {wizardStep === 2 && (
                <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                  <label htmlFor="wiz-industry" className="block space-y-1">
                    <span className="text-slate-300">Industry</span>
                    <input id="wiz-industry" name="wizIndustry" value={wizIndustry} onChange={(e) => setWizIndustry(e.target.value)} placeholder="Manufacturing / SaaS" className="w-full px-3 py-2 rounded-lg bg-[#090d16] border border-[#1e293b] text-white" />
                  </label>
                  <label htmlFor="wiz-country" className="block space-y-1">
                    <span className="text-slate-300">Country</span>
                    <input id="wiz-country" name="wizCountry" value={wizCountry} onChange={(e) => setWizCountry(e.target.value)} placeholder="India / United States" className="w-full px-3 py-2 rounded-lg bg-[#090d16] border border-[#1e293b] text-white" />
                  </label>
                  <label htmlFor="wiz-timezone" className="block space-y-1">
                    <span className="text-slate-300">Timezone</span>
                    <input id="wiz-timezone" name="wizTimezone" value={wizTimezone} onChange={(e) => setWizTimezone(e.target.value)} placeholder="UTC" className="w-full px-3 py-2 rounded-lg bg-[#090d16] border border-[#1e293b] text-white" />
                  </label>
                  <label htmlFor="wiz-contact-email" className="block space-y-1">
                    <span className="text-slate-300">Contact Email</span>
                    <input id="wiz-contact-email" name="wizContactEmail" type="email" value={wizContactEmail} onChange={(e) => setWizContactEmail(e.target.value)} placeholder="ops@acme.com" className="w-full px-3 py-2 rounded-lg bg-[#090d16] border border-[#1e293b] text-white" />
                  </label>
                </div>
              )}

              {wizardStep === 3 && (
                <div className="space-y-3">
                  <label htmlFor="wiz-admin-name" className="block space-y-1">
                    <span className="text-slate-300">Initial Org Admin Display Name *</span>
                    <input id="wiz-admin-name" name="wizAdminDisplayName" value={wizAdminDisplayName} onChange={(e) => setWizAdminDisplayName(e.target.value)} required placeholder="Priya Nair" className="w-full px-3 py-2 rounded-lg bg-[#090d16] border border-[#1e293b] text-white" />
                  </label>
                  <label htmlFor="wiz-admin-email" className="block space-y-1">
                    <span className="text-slate-300">Initial Org Admin Email *</span>
                    <input id="wiz-admin-email" name="wizAdminEmail" type="email" value={wizAdminEmail} onChange={(e) => setWizAdminEmail(e.target.value)} required placeholder="admin@acme.com" className="w-full px-3 py-2 rounded-lg bg-[#090d16] border border-[#1e293b] text-white" />
                  </label>
                  <label htmlFor="wiz-expiry-hours" className="block space-y-1">
                    <span className="text-slate-300">Invitation Expiry Hours (1–720)</span>
                    <input id="wiz-expiry-hours" name="wizExpiryHours" type="number" min={1} max={720} value={wizExpiryHours} onChange={(e) => setWizExpiryHours(Number(e.target.value))} required className="w-full px-3 py-2 rounded-lg bg-[#090d16] border border-[#1e293b] text-white font-mono" />
                  </label>
                </div>
              )}

              {wizardStep === 4 && (
                <div className="p-3.5 rounded-xl bg-[#090d16] border border-[#1e293b] space-y-1.5 text-slate-300">
                  <div><strong className="text-white">Organization:</strong> {wizName}</div>
                  <div><strong className="text-white">Legal Name:</strong> {wizLegalName || '—'}</div>
                  <div><strong className="text-white">Industry / Country:</strong> {[wizIndustry, wizCountry].filter(Boolean).join(' · ') || '—'}</div>
                  <div><strong className="text-white">Initial Org Admin:</strong> {wizAdminDisplayName} ({wizAdminEmail})</div>
                  <div><strong className="text-white">Activation Expiry:</strong> {wizExpiryHours} hours</div>
                </div>
              )}

              <div className="flex justify-end gap-2 pt-2">
                {wizardStep > 1 && (
                  <button type="button" onClick={() => setWizardStep((s) => (s - 1) as 1 | 2 | 3 | 4)} className="px-4 py-2 rounded-lg text-slate-300 hover:bg-slate-800 bg-transparent border border-[#1e293b]">
                    Back
                  </button>
                )}
                {wizardStep < 4 ? (
                  <button
                    type="button"
                    onClick={() => {
                      if (wizardStep === 1 && !wizName.trim()) { setWizardError('Organization Name is required.'); return; }
                      if (wizardStep === 3 && (!wizAdminDisplayName.trim() || !wizAdminEmail.trim())) { setWizardError('Initial Org Admin display name and email are required.'); return; }
                      setWizardError(null);
                      setWizardStep((s) => (s + 1) as 1 | 2 | 3 | 4);
                    }}
                    className="px-4 py-2 rounded-lg bg-indigo-600 hover:bg-indigo-500 text-white font-semibold border-0"
                  >
                    Next
                  </button>
                ) : (
                  <button type="submit" disabled={wizardSubmitting} className="px-4 py-2 rounded-lg bg-indigo-600 hover:bg-indigo-500 text-white font-semibold border-0">
                    {wizardSubmitting ? 'Provisioning...' : 'Provision & Send Activation'}
                  </button>
                )}
              </div>
            </form>
          </div>
        </div>
      )}

      {/* ==================== MODAL: ORGANIZATION MANAGEMENT & TELEMETRY ==================== */}
      {selectedOrg && (
        <div
          onClick={() => setSelectedOrg(null)}
          className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/75 backdrop-blur-sm"
          role="dialog"
          aria-modal="true"
          aria-label="Organization Detail"
        >
          <div
            onClick={(e) => e.stopPropagation()}
            className="w-full max-w-4xl bg-[#0f1623] border border-[#1e293b] rounded-2xl shadow-2xl overflow-hidden max-h-[92vh] flex flex-col"
          >
            <div className="px-6 py-4 border-b border-[#1e293b] flex items-center justify-between bg-[#0b101b]">
              <div className="flex items-center gap-3">
                <div className="w-9 h-9 rounded-lg bg-indigo-500/20 border border-indigo-500/30 flex items-center justify-center font-bold text-indigo-300 text-xs">
                  {getInitials(selectedOrg.name)}
                </div>
                <div>
                  <div className="flex items-center gap-2.5">
                    <h3 className="text-sm font-bold text-white">{selectedOrg.name}</h3>
                    <span className="font-mono text-[11px] text-indigo-300 bg-indigo-500/10 border border-indigo-500/25 px-2 py-0.5 rounded">{selectedOrg.orgCode}</span>
                    {statusBadge(selectedOrg.status)}
                  </div>
                  <div className="text-[11px] font-mono text-slate-400 mt-0.5">
                    Tenant ID: {formatShortTenantId(selectedOrg.name, selectedOrg.adminDisplayName ?? selectedOrg.activation?.adminDisplayName, selectedOrg.tenantId)} · {[selectedOrg.industry, selectedOrg.country, selectedOrg.timezone].filter(Boolean).join(' · ') || 'General'}
                  </div>
                </div>
              </div>
              <button type="button" onClick={() => setSelectedOrg(null)} className="text-slate-400 hover:text-white bg-transparent border-0 text-sm px-2 py-1">✕</button>
            </div>

            <div className="px-6 pt-3 border-b border-[#1e293b] bg-[#0b101b] flex items-center gap-2">
              <button
                type="button"
                onClick={() => setOrgModalTab('overview')}
                className={`px-3.5 py-2 text-xs font-semibold border-b-2 transition bg-transparent border-t-0 border-l-0 border-r-0 ${
                  orgModalTab === 'overview' ? 'border-indigo-500 text-white' : 'border-transparent text-slate-400 hover:text-slate-200'
                }`}
              >
                Management &amp; Telemetry
              </button>
              <button
                type="button"
                onClick={() => setOrgModalTab('profile')}
                className={`px-3.5 py-2 text-xs font-semibold border-b-2 transition bg-transparent border-t-0 border-l-0 border-r-0 ${
                  orgModalTab === 'profile' ? 'border-indigo-500 text-white' : 'border-transparent text-slate-400 hover:text-slate-200'
                }`}
              >
                Profile &amp; Lifecycle
              </button>
            </div>

            <div className="p-6 space-y-5 text-xs overflow-y-auto">
              {detailError && (
                <div className="rounded-xl bg-rose-500/10 border border-rose-500/30 px-4 py-2.5 text-xs text-rose-300 flex items-center justify-between gap-2">
                  <span>{detailError}</span>
                  <button type="button" onClick={() => setDetailError(null)} className="text-rose-200 hover:text-white bg-transparent border-0">Dismiss</button>
                </div>
              )}
              {detailNotice && (
                <div className="rounded-xl bg-emerald-500/10 border border-emerald-500/30 px-4 py-2.5 text-xs text-emerald-300 flex items-center justify-between gap-2">
                  <span>{detailNotice}</span>
                  <button type="button" onClick={() => setDetailNotice(null)} className="text-emerald-200 hover:text-white bg-transparent border-0">Dismiss</button>
                </div>
              )}
              {orgModalTab === 'overview' && (
                <>
                  {orgOverviewLoading && !orgOverview ? (
                    <p className="text-slate-400 py-8 text-center">Loading organization management telemetry...</p>
                  ) : orgOverview ? (
                    <div className="space-y-5">
                      {/* Top 4 KPI Cards: API Usage, Billing, Users, Workflows */}
                      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-3.5">
                        <div className="p-4 rounded-xl bg-[#090d16] border border-[#1e293b]">
                          <div className="text-[10px] uppercase tracking-wider text-slate-400 font-semibold">API &amp; Audit Activity</div>
                          <div className="text-2xl font-bold text-white mt-1 font-mono">{orgOverview.apiUsage.totalAuditEvents}</div>
                          <div className="text-[11px] text-slate-400 mt-1.5 space-y-0.5">
                            <div>24h: <span className="text-indigo-300 font-mono">{orgOverview.apiUsage.eventsLast24h}</span> · 7d: <span className="text-indigo-300 font-mono">{orgOverview.apiUsage.eventsLast7d}</span></div>
                            <div>Support Sessions: <span className="text-amber-300 font-mono">{orgOverview.apiUsage.activeSupportSessions}</span></div>
                          </div>
                        </div>

                        <div className="p-4 rounded-xl bg-[#090d16] border border-[#1e293b]">
                          <div className="text-[10px] uppercase tracking-wider text-slate-400 font-semibold">Billing &amp; Plan</div>
                          <div className="text-base font-bold text-white mt-1 font-mono truncate">{orgOverview.billing.planCode}</div>
                          <div className="mt-1.5 flex items-center gap-2 flex-wrap">
                            <span className="px-2 py-0.5 rounded bg-emerald-500/15 text-emerald-300 border border-emerald-500/30 text-[10px] font-semibold">
                              {orgOverview.billing.billingStatus}
                            </span>
                            <span className="text-[11px] text-slate-400">Invoices: {orgOverview.billing.invoiceCount}</span>
                          </div>
                          <button
                            type="button"
                            onClick={() => {
                              setSubTenantId(selectedOrg.tenantId);
                              setSelectedOrg(null);
                              setActiveSection('subscriptions');
                            }}
                            className="mt-2 text-[11px] text-indigo-400 hover:text-indigo-300 underline bg-transparent border-0 p-0"
                          >
                            Configure Billing →
                          </button>
                        </div>

                        <div className="p-4 rounded-xl bg-[#090d16] border border-[#1e293b]">
                          <div className="text-[10px] uppercase tracking-wider text-slate-400 font-semibold">Users</div>
                          <div className="text-2xl font-bold text-white mt-1 font-mono">{orgOverview.users.totalUsers}</div>
                          <div className="text-[11px] text-slate-400 mt-1.5">
                            Active: <span className="text-emerald-400 font-mono">{orgOverview.users.activeUsers}</span> · Invited: <span className="text-amber-300 font-mono">{orgOverview.users.invitedUsers}</span> · Deactivated: <span className="text-slate-300 font-mono">{orgOverview.users.deactivatedUsers}</span>
                          </div>
                        </div>

                        <div className="p-4 rounded-xl bg-[#090d16] border border-[#1e293b]">
                          <div className="text-[10px] uppercase tracking-wider text-slate-400 font-semibold">Workflows (Open vs Closed)</div>
                          <div className="text-2xl font-bold text-white mt-1 font-mono">{orgOverview.workflows.totalInstances}</div>
                          <div className="text-[11px] text-slate-400 mt-1.5 space-y-0.5">
                            <div>
                              Open: <span className="text-amber-300 font-mono">{orgOverview.workflows.openInstances}</span> · Closed: <span className="text-emerald-400 font-mono">{orgOverview.workflows.closedInstances}</span>
                            </div>
                            <div>
                              Completed: <span className="text-emerald-300 font-mono">{orgOverview.workflows.completedInstances}</span> · Rejected: <span className="text-rose-300 font-mono">{orgOverview.workflows.rejectedInstances}</span> · SLA Breached: <span className="text-rose-400 font-mono">{orgOverview.workflows.slaBreachedCount}</span>
                            </div>
                          </div>
                        </div>
                      </div>

                      {/* Departments & Workload Breakdown */}
                      <div className="rounded-xl bg-[#090d16] border border-[#1e293b] overflow-hidden">
                        <div className="px-4 py-3 border-b border-[#1e293b] flex items-center justify-between">
                          <div>
                            <h4 className="text-xs font-bold text-white">Departments &amp; Workload</h4>
                            <p className="text-[11px] text-slate-400">
                              Total: {orgOverview.departments.totalDepartments} · Active: {orgOverview.departments.activeDepartments} · Archived: {orgOverview.departments.archivedDepartments}
                            </p>
                          </div>
                          <span className="text-[10px] text-slate-500">Task counts only (internal payloads hidden)</span>
                        </div>
                        {orgOverview.departments.items.length === 0 ? (
                          <p className="p-4 text-xs text-slate-400">No departments configured for this organization yet.</p>
                        ) : (
                          <div className="overflow-x-auto">
                            <table className="w-full text-left border-collapse">
                              <thead>
                                <tr className="text-[10px] font-semibold uppercase tracking-wider text-slate-400 bg-[#0b101b] border-b border-[#1e293b]">
                                  <th className="py-2.5 px-4">Department</th>
                                  <th className="py-2.5 px-3">Status</th>
                                  <th className="py-2.5 px-3 text-right">Active Users</th>
                                  <th className="py-2.5 px-3 text-right">Open Workload</th>
                                  <th className="py-2.5 px-3 text-right">Sent Back</th>
                                  <th className="py-2.5 px-3 text-right">Closed Work</th>
                                  <th className="py-2.5 px-4 text-right">Total Tasks</th>
                                </tr>
                              </thead>
                              <tbody className="divide-y divide-[#1e293b]/60 text-xs">
                                {orgOverview.departments.items.map((dept) => (
                                  <tr key={dept.departmentId} className="hover:bg-white/[0.02]">
                                    <td className="py-2.5 px-4 font-semibold text-white">{dept.departmentName}</td>
                                    <td className="py-2.5 px-3">
                                      <span className={`px-2 py-0.5 rounded-full text-[10px] font-semibold border ${
                                        dept.status === 'ACTIVE'
                                          ? 'bg-emerald-500/15 text-emerald-300 border-emerald-500/30'
                                          : 'bg-slate-700/40 text-slate-300 border-slate-600/40'
                                      }`}>
                                        {dept.status}
                                      </span>
                                    </td>
                                    <td className="py-2.5 px-3 text-right font-mono text-slate-300">{dept.activeUsers}</td>
                                    <td className="py-2.5 px-3 text-right font-mono text-amber-300">
                                      {dept.openTasks} <span className="text-[10px] text-slate-500">({dept.queuedTasks}Q/{dept.claimedTasks}C)</span>
                                    </td>
                                    <td className="py-2.5 px-3 text-right font-mono text-slate-300">{dept.sentBackTasks}</td>
                                    <td className="py-2.5 px-3 text-right font-mono text-emerald-300">{dept.closedTasks}</td>
                                    <td className="py-2.5 px-4 text-right font-mono text-white font-semibold">{dept.totalTasks}</td>
                                  </tr>
                                ))}
                              </tbody>
                            </table>
                          </div>
                        )}
                      </div>
                    </div>
                  ) : (
                    <p className="text-amber-300 py-4">Telemetry summary is currently unavailable for this organization.</p>
                  )}
                </>
              )}

              {orgModalTab === 'profile' && (
                <>
                  <div className="p-3.5 rounded-xl bg-[#090d16] border border-[#1e293b] flex flex-wrap items-center justify-between gap-3">
                    <div>
                      <div className="font-semibold text-white">
                        Tenant ID:{' '}
                        <span className="font-mono text-indigo-300">
                          {formatShortTenantId(selectedOrg.name, editAdminDisplayName || selectedOrg.adminDisplayName || selectedOrg.activation?.adminDisplayName, selectedOrg.tenantId)}
                        </span>
                        <span className="text-slate-500 font-normal ml-2">· Org Code: <span className="font-mono text-slate-300">{selectedOrg.orgCode}</span></span>
                      </div>
                      <div className="text-slate-400 mt-0.5">
                        Invitation Expiry: {editExpiryMinutes} min (within 1h) · Activated: {formatDate(selectedOrg.activatedAt)}
                      </div>
                    </div>
                    {statusBadge(selectedOrg.status)}
                  </div>

                  {selectedOrg.activation && (
                    <div className="p-3.5 rounded-xl bg-[#090d16] border border-[#1e293b] flex flex-wrap items-center justify-between gap-3">
                      <div className="space-y-1">
                        <div className="text-[11px] font-semibold text-slate-300">Latest Activation Token</div>
                        <div className="text-slate-400">Admin: {selectedOrg.activation.adminDisplayName} ({selectedOrg.activation.adminEmail})</div>
                        <div className="text-slate-400">Status: {selectedOrg.activation.status} · Expires: {formatDate(selectedOrg.activation.expiresAt)}</div>
                      </div>
                      {selectedOrg.status === 'PENDING_ACTIVATION' && (
                        <button
                          type="button"
                          disabled={detailResending}
                          onClick={() => void handleResendFromModal()}
                          className="px-3.5 py-2 rounded-lg bg-amber-500/15 hover:bg-amber-500/25 text-amber-300 border border-amber-500/30 font-semibold text-xs disabled:opacity-50"
                        >
                          {detailResending ? 'Sending Activation...' : 'Resend Activation Link'}
                        </button>
                      )}
                    </div>
                  )}

                  <form onSubmit={handleSaveProfile} className="space-y-4 [color-scheme:dark]">
                    <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                      <label htmlFor="sa-edit-name" className="space-y-1">
                        <span className="text-slate-300">Organization Name *</span>
                        <input id="sa-edit-name" name="editName" value={editName} onChange={(e) => setEditName(e.target.value)} required className="w-full px-3 py-2 rounded-lg bg-[#090d16] border border-[#1e293b] text-white" />
                      </label>
                      <label htmlFor="sa-edit-legal" className="space-y-1">
                        <span className="text-slate-300">Organization Legal Name</span>
                        <input id="sa-edit-legal" name="editLegalName" value={editLegalName} onChange={(e) => setEditLegalName(e.target.value)} className="w-full px-3 py-2 rounded-lg bg-[#090d16] border border-[#1e293b] text-white" />
                      </label>
                      <div className="space-y-1">
                        <span className="text-slate-300 block">Industry</span>
                        <div className="relative grid grid-cols-2 p-1 rounded-lg bg-[#090d16] border border-[#1e293b]" role="group" aria-label="Industry selector">
                          <div
                            className={`absolute top-1 bottom-1 w-[calc(50%-4px)] rounded-md bg-indigo-600 transition-transform duration-200 ${
                              editIndustry.toLowerCase().includes('it') ? 'translate-x-[calc(100%+4px)]' : 'translate-x-0'
                            }`}
                          />
                          <button
                            type="button"
                            onClick={() => setEditIndustry('Manufacturing')}
                            className={`relative z-10 py-1.5 text-xs font-semibold rounded-md transition border-0 bg-transparent ${
                              !editIndustry.toLowerCase().includes('it') ? 'text-white' : 'text-slate-400 hover:text-slate-200'
                            }`}
                          >
                            Manufacturing
                          </button>
                          <button
                            type="button"
                            onClick={() => setEditIndustry('IT Company')}
                            className={`relative z-10 py-1.5 text-xs font-semibold rounded-md transition border-0 bg-transparent ${
                              editIndustry.toLowerCase().includes('it') ? 'text-white' : 'text-slate-400 hover:text-slate-200'
                            }`}
                          >
                            IT Company
                          </button>
                        </div>
                      </div>
                      <label htmlFor="sa-edit-country" className="space-y-1">
                        <span className="text-slate-300">Country</span>
                        <select
                          id="sa-edit-country"
                          name="editCountry"
                          value={editCountry}
                          onChange={(e) => {
                            const nextCountry = e.target.value;
                            setEditCountry(nextCountry);
                            const matched = COUNTRY_OPTIONS.find((c) => c.name === nextCountry);
                            if (matched) {
                              setEditTimezone(matched.defaultTimezone);
                            }
                          }}
                          className="w-full px-3 py-2 rounded-lg bg-[#090d16] border border-[#1e293b] text-white"
                        >
                          <option value="">Select Country...</option>
                          {editCountry && !COUNTRY_OPTIONS.some((c) => c.name === editCountry) && (
                            <option value={editCountry}>{editCountry}</option>
                          )}
                          {COUNTRY_OPTIONS.map((c) => (
                            <option key={c.name} value={c.name}>{c.name}</option>
                          ))}
                        </select>
                      </label>
                      <label htmlFor="sa-edit-timezone" className="space-y-1">
                        <span className="text-slate-300">Timezone</span>
                        <select
                          id="sa-edit-timezone"
                          name="editTimezone"
                          value={editTimezone}
                          onChange={(e) => setEditTimezone(e.target.value)}
                          className="w-full px-3 py-2 rounded-lg bg-[#090d16] border border-[#1e293b] text-white"
                        >
                          <option value="">Select Timezone...</option>
                          {editTimezone && !TIMEZONE_OPTIONS.some((tz) => tz.value === editTimezone) && (
                            <option value={editTimezone}>{editTimezone}</option>
                          )}
                          {TIMEZONE_OPTIONS.map((tz) => (
                            <option key={tz.value} value={tz.value}>{tz.label}</option>
                          ))}
                        </select>
                      </label>
                      <label htmlFor="sa-edit-contact-email" className="space-y-1">
                        <span className="text-slate-300">Contact Email</span>
                        <input id="sa-edit-contact-email" name="editContactEmail" type="email" value={editContactEmail} onChange={(e) => setEditContactEmail(e.target.value)} className="w-full px-3 py-2 rounded-lg bg-[#090d16] border border-[#1e293b] text-white" />
                      </label>
                      <label htmlFor="sa-edit-expiry-minutes" className="space-y-1">
                        <span className="text-slate-300">Invitation Expiry (Minutes · Within 1 Hour)</span>
                        <select
                          id="sa-edit-expiry-minutes"
                          name="editExpiryMinutes"
                          value={editExpiryMinutes}
                          onChange={(e) => setEditExpiryMinutes(Number(e.target.value) || 30)}
                          className="w-full px-3 py-2 rounded-lg bg-[#090d16] border border-[#1e293b] text-white font-mono"
                        >
                          {INVITATION_EXPIRY_MINUTE_OPTIONS.map((mins) => (
                            <option key={mins} value={mins}>{mins} minutes</option>
                          ))}
                        </select>
                      </label>
                    </div>

                    <div className="pt-3 border-t border-[#1e293b] space-y-3">
                      <div className="flex flex-wrap items-center justify-between gap-2">
                        <span className="text-xs font-semibold text-slate-200">Primary Organization Admin Details</span>
                        <div className="flex items-center gap-3">
                          {selectedOrg.adminUserCode && (
                            <span className="text-[11px] font-mono text-indigo-300">Admin Login ID: {selectedOrg.adminUserCode}</span>
                          )}
                          {selectedOrg.status === 'ACTIVE' && (
                            <button
                              type="button"
                              onClick={() => {
                                setShowAdminPasswordForm((prev) => !prev);
                                setDetailError(null);
                              }}
                              className="px-3 py-1.5 rounded-lg bg-indigo-500/15 hover:bg-indigo-500/25 text-indigo-300 border border-indigo-500/30 font-semibold text-[11px]"
                            >
                              {showAdminPasswordForm ? 'Cancel Password Change' : 'Change Admin Password'}
                            </button>
                          )}
                        </div>
                      </div>
                      {showAdminPasswordForm && selectedOrg.status === 'ACTIVE' && (
                        <div className="p-3.5 rounded-xl bg-[#05080f] border border-indigo-500/30 space-y-3">
                          <div className="text-[11px] font-semibold text-indigo-300">
                            Set New Admin Password Directly
                          </div>
                          <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                            <label htmlFor="sa-direct-new-pwd" className="space-y-1">
                              <span className="text-slate-300">New Password *</span>
                              <input
                                id="sa-direct-new-pwd"
                                type="password"
                                minLength={8}
                                maxLength={72}
                                value={newAdminPassword}
                                onChange={(e) => setNewAdminPassword(e.target.value)}
                                onKeyDown={(e) => {
                                  if (e.key === 'Enter') {
                                    e.preventDefault();
                                    void handleResetAdminPassword();
                                  }
                                }}
                                placeholder="Minimum 8 characters"
                                className="w-full px-3 py-2 rounded-lg bg-[#090d16] border border-[#1e293b] text-white"
                              />
                            </label>
                            <label htmlFor="sa-direct-confirm-pwd" className="space-y-1">
                              <span className="text-slate-300">Confirm New Password *</span>
                              <input
                                id="sa-direct-confirm-pwd"
                                type="password"
                                minLength={8}
                                maxLength={72}
                                value={confirmAdminPassword}
                                onChange={(e) => setConfirmAdminPassword(e.target.value)}
                                onKeyDown={(e) => {
                                  if (e.key === 'Enter') {
                                    e.preventDefault();
                                    void handleResetAdminPassword();
                                  }
                                }}
                                placeholder="Re-enter new password"
                                className="w-full px-3 py-2 rounded-lg bg-[#090d16] border border-[#1e293b] text-white"
                              />
                            </label>
                          </div>
                          <div className="flex justify-end">
                            <button
                              type="button"
                              disabled={detailResettingPassword}
                              onClick={() => void handleResetAdminPassword()}
                              className="px-4 py-2 rounded-lg bg-indigo-600 hover:bg-indigo-500 text-white font-semibold text-xs border-0 disabled:opacity-50"
                            >
                              {detailResettingPassword ? 'Updating Password...' : 'Update Admin Password'}
                            </button>
                          </div>
                        </div>
                      )}
                      <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                        <label htmlFor="sa-edit-admin-name" className="space-y-1">
                          <span className="text-slate-300">Admin Display Name</span>
                          <input id="sa-edit-admin-name" name="editAdminDisplayName" value={editAdminDisplayName} onChange={(e) => setEditAdminDisplayName(e.target.value)} className="w-full px-3 py-2 rounded-lg bg-[#090d16] border border-[#1e293b] text-white" />
                        </label>
                        <label htmlFor="sa-edit-admin-email" className="space-y-1">
                          <span className="text-slate-300">Admin Email</span>
                          <input id="sa-edit-admin-email" name="editAdminEmail" type="email" value={editAdminEmail} onChange={(e) => setEditAdminEmail(e.target.value)} className="w-full px-3 py-2 rounded-lg bg-[#090d16] border border-[#1e293b] text-white" />
                        </label>
                      </div>
                      <p className="text-[11px] text-slate-400">
                        {selectedOrg.status === 'PENDING_ACTIVATION'
                          ? 'Changing Admin Email rotates the pending activation token and dispatches a new activation link.'
                          : 'Primary administrator details are used for organization activation, official notifications, and admin portal sign-in.'}
                      </p>
                    </div>

                    <div className="flex justify-end gap-2 pt-2">
                      <button type="button" onClick={() => setSelectedOrg(null)} className="px-4 py-2 rounded-lg text-slate-300 hover:bg-slate-800 bg-transparent border border-[#1e293b]">
                        Close
                      </button>
                      <button type="submit" disabled={detailSaving} className="px-4 py-2 rounded-lg bg-indigo-600 hover:bg-indigo-500 text-white font-semibold border-0">
                        {detailSaving ? 'Saving...' : 'Save Profile'}
                      </button>
                    </div>
                  </form>
                </>
              )}
            </div>
          </div>
        </div>
      )}

      {/* ==================== SLIDE-OVER AUDIT EVENT INSPECTOR DRAWER ==================== */}
      {drawerEvent && (
        <>
          <div onClick={() => setDrawerEvent(null)} className="fixed inset-0 z-50 bg-black/60 backdrop-blur-sm" />
          <aside className="fixed top-0 right-0 z-50 h-screen w-full max-w-md bg-[#0b101b] border-l border-[#1e293b] shadow-2xl flex flex-col">
            <div className="px-5 py-4 border-b border-[#1e293b] flex items-center justify-between">
              <div>
                <h3 className="text-sm font-bold text-white">Audit Event Inspector</h3>
                <p className="text-[11px] font-mono text-indigo-400">{drawerEvent.id}</p>
              </div>
              <button type="button" onClick={() => setDrawerEvent(null)} className="p-1.5 rounded-lg hover:bg-slate-800 text-slate-400 hover:text-white bg-transparent border-0">✕</button>
            </div>
            <div className="flex-1 overflow-y-auto p-5 space-y-4 text-xs">
              <div className="grid grid-cols-2 gap-3">
                <div className="p-3 rounded-lg bg-[#090d16] border border-[#1e293b]">
                  <p className="text-[10px] text-slate-500 uppercase">Severity</p>
                  <div className="mt-1">{severityBadge(inferSeverity(drawerEvent.action))}</div>
                </div>
                <div className="p-3 rounded-lg bg-[#090d16] border border-[#1e293b]">
                  <p className="text-[10px] text-slate-500 uppercase">Entity</p>
                  <p className="font-mono text-white mt-1">{drawerEvent.entityType}</p>
                </div>
              </div>
              <div className="p-3 rounded-lg bg-[#090d16] border border-[#1e293b] space-y-2">
                <div className="flex justify-between"><span className="text-slate-500">Action</span><span className="font-mono text-indigo-300">{drawerEvent.action}</span></div>
                <div className="flex justify-between"><span className="text-slate-500">Timestamp</span><span className="font-mono text-slate-200">{formatDate(drawerEvent.occurredAt ?? drawerEvent.createdAt)}</span></div>
                <div className="flex justify-between"><span className="text-slate-500">Actor</span><span className="text-slate-200">{drawerEvent.actorEmail ?? drawerEvent.actorRole ?? 'System'}</span></div>
                <div className="flex justify-between"><span className="text-slate-500">Source</span><span className="font-mono text-slate-300">{drawerEvent.source ?? '—'}</span></div>
              </div>
              <div>
                <p className="text-[10px] uppercase font-semibold text-slate-400 mb-1.5">Event JSON Payload</p>
                <pre className="p-3 rounded-lg bg-[#05080f] border border-[#1e293b] font-mono text-[11px] text-cyan-300 overflow-x-auto leading-relaxed">
                  {JSON.stringify(drawerEvent, null, 2)}
                </pre>
              </div>
            </div>
            <div className="p-4 border-t border-[#1e293b]">
              <button
                type="button"
                onClick={() => {
                  void navigator.clipboard?.writeText(JSON.stringify(drawerEvent, null, 2));
                  setNotice('Audit event JSON copied to clipboard.');
                }}
                className="w-full py-2.5 rounded-lg bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-semibold border-0"
              >
                Copy JSON Payload
              </button>
            </div>
          </aside>
        </>
      )}
    </div>
  );
}
