import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  AiCapabilityItem,
  AiConversationItem,
  AiConversationMessageItem,
  AiKnowledgeItem,
  AiProposalItem,
  AiProposalVersionItem,
  AiProviderStatusItem,
  applyAiBlueprintVersion,
  approveAiProposalVersion,
  createAiConversation,
  editAiBlueprintVersion,
  fetchAiCapabilities,
  fetchAiConversationMessages,
  fetchAiConversations,
  fetchAiKnowledge,
  fetchAiProposals,
  fetchAiProposalVersions,
  fetchAiProviderStatus,
  fetchDocuments,
  rejectAiBlueprintVersion,
  sendAiConversationMessage,
  submitAiBlueprintForApproval,
  UploadedDocumentItem,
  uploadDocumentFile,
  validateAiBlueprintVersion,
} from '../api/client';
import { StatusBadge, toneFromStatus } from './ui/StatusBadge';

interface ParsedBlueprint {
  schemaVersion?: string;
  assistantSummary?: string;
  organizationDetails?: {
    organizationType?: string;
    operationalSummary?: string;
    industryNotes?: string;
  };
  organizationStructure?: {
    departments?: Array<{
      name?: string;
      parentDepartmentName?: string | null;
      description?: string;
      responsibilities?: string[];
      rationale?: string;
      teamNames?: string[];
    }>;
  };
  roles?: Array<{
    roleCode?: string;
    name?: string;
    departmentName?: string;
    responsibilities?: string[];
    recommendedPermissions?: string[];
    rationale?: string;
  }>;
  communicationRelationships?: Array<{
    fromDepartment?: string;
    toDepartment?: string;
    handoffType?: string;
    purpose?: string;
  }>;
  workflows?: Array<{
    name?: string;
    description?: string;
    category?: string;
    rationale?: string;
    phases?: Array<{
      sequenceOrder?: number;
      nodeType?: string;
      name?: string;
      targetDepartmentName?: string;
      targetRoleCode?: string;
      approvalRule?: string;
      operationCode?: string;
      taskTemplateTitle?: string;
    }>;
  }>;
  assumptions?: string[];
  warnings?: string[];
  sourceReferences?: Array<{
    sourceType?: string;
    referenceId?: string;
    excerpt?: string;
  }>;
}

interface ParsedValidationReport {
  valid?: boolean;
  errors?: string[];
  warnings?: string[];
}

function safeParseJson<T>(raw?: string | null): T | null {
  if (!raw) return null;
  try {
    return JSON.parse(raw) as T;
  } catch {
    return null;
  }
}

type StudioTab = 'departments' | 'roles' | 'workflows' | 'assumptions' | 'editor';

interface AiConfiguratorPanelProps {
  token: string;
  onNotice: (msg: string) => void;
  onError: (msg: string) => void;
}

