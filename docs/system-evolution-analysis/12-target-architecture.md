# 12 — Target Architecture

## 1. Architectural Assessment
The existing **Spring Boot 3.3.5 Modular Monolith** with **Transactional Outbox** and **SPI-based decoupling** (`DashboardWidgetDataProvider`, `sharedkernel.ai.*Port`) is the optimal architecture. Microservices are unnecessary and would add distributed complexity without benefit.

## 2. Target Architecture Diagram
```mermaid
flowchart TB
    UI["React 18 Personalized Workspace (Dynamic Nav + Widgets + Operation Shortcuts)"]
    API["Spring Boot 3.3.5 Modular Monolith"]
    CORE["Core: platform, identity, organization (+Sub-Depts/Reporting), audit, notifications"]
    CAP["BusinessOperationRegistry (Capability Metadata + Permission Guards)"]
    WF["Workflow & SLA: workflowdefinition, workflowruntime (+Delegation), sla"]
    DASH["dashboardengine (SPI + Personalized Layouts)"]
    MFG["manufacturing (+Work Centers, Costing, Suppliers/POs)"]
    AI["documentintelligence + aiconfigurator (Bound to Capability Registry)"]
    REP["reportingexport (CSV/XLSX/PDF + Async Worker)"]
    DB[("PostgreSQL 16.14 + Flyway V1-V27+")]

    UI --> API
    API --> CORE
    API --> CAP
    API --> WF
    API --> DASH
    API --> MFG
    API --> AI
    API --> REP
    AI --> CAP
    CORE --> DB
    WF --> DB
    MFG --> DB
    REP --> DB
```
