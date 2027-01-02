import React, { useCallback, useEffect, useState } from 'react';
import {
  assignRbacRoleToUser,
  createRbacRole,
  DepartmentItem,
  EmployeeItem,
  fetchRbacPermissions,
  fetchRbacRoles,
  RbacPermissionItem,
  RbacRoleItem,
} from '../api/client';

interface RbacManagementPanelProps {
  token: string;
  employees: EmployeeItem[];
  departments: DepartmentItem[];
  onNotice: (msg: string) => void;
  onError: (msg: string | null) => void;
}

export function RbacManagementPanel({
  token,
  employees,
  departments,
  onNotice,
  onError,
}: RbacManagementPanelProps) {
  const [roles, setRoles] = useState<RbacRoleItem[]>([]);
  const [permissions, setPermissions] = useState<RbacPermissionItem[]>([]);
  const [loading, setLoading] = useState(true);

  // Create custom role state
  const [roleCode, setRoleCode] = useState('');
  const [roleName, setRoleName] = useState('');
  const [roleDesc, setRoleDesc] = useState('');
  const [selectedPerms, setSelectedPerms] = useState<string[]>([]);
  const [creatingRole, setCreatingRole] = useState(false);

  // Assign role state
  const [targetUserId, setTargetUserId] = useState('');
  const [assignRoleCode, setAssignRoleCode] = useState('');
  const [assignDeptId, setAssignDeptId] = useState('');
  const [assigning, setAssigning] = useState(false);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const [rRes, pRes] = await Promise.all([
        fetchRbacRoles(token),
        fetchRbacPermissions(token),
      ]);
      const roleList = Array.isArray(rRes) ? rRes : [];
      const permList = Array.isArray(pRes) ? pRes : [];
      setRoles(roleList);
      setPermissions(permList);
      setAssignRoleCode((prev) => prev || roleList[0]?.code || '');
    } catch (err) {
      onError(err instanceof Error ? err.message : 'Failed to load roles and permissions');
    } finally {
      setLoading(false);
    }
  }, [token, onError]);

  useEffect(() => {
    void load();
  }, [load]);

  useEffect(() => {
    if (!targetUserId && employees.length > 0) {
      setTargetUserId(employees[0].id);
    }
  }, [employees, targetUserId]);

  const togglePerm = (code: string) => {
    setSelectedPerms((prev) =>
      prev.includes(code) ? prev.filter((c) => c !== code) : [...prev, code]
    );
  };

  const handleCreateRole = async (e: React.FormEvent) => {
    e.preventDefault();
    if (creatingRole || !roleCode.trim() || !roleName.trim()) return;
    setCreatingRole(true);
    onError(null);
    try {
      const created = await createRbacRole(token, {
        code: roleCode.trim(),
        name: roleName.trim(),
        description: roleDesc.trim() || undefined,
        permissionCodes: selectedPerms,
      });
      setRoleCode('');
      setRoleName('');
      setRoleDesc('');
      setSelectedPerms([]);
      onNotice(`Custom role "${created.name}" (${created.code}) created.`);
      await load();
    } catch (err) {
      onError(err instanceof Error ? err.message : 'Failed to create custom role');
    } finally {
      setCreatingRole(false);
    }
  };

  const handleAssignRole = async (e: React.FormEvent) => {
    e.preventDefault();
    if (assigning || !targetUserId || !assignRoleCode) return;
    setAssigning(true);
    onError(null);
    try {
      await assignRbacRoleToUser(token, targetUserId, {
        roleCode: assignRoleCode,
        departmentId: assignDeptId || undefined,
      });
      onNotice(`Assigned role ${assignRoleCode} successfully.`);
    } catch (err) {
      onError(err instanceof Error ? err.message : 'Failed to assign role');
    } finally {
      setAssigning(false);
    }
  };

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
      <div className="card">
        <div className="card-title">
          <span>Roles ({roles.length})</span>
          <button type="button" className="btn-secondary" onClick={() => void load()} disabled={loading}>
            Refresh
          </button>
        </div>
        {loading ? (
          <p className="muted-copy">Loading roles...</p>
        ) : roles.length === 0 ? (
          <p className="muted-copy">No roles found.</p>
        ) : (
          <table className="table">
            <thead>
              <tr>
                <th>Code</th>
                <th>Name</th>
                <th>Type</th>
                <th>Description</th>
              </tr>
            </thead>
            <tbody>
              {roles.map((r) => (
                <tr key={r.id}>
                  <td><code>{r.code}</code></td>
                  <td><strong>{r.name}</strong></td>
                  <td><span className={`status-chip ${r.isSystem ? '' : 'warn'}`}>{r.isSystem ? 'SYSTEM' : 'CUSTOM'}</span></td>
                  <td>{r.description ?? '—'}</td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </div>

      <div className="card">
        <div className="card-title"><span>Create Custom Role</span></div>
        <form onSubmit={handleCreateRole} className="form-grid">
          <label htmlFor="rbac-role-code" className="form-field">
            <span>Role Code *</span>
            <input
              id="rbac-role-code"
              name="roleCode"
              aria-label="Custom role code"
              placeholder="e.g. FINANCE_REVIEWER"
              value={roleCode}
              onChange={(e) => setRoleCode(e.target.value)}
              disabled={creatingRole}
              required
            />
          </label>
          <label htmlFor="rbac-role-name" className="form-field">
            <span>Role Name *</span>
            <input
              id="rbac-role-name"
              name="roleName"
              aria-label="Custom role name"
              placeholder="e.g. Finance Reviewer"
              value={roleName}
              onChange={(e) => setRoleName(e.target.value)}
              disabled={creatingRole}
              required
            />
          </label>
          <label htmlFor="rbac-role-desc" className="form-field" style={{ gridColumn: '1 / -1' }}>
            <span>Description</span>
            <input
              id="rbac-role-desc"
              name="roleDesc"
              aria-label="Custom role description"
              placeholder="Optional description..."
              value={roleDesc}
              onChange={(e) => setRoleDesc(e.target.value)}
              disabled={creatingRole}
            />
          </label>
          <div style={{ gridColumn: '1 / -1' }}>
            <div className="kpi-label" style={{ marginBottom: 6 }}>Permissions</div>
            <div style={{ display: 'flex', flexWrap: 'wrap', gap: 10 }}>
              {permissions.map((p) => (
                <label key={p.id} htmlFor={`rbac-perm-${p.id}`} style={{ display: 'flex', alignItems: 'center', gap: 6, fontSize: 13 }}>
                  <input
                    id={`rbac-perm-${p.id}`}
                    name={`perm_${p.code}`}
                    type="checkbox"
                    checked={selectedPerms.includes(p.code)}
                    onChange={() => togglePerm(p.code)}
                    disabled={creatingRole}
                  />
                  <code>{p.code}</code>
                </label>
              ))}
              {permissions.length === 0 && <span className="muted-copy">No tenant permissions returned.</span>}
            </div>
          </div>
          <div>
            <button type="submit" className="btn-primary" disabled={creatingRole || !roleCode.trim() || !roleName.trim()}>
              {creatingRole ? 'Creating...' : 'Create Custom Role'}
            </button>
          </div>
        </form>
      </div>

      <div className="card">
        <div className="card-title"><span>Assign Role to Employee</span></div>
        <form onSubmit={handleAssignRole} className="form-grid">
          <label htmlFor="rbac-target-user" className="form-field">
            <span>Employee *</span>
            <select
              id="rbac-target-user"
              name="targetUserId"
              aria-label="Select employee for role assignment"
              value={targetUserId}
              onChange={(e) => setTargetUserId(e.target.value)}
              disabled={assigning}
              required
            >
              {employees.length === 0 && <option value="">No employees loaded</option>}
              {employees.map((emp) => (
                <option key={emp.id} value={emp.id}>
                  {emp.displayName} ({emp.email})
                </option>
              ))}
            </select>
          </label>
          <label htmlFor="rbac-assign-role" className="form-field">
            <span>Role *</span>
            <select
              id="rbac-assign-role"
              name="assignRoleCode"
              aria-label="Select role to assign"
              value={assignRoleCode}
              onChange={(e) => setAssignRoleCode(e.target.value)}
              disabled={assigning}
              required
            >
              {roles.map((r) => (
                <option key={r.id} value={r.code}>
                  {r.name} ({r.code})
                </option>
              ))}
            </select>
          </label>
          <label htmlFor="rbac-assign-dept" className="form-field">
            <span>Department Scope (optional)</span>
            <select
              id="rbac-assign-dept"
              name="assignDeptId"
              aria-label="Select department scope"
              value={assignDeptId}
              onChange={(e) => setAssignDeptId(e.target.value)}
              disabled={assigning}
            >
              <option value="">Organization-wide / None</option>
              {departments.map((d) => (
                <option key={d.id} value={d.id}>{d.name}</option>
              ))}
            </select>
          </label>
          <div style={{ display: 'flex', alignItems: 'flex-end' }}>
            <button type="submit" className="btn-primary" disabled={assigning || !targetUserId || !assignRoleCode}>
              {assigning ? 'Assigning...' : 'Assign Role'}
            </button>
          </div>
        </form>
        <p className="muted-copy" style={{ marginTop: 10 }}>
          Backend note: Role listing, custom role creation, and role assignment are backed by <code>/api/rbac</code>. User-role listing, role revocation, updating permissions on existing roles, and granular BU/Branch/Location scope CRUD APIs are not yet exposed by the backend.
        </p>
      </div>

      <div className="card">
        <div className="card-title"><span>Tenant Permissions ({permissions.length})</span></div>
        {permissions.length === 0 ? (
          <p className="muted-copy">No tenant permissions found.</p>
        ) : (
          <table className="table">
            <thead>
              <tr>
                <th>Code</th>
                <th>Scope</th>
                <th>Description</th>
              </tr>
            </thead>
            <tbody>
              {permissions.map((p) => (
                <tr key={p.id}>
                  <td><code>{p.code}</code></td>
                  <td>{p.scope}</td>
                  <td>{p.description ?? '—'}</td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </div>
    </div>
  );
}