export function AiConfiguratorPanel({ token, onNotice, onError }: AiConfiguratorPanelProps) {
  const [providerStatus, setProviderStatus] = useState<AiProviderStatusItem | null>(null);
  const [documents, setDocuments] = useState<UploadedDocumentItem[]>([]);
  const [conversations, setConversations] = useState<AiConversationItem[]>([]);
  const [activeConvId, setActiveConvId] = useState<string | null>(null);
  const [messages, setMessages] = useState<AiConversationMessageItem[]>([]);
  const [attachedDocId, setAttachedDocId] = useState<string | null>(null);
  const [attachedFileName, setAttachedFileName] = useState<string | null>(null);

  const [proposals, setProposals] = useState<AiProposalItem[]>([]);
  const [selectedProposal, setSelectedProposal] = useState<AiProposalItem | null>(null);
  const [versions, setVersions] = useState<AiProposalVersionItem[]>([]);
  const [capabilities, setCapabilities] = useState<AiCapabilityItem[]>([]);
  const [knowledge, setKnowledge] = useState<AiKnowledgeItem[]>([]);
  const [activeTab, setActiveTab] = useState<StudioTab>('departments');
  const [editorJson, setEditorJson] = useState('');
  const [showRejectBox, setShowRejectBox] = useState(false);
  const [rejectReason, setRejectReason] = useState('');

  const [promptText, setPromptText] = useState('Department: Production\nDepartment: Quality Control\nDepartment: Packaging');
  const [busy, setBusy] = useState(false);
  const [uploading, setUploading] = useState(false);
  const fileInputRef = useRef<HTMLInputElement | null>(null);
  const onNoticeRef = useRef(onNotice);
  const onErrorRef = useRef(onError);
  onNoticeRef.current = onNotice;
  onErrorRef.current = onError;

  const loadProposalVersions = useCallback(
    async (proposal: AiProposalItem) => {
      setSelectedProposal(proposal);
      try {
        const list = await fetchAiProposalVersions(token, proposal.id);
        setVersions(Array.isArray(list) ? list : []);
      } catch (err) {
        onErrorRef.current(err instanceof Error ? err.message : 'Failed to load proposal versions');
      }
    },
    [token]
  );

  const selectConversation = useCallback(
    async (conv: AiConversationItem, currentProposals?: AiProposalItem[]) => {
      setActiveConvId(conv.id);
      try {
        const msgs = await fetchAiConversationMessages(token, conv.id);
        setMessages(Array.isArray(msgs) ? msgs : []);
        const pool = currentProposals ?? proposals;
        if (conv.latestProposalId) {
          const match = pool.find((p) => p.id === conv.latestProposalId);
          if (match) {
            await loadProposalVersions(match);
          }
        }
      } catch (err) {
        onErrorRef.current(err instanceof Error ? err.message : 'Failed to load conversation messages');
      }
    },
    [token, proposals, loadProposalVersions]
  );

  const loadAll = useCallback(async () => {
    try {
      const [statusRes, docs, convs, props, caps, know] = await Promise.all([
        fetchAiProviderStatus(token).catch(() => null),
        fetchDocuments(token),
        fetchAiConversations(token).catch(() => [] as AiConversationItem[]),
        fetchAiProposals(token),
        fetchAiCapabilities(token).catch(() => [] as AiCapabilityItem[]),
        fetchAiKnowledge(token).catch(() => [] as AiKnowledgeItem[]),
      ]);
      if (statusRes) setProviderStatus(statusRes);
      setDocuments(Array.isArray(docs) ? docs : []);
      setCapabilities(Array.isArray(caps) ? caps : []);
      setKnowledge(Array.isArray(know) ? know : []);
      const convList = Array.isArray(convs) ? convs : [];
      setConversations(convList);
      const propList = Array.isArray(props) ? props : [];
      setProposals(propList);

      if (convList.length > 0 && !activeConvId) {
        await selectConversation(convList[0], propList);
      } else if (propList.length > 0 && !selectedProposal) {
        await loadProposalVersions(propList[0]);
      }
    } catch (err) {
      onErrorRef.current(err instanceof Error ? err.message : 'Failed to load AI configurator data');
    }
  }, [token, activeConvId, selectedProposal, selectConversation, loadProposalVersions]);

  const initialLoadedTokenRef = useRef<string | null>(null);
  useEffect(() => {
    if (initialLoadedTokenRef.current === token) return;
    initialLoadedTokenRef.current = token;
    void loadAll();
  }, [token, loadAll]);

  async function handleNewConversation() {
    setActiveConvId(null);
    setMessages([]);
    setAttachedDocId(null);
    setAttachedFileName(null);
    setPromptText('');
  }

  async function handleFileSelected(e: React.ChangeEvent<HTMLInputElement>) {
    const file = e.target.files?.[0];
    if (!file || uploading) return;
    setUploading(true);
    try {
      const uploaded = await uploadDocumentFile(token, file);
      setAttachedDocId(uploaded.id);
      setAttachedFileName(uploaded.fileName);
      setDocuments((prev) => [uploaded, ...prev]);
      onNotice(`Uploaded and parsed "${uploaded.fileName}". Send a prompt to analyze it.`);
    } catch (err) {
      onError(err instanceof Error ? err.message : 'Failed to upload document');
    } finally {
      setUploading(false);
      if (fileInputRef.current) fileInputRef.current.value = '';
    }
  }

  async function handleSendPrompt(e: React.FormEvent) {
    e.preventDefault();
    if (!promptText.trim() || busy) return;
    setBusy(true);
    const userPrompt = promptText.trim();
    try {
      let convId = activeConvId;
      if (!convId) {
        const titlePreview = userPrompt.split('\n')[0].slice(0, 60) || 'AI Configuration Session';
        const created = await createAiConversation(token, {
          title: titlePreview,
          contextType: 'ORG_STRUCTURE',
          documentIds: attachedDocId ? [attachedDocId] : [],
        });
        convId = created.id;
        setActiveConvId(created.id);
      }

      const outcome = await sendAiConversationMessage(token, convId, {
        prompt: userPrompt,
        documentId: attachedDocId ?? undefined,
        proposalTitle: attachedFileName ? `Proposal from ${attachedFileName}` : 'AI Configuration Proposal',
      });

      setMessages((prev) => [...prev, outcome.userMessage, outcome.assistantMessage]);
      setPromptText('');
      setAttachedDocId(null);
      setAttachedFileName(null);

      const [convs, props] = await Promise.all([
        fetchAiConversations(token).catch(() => []),
        fetchAiProposals(token),
      ]);
      setConversations(Array.isArray(convs) ? convs : []);
      const propList = Array.isArray(props) ? props : [];
      setProposals(propList);
      const match = propList.find((p) => p.id === outcome.generatedVersion.proposalId);
      if (match) {
        setSelectedProposal(match);
        await loadProposalVersions(match);
      } else {
        setVersions([outcome.generatedVersion]);
      }
      onNotice('AI proposal generated for human review.');
    } catch (err) {
      onError(err instanceof Error ? err.message : 'Failed to generate AI proposal');
    } finally {
      setBusy(false);
    }
  }

  const latestVersion = versions[0] ?? null;

  useEffect(() => {
    setEditorJson(latestVersion?.proposalJson ?? '');
    setShowRejectBox(false);
    setRejectReason('');
  }, [latestVersion?.id, latestVersion?.proposalJson]);

  const blueprint = useMemo(
    () => safeParseJson<ParsedBlueprint>(latestVersion?.proposalJson),
    [latestVersion?.proposalJson]
  );

  const validationReport = useMemo(
    () => safeParseJson<ParsedValidationReport>(latestVersion?.validationReportJson),
    [latestVersion?.validationReportJson]
  );

  async function runLifecycleAction(
    label: string,
    action: () => Promise<AiProposalVersionItem>
  ) {
    if (!selectedProposal) return;
    setBusy(true);
    try {
      await action();
      onNotice(label);
      await loadProposalVersions(selectedProposal);
    } catch (e) {
      onError(e instanceof Error ? e.message : `${label} failed`);
    } finally {
      setBusy(false);
    }
  }

  return (
    <div>
      <div className="fn-head">
        <div>
          <h1>AI Organization Studio</h1>
          <p>Analyze SOPs and org charts, validate OrganizationBlueprintV1 proposals, and apply approved structures.</p>
        </div>
        <div style={{ display: 'flex', gap: 8, alignItems: 'center', flexWrap: 'wrap' }}>
          {providerStatus && (
            <StatusBadge
              label={
                providerStatus.activeProvider === 'GEMINI'
                  ? `Gemini Live (${providerStatus.activeModel})`
                  : 'Local Extractor (Set GEMINI_API_KEY for Live LLM)'
              }
              tone={providerStatus.activeProvider === 'GEMINI' ? 'green' : 'amber'}
            />
          )}
          <StatusBadge label={`${capabilities.length} Capabilities`} tone="blue" />
          <StatusBadge label={`${knowledge.length} Knowledge`} tone="blue" />
          <button type="button" className="fn-btn" onClick={() => void handleNewConversation()}>
            + New Chat
          </button>
          <button type="button" className="fn-btn" onClick={() => void loadAll()}>
            Refresh ({proposals.length})
          </button>
        </div>
      </div>

      {busy && (
        <div className="fn-notice" style={{ marginBottom: 10 }}>
          Analyzing organization documents, knowledge base, and authorized capabilities...
        </div>
      )}

      <div className="fn-notice">
        AI suggestions require human review and explicit approval before any business change is applied (CONF-01 / AI-WF-DEC-01).
      </div>

      <div className="fn-ai-layout">
        <div className="fn-panel fn-chat">
          <div className="fn-panel-head" style={{ marginBottom: 4 }}>
            <h2>Document Intelligence &amp; Assistant</h2>
            <span className="fn-label">{documents.length} docs ingested</span>
          </div>

          {conversations.length > 0 && (
            <div style={{ display: 'flex', gap: 6, flexWrap: 'wrap', marginBottom: 8 }}>
              {conversations.slice(0, 5).map((c) => (
                <button
                  key={c.id}
                  type="button"
                  className={`fn-btn fn-btn-small ${c.id === activeConvId ? 'fn-btn-primary' : ''}`}
                  onClick={() => void selectConversation(c)}
                >
                  {c.title}
                </button>
              ))}
            </div>
          )}

          {messages.length === 0 && (
            <div className="fn-bubble">
              Hello! Upload an SOP/org document (.pdf, .docx, .xlsx, .txt) or describe your organization departments and workflows below.
            </div>
          )}

          {messages.map((m) => (
            <div key={m.id} className={`fn-bubble ${m.role === 'USER' ? 'user' : ''}`}>
              <div>{m.contentText}</div>
              {m.role === 'ASSISTANT' && m.providerName && (
                <div style={{ fontSize: 10, opacity: 0.7, marginTop: 4 }}>
                  {m.providerName} · {m.promptTokens + m.completionTokens} tokens · {m.latencyMs}ms
                </div>
              )}
            </div>
          ))}

          {attachedFileName && (
            <div className="fn-label" style={{ marginBottom: 6 }}>
              Attached: <strong>{attachedFileName}</strong>{' '}
              <button
                type="button"
                className="fn-btn fn-btn-small"
                onClick={() => {
                  setAttachedDocId(null);
                  setAttachedFileName(null);
                }}
              >
                Remove
              </button>
            </div>
          )}

          <form onSubmit={handleSendPrompt} style={{ marginTop: 'auto', display: 'flex', gap: 8, alignItems: 'flex-end' }}>
            <input
              ref={fileInputRef}
              type="file"
              accept=".txt,.csv,.md,.json,.pdf,.docx,.xlsx"
              style={{ display: 'none' }}
              onChange={(e) => void handleFileSelected(e)}
            />
            <button
              type="button"
              className="fn-btn"
              disabled={busy || uploading}
              onClick={() => fileInputRef.current?.click()}
              title="Upload SOP / Org Chart (.pdf, .docx, .xlsx, .txt)"
            >
              {uploading ? 'Uploading...' : 'Attach Doc'}
            </button>
            <label htmlFor="ai-prompt-textarea" className="fn-sr-only">Prompt for FlowNexus AI</label>
            <textarea
              id="ai-prompt-textarea"
              name="promptText"
              aria-label="Prompt for FlowNexus AI"
              rows={2}
              className="fn-input"
              style={{ resize: 'vertical' }}
              placeholder="Describe departments, SOPs, or ask FlowNexus AI..."
              value={promptText}
              onChange={(e) => setPromptText(e.target.value)}
              disabled={busy}
            />
            <button type="submit" className="fn-btn fn-btn-primary" disabled={busy}>
              {busy ? 'Analyzing...' : 'Send'}
            </button>
          </form>
        </div>

        <div className="fn-panel">
          <div className="fn-panel-head">
            <h2>Blueprint Review &amp; Lifecycle</h2>
            <StatusBadge
              label={latestVersion?.status ?? 'DRAFT'}
              tone={toneFromStatus(latestVersion?.status ?? 'REVIEW')}
            />
          </div>

          {selectedProposal ? (
            <div>
              <h3 style={{ margin: '0 0 4px' }}>{selectedProposal.title}</h3>
              <p className="fn-muted" style={{ margin: '0 0 10px' }}>
                Latest Version: v{selectedProposal.latestVersion}
                {latestVersion?.schemaVersion ? ` · Schema v${latestVersion.schemaVersion}` : ''}
              </p>

              {blueprint?.assistantSummary && (
                <div className="fn-notice" style={{ marginBottom: 10 }}>
                  {blueprint.assistantSummary}
                  {blueprint.organizationDetails?.operationalSummary && (
                    <div className="fn-muted" style={{ fontSize: 12, marginTop: 4 }}>
                      {blueprint.organizationDetails.organizationType ? `[${blueprint.organizationDetails.organizationType}] ` : ''}
                      {blueprint.organizationDetails.operationalSummary}
                    </div>
                  )}
                </div>
              )}

              {latestVersion && (
                <div>
                  <div style={{ display: 'flex', gap: 6, flexWrap: 'wrap', marginBottom: 10 }}>
                    {(
                      [
                        ['departments', `Departments (${blueprint?.organizationStructure?.departments?.length ?? 0})`],
                        ['roles', `Roles (${blueprint?.roles?.length ?? 0})`],
                        ['workflows', `Workflows (${blueprint?.workflows?.length ?? 0})`],
                        ['assumptions', `Validation & Notes`],
                        ['editor', 'Blueprint JSON'],
                      ] as Array<[StudioTab, string]>
                    ).map(([tabKey, tabLabel]) => (
                      <button
                        key={tabKey}
                        type="button"
                        className={`fn-btn fn-btn-small ${activeTab === tabKey ? 'fn-btn-primary' : ''}`}
                        onClick={() => setActiveTab(tabKey)}
                      >
                        {tabLabel}
                      </button>
                    ))}
                  </div>

                  {activeTab === 'departments' && (
                    <div className="fn-list" style={{ maxHeight: 260, overflowY: 'auto' }}>
                      {(blueprint?.organizationStructure?.departments ?? []).map((d, idx) => (
                        <div key={`${d.name ?? idx}`} className="fn-list-item" style={{ flexDirection: 'column', alignItems: 'flex-start', gap: 4 }}>
                          <div style={{ display: 'flex', justifyContent: 'space-between', width: '100%' }}>
                            <strong>{d.name}</strong>
                            <span className="fn-label">
                              {d.parentDepartmentName ? `Parent: ${d.parentDepartmentName}` : 'Top-Level'}
                            </span>
                          </div>
                          {d.description && <div className="fn-muted" style={{ fontSize: 12 }}>{d.description}</div>}
                          {d.teamNames && d.teamNames.length > 0 && (
                            <div className="fn-muted" style={{ fontSize: 12 }}>Teams: {d.teamNames.join(', ')}</div>
                          )}
                          {d.responsibilities && d.responsibilities.length > 0 && (
                            <div className="fn-muted" style={{ fontSize: 12 }}>Responsibilities: {d.responsibilities.join('; ')}</div>
                          )}
                          {d.rationale && (
                            <div style={{ fontSize: 11, opacity: 0.75 }}>{d.rationale}</div>
                          )}
                        </div>
                      ))}
                      {(!blueprint?.organizationStructure?.departments?.length) && (
                        <div className="fn-empty">No departments parsed in this blueprint.</div>
                      )}
                    </div>
                  )}

                  {activeTab === 'roles' && (
                    <div className="fn-list" style={{ maxHeight: 260, overflowY: 'auto' }}>
                      {(blueprint?.roles ?? []).map((r, idx) => (
                        <div key={`${r.roleCode ?? idx}`} className="fn-list-item" style={{ flexDirection: 'column', alignItems: 'flex-start', gap: 4 }}>
                          <div style={{ display: 'flex', justifyContent: 'space-between', width: '100%' }}>
                            <strong>{r.name ?? r.roleCode} ({r.roleCode})</strong>
                            <StatusBadge label={r.departmentName ?? 'TENANT'} tone="blue" />
                          </div>
                          {r.recommendedPermissions && r.recommendedPermissions.length > 0 && (
                            <div className="fn-muted" style={{ fontSize: 12 }}>
                              Permissions: {r.recommendedPermissions.join(', ')}
                            </div>
                          )}
                          {r.rationale && <div style={{ fontSize: 11, opacity: 0.75 }}>{r.rationale}</div>}
                        </div>
                      ))}
                      {(!blueprint?.roles || blueprint.roles.length === 0) && (
                        <div className="fn-empty">No roles defined in this blueprint.</div>
                      )}
                    </div>
                  )}

                  {activeTab === 'workflows' && (
                    <div className="fn-list" style={{ maxHeight: 260, overflowY: 'auto' }}>
                      {(blueprint?.workflows ?? []).map((w, idx) => {
                        const supportedCodes = new Set(capabilities.map((c) => c.operationCode));
                        return (
                          <div key={`${w.name ?? idx}`} className="fn-list-item" style={{ flexDirection: 'column', alignItems: 'flex-start', gap: 6 }}>
                            <div style={{ display: 'flex', justifyContent: 'space-between', width: '100%' }}>
                              <strong>{w.name}</strong>
                              {w.category && <StatusBadge label={w.category} tone="blue" />}
                            </div>
                            {w.description && <div className="fn-muted" style={{ fontSize: 12 }}>{w.description}</div>}
                            {w.phases && w.phases.length > 0 && (
                              <div style={{ display: 'flex', flexWrap: 'wrap', gap: 6, alignItems: 'center', marginTop: 4 }}>
                                {w.phases.map((p, pIdx) => {
                                  const nt = (p.nodeType ?? 'APPROVAL').toUpperCase();
                                  const isBizOp = nt === 'BUSINESS_OPERATION';
                                  const isSupported = isBizOp && p.operationCode ? supportedCodes.has(p.operationCode) : false;
                                  return (
                                    <React.Fragment key={`${w.name}-p-${pIdx}`}>
                                      <div
                                        style={{
                                          border: '1px solid var(--fn-line)',
                                          borderRadius: 6,
                                          padding: '4px 8px',
                                          fontSize: 11,
                                          background: isBizOp ? (isSupported ? '#eefaf1' : '#fff8e1') : '#f8f9fc',
                                        }}
                                      >
                                        <div><strong>{p.name}</strong> ({nt})</div>
                                        {p.targetDepartmentName && <div className="fn-muted">Dept: {p.targetDepartmentName}</div>}
                                        {p.targetRoleCode && <div className="fn-muted">Role: {p.targetRoleCode}</div>}
                                        {isBizOp && (
                                          <div style={{ marginTop: 2 }}>
                                            <StatusBadge
                                              label={
                                                !p.operationCode
                                                  ? 'Unsupported (No OpCode)'
                                                  : isSupported
                                                    ? `Supported: ${p.operationCode}`
                                                    : `Proposed/Unverified: ${p.operationCode}`
                                              }
                                              tone={!p.operationCode ? 'red' : isSupported ? 'green' : 'amber'}
                                            />
                                          </div>
                                        )}
                                      </div>
                                      {pIdx < (w.phases?.length ?? 0) - 1 && <span aria-hidden="true">→</span>}
                                    </React.Fragment>
                                  );
                                })}
                              </div>
                            )}
                          </div>
                        );
                      })}
                      {(blueprint?.communicationRelationships ?? []).map((edge, idx) => (
                        <div key={`edge-${idx}`} className="fn-list-item" style={{ flexDirection: 'column', alignItems: 'flex-start', gap: 2 }}>
                          <strong>Handoff: {edge.fromDepartment} → {edge.toDepartment}</strong>
                          <div className="fn-muted" style={{ fontSize: 12 }}>
                            {edge.handoffType ? `[${edge.handoffType}] ` : ''}{edge.purpose}
                          </div>
                        </div>
                      ))}
                      {(!blueprint?.workflows?.length && !blueprint?.communicationRelationships?.length) && (
                        <div className="fn-empty">No workflows or handoffs defined.</div>
                      )}
                    </div>
                  )}

                  {activeTab === 'assumptions' && (
                    <div style={{ maxHeight: 260, overflowY: 'auto', fontSize: 12, display: 'flex', flexDirection: 'column', gap: 8 }}>
                      {latestVersion.failureReason && (
                        <div className="fn-notice" style={{ borderColor: '#d93025', color: '#a50e0e' }}>
                          <strong>Failure / Rejection:</strong> {latestVersion.failureReason}
                        </div>
                      )}
                      {validationReport && (
                        <div className="fn-list-item" style={{ flexDirection: 'column', alignItems: 'flex-start', gap: 4 }}>
                          <strong>Validation Report: {validationReport.valid ? 'VALID' : 'FAILED'}</strong>
                          {(validationReport.errors ?? []).map((err, i) => (
                            <div key={`err-${i}`} style={{ color: '#a50e0e' }}>• Error: {err}</div>
                          ))}
                          {(validationReport.warnings ?? []).map((w, i) => (
                            <div key={`warn-${i}`} style={{ color: '#b06000' }}>• Warning: {w}</div>
                          ))}
                        </div>
                      )}
                      {blueprint?.assumptions && blueprint.assumptions.length > 0 && (
                        <div>
                          <div className="fn-label">Assumptions &amp; Missing Information</div>
                          {blueprint.assumptions.map((a, i) => <div key={`a-${i}`}>• {a}</div>)}
                        </div>
                      )}
                      {blueprint?.warnings && blueprint.warnings.length > 0 && (
                        <div>
                          <div className="fn-label">Blueprint Warnings</div>
                          {blueprint.warnings.map((w, i) => <div key={`bw-${i}`}>• {w}</div>)}
                        </div>
                      )}
                      {blueprint?.sourceReferences && blueprint.sourceReferences.length > 0 && (
                        <div>
                          <div className="fn-label">Source References</div>
                          {blueprint.sourceReferences.map((s, i) => (
                            <div key={`sr-${i}`}>• [{s.sourceType ?? 'REF'}] {s.referenceId}: {s.excerpt}</div>
                          ))}
                        </div>
                      )}
                      {capabilities.length > 0 && (
                        <div>
                          <div className="fn-label">Authorized Capabilities Injected</div>
                          {capabilities.map((c) => (
                            <div key={c.operationCode}>• {c.operationCode} ({c.moduleOwner})</div>
                          ))}
                        </div>
                      )}
                    </div>
                  )}

                  {activeTab === 'editor' && (
                    <div>
                      <label htmlFor="blueprint-json-editor" className="fn-sr-only">Blueprint JSON Editor</label>
                      <textarea
                        id="blueprint-json-editor"
                        className="fn-input"
                        rows={10}
                        style={{ fontFamily: 'monospace', fontSize: 11, resize: 'vertical' }}
                        value={editorJson}
                        onChange={(e) => setEditorJson(e.target.value)}
                        disabled={busy}
                      />
                      <div className="fn-actions" style={{ marginTop: 8 }}>
                        <button
                          type="button"
                          className="fn-btn fn-btn-small"
                          disabled={busy || !editorJson.trim()}
                          onClick={() =>
                            void runLifecycleAction('Saved edited blueprint as new version.', () =>
                              editAiBlueprintVersion(token, selectedProposal.id, editorJson)
                            )
                          }
                        >
                          Save New Version
                        </button>
                      </div>
                    </div>
                  )}

                  {showRejectBox && (
                    <div style={{ marginTop: 10, display: 'flex', gap: 8 }}>
                      <input
                        type="text"
                        className="fn-input"
                        placeholder="Reason for rejecting blueprint..."
                        value={rejectReason}
                        onChange={(e) => setRejectReason(e.target.value)}
                      />
                      <button
                        type="button"
                        className="fn-btn"
                        disabled={busy}
                        onClick={() =>
                          void runLifecycleAction('Blueprint rejected.', () =>
                            rejectAiBlueprintVersion(
                              token,
                              selectedProposal.id,
                              latestVersion.versionNumber,
                              rejectReason.trim() || 'Rejected by reviewer'
                            )
                          )
                        }
                      >
                        Confirm Reject
                      </button>
                    </div>
                  )}

                  <div className="fn-actions" style={{ marginTop: 14, flexWrap: 'wrap' }}>
                    <button
                      type="button"
                      className="fn-btn"
                      disabled={busy || !['AI_GENERATED', 'PENDING_REVIEW', 'DRAFT', 'FAILED', 'VALIDATED'].includes(latestVersion.status)}
                      onClick={() =>
                        void runLifecycleAction('Blueprint validated.', () =>
                          validateAiBlueprintVersion(token, selectedProposal.id, latestVersion.versionNumber)
                        )
                      }
                    >
                      Validate
                    </button>
                    <button
                      type="button"
                      className="fn-btn"
                      disabled={busy || latestVersion.status !== 'VALIDATED'}
                      onClick={() =>
                        void runLifecycleAction('Submitted for approval.', () =>
                          submitAiBlueprintForApproval(token, selectedProposal.id, latestVersion.versionNumber)
                        )
                      }
                    >
                      Submit for Approval
                    </button>
                    <button
                      type="button"
                      className="fn-btn"
                      disabled={busy || !['PENDING_APPROVAL', 'PENDING_REVIEW'].includes(latestVersion.status)}
                      onClick={() =>
                        void runLifecycleAction('Blueprint approved.', () =>
                          approveAiProposalVersion(token, selectedProposal.id, latestVersion.versionNumber)
                        )
                      }
                    >
                      Approve
                    </button>
                    <button
                      type="button"
                      className="fn-btn"
                      disabled={busy || !['PENDING_APPROVAL', 'PENDING_REVIEW', 'VALIDATED'].includes(latestVersion.status)}
                      onClick={() => setShowRejectBox((v) => !v)}
                    >
                      Reject
                    </button>
                    <button
                      type="button"
                      className="fn-btn fn-btn-primary"
                      disabled={busy || latestVersion.status !== 'APPROVED'}
                      onClick={() =>
                        void runLifecycleAction('Blueprint applied to organization.', () =>
                          applyAiBlueprintVersion(token, selectedProposal.id, latestVersion.versionNumber, `apply-${Date.now()}`)
                        )
                      }
                    >
                      Apply Blueprint
                    </button>
                  </div>
                </div>
              )}

              {proposals.length > 1 && (
                <div style={{ marginTop: 16 }}>
                  <div className="fn-label" style={{ marginBottom: 6 }}>Recent Proposals</div>
                  <div className="fn-list">
                    {proposals.slice(0, 4).map((p) => (
                      <div key={p.id} className="fn-list-item">
                        <button type="button" className="fn-btn fn-btn-small" onClick={() => void loadProposalVersions(p)}>
                          {p.title}
                        </button>
                        <StatusBadge label={`v${p.latestVersion}`} tone="blue" />
                      </div>
                    ))}
                  </div>
                </div>
              )}
            </div>
          ) : (
            <div className="fn-empty">Send an SOP or prompt on the left to generate a reviewable blueprint.</div>
          )}
        </div>
      </div>
    </div>
  );
}
