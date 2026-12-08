# US-019 Audit Log UI — WBS 2.3.2.2.2

Baseline `34c4815`: #35/#42/#45 merged, US-019 AC01..11 apply. Uses the unchanged
`AuditService.search(AuditQuery)` contract from #42. Requires `us019_audit_log.sql`.
`AuditLogModule.registration` is registered in ProductionModules under AUDIT_LOG_VIEW (ADMIN only).
No migration/backend/backup-restore controls are added; #43 is not a dependency for this read-only UI.

The page filters exact username and inclusive Bangkok calendar dates, resets to page 1 on filter/reload,
and preserves filters when navigating numbered pages. Backend ordering remains occurred_at DESC/id DESC;
column sorting is disabled so a single page cannot imply global sorting. Loading/empty/validation/error
states clear old rows and details. Async responses are discarded on superseding request/dispose/session
change. Read-only before/after details display the already masked backend JSON; no edit/delete/export API.

Pagination is server-side, bounded to five numbered buttons, with Đầu/Trước/Sau/Cuối. PR #36 remains open
and its TablePager materializes/sorts an entire client-side result set; it is unsuitable for the server-page
contract. This PR does not copy/merge its implementation or change US-001/014 pagination.

AC mapping: AC02 ADMIN guard at menu, page and Service; AC03 username/date filters, page/empty/validation;
AC06 read-only masked details. AC01/05 audit writes and AC04/07/10/11 backup/restore remain backend owner
Dev-3; no whole-US acceptance claimed. AC08 no delete/purge/TTL. AC09 HTML-export audit remains Dev-3's
backend integration, not implemented by this log viewer.

Validation: JDK17.0.17/Maven3.9.9/Enforcer enabled.
- AuditLogControllerTest (5), AuditServiceImplTest (6), RoleBasedAuthorizationServiceTest (109): **120 PASS**.
- AppShellTest (10), ProductionNavigationTest (4): **14 PASS** after adding production registration.
- AuditLogUiMySqlIT: **2 PASS**, actual UI -> Service -> DAO -> isolated MySQL8.4.0; newest ordering,
  server pagination, exact-user empty result, masked data, RBAC after session change and direct denial.
- Visual render `target/audit-ui.png` inspected at 1100x680: filters, table, paging and details fit.
- git diff --check PASS. No CI status is claimed; independent QA/dry merge remains required.

QA: open Nhật ký hoạt động as ADMIN, filter user/dates, navigate page 2 and retry an invalid date range;
verify ACCOUNTANT/RESIDENT cannot open it or call Service directly. Do not point ITs at a shared DB.
