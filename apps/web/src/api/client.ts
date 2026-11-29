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
  createdAt: string;
}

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
  '/api/auth/login',
  '/api/platform/auth/login',
  '/api/auth/identify-organization',
  '/api/auth/forgot-password',
  '/api/auth/reset-password',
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

  const response = await fetch(path, {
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

export function loginTenant(tenantId: string, email: string, password: string): Promise<LoginResponse> {
  return request<LoginResponse>('/api/auth/login', {
    method: 'POST',
    body: JSON.stringify({ tenantId, email, password }),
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
