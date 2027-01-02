import React, { useEffect, useState } from 'react';
import {
  DepartmentItem,
  EmployeeItem,
  fetchLocations,
  fetchMembershipHistory,
  fetchTeams,
  LocationItem,
  MembershipHistoryItem,
  TeamItem,
  transferEmployee,
} from '../api/client';

interface EmployeeTransferModalProps {
  token: string;
  employee: EmployeeItem;
  departments: DepartmentItem[];
  onClose: () => void;
  onTransferred: () => Promise<void>;
  onNotice: (msg: string) => void;
  onError: (msg: string) => void;
}

export function EmployeeTransferModal({
  token,
  employee,
  departments,
  onClose,
  onTransferred,
  onNotice,
  onError,
}: EmployeeTransferModalProps) {
  const activeDepts = departments.filter((d) => d.status === 'ACTIVE');
  const [deptId, setDeptId] = useState(employee.departmentId ?? activeDepts[0]?.id ?? '');
  const [teams, setTeams] = useState<TeamItem[]>([]);
  const [teamId, setTeamId] = useState(employee.teamId ?? '');
  const [locations, setLocations] = useState<LocationItem[]>([]);
  const [locationId, setLocationId] = useState('');
  const [reason, setReason] = useState('');
  const [history, setHistory] = useState<MembershipHistoryItem[]>([]);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    void fetchLocations(token, false).then((locs) => setLocations(Array.isArray(locs) ? locs : [])).catch(() => {});
    void fetchMembershipHistory(token, employee.id).then((h) => setHistory(Array.isArray(h) ? h : [])).catch(() => {});
  }, [token, employee.id]);

  useEffect(() => {
    if (!deptId) {
      setTeams([]);
      return;
    }
    void fetchTeams(token, deptId)
      .then((list) => {
        const active = (Array.isArray(list) ? list : []).filter((t) => t.status === 'ACTIVE');
        setTeams(active);
        setTeamId((prev) => (active.some((t) => t.id === prev) ? prev : active[0]?.id ?? ''));
      })
      .catch(() => setTeams([]));
  }, [token, deptId]);

  return (
    <div className="card" aria-label="Transfer Employee Panel">
      <div className="card-title">
        <span>Transfer Employee — {employee.displayName} ({employee.email})</span>
        <button type="button" className="btn-secondary" onClick={onClose}>Close</button>
      </div>
      <p className="muted-copy" style={{ marginBottom: 10 }}>
        Per OS-DEC-06, transferring an employee automatically revokes old non-ORGANIZATION scoped role grants. New scoped grants must be assigned explicitly.
      </p>
      <form
        className="form-grid"
        onSubmit={async (e) => {
          e.preventDefault();
          if (busy || !deptId || !teamId) return;
          setBusy(true);
          try {
            await transferEmployee(token, employee.id, {
              departmentId: deptId,
              teamId,
              locationId: locationId || null,
              reason: reason.trim() || undefined,
            });
            onNotice(`Transferred ${employee.displayName}. Old non-organization scoped grants were revoked.`);
            await onTransferred();
            onClose();
          } catch (err) {
            onError(err instanceof Error ? err.message : 'Transfer failed');
          } finally {
            setBusy(false);
          }
        }}
      >
        <label htmlFor="transfer-dept" className="form-field">
          <span>Destination Department *</span>
          <select id="transfer-dept" name="deptId" value={deptId} onChange={(e) => setDeptId(e.target.value)} required>
            {activeDepts.map((d) => <option key={d.id} value={d.id}>{d.name}</option>)}
          </select>
        </label>
        <label htmlFor="transfer-team" className="form-field">
          <span>Destination Team *</span>
          <select id="transfer-team" name="teamId" value={teamId} onChange={(e) => setTeamId(e.target.value)} required>
            {teams.map((t) => <option key={t.id} value={t.id}>{t.name}</option>)}
          </select>
        </label>
        <label htmlFor="transfer-loc" className="form-field">
          <span>Location (Optional)</span>
          <select id="transfer-loc" name="locationId" value={locationId} onChange={(e) => setLocationId(e.target.value)}>
            <option value="">None / Team Default</option>
            {locations.map((l) => <option key={l.id} value={l.id}>{l.name} ({l.code})</option>)}
          </select>
        </label>
        <label htmlFor="transfer-reason" className="form-field">
          <span>Reason</span>
          <input id="transfer-reason" name="transferReason" value={reason} onChange={(e) => setReason(e.target.value)} placeholder="Transfer reason" />
        </label>
        <button type="submit" className="btn-primary" disabled={busy || !deptId || !teamId}>
          {busy ? 'Transferring...' : 'Confirm Transfer'}
        </button>
      </form>

      {history.length > 0 && (
        <div style={{ marginTop: 14 }}>
          <strong>Membership History</strong>
          <table className="table">
            <thead><tr><th>Department ID</th><th>Team ID</th><th>Valid From</th><th>Valid To</th><th>Reason</th></tr></thead>
            <tbody>
              {history.map((h, idx) => (
                <tr key={`${h.validFrom}-${idx}`}>
                  <td>{h.departmentId}</td>
                  <td>{h.teamId}</td>
                  <td>{new Date(h.validFrom).toLocaleString()}</td>
                  <td>{h.validTo ? new Date(h.validTo).toLocaleString() : 'CURRENT'}</td>
                  <td>{h.reason ?? '—'}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
}
