const API_BASE_URL = (import.meta.env.VITE_API_BASE_URL ?? '').replace(/\/+$/, '');

export class ApiError extends Error {
  readonly status: number;

  constructor(status: number, message: string) {
    super(message);
    this.status = status;
  }
}

export type PrincipalScope = 'PLATFORM' | 'TENANT';

export interface IdentifyOrganizationResponse {
  tenantId: string;
  organizationId: string;
  orgCode: string;
  name: string;
}

export interface LoginResponse {
  token?: string;
  accessToken?: string;
  expiresAt: string;
  refreshToken?: string;
  refreshExpiresAt?: string;
  scope: PrincipalScope;
  tenantId: string | null;
  roles: string[];
}

export interface TenantMeResponse {
  userId: string;
  tenantId: string;
  organizationId: string;
  email: string;
  roles: string[];
  permissions?: string[];
}

export interface SuperAdminSummary {
  totalOrganizations: number;
  pendingActivationOrganizations?: number;
  activeOrganizations: number;
  suspendedOrganizations: number;
  activeSupportSessions: number;
}

export interface OrgAdminSummary {
  totalEmployees: number;
  departments: number;
  workflowsExecuted: number;
  pendingApprovals: number;
  pausedInstances: number;
}

export interface DeptManagerSummary {
  departmentId: string;
  queuedTasks: number;
  slaBreachedCount: number;
}

export interface EmployeeSummary {
  myDrafts: number;
  myInProgress: number;
  myCompleted: number;
  unreadNotifications: number;
}

export interface DepartmentItem {
  id: string;
  name: string;
  status: string;
}

export interface AuditEventItem {
  id: string;
  actorEmail?: string;
  actorRole?: string;
  action: string;
  entityType: string;
  entityId?: string;
  source?: string;
  reason?: string | null;
  occurredAt?: string;
  createdAt?: string;
}

export type OrganizationStatus = 'PENDING_ACTIVATION' | 'ACTIVE' | 'SUSPENDED';

export interface OrganizationSummary {
  id: string;
  tenantId: string;
  orgCode: string;
  name: string;
  legalName?: string | null;
  industry?: string | null;
  country?: string | null;
  timezone?: string | null;
  contactEmail?: string | null;
  status: OrganizationStatus;
  activatedAt?: string | null;
  createdAt: string;
}

export interface ActivationMetadata {
  adminEmail: string;
  adminDisplayName: string;
  status: string;
  expiresAt: string;
  usedAt?: string | null;
  createdAt: string;
}

export interface OrganizationDetail extends OrganizationSummary {
  invitationExpiryHours: number;
  adminEmail?: string | null;
  adminDisplayName?: string | null;
  adminUserCode?: string | null;
  updatedAt: string;
  activation?: ActivationMetadata | null;
}

export interface CreatedOrganizationResponse extends OrganizationSummary {
  invitationExpiryHours: number;
  adminEmail: string;
  activationExpiresAt: string;
  emailDispatched: boolean;
}

export interface ResendActivationResponse {
  tenantId: string;
  organizationId: string;
  adminEmail: string;
  expiresAt: string;
  emailDispatched: boolean;
}

export interface PageResponse<T> {
  content: T[];
  totalElements: number;
  totalPages: number;
  number: number;
  size: number;
}

export interface CreateOrganizationPayload {
  name: string;
  legalName?: string;
  industry?: string;
  country?: string;
  timezone?: string;
  contactEmail?: string;
  adminEmail: string;
  adminDisplayName: string;
  invitationExpiryHours?: number;
}

export interface UpdateOrganizationProfilePayload {
  name?: string;
  legalName?: string;
  industry?: string;
  country?: string;
  timezone?: string;
  contactEmail?: string;
  adminEmail?: string;
  adminDisplayName?: string;
  invitationExpiryHours?: number;
}

export type BillingStatus = 'TRIAL' | 'ACTIVE' | 'PAST_DUE' | 'SUSPENDED' | 'CANCELLED';

export interface WorkflowDefinitionItem {
  id: string;
  name: string;
  description?: string | null;
  status: string;
  currentPublishedVersionId?: string | null;
}

export interface WorkflowFormFieldItem {
  id: string;
  fieldKey: string;
  fieldType: 'text' | 'number' | 'amount' | 'date' | 'dropdown' | 'file_upload';
  label: string;
  helpText?: string | null;
  required: boolean;
  optionsJson?: string | null;
  defaultValue?: string | null;
  fieldOrder: number;
}

