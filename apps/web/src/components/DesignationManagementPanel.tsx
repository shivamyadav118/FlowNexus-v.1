import React, { useCallback, useEffect, useState } from 'react';
import {
  archiveDesignation,
  createDesignation,
  DesignationItem,
  fetchDesignations,
  updateDesignation,
} from '../api/client';

interface DesignationManagementPanelProps {
  token: string;
  designationEnabled: boolean;
  onNotice: (msg: string) => void;
  onError: (msg: string | null) => void;
  onCatalogChanged?: () => void;
}

export function DesignationManagementPanel({
  token,
  designationEnabled,
  onNotice,
  onError,
  onCatalogChanged,
}: DesignationManagementPanelProps) {
  const [items, setItems] = useState<DesignationItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [includeArchived, setIncludeArchived] = useState(true);
  const [statusFilter, setStatusFilter] = useState<'ALL' | 'ACTIVE' | 'ARCHIVED'>('ALL');
  const [searchTerm, setSearchTerm] = useState('');
  const [page, setPage] = useState(0);
  const [totalPages, setTotalPages] = useState(0);
  const [totalElements, setTotalElements] = useState(0);

  // Create form state
  const [code, setCode] = useState('');
  const [name, setName] = useState('');
  const [description, setDescription] = useState('');
  const [levelOrder, setLevelOrder] = useState(1);
  const [creating, setCreating] = useState(false);

  // Edit inline state
  const [editingId, setEditingId] = useState<string | null>(null);
  const [editName, setEditName] = useState('');
  const [editDescription, setEditDescription] = useState('');
  const [editLevelOrder, setEditLevelOrder] = useState(1);
  const [savingEdit, setSavingEdit] = useState(false);

  // Archive state
  const [archivingId, setArchivingId] = useState<string | null>(null);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const res = await fetchDesignations(token, {
        includeArchived: includeArchived || statusFilter !== 'ACTIVE',
        page,
        size: 20,
      });
      setItems(Array.isArray(res.content) ? res.content : []);
      setTotalPages(res.totalPages ?? 0);
      setTotalElements(res.totalElements ?? 0);
    } catch (err) {
      onError(err instanceof Error ? err.message : 'Failed to load designations');
    } finally {
      setLoading(false);
    }
  }, [token, includeArchived, statusFilter, page, onError]);

  useEffect(() => {
    void load();
  }, [load]);

  const handleCreate = async (e: React.FormEvent) => {
    e.preventDefault();
    if (creating || !code.trim() || !name.trim()) return;
    setCreating(true);
    onError(null);
    try {
      const created = await createDesignation(token, {
        code: code.trim(),
        name: name.trim(),
        description: description.trim() || undefined,
        levelOrder: Math.max(0, Number(levelOrder) || 0),
      });
      setCode('');
      setName('');
      setDescription('');
      setLevelOrder(1);
      onNotice(`Designation "${created.name}" (${created.code}) created.`);
      await load();
      onCatalogChanged?.();
    } catch (err) {
      onError(err instanceof Error ? err.message : 'Failed to create designation');
    } finally {
      setCreating(false);
    }
  };

  const startEdit = (d: DesignationItem) => {
    setEditingId(d.id);
    setEditName(d.name);
    setEditDescription(d.description ?? '');
    setEditLevelOrder(d.levelOrder);
    onError(null);
  };

  const handleSaveEdit = async (e: React.FormEvent, id: string) => {
    e.preventDefault();
    if (savingEdit || !editName.trim()) return;
    setSavingEdit(true);
    onError(null);
    try {
      const updated = await updateDesignation(token, id, {
        name: editName.trim(),
        description: editDescription.trim() || undefined,
        levelOrder: Math.max(0, Number(editLevelOrder) || 0),
      });
      setEditingId(null);
      onNotice(`Designation "${updated.name}" updated.`);
      await load();
      onCatalogChanged?.();
    } catch (err) {
      onError(err instanceof Error ? err.message : 'Failed to update designation');
    } finally {
      setSavingEdit(false);
    }
  };

  const handleArchive = async (d: DesignationItem) => {
    if (archivingId) return;
    const reason = window.prompt(`Optional reason for archiving "${d.name}":`, 'Archived by Org Admin');
    if (reason === null) return;
    setArchivingId(d.id);
    onError(null);
    try {
      await archiveDesignation(token, d.id, reason.trim() || undefined);
      onNotice(`Designation "${d.name}" archived.`);
      if (editingId === d.id) setEditingId(null);
      await load();
      onCatalogChanged?.();
    } catch (err) {
      onError(err instanceof Error ? err.message : 'Failed to archive designation');
    } finally {
      setArchivingId(null);
    }
  };

  const filteredItems = items.filter((d) => {
    if (statusFilter !== 'ALL' && d.status !== statusFilter) return false;
    if (!searchTerm.trim()) return true;
    const q = searchTerm.trim().toLowerCase();
    return (
      d.code.toLowerCase().includes(q) ||
      d.name.toLowerCase().includes(q) ||
      (d.description ?? '').toLowerCase().includes(q)
    );
  });

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
      {!designationEnabled && (
        <div className="login-error" role="status">
          Designation management is currently disabled in Organization Settings. New designation assignments and invitations with designations are blocked until enabled and Core Configuration is approved.
        </div>
      )}

      <div className="card">
        <div className="card-title">
          <span>Create Designation</span>
        </div>
        <form onSubmit={handleCreate} className="form-grid">
          <label htmlFor="desig-code" className="form-field">
            <span>Code *</span>
            <input
              id="desig-code"
              name="desigCode"
              placeholder="e.g. ENG_L2"
              value={code}
              onChange={(e) => setCode(e.target.value)}
              disabled={creating}
              required
            />
          </label>
          <label htmlFor="desig-name" className="form-field">
            <span>Name *</span>
            <input
              id="desig-name"
              name="desigName"
              placeholder="e.g. Senior Engineer"
              value={name}
              onChange={(e) => setName(e.target.value)}
              disabled={creating}
              required
            />
          </label>
          <label htmlFor="desig-level" className="form-field">
            <span>Level Order *</span>
            <input
              id="desig-level"
              name="desigLevelOrder"
              type="number"
              min={0}
              value={levelOrder}
              onChange={(e) => setLevelOrder(Number(e.target.value))}
              disabled={creating}
              required
            />
          </label>
          <label htmlFor="desig-desc" className="form-field" style={{ gridColumn: '1 / -1' }}>
            <span>Description</span>
            <input
              id="desig-desc"
              name="desigDescription"
              placeholder="Optional role summary..."
              value={description}
              onChange={(e) => setDescription(e.target.value)}
              disabled={creating}
            />
          </label>
          <div>
            <button type="submit" className="btn-primary" disabled={creating || !code.trim() || !name.trim()}>
              {creating ? 'Creating...' : '+ Create Designation'}
            </button>
          </div>
        </form>
      </div>

      <div className="card">
        <div className="card-title">
          <span>Designations ({totalElements})</span>
          <div className="action-row" style={{ gap: 8 }}>
            <input
              id="desig-search"
              name="desigSearch"
              className="search-input"
              style={{ width: 220 }}
              placeholder="Search code or name..."
              aria-label="Search designations"
              value={searchTerm}
              onChange={(e) => setSearchTerm(e.target.value)}
            />
            <select
              id="desig-status-filter"
              name="desigStatusFilter"
              aria-label="Filter designation status"
              value={statusFilter}
              onChange={(e) => {
                const next = e.target.value as 'ALL' | 'ACTIVE' | 'ARCHIVED';
                setStatusFilter(next);
                setIncludeArchived(next !== 'ACTIVE');
                setPage(0);
              }}
            >
              <option value="ALL">All Statuses</option>
              <option value="ACTIVE">Active Only</option>
              <option value="ARCHIVED">Archived Only</option>
            </select>
            <button type="button" className="btn-secondary" onClick={() => void load()} disabled={loading}>
              Refresh
            </button>
          </div>
        </div>

        {loading ? (
          <p className="muted-copy">Loading designations...</p>
        ) : filteredItems.length === 0 ? (
          <p className="muted-copy">No designations match the current filters.</p>
        ) : (
          <>
            <table className="table">
              <thead>
                <tr>
                  <th>Code</th>
                  <th>Name</th>
                  <th>Level</th>
                  <th>Description</th>
                  <th>Status</th>
                  <th>Actions</th>
                </tr>
              </thead>
              <tbody>
                {filteredItems.map((d) => (
                  <tr key={d.id}>
                    <td><code>{d.code}</code></td>
                    <td>
                      {editingId === d.id ? (
                        <form onSubmit={(e) => void handleSaveEdit(e, d.id)} className="action-row" style={{ gap: 6, flexWrap: 'wrap' }}>
                          <input
                            id={`desig-edit-name-${d.id}`}
                            name="editName"
                            aria-label="Edit designation name"
                            value={editName}
                            onChange={(e) => setEditName(e.target.value)}
                            required
                          />
                          <input
                            id={`desig-edit-desc-${d.id}`}
                            name="editDescription"
                            aria-label="Edit designation description"
                            placeholder="Description"
                            value={editDescription}
                            onChange={(e) => setEditDescription(e.target.value)}
                          />
                          <input
                            id={`desig-edit-level-${d.id}`}
                            name="editLevelOrder"
                            type="number"
                            min={0}
                            aria-label="Edit level order"
                            style={{ width: 70 }}
                            value={editLevelOrder}
                            onChange={(e) => setEditLevelOrder(Number(e.target.value))}
                            required
                          />
                          <button type="submit" className="btn-primary" disabled={savingEdit}>
                            {savingEdit ? 'Saving...' : 'Save'}
                          </button>
                          <button type="button" className="btn-secondary" onClick={() => setEditingId(null)} disabled={savingEdit}>
                            Cancel
                          </button>
                        </form>
                      ) : (
                        <strong>{d.name}</strong>
                      )}
                    </td>
                    <td>{d.levelOrder}</td>
                    <td>{d.description ?? '—'}</td>
                    <td>
                      <span className={`status-chip ${d.status === 'ACTIVE' ? '' : 'warn'}`}>{d.status}</span>
                    </td>
                    <td>
                      {d.status === 'ACTIVE' ? (
                        <div className="action-row">
                          <button
                            type="button"
                            className="btn-secondary"
                            onClick={() => startEdit(d)}
                            disabled={editingId === d.id || archivingId === d.id}
                          >
                            Edit
                          </button>
                          <button
                            type="button"
                            className="btn-danger"
                            onClick={() => void handleArchive(d)}
                            disabled={archivingId === d.id}
                          >
                            {archivingId === d.id ? 'Archiving...' : 'Archive'}
                          </button>
                        </div>
                      ) : (
                        <span className="muted-copy">Read-only</span>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
            {totalPages > 1 && (
              <div className="action-row" style={{ marginTop: 12, justifyContent: 'flex-end', gap: 8 }}>
                <button
                  type="button"
                  className="btn-secondary"
                  disabled={page <= 0}
                  onClick={() => setPage((p) => Math.max(0, p - 1))}
                >
                  Previous
                </button>
                <span className="muted-copy">
                  Page {page + 1} of {totalPages}
                </span>
                <button
                  type="button"
                  className="btn-secondary"
                  disabled={page + 1 >= totalPages}
                  onClick={() => setPage((p) => p + 1)}
                >
                  Next
                </button>
              </div>
            )}
          </>
        )}
      </div>
    </div>
  );
}
