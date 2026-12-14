# US-015 Dev-2 UI handoff — WBS 2.4.1.2.2

Baseline: main `1016442c5f04fa01bac8baa03c04a29fb9fcedb2`, includes #56.
DAO contract reviewed: #69 `6468bc6cef7ee1d5630636bf67fc34bb5a7aabff`.

## Ownership and deliverable

Workbook sheet `01 TASK THUC THI`, row 138 assigns Dev-2 the filter/count UI;
row 139 assigns business aggregation and UI integration to Dev-3. This PR
contains only an injectable JavaFX controller, its UI boundary and UI tests.
No DAO, Service implementation, migration, WBS change or production route.
No age, historical cutoff, export or write action. This is not US-015 DONE.

`new ResidentStatisticsController(ResidentStatisticsGateway)` creates the view;
host calls `view()` and must `close()` on navigation/logout/session replacement.
Construction makes no data request. Worker requests are asynchronous, with
disabled filters while loading, double-submit prevention and cancelled results
discarded after close. Filter changes clear prior count/list. Reset clears all
four filters and requests the default report. Empty success displays zero;
incomplete/denied/validation/system failure clears rows and displays no count.
Raw exception messages are never shown.

## Contract to Dev-3 (Bùi Bằng Nam) and Dev-1 (Nguyễn Quang Minh)

`ResidentStatisticsGateway.summarize(Filter)` is a UI-owned injection port,
not an implemented Service. Its types deliberately do not depend on unmerged
#69 classes. Implement this boundary in the owner integration PR:

1. Authorize ADMIN/ACCOUNTANT before any repository/data access. Reject missing
   session and RESIDENT. UI construction/access is not an authorization gate.
2. Map household/floor/status/gender to #69 `ResidentStatisticsRepository.Filter`.
   Enum names match exactly. Null status means THUONG_TRU/TAM_TRU; other
   statuses require explicit selection. Validate references in the Service/DAO;
   UI checks syntax/bounds only and never invents household/floor options.
3. Call `ResidentStatisticsDAO.summarize(Filter)` once. Map that one immutable
   snapshot's rows into UI `Row` and `Snapshot`. Do not call count/list separately.
   Count is derived from the displayed immutable list; duplicates are rejected.
4. Map `IncompleteResidenceDataException` to `INCOMPLETE_DATA` with null payload,
   validation to `VALIDATION_ERROR`, denied to `DENIED`, SQL/system failure to
   `SYSTEM_ERROR`. Only `SUCCESS` accepts a nonnull complete snapshot.
5. Inject a real `VerifiedResidenceSource.currentStatuses(Connection, Set<Long>)`.
   Default #69 DAO fails closed for nonempty populations; it is not production
   wiring. UI has no mock fallback and is intentionally not registered in the
   production menu before the owner supplies this implementation.

Unlike #69's historical dependency note, current main already includes US-003
#49 (`5d0e618`) and US-004 #48 (`2fac2aa`). Available implementation includes
`ResidenceTimeline.verification/load/replay/current` and verified household
projection. Those methods are package-private: adapter work belongs with the
DAO/Service owner, not reflection from UI. The adapter must use the supplied
repeatable-read connection, verify the entire population and current membership,
replay corrections, reject unverified history, and reject SYNTHETIC_TEST_ONLY
as production evidence. No independent connections, commits, locks or inferred
THUONG_TRU from resident existence. No fake production statistics are supplied.

## Acceptance coverage and remaining dependency

AC01: UI sends exactly the four confirmed filters and renders one snapshot.
AC02: empty and insufficient-data presentation are distinct. AC03: local
validation and read-only controls; backend reference checks remain required.
AC04: no write/export controls; Service deny-before-access remains Dev-3 work.

Remaining: #69 owner review/merge; real verified adapter and Service RBAC/error
mapping; production host/navigation/session lifetime wiring; integrated UI/MySQL
verification, QA and PO acceptance. Fixture gateway tests establish UI behavior
only, not production verification, authorization or end-to-end AC acceptance.

## Verification

JDK 17.0.21, Maven 3.9.9; isolated MySQL 8.4.11 on loopback port 3372.
UI suite `ResidentStatisticsUiTest`: 6 PASS, zero failures/errors/skips.
Tests cover default/combined/reset filters, same-list count, invalid input with
no gateway call, empty versus all failure outcomes, safe exception display,
loading/double submit, close while loading, immutable/duplicate-safe snapshots.

Final MySQL regression results are recorded separately
in `docs/verification/us015-dev2-evidence.md`. Related existing MySQL suites
exercise resident and verified residence implementation; they do not establish
that the pending US-015 adapter has been implemented.
