# Flow Nexus — UI & Dashboard Design Baseline

**Source:** 4 role-based dashboard mockups provided by the user prior to Phase 2.  
**Rule:** The frontend (`apps/web`) must match this visual design system, navigation structure, and role-specific dashboard layouts, while strictly enforcing server-side tenant/role authorization and deferring unapproved AI/billing calculations per HLD/LLD v0.1.

---

## 1. Shared Visual Design System

- **Shell Layout:**
  - **Left Sidebar:** Fixed dark navy (`#0F172A`–`#131B2E`) with FlowNexus brand mark at top, role-specific navigation items with active blue pill highlight and red count badges, and a bottom accent card + version tag (`v2.1.0`).
  - **Top Header Bar:** Global command search (`Search anything... (⌘ + K)`), notification bell with unread count badge, user avatar/name/role dropdown, and time-range filter (`Last 30 Days`) on admin/manager views.
  - **Main Canvas:** Soft cool light background (`#F4F7FC`) with crisp white rounded cards (`border-radius: 12px–16px`), subtle borders/shadows, 4-column KPI sparkline row, 3-column analytics/status row, and 2–3-column tables/activity/action row.
- **Color Palette:** Primary Royal Blue (`#2563EB`), Indigo/Violet accent (`#7C3AED`), Emerald (`#10B981` for active/completed/healthy), Amber (`#F59E0B` for pending/delayed), Coral Red (`#EF4444` for badges/overdue/decline).

---

## 2. Role-Specific Dashboards & API/HLD Alignment

### 2.1 Super Admin Dashboard
- **Sidebar Nav:** `Overview`, `Organization Management`, `AI Management` *(deferred)*, `AI Pricing` *(deferred)*, `AI Analytics` *(deferred)*, `Subscription & Revenue`, `System Health`, `Audit Logs`, `Settings`, `Support`.
- **Main Widgets:**
  1. **KPIs:** Total Organizations, Total Users, Total Workflows, AI Cost (This Month) *(deferred)*.
  2. **Charts & Health:** Platform Analytics (Active Users vs Workflows Executed), AI Usage & Cost *(deferred)*, System Health (API Services, Database, AI Providers, Workflow Engine, Uptime).
  3. **Tables & Feeds:** Top Organizations (Users, Workflows, AI Cost *(deferred)*, Status), Recent Activity.
- **HLD/LLD Guardrails:**
  - Must use `SCOPE_PLATFORM` APIs only. Normal mode displays aggregate counts/metadata/health, **never** customer workflow content.
  - AI Management/Pricing/Analytics/Cost widgets remain placeholder/coming-soon seams until the future AI/metering phase.

### 2.2 Organization Admin Dashboard
- **Sidebar Nav:** `Organization Dashboard`, `Departments` (expandable), `Employees`, `Workflows`, `Approvals` (badge), `Analytics`, `Settings` (expandable), `Subscription & Billing`, `Support`.
- **Header:** Organization identity (`Name`, verified badge, `Active`/`Suspended` status pill, total Employees / Departments / Workflows).
- **Main Widgets:**
  1. **KPIs:** Total Employees, Departments, Workflows Executed, Pending Approvals.
  2. **Charts & Health:** Organization Analytics (`Overview`, `Workflows`, `Users`, `Departments` tabs + dual-line trend), Department Overview (donut), System Health.
  3. **Bottom Row:** Top Departments by Activity (`Department`, `Employees`, `Workflows`, `Success Rate`, `Trend`), Recent Activities, Plan CTA card.
- **Phase Mapping:** `Departments`, `Employees`, and `Settings` wire to Phase 2 APIs; `Workflows` to Phase 3; `Approvals` to Phases 4–5; `Subscription & Billing` to Phase 8.

### 2.3 Department Manager Dashboard
- **Sidebar Nav:** `Dashboard`, `Department Tasks`, `Workflows`, `Team Members`, `Approvals` (badge), `Reports`, `Settings`, `Support`.
- **Header:** Department identity (`Name`, Organization name, Member count, Manager name).
- **Main Widgets:**
  1. **KPIs:** Total Tasks, Completed Tasks, Pending Tasks, Avg. Completion Time.
  2. **Charts & Team:** Department Performance (`Tasks Overview`, `Workflow Efficiency`, `Team Performance` tabs; Created/Completed/Overdue lines), Workflow Status (`On Track`, `Delayed`, `At Risk` donut), Team Overview (Department Members, Active Now, member avatars).
  3. **Bottom Row:** Top Workflows (`Workflow Name`, `Executions`, `Success Rate`, `Trend`), Recent Activities, dark-blue Department Health card.
- **HLD/LLD Guardrails:** Strictly scoped to the manager's single department on the server.

### 2.4 Employee / User Dashboard
- **Sidebar Nav:** `My Overview`, `My Tasks` (badge), `My Workflows`, `My Approvals` (badge), `Create Request`, `My Requests`, `Calendar`, `Team Collaboration`, `Notifications` (badge), `My Profile`.
- **Header:** Personal greeting + right-side Organization & Department badge.
- **Main Widgets:**
  1. **KPIs:** My Tasks, My Workflows, Pending Approvals, This Month's Requests.
  2. **Middle Row:** My Overview (Productivity Score radial + Tasks Completed, Workflows Processed, On-Time Performance), Active Workflows timeline, Quick Actions 2x2 grid (`Create Request`, `View Workflows`, `My Approvals`, `View Calendar`).
  3. **Bottom Row:** Create a Request quick-picker, My Calendar + agenda, Team Collaboration feed.
- **HLD/LLD Guardrails:**
  - Organization/Department pill in header is server-derived from authenticated membership (no arbitrary client-side tenant/department switching).
  - Active Workflows shows requester's own requests with final/current status per HLD notification/visibility rules.
