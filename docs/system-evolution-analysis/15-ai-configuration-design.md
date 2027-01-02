# 15 — AI-Powered Organization Configuration Design

## 1. Implemented Lifecycle (`V23`, `documentintelligence` + `aiconfigurator`)
```mermaid
flowchart LR
    UP["1. Document Upload"] --> EXT["2. Extraction & Chunking"]
    EXT --> PROP["3. Immutable Proposal vN"]
    PROP --> VAL["4. Schema & Capability Validation"]
    VAL --> REV["5. Admin Review & Correction"]
    REV --> APP["6. Explicit Approval"]
    APP --> PUB["7. Port Publication (Org / Workflow / Dashboard)"]
```

## 2. Guardrails & Evolution
- **Zero Auto-Activation:** AI proposals never mutate live tenant tables directly; `ProposalPublishedEvent` / publication runs only after explicit Admin approval (`CONF-01`, `AI-WF-DEC-01`).
- **Capability Binding:** Bind AI workflow step generation strictly to registered `BusinessOperationRegistry` IDs; unsupported operations are flagged explicitly in the proposal review UI instead of generating arbitrary code.
- **LLM Provider Abstraction:** Plug external LLM providers behind `AiModelProvider` while keeping deterministic schema validation and usage/cost logging in PostgreSQL (`ai_usage_logs`).
