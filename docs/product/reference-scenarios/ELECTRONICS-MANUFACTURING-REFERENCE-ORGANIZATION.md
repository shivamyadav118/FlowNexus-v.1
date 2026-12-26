# FlowNexus — Electronics Manufacturing Reference Organization (Apex Electricals)

- **Document:** `docs/product/reference-scenarios/ELECTRONICS-MANUFACTURING-REFERENCE-ORGANIZATION.md`
- **Status:** `REFERENCE OPERATING MODEL — DOCUMENTATION ONLY`
- **Date:** 2026-12-26
- **Important:** **Apex Electricals** is an illustrative reference tenant used to validate FlowNexus's industry-independent configurability. None of its units, departments, products, designations, or workflows may be hardcoded into FlowNexus.

---

## 1. Company Operating Model
- **Organization Name:** Apex Electricals Pvt. Ltd. (example `orgCode`: `ORG-APEXELEC`)
- **Industry:** Electronics & Electrical Appliances Manufacturing
- **Products:** Ceiling Fans, LED Lights, Electric Motors, Irons, Other Electrical Appliances
- **Multi-Tenant Alignment:** Configured entirely via tenant-scoped catalogs, preserving `OS-DEC-01` through `OS-DEC-09` and `PO-DEC-01` through `PO-DEC-05`.

## 2. Optional Structural Hierarchy (Aligned with `OS-DEC-01`–`OS-DEC-04`)
| Level | Apex Electricals Configuration | FlowNexus Implementation Status |
|---|---|---|
| **Organization** | Apex Electricals Pvt. Ltd. | **Implemented** (`organizations`, `organization_settings`) |
| **Business Units** *(Optional, `OS-DEC-01`)* | `BU-DOMESTIC` (Fans & Irons), `BU-LIGHTING` (LED), `BU-MOTORS` (Motors) | **Proposed (LLD-03)** — currently `V14` scope placeholder only |
| **Branches & Locations** *(Optional, `OS-DEC-01`, `OS-DEC-04`)* | `Plant-North (Noida)`, `Plant-West (Pune)`, `Central-Warehouse (Bhiwandi)`, `HQ-Sales (Delhi)` | **Proposed (LLD-03)** — currently `V14` scope placeholder only |
| **Departments** *(Direct under Org or under BU, `OS-DEC-02`)* | Production, Quality Control, Stores and Warehouse, Purchase, Sales and Order Management, Dispatch and Logistics, Finance, Maintenance, HR and Administration | **Implemented** (`departments`, flat under Org today; BU parent & multi-location mapping proposed in LLD-03) |
| **Teams** *(Under Department)* | Under `Production`: `Ceiling Fan Production`, `LED Production`, `Motor Production`, `Iron Production` | **Implemented** (`teams`) |

## 3. Department-to-Location & Operational Ownership (Target LLD-03)
- **Production** operates across `Plant-North (Noida)` and `Plant-West (Pune)` (many-to-many per `OS-DEC-03`).
- **Stores and Warehouse** operates at `Plant-North`, `Plant-West`, and `Central-Warehouse (Bhiwandi)`.
- **Quality Control** and **Maintenance** operate at both manufacturing plants.
- **Purchase**, **Finance**, **Sales and Order Management**, and **HR and Administration** operate from `HQ-Sales (Delhi)` with cross-plant workflow routing.
- **Dispatch and Logistics** operates at `Central-Warehouse (Bhiwandi)` and both plants.

## 4. Standard Designation Catalog (Job Titles Only — Zero Implicit Permissions)
Per `PO-DEC-01`–`PO-DEC-05`, designations are tenant-scoped job titles (`designations`, `V17`/`V18`) and **never** grant RBAC permissions:
- Production Manager, Production Supervisor, Production Operator
- Quality Manager, Quality Inspector
- Warehouse Manager, Warehouse Executive
- Purchase Manager, Purchase Executive
- Finance Manager, Finance Approver
- Dispatch Manager, Dispatch Coordinator
- Maintenance Engineer, HR Executive

Multiple employees (e.g., 4 Production Supervisors across Ceiling Fan, LED, Motor, and Iron teams) can share the `Production Supervisor` designation. When an employee leaves and is replaced, the replacement receives a new User ID and may be assigned the same `ACTIVE` designation while the former employee's `employee_designation_history` remains intact.