export interface WorkflowInstanceItem {
  id: string;
  workflowDefinitionId: string;
  workflowVersionId?: string | null;
  requesterId: string;
  status: 'DRAFT' | 'IN_PROGRESS' | 'SENT_BACK' | 'COMPLETED' | 'REJECTED' | 'CANCELLED';
  currentPhaseId?: string | null;
  formDataJson?: string | null;
  sentBackFieldsJson?: string | null;
  rejectionReasonCode?: string | null;
  rejectionExplanation?: string | null;
  cancellationCategory?: string | null;
  cancellationExplanation?: string | null;
  slaStartedAt?: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface WorkflowTaskItem {
  id: string;
  instanceId: string;
  phaseId: string;
  targetDepartmentId?: string | null;
  targetRoleCode?: string | null;
  status: 'QUEUED' | 'CLAIMED' | 'COMPLETED' | 'REJECTED' | 'SENT_BACK' | 'CANCELLED';
  assigneeId?: string | null;
  decisionComment?: string | null;
  createdAt: string;
}

export interface NotificationItem {
  id: string;
  instanceId?: string | null;
  eventType: string;
  title: string;
  body: string;
  readAt?: string | null;
  createdAt: string;
}

const NO_REFRESH_PATHS = new Set([
  '/api/auth/refresh',
  '/api/platform/auth/refresh',
  '/api/auth/login',
  '/api/platform/auth/login',
  '/api/auth/identify-organization',
  '/api/auth/forgot-password',
  '/api/auth/reset-password',
  '/api/auth/activate-organization/validate',
  '/api/auth/activate-organization',
  '/api/v1/auth/verify-email',
  '/api/v1/auth/resend-verification',
]);

let unauthorizedHandler: (() => void) | null = null;
let refreshSessionHandler: (() => Promise<string | null>) | null = null;
let inFlightRefresh: Promise<string | null> | null = null;

/** Registers a global callback invoked when any authenticated request returns 401 and refresh fails. */
export function setUnauthorizedHandler(handler: (() => void) | null): void {
  unauthorizedHandler = handler;
}

/** Registers a single-flight refresh handler used to obtain a fresh access token on 401. */
export function setRefreshSessionHandler(handler: (() => Promise<string | null>) | null): void {
  refreshSessionHandler = handler;
}

async function runSingleFlightRefresh(): Promise<string | null> {
  if (!refreshSessionHandler) {
    return null;
  }
  if (!inFlightRefresh) {
    inFlightRefresh = refreshSessionHandler().finally(() => {
      inFlightRefresh = null;
    });
  }
  return inFlightRefresh;
}

async function request<T>(
  path: string,
  options: RequestInit = {},
  token?: string | null,
  allowRetry = true
): Promise<T> {
  const headers = new Headers(options.headers);
  if (!headers.has('Content-Type') && options.body) {
    headers.set('Content-Type', 'application/json');
  }
  if (token) {
    headers.set('Authorization', `Bearer ${token}`);
  }

  const resolvedPath = path.startsWith('http://') || path.startsWith('https://')
    ? path
    : `${API_BASE_URL}${path}`;

  const response = await fetch(resolvedPath, {
    ...options,
    credentials: 'include',
    headers,
  });

  if (response.status === 401) {
    if (allowRetry && token && !NO_REFRESH_PATHS.has(path)) {
      const nextToken = await runSingleFlightRefresh();
      if (nextToken) {
        return request<T>(path, options, nextToken, false);
      }
    }
    if (token && unauthorizedHandler) {
      unauthorizedHandler();
    }
    throw new ApiError(401, 'Session expired or invalid credentials');
  }

  if (!response.ok) {
    let message = `Request failed with status ${response.status}`;
    try {
      const body = await response.json();
      if (body?.message) {
        message = body.message;
      } else if (body?.error) {
        message = body.error;
      }
    } catch {
      // Ignore non-JSON error bodies
    }
    throw new ApiError(response.status, message);
  }

  if (response.status === 204) {
    return undefined as T;
  }

  return response.json() as Promise<T>;
}

export function identifyOrganization(orgCode: string): Promise<IdentifyOrganizationResponse> {
  return request<IdentifyOrganizationResponse>('/api/auth/identify-organization', {
    method: 'POST',
    body: JSON.stringify({ orgCode }),
  });
}

export function loginTenant(tenantId: string, userId: string, password: string): Promise<LoginResponse> {
  return request<LoginResponse>('/api/auth/login', {
    method: 'POST',
    body: JSON.stringify({ tenantId, userId, password }),
  });
}

export function loginPlatform(email: string, password: string): Promise<LoginResponse> {
  return request<LoginResponse>('/api/platform/auth/login', {
    method: 'POST',
    body: JSON.stringify({ email, password }),
  });
}

export function refreshAuthToken(): Promise<LoginResponse> {
  return request<LoginResponse>(
    '/api/auth/refresh',
    {
      method: 'POST',
      headers: {
        'X-FlowNexus-Client': 'web',
      },
    },
    null,
    false
  );
}

export function refreshPlatformAuthToken(): Promise<LoginResponse> {
  return request<LoginResponse>(
    '/api/platform/auth/refresh',
    {
      method: 'POST',
      headers: {
        'X-FlowNexus-Client': 'web',
      },
    },
    null,
    false
  );
}

export function forgotPassword(orgCode: string, email: string): Promise<{ message: string }> {
  return request<{ message: string }>('/api/auth/forgot-password', {
    method: 'POST',
    body: JSON.stringify({ orgCode, email }),
  });
}

export function resetPassword(token: string, newPassword: string): Promise<void> {
  return request<void>('/api/auth/reset-password', {
    method: 'POST',
    body: JSON.stringify({ token, newPassword }),
  });
}

export interface OrganizationActivationValidationResponse {
  organizationName: string;
  orgCode: string;
  adminEmail: string;
  adminDisplayName: string;
  expiresAt: string;
}

export interface CompletedOrganizationActivationResponse {
  organizationName: string;
  orgCode: string;
  adminEmail: string;
  adminUserCode?: string | null;
  status: string;
  temporaryPassword?: string | null;
}

export function validateOrganizationActivation(
  token: string
): Promise<OrganizationActivationValidationResponse> {
  return request<OrganizationActivationValidationResponse>(
    `/api/auth/activate-organization/validate?token=${encodeURIComponent(token)}`,
    { method: 'GET' }
  );
}

export function completeOrganizationActivation(
  token: string,
  password?: string
): Promise<CompletedOrganizationActivationResponse> {
  return request<CompletedOrganizationActivationResponse>('/api/auth/activate-organization', {
    method: 'POST',
    body: JSON.stringify(password ? { token, password } : { token }),
  });
}

export interface VerifyEmailResponse {
  emailVerified: boolean;
  email: string;
  orgCode: string;
  emailVerifiedAt: string;
  organizationStatus: string;
}

export interface VerificationStatusResponse {
  emailVerified: boolean;
  emailVerifiedAt?: string | null;
  userStatus: string;
  organizationStatus: string;
}

export function verifyEmail(token: string): Promise<VerifyEmailResponse> {
  return request<VerifyEmailResponse>('/api/v1/auth/verify-email', {
    method: 'POST',
    body: JSON.stringify({ token }),
  });
}

export function resendVerificationEmail(orgCode: string, email: string): Promise<{ message: string }> {
  return request<{ message: string }>('/api/v1/auth/resend-verification', {
    method: 'POST',
    body: JSON.stringify({ orgCode, email }),
  });
}

export function fetchVerificationStatus(token: string): Promise<VerificationStatusResponse> {
  return request<VerificationStatusResponse>('/api/v1/auth/verification-status', {}, token);
}

export function logoutTenant(token: string): Promise<void> {
  return request<void>('/api/auth/logout', { method: 'POST' }, token, false);
}

export function logoutPlatform(token: string): Promise<void> {
  return request<void>('/api/platform/auth/logout', { method: 'POST' }, token, false);
}

export function fetchTenantMe(token: string): Promise<TenantMeResponse> {
  return request<TenantMeResponse>('/api/tenant/me', {}, token);
}

export function fetchSuperAdminSummary(token: string): Promise<SuperAdminSummary> {
  return request<SuperAdminSummary>('/api/platform/dashboard/summary', {}, token);
}

export function fetchPlatformAuditEvents(token: string): Promise<AuditEventItem[]> {
  return request<AuditEventItem[]>('/api/platform/audit/events', {}, token);
}

export function fetchPlatformHealth(token: string): Promise<{ status: string; scope: string }> {
  return request<{ status: string; scope: string }>('/api/platform/health', {}, token);
}

export function fetchPlatformOrganizations(
  token: string,
  params: { search?: string; status?: OrganizationStatus | ''; industry?: string; page?: number; size?: number } = {}
): Promise<PageResponse<OrganizationSummary>> {
  const query = new URLSearchParams();
  if (params.search?.trim()) query.set('search', params.search.trim());
  if (params.status) query.set('status', params.status);
  if (params.industry?.trim()) query.set('industry', params.industry.trim());
  if (params.page !== undefined) query.set('page', String(params.page));
  if (params.size !== undefined) query.set('size', String(params.size));
  const qs = query.toString();
  return request<PageResponse<OrganizationSummary>>(
    `/api/platform/organizations${qs ? `?${qs}` : ''}`,
    {},
    token
  );
}

export function createPlatformOrganization(
  token: string,
  payload: CreateOrganizationPayload
): Promise<CreatedOrganizationResponse> {
  return request<CreatedOrganizationResponse>(
    '/api/platform/organizations',
    {
      method: 'POST',
      body: JSON.stringify(payload),
    },
    token
  );
}

export function fetchPlatformOrganizationDetail(
  token: string,
  id: string
): Promise<OrganizationDetail> {
  return request<OrganizationDetail>(`/api/platform/organizations/${id}`, {}, token);
}

export function updatePlatformOrganizationProfile(
  token: string,
  id: string,
  payload: UpdateOrganizationProfilePayload
): Promise<OrganizationDetail> {
  return request<OrganizationDetail>(
    `/api/platform/organizations/${id}`,
    {
      method: 'PATCH',
      body: JSON.stringify(payload),
    },
    token
  );
}

export function resendPlatformOrganizationActivation(
  token: string,
  tenantId: string
): Promise<ResendActivationResponse> {
  return request<ResendActivationResponse>(
    `/api/platform/organizations/${tenantId}/resend-activation`,
    { method: 'POST' },
    token
  );
}

export function suspendPlatformOrganization(
  token: string,
  tenantId: string,
  reason?: string
): Promise<OrganizationSummary> {
  return request<OrganizationSummary>(
    `/api/platform/organizations/${tenantId}/suspend`,
    {
      method: 'POST',
      body: JSON.stringify({ reason: reason ?? '' }),
    },
    token
  );
}

export function activatePlatformOrganization(
  token: string,
  tenantId: string,
  reason?: string
): Promise<OrganizationSummary> {
  return request<OrganizationSummary>(
    `/api/platform/organizations/${tenantId}/activate`,
    {
      method: 'POST',
      body: JSON.stringify({ reason: reason ?? '' }),
    },
    token
  );
}

export interface OrganizationDepartmentWorkloadItem {
  departmentId: string;
  departmentName: string;
  status: string;
  activeUsers: number;
  openTasks: number;
  queuedTasks: number;
  claimedTasks: number;
  sentBackTasks: number;
  closedTasks: number;
  completedTasks: number;
  rejectedTasks: number;
  totalTasks: number;
}

export interface OrganizationManagementOverview {
  organizationId: string;
  tenantId: string;
  orgCode: string;
  name: string;
  status: string;
  billing: {
    planCode: string;
    billingStatus: BillingStatus | string;
    externalCustomerRef: string | null;
    updatedAt: string | null;
    invoiceCount: number;
    latestInvoice: {
      invoiceNumber: string;
      status: string;
      currency: string;
      periodStart: string;
      periodEnd: string;
    } | null;
  };
  apiUsage: {
    totalAuditEvents: number;
    eventsLast24h: number;
    eventsLast7d: number;
    activeSupportSessions: number;
  };
  users: {
    totalUsers: number;
    activeUsers: number;
    invitedUsers: number;
    deactivatedUsers: number;
  };
  workflows: {
    totalInstances: number;
    draftInstances: number;
    openInstances: number;
    inProgressInstances: number;
    sentBackInstances: number;
    closedInstances: number;
    completedInstances: number;
    rejectedInstances: number;
    cancelledInstances: number;
    pausedInstances: number;
    slaBreachedCount: number;
  };
  departments: {
    totalDepartments: number;
    activeDepartments: number;
    archivedDepartments: number;
    items: OrganizationDepartmentWorkloadItem[];
  };
}

export function fetchPlatformOrganizationManagementOverview(
  token: string,
  id: string
): Promise<OrganizationManagementOverview> {
  return request<OrganizationManagementOverview>(
    `/api/platform/organizations/${id}/management-overview`,
    {},
    token
  );
}

export function fetchPlatformOrganizationSubscription(
  token: string,
  tenantId: string
): Promise<{
  subscription: {
    id: string;
    tenantId: string;
    organizationId: string;
    planCode: string;
    billingStatus: BillingStatus | string;
    externalCustomerRef: string | null;
    createdAt: string;
    updatedAt: string;
  };
  invoices: Array<{
    id: string;
    invoiceNumber: string;
    periodStart: string;
    periodEnd: string;
    currency: string;
    status: string;
    createdAt: string;
  }>;
}> {
  return request(
    `/api/platform/billing/organizations/${tenantId}/subscription`,
    {},
    token
  );
}

export function configureOrganizationSubscription(
  token: string,
  tenantId: string,
  payload: { planCode: string; billingStatus: BillingStatus; externalCustomerRef?: string }
): Promise<unknown> {
  return request<unknown>(
    `/api/platform/billing/organizations/${tenantId}/subscription`,
    {
      method: 'PUT',
      body: JSON.stringify(payload),
    },
    token
  );
}

export interface TeamItem {
  id: string;
  tenantId: string;
  departmentId: string;
  name: string;
  status: string;
}

export type DesignationStatus = 'ACTIVE' | 'ARCHIVED';

export interface DesignationItem {
  id: string;
  tenantId: string;
  code: string;
  name: string;
  description?: string | null;
  levelOrder: number;
  status: DesignationStatus;
  createdAt: string;
  updatedAt: string;
}

export interface EmployeeDesignationSnapshot {
  userId: string;
  tenantId: string;
  designationId?: string | null;
  active: boolean;
}

export interface DesignationHistoryItem {
  id: string;
  userId: string;
  designationId?: string | null;
  validFrom: string;
  validTo?: string | null;
  changedBy: string;
  reason?: string | null;
}

export interface EmployeeItem {
  id: string;
  tenantId: string;
  email: string;
  displayName: string;
  status: string;
  departmentId?: string | null;
  teamId?: string | null;
  designationId?: string | null;
}

export interface InvitationItem {
  id: string;
  email: string;
  displayName: string;
  departmentId: string;
  teamId: string;
  roleCode: string;
  designationId?: string | null;
  status: string;
  expiresAt: string;
}

export interface OrganizationSettingsItem {
  tenantId: string;
  invitationExpiryHours: number;
  designationEnabled: boolean;
}

export type CoreConfigStatus =
  | 'NOT_STARTED'
  | 'PENDING_APPROVAL'
  | 'APPROVED'
  | 'REJECTED'
  | 'LEGACY_GRANDFATHERED';

export interface CoreConfigurationItem {
  tenantId: string;
  status: CoreConfigStatus;
  invitationsAllowed: boolean;
  allAreasConfigured: boolean;
  designationEnabled: boolean;
  currentVersion: number;
  submittedVersion?: number | null;
  approvedVersion?: number | null;
  invalidationReason?: string | null;
  orgStructureConfigured: boolean;
  employeeDesignationConfigured: boolean;
  rolesConfigured: boolean;
  permissionsConfigured: boolean;
  accessScopesConfigured: boolean;
  approvedBy?: string | null;
  approvedAt?: string | null;
  rejectionReason?: string | null;
  updatedAt?: string | null;
}

export interface SupportAccessSessionItem {
  id: string;
  accessMode: string;
  status: string;
  reason?: string | null;
  incidentReference?: string | null;
  expiresAt: string;
  createdAt: string;
}

export function createDepartment(token: string, name: string): Promise<DepartmentItem> {
  return request<DepartmentItem>('/api/departments', { method: 'POST', body: JSON.stringify({ name }) }, token);
}

export function renameDepartment(token: string, id: string, name: string): Promise<DepartmentItem> {
  return request<DepartmentItem>(`/api/departments/${id}`, { method: 'PATCH', body: JSON.stringify({ name }) }, token);
}

export function archiveDepartment(token: string, id: string, reason?: string): Promise<DepartmentItem> {
  return request<DepartmentItem>(
    `/api/departments/${id}/archive`,
    { method: 'POST', body: JSON.stringify({ reason: reason ?? '' }) },
    token
  );
}

export function fetchTeams(token: string, deptId: string): Promise<TeamItem[]> {
  return request<TeamItem[]>(`/api/departments/${deptId}/teams`, {}, token);
}

export function createTeam(token: string, deptId: string, name: string): Promise<TeamItem> {
  return request<TeamItem>(`/api/departments/${deptId}/teams`, { method: 'POST', body: JSON.stringify({ name }) }, token);
}

export function archiveTeam(token: string, deptId: string, teamId: string): Promise<TeamItem> {
  return request<TeamItem>(`/api/departments/${deptId}/teams/${teamId}/archive`, { method: 'POST' }, token);
}

export function fetchEmployees(token: string): Promise<EmployeeItem[]> {
  return request<EmployeeItem[]>('/api/employees', {}, token);
}

export function deactivateEmployee(token: string, userId: string, reason?: string): Promise<EmployeeItem> {
  return request<EmployeeItem>(
    `/api/employees/${userId}/deactivate`,
    { method: 'POST', body: JSON.stringify({ reason: reason ?? '' }) },
    token
  );
}

export function reactivateEmployee(
  token: string,
  userId: string,
  payload: {
    reason?: string;
    verifiedIdentity?: string;
    challengeToken?: string;
    departmentId?: string;
    teamId?: string;
    roleCodes?: string[];
    designationId?: string | null;
    clearDesignation?: boolean;
  } = {}
): Promise<EmployeeItem> {
  return request<EmployeeItem>(`/api/employees/${userId}/reactivate`, { method: 'POST', body: JSON.stringify(payload) }, token);
}

export function fetchDesignations(
  token: string,
  params: { includeArchived?: boolean; page?: number; size?: number } = {}
): Promise<PageResponse<DesignationItem>> {
  const query = new URLSearchParams();
  if (params.includeArchived !== undefined) query.set('includeArchived', String(params.includeArchived));
  if (params.page !== undefined) query.set('page', String(params.page));
  if (params.size !== undefined) query.set('size', String(params.size));
  const qs = query.toString();
  return request<PageResponse<DesignationItem>>(`/api/designations${qs ? `?${qs}` : ''}`, {}, token);
}

export function createDesignation(
  token: string,
  payload: { code: string; name: string; description?: string; levelOrder: number }
): Promise<DesignationItem> {
  return request<DesignationItem>(
    '/api/designations',
    { method: 'POST', body: JSON.stringify(payload) },
    token
  );
}

export function updateDesignation(
  token: string,
  id: string,
  payload: { name: string; description?: string; levelOrder: number }
): Promise<DesignationItem> {
  return request<DesignationItem>(
    `/api/designations/${id}`,
    { method: 'PATCH', body: JSON.stringify(payload) },
    token
  );
}

export function archiveDesignation(token: string, id: string, reason?: string): Promise<DesignationItem> {
  return request<DesignationItem>(
    `/api/designations/${id}/archive`,
    { method: 'POST', body: JSON.stringify({ reason: reason ?? '' }) },
    token
  );
}

export function assignEmployeeDesignation(
  token: string,
  userId: string,
  payload: { designationId?: string | null; reason?: string }
): Promise<EmployeeDesignationSnapshot> {
  return request<EmployeeDesignationSnapshot>(
    `/api/employees/${userId}/designation`,
    { method: 'PUT', body: JSON.stringify(payload) },
    token
  );
}

export function fetchEmployeeDesignationHistory(
  token: string,
  userId: string,
  params: { page?: number; size?: number } = {}
): Promise<PageResponse<DesignationHistoryItem>> {
  const query = new URLSearchParams();
  if (params.page !== undefined) query.set('page', String(params.page));
  if (params.size !== undefined) query.set('size', String(params.size));
  const qs = query.toString();
  return request<PageResponse<DesignationHistoryItem>>(
    `/api/employees/${userId}/designation-history${qs ? `?${qs}` : ''}`,
    {},
    token
  );
}

export function fetchDepartmentInvitations(token: string, deptId: string): Promise<InvitationItem[]> {
  return request<InvitationItem[]>(`/api/departments/${deptId}/invitations`, {}, token);
}

export function inviteEmployee(
  token: string,
  deptId: string,
  payload: { email: string; displayName: string; teamId: string; roleCode: string; designationId?: string | null }
): Promise<{ invitationId: string; token?: string; expiresAt: string; emailDispatched?: boolean }> {
  return request<{ invitationId: string; token?: string; expiresAt: string; emailDispatched?: boolean }>(
    `/api/departments/${deptId}/invitations`,
    { method: 'POST', body: JSON.stringify(payload) },
    token
  );
}

export function resendDepartmentInvitation(
  token: string,
  deptId: string,
  invitationId: string
): Promise<{ invitationId: string; token?: string; expiresAt: string; emailDispatched?: boolean }> {
  return request<{ invitationId: string; token?: string; expiresAt: string; emailDispatched?: boolean }>(
    `/api/departments/${deptId}/invitations/${invitationId}/resend`,
    { method: 'POST' },
    token
  );
}

export function acceptEmployeeInvitation(
  token: string,
  password: string
): Promise<{ id: string; email: string; displayName: string; status: string }> {
  return request<{ id: string; email: string; displayName: string; status: string }>(
    '/api/invitations/accept',
    { method: 'POST', body: JSON.stringify({ token, password }) }
  );
}

export interface DepartmentPortalData {
  department: {
    id: string;
    name: string;
    status: string;
    createdAt: string;
    updatedAt: string;
  };
  teams: Array<{ id: string; name: string; status: string }>;
  summary: {
    totalEmployees: number;
    activeEmployees: number;
    totalTasks: number;
    queuedTasks: number;
    claimedTasks: number;
    sentBackTasks: number;
    remainingTasks: number;
    completedTasks: number;
    rejectedTasks: number;
    workflowsCount: number;
  };
  employees: Array<{
    id: string;
    userCode: string;
    displayName: string;
    email: string;
    status: string;
    teamId: string | null;
    designationId: string | null;
    openTasksCount: number;
    completedTasksCount: number;
    currentTaskStatus: string | null;
    currentInstanceId: string | null;
  }>;
  tasks: Array<{
    id: string;
    instanceId: string;
    status: string;
    targetRoleCode: string | null;
    assigneeId: string | null;
    assigneeName: string | null;
    createdAt: string;
    claimedAt: string | null;
    completedAt: string | null;
  }>;
  workflows: Array<{
    id: string;
    name: string;
    description: string | null;
    status: string;
    departmentId: string | null;
    currentPublishedVersionId: string | null;
    createdAt: string;
  }>;
}

export interface EmployeePortalData {
  employee: {
    id: string;
    userCode: string;
    displayName: string;
    email: string;
    status: string;
    primaryDepartmentId: string | null;
    primaryTeamId: string | null;
    designationId: string | null;
    emailVerified: boolean;
    createdAt: string;
    updatedAt: string;
  };
  metrics: {
    workflowsRequested: number;
    workflowsCompleted: number;
    workflowsInProgress: number;
    tasksAssignedTotal: number;
    tasksActive: number;
    tasksCompleted: number;
    tasksRejected: number;
    avgCompletionMinutes: number | null;
    activeDaysLast30: number;
    lastActiveAt: string | null;
    totalTrackedEvents: number;
  };
  currentTasks: Array<{
    id: string;
    instanceId: string;
    targetDepartmentId: string | null;
    targetRoleCode: string | null;
    status: string;
    claimedAt: string | null;
    createdAt: string;
  }>;
  recentCompletedTasks: Array<{
    id: string;
    instanceId: string;
    status: string;
    claimedAt: string | null;
    completedAt: string | null;
  }>;
  recentActivity: Array<{
    id: string;
    action: string;
    entityType: string;
    occurredAt: string;
  }>;
}

export function fetchDepartmentPortal(token: string, departmentId: string): Promise<DepartmentPortalData> {
  return request<DepartmentPortalData>(`/api/dashboard/departments/${departmentId}/portal`, {}, token);
}

export function fetchEmployeePortal(token: string, employeeId: string): Promise<EmployeePortalData> {
  return request<EmployeePortalData>(`/api/dashboard/employees/${employeeId}/portal`, {}, token);
}

export function fetchAllWorkflows(token: string): Promise<WorkflowDefinitionItem[]> {
  return request<WorkflowDefinitionItem[]>('/api/workflows', {}, token);
}

export function createWorkflowDefinition(
  token: string,
  payload: { departmentId?: string; name: string; description?: string }
): Promise<WorkflowDefinitionItem> {
  return request<WorkflowDefinitionItem>('/api/workflows', { method: 'POST', body: JSON.stringify(payload) }, token);
}

export function archiveWorkflowDefinition(token: string, workflowId: string): Promise<WorkflowDefinitionItem> {
  return request<WorkflowDefinitionItem>(`/api/workflows/${workflowId}/archive`, { method: 'POST' }, token);
}

export function fetchTenantAuditEvents(token: string): Promise<AuditEventItem[]> {
  return request<AuditEventItem[]>('/api/audit/events', {}, token);
}

export function fetchOrganizationSettings(token: string): Promise<OrganizationSettingsItem> {
  return request<OrganizationSettingsItem>('/api/organization/settings', {}, token);
}

export function fetchCoreConfiguration(token: string): Promise<CoreConfigurationItem> {
  return request<CoreConfigurationItem>('/api/organization/core-config', {}, token);
}

export function updateCoreConfiguration(
  token: string,
  payload: {
    orgStructureConfigured: boolean;
    employeeDesignationConfigured: boolean;
    rolesConfigured: boolean;
    permissionsConfigured: boolean;
    accessScopesConfigured: boolean;
  }
): Promise<CoreConfigurationItem> {
  return request<CoreConfigurationItem>(
    '/api/organization/core-config',
    { method: 'PUT', body: JSON.stringify(payload) },
    token
  );
}

export function submitCoreConfiguration(token: string): Promise<CoreConfigurationItem> {
  return request<CoreConfigurationItem>('/api/organization/core-config/submit', { method: 'POST' }, token);
}

export function approveCoreConfiguration(token: string): Promise<CoreConfigurationItem> {
  return request<CoreConfigurationItem>('/api/organization/core-config/approve', { method: 'POST' }, token);
}

export function rejectCoreConfiguration(token: string, reason?: string): Promise<CoreConfigurationItem> {
  return request<CoreConfigurationItem>(
    '/api/organization/core-config/reject',
    { method: 'POST', body: JSON.stringify({ reason: reason ?? '' }) },
    token
  );
}

export function updateOrganizationSettings(
  token: string,
  payload: { invitationExpiryHours?: number; designationEnabled?: boolean }
): Promise<OrganizationSettingsItem> {
  return request<OrganizationSettingsItem>(
    '/api/organization/settings',
    { method: 'PATCH', body: JSON.stringify(payload) },
    token
  );
}

export function fetchTenantSupportAccess(token: string): Promise<SupportAccessSessionItem[]> {
  return request<SupportAccessSessionItem[]>('/api/support-access', {}, token);
}

export function approveSupportAccess(token: string, sessionId: string): Promise<SupportAccessSessionItem> {
  return request<SupportAccessSessionItem>(`/api/support-access/${sessionId}/approve`, { method: 'POST' }, token);
}

export function revokeSupportAccess(token: string, sessionId: string): Promise<SupportAccessSessionItem> {
  return request<SupportAccessSessionItem>(`/api/support-access/${sessionId}/revoke`, { method: 'POST' }, token);
}

export function fetchOrgAdminSummary(token: string): Promise<OrgAdminSummary> {
  return request<OrgAdminSummary>('/api/dashboard/org-admin', {}, token);
}

export function fetchDepartments(token: string): Promise<DepartmentItem[]> {
  return request<DepartmentItem[]>('/api/departments', {}, token);
}

export function fetchDeptManagerSummary(token: string): Promise<DeptManagerSummary> {
  return request<DeptManagerSummary>('/api/dashboard/dept-manager', {}, token);
}

export function fetchEmployeeSummary(token: string): Promise<EmployeeSummary> {
  return request<EmployeeSummary>('/api/dashboard/employee', {}, token);
}

export function fetchPublishedWorkflows(token: string): Promise<WorkflowDefinitionItem[]> {
  return request<WorkflowDefinitionItem[]>('/api/workflows?status=PUBLISHED', {}, token);
}

export function fetchWorkflowFormFields(
  token: string,
  workflowId: string,
  versionId: string
): Promise<WorkflowFormFieldItem[]> {
  return request<WorkflowFormFieldItem[]>(
    `/api/workflows/${workflowId}/versions/${versionId}/fields`,
    {},
    token
  );
}

export function fetchWorkflowInstances(token: string): Promise<WorkflowInstanceItem[]> {
  return request<WorkflowInstanceItem[]>('/api/instances', {}, token);
}

export function createWorkflowDraft(
  token: string,
  workflowDefinitionId: string,
  formDataJson: string
): Promise<WorkflowInstanceItem> {
  return request<WorkflowInstanceItem>(
    '/api/instances',
    {
      method: 'POST',
      body: JSON.stringify({ workflowDefinitionId, formDataJson }),
    },
    token
  );
}

export function updateWorkflowDraft(
  token: string,
  instanceId: string,
  formDataJson: string
): Promise<WorkflowInstanceItem> {
  return request<WorkflowInstanceItem>(
    `/api/instances/${instanceId}/draft`,
    {
      method: 'PUT',
      body: JSON.stringify({ formDataJson }),
    },
    token
  );
}

export function submitWorkflowInstance(
  token: string,
  instanceId: string,
  idempotencyKey?: string
): Promise<WorkflowInstanceItem> {
  return request<WorkflowInstanceItem>(
    `/api/instances/${instanceId}/submit`,
    {
      method: 'POST',
      headers: idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : {},
    },
    token
  );
}

export function resubmitWorkflowInstance(
  token: string,
  instanceId: string,
  formDataJson: string
): Promise<WorkflowInstanceItem> {
  return request<WorkflowInstanceItem>(
    `/api/instances/${instanceId}/resubmit`,
    {
      method: 'POST',
      body: JSON.stringify({ formDataJson }),
    },
    token
  );
}

export function cancelWorkflowInstance(
  token: string,
  instanceId: string,
  category: string,
  explanation: string
): Promise<WorkflowInstanceItem> {
  return request<WorkflowInstanceItem>(
    `/api/instances/${instanceId}/cancel`,
    {
      method: 'POST',
      body: JSON.stringify({ category, explanation }),
    },
    token
  );
}

export function fetchQueuedTasks(token: string, departmentId?: string): Promise<WorkflowTaskItem[]> {
  const query = departmentId ? `?departmentId=${encodeURIComponent(departmentId)}` : '';
  return request<WorkflowTaskItem[]>(`/api/queues/tasks${query}`, {}, token);
}

export function claimQueuedTask(token: string, taskId: string): Promise<WorkflowTaskItem> {
  return request<WorkflowTaskItem>(`/api/queues/tasks/${taskId}/claim`, { method: 'POST' }, token);
}

export function approveWorkflowTask(
  token: string,
  instanceId: string,
  taskId: string,
  comment?: string
): Promise<WorkflowInstanceItem> {
  return request<WorkflowInstanceItem>(
    `/api/instances/${instanceId}/tasks/${taskId}/approve`,
    {
      method: 'POST',
      body: JSON.stringify({ comment }),
    },
    token
  );
}

export function rejectWorkflowTask(
  token: string,
  instanceId: string,
  taskId: string,
  reasonCode: string,
  explanation: string
): Promise<WorkflowInstanceItem> {
  return request<WorkflowInstanceItem>(
    `/api/instances/${instanceId}/tasks/${taskId}/reject`,
    {
      method: 'POST',
      body: JSON.stringify({ reasonCode, explanation }),
    },
    token
  );
}

export function sendBackWorkflowTask(
  token: string,
  instanceId: string,
  taskId: string,
  comment: string
): Promise<WorkflowInstanceItem> {
  return request<WorkflowInstanceItem>(
    `/api/instances/${instanceId}/tasks/${taskId}/send-back`,
    {
      method: 'POST',
      body: JSON.stringify({ sentBackFieldsJson: '[]', comment }),
    },
    token
  );
}

export function fetchNotifications(token: string): Promise<NotificationItem[]> {
  return request<NotificationItem[]>('/api/notifications', {}, token);
}

// ── RBAC APIs (backed by RbacController) ─────────────────────────────────────

export interface RbacPermissionItem {
  id: string;
  code: string;
  scope: string;
  description?: string | null;
}

export interface RbacRoleItem {
  id: string;
  tenantId?: string | null;
  scope: string;
  code: string;
  name: string;
  description?: string | null;
  isSystem: boolean;
}

export interface RbacUserRoleItem {
  id: string;
  userId: string;
  roleCode: string;
  roleId?: string | null;
  departmentId?: string | null;
  grantedAt: string;
}

export function fetchRbacPermissions(token: string): Promise<RbacPermissionItem[]> {
  return request<RbacPermissionItem[]>('/api/rbac/permissions', {}, token);
}

export function fetchRbacRoles(token: string): Promise<RbacRoleItem[]> {
  return request<RbacRoleItem[]>('/api/rbac/roles', {}, token);
}

export function createRbacRole(
  token: string,
  payload: { code: string; name: string; description?: string; permissionCodes: string[] }
): Promise<RbacRoleItem> {
  return request<RbacRoleItem>(
    '/api/rbac/roles',
    { method: 'POST', body: JSON.stringify(payload) },
    token
  );
}

export function assignRbacRoleToUser(
  token: string,
  userId: string,
  payload: { roleCode: string; departmentId?: string | null }
): Promise<RbacUserRoleItem> {
  return request<RbacUserRoleItem>(
    `/api/rbac/users/${userId}/roles`,
    { method: 'POST', body: JSON.stringify(payload) },
    token
  );
}

export function fetchEmployeeById(token: string, userId: string): Promise<EmployeeItem> {
  return request<EmployeeItem>(`/api/employees/${userId}`, {}, token);
}

// ── Platform Controlled Support Access APIs (SupportAccessController) ────────

export function fetchPlatformSupportSessions(
  token: string
): Promise<SupportAccessSessionItem[]> {
  return request<SupportAccessSessionItem[]>(
    '/api/platform/support-access',
    {},
    token
  );
}

export function requestPlatformNormalSupportAccess(
  token: string,
  payload: { tenantId: string; reason: string; durationHours: number }
): Promise<SupportAccessSessionItem> {
  return request<SupportAccessSessionItem>(
    '/api/platform/support-access/request',
    { method: 'POST', body: JSON.stringify(payload) },
    token
  );
}

export function activatePlatformEmergencySupportAccess(
  token: string,
  payload: { tenantId: string; incidentReference: string; reason: string; durationHours: number }
): Promise<SupportAccessSessionItem> {
  return request<SupportAccessSessionItem>(
    '/api/platform/support-access/emergency',
    { method: 'POST', body: JSON.stringify(payload) },
    token
  );
}

export function fetchPlatformSupportTenantSummary(
  token: string,
  sessionId: string
): Promise<Record<string, unknown>> {
  return request<Record<string, unknown>>(
    `/api/platform/support-access/${sessionId}/tenant-summary`,
    {},
    token
  );
}

export function reviewPlatformSupportAudit(
  token: string,
  sessionId: string
): Promise<SupportAccessSessionItem> {
  return request<SupportAccessSessionItem>(
    `/api/platform/support-access/${sessionId}/review-audit`,
    { method: 'POST' },
    token
  );
}
