# LLD-03 — REST API Specification

- **Status:** `PROPOSED FOR PRODUCT OWNER REVIEW`
- **Conventions:** All endpoints derive `tenantId` exclusively from `TenantContext.requireTenantPrincipal()`, return DTOs (never JPA entities), and use `GlobalExceptionHandler` error envelopes (`timestamp`, `path`, `error`, `message`, `status`, `correlationId`).

---

## 1. Business Units (`/api/business-units`)

| Method | Path | Authority | Request / Params | Response / Status |
|---|---|---|---|---|
| `GET` | `/api/business-units` | `SCOPE_TENANT` | `?includeArchived=false&page=0&size=50` | `200 Page<BusinessUnitResponse>` |
| `GET` | `/api/business-units/{id}` | `SCOPE_TENANT` | — | `200 BusinessUnitResponse` (`404` cross-tenant) |
| `POST` | `/api/business-units` | `TENANT_ORG_ADMIN` | `{ code, name, description? }` | `201 BusinessUnitResponse` (`409` dup code/name) |
| `PATCH` | `/api/business-units/{id}` | `TENANT_ORG_ADMIN` | `{ name, description? }` | `200 BusinessUnitResponse` (`409` if archived) |
| `POST` | `/api/business-units/{id}/archive` | `TENANT_ORG_ADMIN` | `{ reason? }` | `200 BusinessUnitResponse` (`409` if active depts) |

## 2. Branches (`/api/branches`)

| Method | Path | Authority | Request / Params | Response / Status |
|---|---|---|---|---|
| `GET` | `/api/branches` | `SCOPE_TENANT` | `?includeArchived=false&page=0&size=50` | `200 Page<BranchResponse>` |
| `GET` | `/api/branches/{id}` | `SCOPE_TENANT` | — | `200 BranchResponse` (`404` cross-tenant) |
| `POST` | `/api/branches` | `TENANT_ORG_ADMIN` | `{ code, name, description? }` | `201 BranchResponse` |
| `PATCH` | `/api/branches/{id}` | `TENANT_ORG_ADMIN` | `{ name, description? }` | `200 BranchResponse` |
| `POST` | `/api/branches/{id}/archive` | `TENANT_ORG_ADMIN` | `{ reason? }` | `200 BranchResponse` (`409` if active locations) |

## 3. Locations (`/api/locations`)

| Method | Path | Authority | Request / Params | Response / Status |
|---|---|---|---|---|
| `GET` | `/api/locations` | `SCOPE_TENANT` | `?includeArchived=false&branchId?&page=0&size=50` | `200 Page<LocationResponse>` |
| `GET` | `/api/locations/{id}` | `SCOPE_TENANT` | — | `200 LocationResponse` (`404` cross-tenant) |
| `POST` | `/api/locations` | `TENANT_ORG_ADMIN` | `{ code, name, branchId?, description?, addressLine?, city?, stateRegion?, country?, timezone? }` | `201 LocationResponse` |
| `PATCH` | `/api/locations/{id}` | `TENANT_ORG_ADMIN` | `{ name, branchId?, description?, ... }` | `200 LocationResponse` |
| `POST` | `/api/locations/{id}/archive` | `TENANT_ORG_ADMIN` | `{ reason? }` | `200 LocationResponse` (`409` if active teams/employees) |

## 4. Department & Team Extensions (Backward-Compatible)

- `POST /api/departments`: `{ name, businessUnitId?, locationIds? }` (`businessUnitId` and `locationIds` optional — preserves existing `{ name }` callers).
- `PATCH /api/departments/{id}`: `{ name, businessUnitId? }` (`businessUnitId` optional).
- `PUT /api/departments/{id}/locations`: `{ locationIds: UUID[] }` (`TENANT_ORG_ADMIN`) — replaces `department_locations` set atomically.
- `GET /api/departments/{id}/locations`: (`SCOPE_TENANT`) — lists associated `LocationResponse` items.
- `POST /api/departments/{deptId}/teams`: `{ name, locationId? }` (`locationId` optional).
- `PATCH /api/departments/{deptId}/teams/{teamId}`: `{ name, locationId? }`.

## 5. Employee Transfer & Membership History

- **`POST /api/employees/{userId}/transfer`** (`TENANT_ORG_ADMIN`):
  - Request: `{ departmentId: UUID, teamId: UUID, locationId?: UUID | null, reason?: string }`
  - Response: `200 EmployeeResponse` (extended with nullable `businessUnitId`, `branchId`, `locationId`), plus audit & automatic revocation of non-ORG `TenantUserRoleScope` rows.
  - Errors: `404` (user or destination unit not in tenant), `409` (user deactivated, destination archived, stale state, or already at destination), `403` (unauthorized).
- **`GET /api/employees/{userId}/membership-history`** (`TENANT_ORG_ADMIN`, scoped `DEPT_EMPLOYEE_MANAGE`, or self):
  - Response: `200 Page<MembershipHistoryResponse>` (`departmentId`, `teamId`, `businessUnitId`, `branchId`, `locationId`, `validFrom`, `validTo`, `changedBy`, `reason`).
