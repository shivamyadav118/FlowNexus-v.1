import React, { useEffect, useState } from 'react';
import {
  addWorkflowPhase,
  DepartmentItem,
  fetchWorkflowPhases,
  fetchWorkflowVersions,
  publishWorkflowDefinition,
  validateWorkflowVersion,
  WorkflowDefinitionItem,
  WorkflowPhaseItem,
  WorkflowValidationReport,
  WorkflowVersionItem,
} from '../api/client';
import { StatusBadge, toneFromStatus } from './ui/StatusBadge';

interface WorkflowDesignerPanelProps {
  token: string;
  workflow: WorkflowDefinitionItem;
  departments: DepartmentItem[];
  onClose: () => void;
  onUpdated: () => Promise<void>;
  onNotice: (msg: string) => void;
  onError: (msg: string) => void;
}

export function WorkflowDesignerPanel({
  token,
  workflow,
  departments,
  onClose,
  onUpdated,
  onNotice,
  onError,
}: WorkflowDesignerPanelProps) {
  const [versions, setVersions] = useState<WorkflowVersionItem[]>([]);
  const [selectedVer, setSelectedVer] = useState<WorkflowVersionItem | null>(null);
  const [phases, setPhases] = useState<WorkflowPhaseItem[]>([]);
  const [selectedPhaseId, setSelectedPhaseId] = useState<string | null>(null);
  const [validation, setValidation] = useState<WorkflowValidationReport | null>(null);
  const [busy, setBusy] = useState(false);

  const [nodeType, setNodeType] = useState('APPROVAL');
  const [phaseName, setPhaseName] = useState('');
  const [deptId, setDeptId] = useState('');
  const [roleCode, setRoleCode] = useState('ROLE_TENANT_DEPT_MANAGER');

  useEffect(() => {
    void fetchWorkflowVersions(token, workflow.id)
      .then((list) => {
        const arr = Array.isArray(list) ? list : [];
        setVersions(arr);
        if (arr.length > 0) setSelectedVer(arr[0]);
      })
      .catch((err) => onError(err instanceof Error ? err.message : 'Failed to load versions'));
  }, [token, workflow.id, onError]);

  useEffect(() => {
    if (!selectedVer) return;
    void fetchWorkflowPhases(token, workflow.id, selectedVer.id)
      .then((list) => {
        const arr = Array.isArray(list) ? list : [];
        setPhases(arr);
        if (arr.length > 0 && !selectedPhaseId) setSelectedPhaseId(arr[0].id);
      })
      .catch(() => setPhases([]));
  }, [token, workflow.id, selectedVer, selectedPhaseId]);

  const handleAddPhase = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!selectedVer || !phaseName.trim() || busy) return;
    setBusy(true);
    try {
      const created = await addWorkflowPhase(token, workflow.id, selectedVer.id, {
        name: phaseName.trim(),
        nodeType,
        phaseOrder: phases.length + 1,
        targetDepartmentId: deptId || null,
        targetRoleCode: roleCode || null,
      });
      setPhaseName('');
      setPhases((prev) => [...prev, created]);
      setSelectedPhaseId(created.id);
      onNotice(`Added node "${created.name}".`);
    } catch (err) {
      onError(err instanceof Error ? err.message : 'Failed to add workflow node');
    } finally {
      setBusy(false);
    }
  };

  const handleValidate = async () => {
    if (!selectedVer || busy) return;
    setBusy(true);
    try {
      const report = await validateWorkflowVersion(token, workflow.id, selectedVer.id);
      setValidation(report);
      onNotice(report.valid ? 'Workflow graph validation passed.' : `Validation found ${report.errors.length} issue(s).`);
    } catch (err) {
      onError(err instanceof Error ? err.message : 'Validation failed');
    } finally {
      setBusy(false);
    }
  };

  const handlePublish = async () => {
    if (busy) return;
    setBusy(true);
    try {
      await publishWorkflowDefinition(token, workflow.id);
      onNotice('Workflow published.');
      await onUpdated();
    } catch (err) {
      onError(err instanceof Error ? err.message : 'Publish failed');
    } finally {
      setBusy(false);
    }
  };

  const selectedPhase = phases.find((p) => p.id === selectedPhaseId) ?? null;

  // Layout nodes neatly on a 2-row grid inside the dotted canvas
  const positioned = phases.map((p, idx) => {
    const col = idx % 3;
    const row = Math.floor(idx / 3);
    return {
      phase: p,
      x: 35 + col * 225,
      y: 65 + row * 170,
    };
  });

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
      <div className="fn-head" style={{ marginBottom: 4 }}>
        <div>
          <h1>Workflow Builder</h1>
          <p>Design and configure business processes using supported operations.</p>
        </div>
        <div className="fn-actions">
          <button type="button" className="fn-btn" onClick={() => void handleValidate()} disabled={busy || !selectedVer}>
            Validate Graph
          </button>
          <button type="button" className="fn-btn fn-btn-primary" onClick={() => void handlePublish()} disabled={busy}>
            Publish Workflow
          </button>
          <button type="button" className="fn-btn" onClick={onClose}>
            Close
          </button>
        </div>
      </div>

      <div className="fn-panel">
        <div className="fn-panel-head" style={{ marginBottom: 0 }}>
          <div>
            <h2>{workflow.name}</h2>
            <p className="fn-muted">
              {workflow.status} · Version {selectedVer?.versionNumber ?? 1} ({versions.length} version(s))
            </p>
          </div>
          <StatusBadge label={workflow.status} tone={toneFromStatus(workflow.status)} />
        </div>
      </div>

      {validation && (
        <div className={validation.valid ? 'fn-panel' : 'fn-notice'}>
          <strong>{validation.valid ? 'Graph Valid' : 'Validation Errors'}</strong>
          {!validation.valid && (
            <ul style={{ margin: '6px 0 0 18px' }}>
              {validation.errors.map((e, i) => (
                <li key={i}>[{e.code}] {e.message}</li>
              ))}
            </ul>
          )}
        </div>
      )}

      <div className="fn-grid fn-two">
        <div className="fn-workflow">
          <div className="fn-workflow-inner" style={{ height: Math.max(420, (Math.ceil(phases.length / 3) + 1) * 180) }}>
            <svg viewBox={`0 0 720 ${Math.max(420, (Math.ceil(phases.length / 3) + 1) * 180)}`}>
              {positioned.map((curr, idx) => {
                if (idx === 0) return null;
                const prev = positioned[idx - 1];
                const x1 = prev.x + 170;
                const y1 = prev.y + 45;
                const x2 = curr.x;
                const y2 = curr.y + 45;
                return (
                  <path
                    key={`${prev.phase.id}-${curr.phase.id}`}
                    d={`M ${x1} ${y1} C ${(x1 + x2) / 2} ${y1}, ${(x1 + x2) / 2} ${y2}, ${x2} ${y2}`}
                    fill="none"
                    stroke="#9da9bf"
                    strokeWidth={2}
                    strokeDasharray="5 4"
                  />
                );
              })}
            </svg>

            {positioned.length === 0 ? (
              <div className="fn-empty">No workflow nodes yet. Add your first stage on the right.</div>
            ) : (
              positioned.map(({ phase, x, y }) => (
                <button
                  key={phase.id}
                  type="button"
                  className={`fn-wf-node ${selectedPhaseId === phase.id ? 'selected' : ''}`}
                  style={{ left: x, top: y }}
                  onClick={() => setSelectedPhaseId(phase.id)}
                >
                  <StatusBadge label={phase.nodeType} tone={toneFromStatus(phase.nodeType)} />
                  <strong>{phase.name}</strong>
                  <small>{phase.targetRoleCode ?? 'Any Authorized Role'}</small>
                </button>
              ))
            )}
          </div>
        </div>

        <div className="fn-panel">
          <div className="fn-panel-head">
            <h2>{selectedPhase ? 'Node Properties & Add Stage' : 'Add Workflow Node'}</h2>
          </div>

          {selectedPhase && (
            <div className="fn-list" style={{ marginBottom: 18 }}>
              <div className="fn-list-item">
                <span>Selected Node</span>
                <strong>{selectedPhase.name}</strong>
              </div>
              <div className="fn-list-item">
                <span>Type</span>
                <StatusBadge label={selectedPhase.nodeType} tone={toneFromStatus(selectedPhase.nodeType)} />
              </div>
              <div className="fn-list-item">
                <span>Target Role</span>
                <strong>{selectedPhase.targetRoleCode ?? '—'}</strong>
              </div>
            </div>
          )}

          <form onSubmit={handleAddPhase} style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
            <label htmlFor="wf-node-name" className="fn-label">Stage / Node Name</label>
            <input
              id="wf-node-name"
              name="phaseName"
              className="fn-input"
              placeholder="Stage / Node Name (e.g. Check Inventory)"
              value={phaseName}
              onChange={(e) => setPhaseName(e.target.value)}
              required
            />
            <label htmlFor="wf-node-type" className="fn-label">Node Type</label>
            <select id="wf-node-type" name="nodeType" className="fn-input" value={nodeType} onChange={(e) => setNodeType(e.target.value)}>
              <option value="START">START (Trigger)</option>
              <option value="HUMAN_TASK">HUMAN_TASK (Operation)</option>
              <option value="APPROVAL">APPROVAL</option>
              <option value="CONDITION">CONDITION (Decision)</option>
              <option value="PARALLEL_SPLIT">PARALLEL_SPLIT</option>
              <option value="JOIN">JOIN</option>
              <option value="END">END</option>
            </select>
            <label htmlFor="wf-node-dept" className="fn-label">Assigned Department</label>
            <select id="wf-node-dept" name="deptId" className="fn-input" value={deptId} onChange={(e) => setDeptId(e.target.value)}>
              <option value="">Any Department</option>
              {departments.map((d) => (
                <option key={d.id} value={d.id}>
                  {d.name}
                </option>
              ))}
            </select>
            <label htmlFor="wf-node-role" className="fn-label">Target Role Code</label>
            <input
              id="wf-node-role"
              name="roleCode"
              className="fn-input"
              placeholder="Target Role Code"
              value={roleCode}
              onChange={(e) => setRoleCode(e.target.value)}
            />
            <button type="submit" className="fn-btn fn-btn-primary" disabled={busy}>
              + Add Node to Canvas
            </button>
          </form>
        </div>
      </div>
    </div>
  );
}
