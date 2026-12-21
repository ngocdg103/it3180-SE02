# US-017 shared API v1 — Dev-1 handoff for owner ACK

Source: merged PR106 main `d65a06f35fb73185460ff839b37d99e52b8d611f`, tree
`8888a38567892225e49968171aa611677565eb5d`; approved candidate
`1ba866db80f44213a548ae727ff5bad05af6f17d` is an ancestor and has the same tree.
Verified by fetch, merge-base (exit 0) and rev-parse, 2026-12-21.
Normative [SRS/AC/12 scenarios](us017-requirements-draft.md),
[RTM](sprint2-requirements-traceability.md), [Decision Log](sprint2-decision-log.md),
[WBS](sprint2-wbs-ownership.md),
[Lead ACK](https://github.com/ngocdg103/it3180-SE02/pull/106#issuecomment-7909260759),
[merged handoff](https://github.com/ngocdg103/it3180-SE02/pull/106#issuecomment-7909283496).
Historical pending rows are superseded only for this bounded synthetic increment.

Branch `feature/us017-shared-api`, worktree `C:/SE-web/us017-service` starts at exact baseline.
PR publication records immutable commit/tree and test evidence in the owner ACK comment;
this document does not embed a self-referential commit hash.

## API and DTO definitions

All names below are in `com.bluemoon`; no JavaFX/JDBC dependency is required to compile the contract.
Records defensively copy collections, preserve identities, reject duplicate input and redact `toString`.
Invalid direct DTO construction throws `IllegalArgumentException` with fixed `VALIDATION_ERROR`,
`INCOMPLETE_DATA` or `RESOURCE_LIMIT` key only. UI validates before construction and maps those keys;
Service must also reject null/invalid requests through typed results after entry authorization.
Raw enum parsing failures must never be shown/logged with caller text.

| Package/type | Exact public shape |
|---|---|
|models.AgencyReportRow|record `(long residentCode, String fullName, String householdCode, String apartmentCode, ResidenceStatus status)` in that order; no other resident attributes|
|models.AgencyReportScope|record `(List<String> householdCodes, List<ResidenceStatus> statuses)`; both explicit/nonempty, no duplicates, no defaults; codes nonblank, <=20, no surrounding whitespace; all five existing ResidenceStatus values allowed|
|models.AgencyReportPreview|record `(List<AgencyReportRow> rows, int count, Instant asOf, UUID previewToken)`; immutable <=1000 unique rows; count derived/checked; apartment then numeric resident code ascending; `canConfirm()` false for verified empty|
|models.AgencyReportRequest|record `(UUID previewToken, List<Long> selectedResidentCodes, UUID requestId)`; explicit nonempty unique positive long IDs, <=1000; IDs must belong to current preview (Service check)|
|models.AgencyReportDocument|revocable memory-only interface: `count()`, `asOf()`, `utf8Bytes()`, `isClosed()`, `present(Consumer<String>)`, `close()`; mutable resource handle is intentionally not a record|
|services.AgencyReportService|`AgencyReportResult<AgencyReportPreview> preview(AgencyReportScope)`; `AgencyReportResult<AgencyReportDocument> exportResidentsWithScope(AgencyReportRequest)`; `AgencyReportResult<Boolean> close()` (true on completed revocation, CLEANUP_ERROR on failure); one Service per view|
|services.AgencyReportResult<T>|record `(Status status, T payload, Field field)`; SUCCESS iff nonnull payload, field NONE; all failure payloads null; fixed `messageKey()`; existing AccessDeniedException stays separate|
|services.AgencyReportWork|shared cooperative cancel flag and monotonic 30s deadline; `cancel()`, `cancelled()`, `remainingNanos()`, `expired()`|
|dao.AgencyReportRepository|functional `AgencyReportResult<AgencyReportSourceSnapshot> snapshot(AgencyReportScope, AgencyReportWork)`; signature only, no DAO implementation|
|dao.AgencyReportSourceSnapshot|internal immutable record `(List<AgencyReportRow> rows, Instant asOf, String fingerprint)` with `count()`; never expose fingerprint to UI/audit/errors|

Status vocabulary exactly: SUCCESS, VALIDATION_ERROR, NOT_FOUND, INCOMPLETE_DATA,
STALE_PREVIEW, RESOURCE_LIMIT, TIMEOUT, BUSY, AUDIT_ERROR, IO_ERROR, CLEANUP_ERROR,
UNKNOWN, SYSTEM_ERROR. Field keys: NONE, SCOPE, PREVIEW_TOKEN, SELECTION, REQUEST_ID,
SOURCE, DOCUMENT, AUDIT, SESSION. No free-text error/SQL/path/cause. UNKNOWN is an
application result for ambiguous commit, not a stored AuditOutcome.

Fixed constants resolve the receiver/mandate/purpose: simulated local ward police,
simulated residence management department, `BM-US017-DEMO-001`, residence information
verification/reporting. No caller actor, role, receiver, request-reference override,
purpose, output path or external endpoint exists. Request UUID is correlation, not
the mandate reference. Header visibly says SYNTHETIC DEMO. No real/anonymized-production source.

## DAO expectations — Dev-2 ACK requested before implementation

The two DAO files contain shared **signature/immutable DTO definitions only**, supplied once
so the contract compiles. Dev-2 retains ownership of these files and all DAO implementation
after ACK. This is a mechanical first-contract proposal, not a second DAO or owner reassignment.
Please ACK these exact signatures or identify a mechanical refinement before implementation;
Dev-1 will coordinate any affected interface change. Do not independently recreate the DTOs.

Every snapshot opens/closes a fresh read-only repeatable-read transaction, including confirmation
rechecks. Require explicit isolated TEST catalog/config AND verified synthetic fixture manifest;
a flag/schema suffix alone is insufficient. Reuse CurrentVerifiedResidenceSource/ResidenceTimeline
semantics through a bounded scoped path; no unbounded US015 summarize/raw rows. Check relations
and evidence across the requested scope before reporting empty or applying row sentinel. Unknown
household/relation -> NOT_FOUND; unverified/inconsistent source -> INCOMPLETE_DATA, never guessed zero.
Fingerprint includes scope membership, five values and relevant evidence/replay inputs, including
changes affecting verification even if final selected values are identical. asOf is snapshot time;
fingerprints must not change merely because asOf changes. No hash value is an authorization token.

DAO returns only safe typed failures; no exception text. Bind SQL parameters; <=1000 binds/chunk,
<=256 fetch batch, 1001 sentinel for matching projection. Account scratch before allocation/growth
including replay structures, max16MiB; excess RESOURCE_LIMIT, never partial verification. Bound
connection acquisition/network/read by remaining deadline and statement timeout <=5s. Poll work,
cancel statements/close owned resources on timeout. No session, audit, HTML, source writes or migration.
Service defensively checks rows against scope and compares fresh snapshot/fingerprint/rows before generation.

## Service and document protocol

Dedicated `AGENCY_REPORT_GENERATE` permission/action, ADMIN only, no role wildcard/profile-read substitute.
Capture trusted SessionContext account + sessionIdFor; recheck currentAccountForSession with identity/role
at entry before source/audit I/O, after I/O and immediately before publication. Same-user relogin invalidates.
Session-bound audit uses original live actor/time; no caller actor or worker session restoration.

Preview token is opaque and server-owned, bound internally to session generation/scope/snapshot;
selection is bound at confirmation, never auto-selected. Wrong/outside token/IDs cannot widen scope.
Source changes -> STALE_PREVIEW and explicit new preview. One active confirmation per preview;
no retries silently regenerate an ambiguous/already-used UUID. Per-live-session metadata bookkeeping
max1000 UUIDs; capacity BUSY before STARTED, no eviction of unresolved operations. Metadata reconciliation
reads durable audit only after restart; never restores resident payload or regenerates from UUID.

Validate/authorize -> independently committed metadata-only STARTED -> nonvisible memory stage ->
source/session/deadline recheck -> independently committed SUCCESS -> publication. FAILED best effort
does not replace original error. Audit failure revokes stage and yields no output; ambiguous audit commit
-> UNKNOWN, metadata reconciliation only. No filesystem/DB atomicity claim; SUCCESS means generated,
not viewed/delivered. Reuse AuditLogDAO.append and session-bound SessionAuditTrail.entry; neither
AuditTrail.NONE nor US011 publication-before-terminal-audit is suitable.

Audit action `AGENCY_REPORT_GENERATE`, fixed object_id/reference `BM-US017-DEMO-001`, trusted actor/time
in existing columns; only `request_id`, `pham_vi=SYNTHETIC_EXPLICIT_SELECTION`, `so_dong`, fixed enum `loi`
in metadata. No resident IDs/names, selected households, token/fingerprint, HTML, path or exception text.
No resident-copy table, purge/TTL or global redaction changes.

Exact caps: 1000 preview rows; 4,194,304 bytes of complete escaped UTF-8 HTML including fixed template/header;
exact limit accepted, +1 rejects entire output with RESOURCE_LIMIT. Encode/escape into capped buffer before
growth; no truncation/first1000/filter relaxation. One running operation per view and process, no accumulating
queue (BUSY); no overlapping worker until old resources released. 30s overall per operation including source,
audit/encoding; timeout cancels/fences immediately and never yields late success. Bounded DOM: <=1000 rows,
five cells plus fixed nodes. Native viewer stress evidence remains required; no fixed RSS claim.

In-memory delivery only: escaped &,<,>,double/single quote for all dynamic values, static five-column template,
no scripts/links/forms/dynamic URLs/resources, no file/save/print/clipboard/browser/cache/localStorage API.
Filter change/error/close/logout/principal/role/login-generation change cancels/fences old work and drops
preview/document, unsubscribes listeners, clears/disposes viewer. A closeable handle must enforce its own
session/view revocation before present. UI never retains a String after present. Memory reclamation is not
secure erasure. No disk crash recovery is required because no report disk files are created; introducing
files later requires explicit Lead lifecycle review and T07/T12 deletion/owned-only recovery evidence.
CLEANUP_ERROR must revoke access, block the view and surface safe remediation, never claim cleanup PASS.

## Ownership and mock UI handoff

| Changed/reserved files | Owner and boundary |
|---|---|
|models/AgencyReport{Row,Scope,Preview,Request,Document,Limits}.java; services/AgencyReport{Service,Result,Work}.java; contract tests and this handoff|Dev-1 shared API; sole editor for coordinated mechanical changes|
|dao/AgencyReportRepository.java, AgencyReportSourceSnapshot.java (signature/DTO only)|First contract for Dev-2 ACK; Dev-2 subsequent owner; AgencyReportDAO/adapter/helpers/source tests entirely Dev-2|
|services/AgencyReport{ServiceImpl,Audit,HtmlRenderer,SessionGuard}.java; Permission/RoleBasedAuthorizationService/AuditAction small additions; foundation tests|Dev-1 service2.4.3.2.3, serial edits; independently actionable after publication|
|controllers/AgencyReportController/Module, optional FXML/viewer and UI tests|WBS Dev-1 UI2.4.3.2.2; Dev-3 is notified as a mock API consumer per operator request, no WBS reassignment|

Dev-3: mock AgencyReportService directly; do not create a parallel gateway/DTO. Start empty household/status
selection, explicit five-column preview and explicit selected row IDs. Calls off FX; show loading/empty/error,
disable confirmation on zero. On filter change call close/revoke old view service and create a fresh view instance;
UI maintains view generation. Serialize clearing and final session/view recheck on FX before `present`.
Viewer must disable JS, popup and navigation **before** fetch; if JavaFX WebView cannot enforce this, use a
controlled non-network HTML component before integration. Dispose viewer/listeners on all invalidation paths.
No ProductionModules/navigation activation. Mock success does not satisfy source/auth/audit integration.

WBS unchanged: DAO2.4.3.2.1 predecessors2.4.3.1.1/2.1.1.2.1/2.1.2.2.1;
UI2.4.3.2.2 predecessor2.4.3.1.1; Service2.4.3.2.3 predecessors DAO/UI/2.1.1.2.3/2.1.2.2.3;
QA2.4.3.3.1 predecessors Service/2.1.1.3.2/2.1.2.3.2; fixes2.4.3.3.2 after QA;
PO2.4.3.4.1 after fixes. No PR98/100 integration, US013 combined increment or US021 subsystem dependency.

## AC/scenario coverage and remaining evidence

| AC / scenarios | Contract evidence / later implementation gate |
|---|---|
|AC01 T01/T02/T03|Exact five fields/order, immutable selected preview, opaque token, fixed header, snapshot port. Renderer escaping and fresh-source orchestration tests follow publication; real DAO evidence pending.|
|AC02 T04/T05/T06/T07|Required input/duplicates/closed errors/null failure payload, count/source invariants and resource constants tested. DAO malformed-source/audit-fault/lifecycle integration pending.|
|AC03 T08/T09/T10|No caller authority, redacted DTO diagnostics, session/audit protocol defined. Dedicated guard/audit unit evidence follows publication; real session/UI/source-before-after evidence pending.|
|AC04 T11/T12|Verified empty canConfirm=false,1000/+1 and monotonic deadline tested. UTF-8 exact4MiB/+1 renderer tests follow publication. DAO scratch/JDBC cancellation, no network/cache/file, FX stress and crash/close evidence pending.|

Focused command: JDK17, `mvn -o test -Dsurefire.useManifestOnlyJar=false -Dtest=AgencyReportContractTest`.
Result 2026-12-21: BUILD SUCCESS, 10 tests, 0 failures/errors/skips (1.226s test time).
Standalone JDK17 `javac --release 17` compilation of only the shared AgencyReport files plus existing
ResidenceStatus/ResidenceEventType also passed, without Maven/JavaFX/JDBC/DAO implementation.
This is developer contract evidence only; QA/PO acceptance and isolated MySQL8 exact integrated SHA evidence remain pending.
Open coordination: Dev-2 interface ACK; Dev-3 receipt of mock boundary; verified synthetic manifest/admission and
original predecessor evidence before real integration. No new business decision requested. No US017 DONE claim.
