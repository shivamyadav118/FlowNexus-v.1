import React, { useCallback, useEffect, useState } from 'react';
import {
  archiveBranch,
  archiveBusinessUnit,
  archiveLocation,
  BranchItem,
  BusinessUnitItem,
  createBranch,
  createBusinessUnit,
  createLocation,
  DepartmentItem,
  fetchBranches,
  fetchBusinessUnits,
  fetchDepartmentLocations,
  fetchLocations,
  LocationItem,
  replaceDepartmentLocations,
} from '../api/client';

interface StructureCatalogPanelProps {
  token: string;
  departments: DepartmentItem[];
  onNotice: (msg: string) => void;
  onError: (msg: string) => void;
}

export function StructureCatalogPanel({ token, departments, onNotice, onError }: StructureCatalogPanelProps) {
  const [businessUnits, setBusinessUnits] = useState<BusinessUnitItem[]>([]);
  const [branches, setBranches] = useState<BranchItem[]>([]);
  const [locations, setLocations] = useState<LocationItem[]>([]);
  const [loading, setLoading] = useState(true);

  const [buCode, setBuCode] = useState('');
  const [buName, setBuName] = useState('');
  const [branchCode, setBranchCode] = useState('');
  const [branchName, setBranchName] = useState('');
  const [locCode, setLocCode] = useState('');
  const [locName, setLocName] = useState('');
  const [locBranchId, setLocBranchId] = useState('');
  const [locCity, setLocCity] = useState('');

  const [mapDeptId, setMapDeptId] = useState('');
  const [mappedLocIds, setMappedLocIds] = useState<string[]>([]);

  const loadAll = useCallback(async () => {
    setLoading(true);
    try {
      const [buRes, brRes, locRes] = await Promise.all([
        fetchBusinessUnits(token, true),
        fetchBranches(token, true),
        fetchLocations(token, true),
      ]);
      setBusinessUnits(Array.isArray(buRes) ? buRes : []);
      setBranches(Array.isArray(brRes) ? brRes : []);
      setLocations(Array.isArray(locRes) ? locRes : []);
    } catch (err) {
      onError(err instanceof Error ? err.message : 'Failed to load organization structure catalogs');
    } finally {
      setLoading(false);
    }
  }, [token, onError]);

  useEffect(() => {
    void loadAll();
  }, [loadAll]);

  useEffect(() => {
    if (!mapDeptId && departments.length > 0) {
      setMapDeptId(departments[0].id);
    }
  }, [departments, mapDeptId]);

  useEffect(() => {
    if (!mapDeptId) return;
    void fetchDepartmentLocations(token, mapDeptId)
      .then((locs) => setMappedLocIds(locs.map((l) => l.id)))
      .catch(() => setMappedLocIds([]));
  }, [token, mapDeptId]);

  const activeBranches = branches.filter((b) => b.status === 'ACTIVE');
  const activeLocations = locations.filter((l) => l.status === 'ACTIVE');
  const selectedDept = departments.find((d) => d.id === mapDeptId) ?? departments[0] ?? null;

  return (
    <div style={{ display: 'grid', gap: 16 }}>
      <div className="fn-head" style={{ marginBottom: 0 }}>
        <div>
          <h1>Organization Structure</h1>
          <p>Manage business units, branches, locations, departments and reporting structure.</p>
        </div>
      </div>

      <div className="fn-grid fn-two">
        <div className="fn-panel">
          <div className="fn-panel-head">
            <h2>Organization hierarchy</h2>
            <span className="fn-label">{departments.length} departments</span>
          </div>
          <div className="fn-tree">
            <div className="fn-node root">
              <strong>Organization Root</strong>
              <small>Organization Admin</small>
            </div>
            {businessUnits.length > 0 && (
              <>
                <div style={{ height: 16, borderLeft: '1px solid #aab4c5' }} />
                <div className="fn-branch">
                  {businessUnits.map((bu) => (
                    <div key={bu.id} className="fn-node">
                      <strong>{bu.name}</strong>
                      <small>BU · {bu.code}</small>
                    </div>
                  ))}
                </div>
              </>
            )}
            <div style={{ height: 16, borderLeft: '1px solid #aab4c5' }} />
            <div className="fn-branch">
              {departments.length === 0 ? (
                <div className="fn-empty">No departments created yet.</div>
              ) : (
                departments.map((d) => (
                  <button
                    key={d.id}
                    type="button"
                    className={`fn-node ${selectedDept?.id === d.id ? 'selected' : ''}`}
                    onClick={() => setMapDeptId(d.id)}
                  >
                    <strong>{d.name}</strong>
                    <small>{d.status}</small>
                  </button>
                ))
              )}
            </div>
          </div>
        </div>

        <div className="fn-panel">
          <div className="fn-panel-head">
            <h2>Department details</h2>
            <span className="fn-status green">{selectedDept?.status ?? 'ACTIVE'}</span>
          </div>
          {selectedDept ? (
            <div className="fn-list">
              <div className="fn-list-item"><span>Name</span><strong>{selectedDept.name}</strong></div>
              <div className="fn-list-item"><span>Department ID</span><strong>{selectedDept.id.slice(0, 8)}</strong></div>
              <div className="fn-list-item"><span>Reporting Hierarchy</span><strong>— (OS-DEC-09 Deferred)</strong></div>
              <div className="fn-list-item"><span>Mapped Locations</span><strong>{mappedLocIds.length}</strong></div>
            </div>
          ) : (
            <div className="fn-empty">Select a department node to view details.</div>
          )}
        </div>
      </div>

      <div className="panel-grid">
        <div className="card">
          <div className="card-title">
            <span>Business Units (Optional Catalog)</span>
            <span className="status-chip">{businessUnits.length}</span>
          </div>
          <form
            className="inline-form"
            onSubmit={async (e) => {
              e.preventDefault();
              try {
                const created = await createBusinessUnit(token, { code: buCode, name: buName });
                setBuCode('');
                setBuName('');
                onNotice(`Created Business Unit ${created.name} (${created.code}).`);
                await loadAll();
              } catch (err) {
                onError(err instanceof Error ? err.message : 'Failed to create Business Unit');
              }
            }}
          >
            <input id="struct-bu-code" name="buCode" aria-label="Business Unit code" value={buCode} onChange={(e) => setBuCode(e.target.value)} placeholder="Code (e.g. BU_MFG)" required />
            <input id="struct-bu-name" name="buName" aria-label="Business Unit name" value={buName} onChange={(e) => setBuName(e.target.value)} placeholder="Business Unit name" required />
            <button type="submit" className="btn-primary">+ Add BU</button>
          </form>
          {loading ? <p className="muted-copy">Loading...</p> : (
            <table className="table">
              <thead><tr><th>Code</th><th>Name</th><th>Status</th><th>Action</th></tr></thead>
              <tbody>
                {businessUnits.map((b) => (
                  <tr key={b.id}>
                    <td>{b.code}</td>
                    <td>{b.name}</td>
                    <td><span className="status-chip">{b.status}</span></td>
                    <td>
                      {b.status === 'ACTIVE' && (
                        <button type="button" className="btn-danger" onClick={async () => {
                          try {
                            await archiveBusinessUnit(token, b.id, 'Archived by Org Admin');
                            onNotice(`Archived Business Unit ${b.name}.`);
                            await loadAll();
                          } catch (err) {
                            onError(err instanceof Error ? err.message : 'Archive failed');
                          }
                        }}>Archive</button>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </div>

        <div className="card">
          <div className="card-title">
            <span>Branches (Optional Catalog)</span>
            <span className="status-chip">{branches.length}</span>
          </div>
          <form
            className="inline-form"
            onSubmit={async (e) => {
              e.preventDefault();
              try {
                const created = await createBranch(token, { code: branchCode, name: branchName });
                setBranchCode('');
                setBranchName('');
                onNotice(`Created Branch ${created.name} (${created.code}).`);
                await loadAll();
              } catch (err) {
                onError(err instanceof Error ? err.message : 'Failed to create Branch');
              }
            }}
          >
            <input id="struct-branch-code" name="branchCode" aria-label="Branch code" value={branchCode} onChange={(e) => setBranchCode(e.target.value)} placeholder="Code (e.g. BR_NORTH)" required />
            <input id="struct-branch-name" name="branchName" aria-label="Branch name" value={branchName} onChange={(e) => setBranchName(e.target.value)} placeholder="Branch name" required />
            <button type="submit" className="btn-primary">+ Add Branch</button>
          </form>
          {loading ? <p className="muted-copy">Loading...</p> : (
            <table className="table">
              <thead><tr><th>Code</th><th>Name</th><th>Status</th><th>Action</th></tr></thead>
              <tbody>
                {branches.map((br) => (
                  <tr key={br.id}>
                    <td>{br.code}</td>
                    <td>{br.name}</td>
                    <td><span className="status-chip">{br.status}</span></td>
                    <td>
                      {br.status === 'ACTIVE' && (
                        <button type="button" className="btn-danger" onClick={async () => {
                          try {
                            await archiveBranch(token, br.id, 'Archived by Org Admin');
                            onNotice(`Archived Branch ${br.name}.`);
                            await loadAll();
                          } catch (err) {
                            onError(err instanceof Error ? err.message : 'Archive failed');
                          }
                        }}>Archive</button>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </div>
      </div>

      <div className="panel-grid">
        <div className="card">
          <div className="card-title">
            <span>Locations (Org or Branch Scoped)</span>
            <span className="status-chip">{locations.length}</span>
          </div>
          <form
            className="form-grid"
            onSubmit={async (e) => {
              e.preventDefault();
              try {
                const created = await createLocation(token, {
                  branchId: locBranchId || null,
                  code: locCode,
                  name: locName,
                  city: locCity || undefined,
                });
                setLocCode('');
                setLocName('');
                setLocCity('');
                onNotice(`Created Location ${created.name} (${created.code}).`);
                await loadAll();
              } catch (err) {
                onError(err instanceof Error ? err.message : 'Failed to create Location');
              }
            }}
          >
            <input id="struct-loc-code" name="locCode" aria-label="Location code" value={locCode} onChange={(e) => setLocCode(e.target.value)} placeholder="Code (e.g. PLANT_1)" required />
            <input id="struct-loc-name" name="locName" aria-label="Location name" value={locName} onChange={(e) => setLocName(e.target.value)} placeholder="Location name" required />
            <input id="struct-loc-city" name="locCity" aria-label="Location city" value={locCity} onChange={(e) => setLocCity(e.target.value)} placeholder="City (optional)" />
            <select id="struct-loc-branch" name="locBranchId" aria-label="Parent branch" value={locBranchId} onChange={(e) => setLocBranchId(e.target.value)}>
              <option value="">Direct under Organization</option>
              {activeBranches.map((b) => <option key={b.id} value={b.id}>{b.name} ({b.code})</option>)}
            </select>
            <button type="submit" className="btn-primary">+ Add Location</button>
          </form>
          <table className="table">
            <thead><tr><th>Code</th><th>Name</th><th>City</th><th>Status</th><th>Action</th></tr></thead>
            <tbody>
              {locations.map((l) => (
                <tr key={l.id}>
                  <td>{l.code}</td>
                  <td>{l.name}</td>
                  <td>{l.city ?? '—'}</td>
                  <td><span className="status-chip">{l.status}</span></td>
                  <td>
                    {l.status === 'ACTIVE' && (
                      <button type="button" className="btn-danger" onClick={async () => {
                        try {
                          await archiveLocation(token, l.id, 'Archived by Org Admin');
                          onNotice(`Archived Location ${l.name}.`);
                          await loadAll();
                        } catch (err) {
                          onError(err instanceof Error ? err.message : 'Archive failed');
                        }
                      }}>Archive</button>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>

        <div className="card">
          <div className="card-title"><span>Department ↔ Location Mapping (M:N)</span></div>
          {departments.length === 0 ? (
            <p className="muted-copy">Create a department first.</p>
          ) : (
            <>
              <label htmlFor="struct-map-dept" className="form-field">
                <span>Department</span>
                <select id="struct-map-dept" name="mapDeptId" value={mapDeptId} onChange={(e) => setMapDeptId(e.target.value)}>
                  {departments.map((d) => <option key={d.id} value={d.id}>{d.name}</option>)}
                </select>
              </label>
              <div style={{ display: 'grid', gap: 6, margin: '10px 0' }}>
                {activeLocations.map((loc) => (
                  <label key={loc.id} htmlFor={`struct-map-loc-${loc.id}`} style={{ display: 'flex', gap: 8, alignItems: 'center' }}>
                    <input
                      id={`struct-map-loc-${loc.id}`}
                      name={`mapLoc_${loc.id}`}
                      type="checkbox"
                      checked={mappedLocIds.includes(loc.id)}
                      onChange={(e) => {
                        setMappedLocIds((prev) =>
                          e.target.checked ? [...prev, loc.id] : prev.filter((id) => id !== loc.id)
                        );
                      }}
                    />
                    <span>{loc.name} ({loc.code})</span>
                  </label>
                ))}
              </div>
              <button
                type="button"
                className="btn-primary"
                onClick={async () => {
                  try {
                    await replaceDepartmentLocations(token, mapDeptId, mappedLocIds);
                    onNotice('Updated department location mappings.');
                  } catch (err) {
                    onError(err instanceof Error ? err.message : 'Failed to save mappings');
                  }
                }}
              >
                Save Mappings
              </button>
            </>
          )}
        </div>
      </div>
    </div>
  );
}
