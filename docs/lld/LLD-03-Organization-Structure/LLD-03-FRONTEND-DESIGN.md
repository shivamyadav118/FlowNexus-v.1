# LLD-03 — Frontend Design (`apps/web`)

- **Status:** `PROPOSED FOR PRODUCT OWNER REVIEW`
- **Design System Baseline:** Reuse existing `DashboardLayout`, `styles.css` (including `@media (max-width: 900px)` responsive rules), `client.ts` `ApiError` handling, and `OrgAdminDashboard` / `DeptManagerDashboard` patterns.

---

## 1. Industry-Independent Navigation & IA

In `OrgAdminDashboard`, add an **`Organization Structure`** section (or dedicated sub-tabs inside `Departments` / `Organization Structure`) with **zero** hardcoded industry labels (no "Manufacturing" or "IT" templates):
1. **Business Units (Optional):** Catalog table (search, `Active Only` / `All Statuses` filter, pagination), Create form (`code`, `name`, `description`), inline Edit, Archive (`window.prompt` / confirmation with optional reason).
2. **Branches (Optional):** Catalog table + Create/Edit/Archive.
3. **Locations (Optional):** Catalog table + Create/Edit/Archive with optional `Branch` selector (`ACTIVE` branches only, plus `None — Organization-wide`), city/country/timezone metadata.
4. **Departments & Teams:**
   - Department Create/Edit adds optional `Business Unit` dropdown (`None — Direct under Organization` + `ACTIVE` Business Units) and multi-select `Operating Locations` (`ACTIVE` Locations).
   - Team Create/Edit adds optional `Location` dropdown (`None` + `ACTIVE` Locations).
   - Archived units display `ARCHIVED` chip (`Read-only`) and are excluded from all active assignment dropdowns.

---

## 2. Employee Primary Membership & Transfer UX

- **Employees Table (`OrgAdminDashboard` & scoped `DeptManagerDashboard`):**
  - Display primary `Department`, `Team`, `Location` (if set), and `Designation`.
- **Transfer Employee Panel (`OrgAdminDashboard`):**
  - Triggered by `Transfer` button on `ACTIVE` employee rows.
  - Shows current `(Business Unit / Department / Team / Location)`.
  - Destination selectors (`ACTIVE` units only): `Department *`, `Team *` (dynamically filtered by selected department), `Location (optional)` (filtered to department's active locations if configured, else active tenant locations), `Reason (optional)`.
  - **Explicit Security Warning Banner (OS-DEC-06):** *"Transferring an employee automatically revokes their existing department/team/branch/location/BU role scopes. New scoped roles must be explicitly re-assigned in Roles & Permissions."*
  - Duplicate-submit guard (`transferringBusy`), inline backend error display (`409`, `403`, `404`), and automatic reload of `Employees` + `Membership History`.
- **Membership History Panel:**
  - Displays chronological `[validFrom, validTo)` intervals (`Department`, `Team`, `Location`, `Changed By`, `Reason`), matching `EmployeeDesignationPanel` UX.

---

## 3. Quality & Accessibility Requirements

- All interactive controls have explicit `aria-label` / `<label>` elements.
- Zero `scrollWidth > innerWidth` overflow at `390x844` mobile and `1440x900` desktop.
- Loading, empty, success, and error states on every panel; zero `0` badge pills.
