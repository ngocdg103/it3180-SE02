# Sprint 2 pagination — Dev-2 handoff

Baseline: `origin/main` `86d8451` (PR #34). Sprint 1 delivery and PR #28 merge are present in main; no release/tag changed. Separate worktree/branch: `feature/sprint2-search-pagination`.

## Screens and behavior

- US-014 Resident search: numbered pages, Previous/Next, first/last, current/total pages, total result count and 10/20/50 rows. Editing criterion/keyword clears the old snapshot; submitting starts on page 1. Moving pages retains the submitted search and performs no extra query.
- US-001 Household/apartment list: same controls. Filter changes reset to page 1. Reload retains the requested page and clamps to the final valid page after rows disappear. Refresh to see external additions/deletions; this does not introduce live database subscriptions.
- Both tables sort the full loaded snapshot before slicing it; stable ordering uses apartment/household identity and resident primary key as applicable. Page changes clear the old selection so detail actions cannot use an invisible row. Service/RBAC boundaries are retained.
- Five nearby numbered buttons are shown for long results; first/last remain accessible. Empty results use page 1/1 with zero results and disabled navigation.

Client pagination deliberately reuses existing complete-result Service APIs for the current single-building deployment (SRS scale: roughly 600 apartments). No DAO/schema change, extra per-row queries, or LIMIT on search before filtering is introduced. Memory and initial fetch cost still scale with all matching rows; a substantially larger deployment needs a separate COUNT/LIMIT/OFFSET service contract with server-side sorting. This PR does not claim server-side pagination.

## Review of other tables

| Screen | Decision |
|---|---|
| Household member detail, apartment billing history | Retain scrolling; detail scoped to one household/apartment, not building-wide search. |
| Fee categories and fee rate history | Retain scrolling; small configuration/history tables. |
| Billing preview/detail, receipts, debt report | Deferred from this PR: financial totals, previews and action semantics need dedicated coverage before paging. Debt remains a candidate for a separate pagination follow-up. |
| Notice apartment selection | Retain full selection list; multi-selection/export across pages requires an explicit design. |

## Tests and evidence

JDK 17.0.17 / Maven 3.9.9. Targeted command:

```text
mvn -o -Dtest=TablePagerTest,PaginationScreenTest,ResidentSearchUiTest,HouseholdUiTest,ResidentSearchServiceTest,HouseholdAuthorizationIntegrationTest test
```

Initial combined run: 55 PASS, zero failures/errors/skips. After adding the long-page-window case, `mvn -o -Dtest=TablePagerTest test`: 3 PASS. Final set comprises 56 distinct targeted tests (TablePager 3, screen 2, resident UI 3, household UI 15, resident search service 4, authorization 29). No production changes after the combined successful run; the final rerun covers the additional test only.

Covered: 0/1/10/11/25 rows; 1→3; first/last boundaries; 101-page bounded window; Previous/Next; 10/20/50 sizes and reset; full-snapshot sorting/ties; search retention and reset; filter reset; refresh after deletion/addition; stale selection clearing; existing error/loading/navigation and RBAC tests. DAO/MySQL tests were not rerun because data access is unchanged; screen fixtures use synthetic data, not a live MySQL database. No full regression was run.

Actual controllers were rendered with the same 25-row service fixtures before/after. Baseline screenshots were taken by running `PaginationScreenTest` against unchanged main with `-Dpagination.baseline=true`; this skips pagination assertions for baseline capture only. Screenshots are scene captures in a simple ScrollPane host, not the complete production login/shell. Stage sizes: 1366×768 and 900×600. Table height assertions passed; the household 900px and resident 1366px after images and baseline household 900px image were visually inspected. Native Windows DPI scaling and the full application theme were not separately exercised. Existing CSS is reused without theme edits.

| Screen | Before | After |
|---|---|---|
| Household, 1366 | [image](evidence/pagination/before/households-1366.png) | [image](evidence/pagination/after/households-1366.png) |
| Household, 900 | [image](evidence/pagination/before/households-900.png) | [image](evidence/pagination/after/households-900.png) |
| Resident search, 1366 | [image](evidence/pagination/before/resident-search-1366.png) | [image](evidence/pagination/after/resident-search-1366.png) |
| Resident search, 900 | [image](evidence/pagination/before/resident-search-900.png) | [image](evidence/pagination/after/resident-search-900.png) |

QA review and PO merge remain pending. US-003/004 contract drafts are in independent branches; their implementation waits for PO-approved SRS/AC and cross-developer contract agreement.
