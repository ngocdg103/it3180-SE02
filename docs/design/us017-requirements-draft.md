# US-017 — Final PO synthetic-demo requirements baseline

**Business baseline CONFIRMED PO for synthetic academic demo; READY FOR LEAD ENGINEERING REVIEW. NOT READY FOR CODING until Lead approval, contract ACK and baseline merge. Not DONE.**

Authority: human operator instruction “FINALIZE US-017 REQUIREMENTS BASELINE PR #106” in this session. Receiver/mandate/allowlist/scope/delivery/retention below replace earlier proposals in this same PR. They confer no actual legal authority or permission to disclose resident data. PO Đỗ Gia Ngọc records the decision; Lead approval is not fabricated.

## Sources, reconciliation and exact scope

Main reviewed92e8d17662d380c1c511fd61d79dec94983ee7a4. [SRS](../srs/SPRINT2_RequirementsBaseline.md) US-017, [RTM](sprint2-requirements-traceability.md), [Decision Log](sprint2-decision-log.md), [WBS mapping](sprint2-wbs-ownership.md) and tracked workbook task2.4.3 identify Should, controlled list/report, filters and preview/export/audit. SRS previously left format and fields PROPOSED, so the scoped choices below finalize open policy, not replace a CONFIRMED contract. Referenced standalone Product Backlog files remain unavailable in reviewed tracked tree; no invented upstream version/approval.

HTML is selected for this report: HTML already exists as a supported output in the approved SRS US-011/US-019 AC09 and `NoticeExportService`; this does **not** imply that US-011's domain fields, permissions, file retention or AC automatically authorize US-017. This PR explicitly proposes the US-017 HTML contract for Lead review. The earlier CSV proposal is withdrawn; no CSV/PDF/XLSX, printing, mail, upload, download gateway or new export platform. A controlled application-owned temporary HTML document satisfies SRS's controlled file/list requirement; an in-memory render may be used if Lead demonstrates equivalent controlled document generation without an extra file. Neither is a general user-selected persistent export.

## Final decision / traceability matrix

| ID | Confirmed PO synthetic-demo policy | Basis / engineering gate |
|---|---|---|
|D01 receiver|Simulated local ward police authority; simulated requesting unit residence management department|Operator instruction; visibly labelled simulated academic receiver, not real organization approval|
|D02 mandate|Fixed reference BM-US017-DEMO-001; purpose residence information verification and reporting|Simulated academic request, no signer/legal mandate invented; changing purpose/receiver is out of scope|
|D03 roles|ADMIN only, checked before source I/O and again before preview/report publication; ACCOUNTANT/RESIDENT/no session denied|Operator; US-018 guards/session patterns. Dedicated report authorization action must be ACKed; existing profile-read permission alone is insufficient|
|D04 fields|Exactly resident code, full name, household code, apartment code, residence status, in that order|Operator exact allowlist; no extra hidden DTO/UI/HTML fields. IDs/names refer only to synthetic fixtures|
|D05 scope|Explicit nonempty selected household set AND explicit nonempty status set; preview then explicit resident-row selection and confirmation|No default all-building, automatic selection or historical/as-of export. Selected IDs must be unique and in current preview/filter scope|
|D06 delivery|Internal UTF-8 HTML report, escaped text, fixed five columns; no scripts/external resources/links/forms; clearly labelled SYNTHETIC DEMO and simulated request|PO selection of SRS-supported format. No automatic transmission/public endpoint/user-chosen durable save. Lead ACK render/temp-file/lifecycle implementation|
|D07 validation|Unknown/duplicate/blank/malformed/out-of-scope IDs or enum, empty filters/selection, source inconsistency => reject whole request with safe typed error and no report|Existing AC02/04 refined; no silent truncation, guessed source or partial report|
|D08 audit|Redacted request UUID, action, trusted actor, simulated request reference, outcome and count only; durable intent before generation; terminal outcome before success|Operator audit-only metadata; no resident IDs/names/household selections/report payload/free text/path in logs. Reuse existing append-only audit retention; no TTL/purge policy added|
|D09 source|Read-only, consistent verified current residence snapshot, counts/rows same snapshot; preview source change requires explicit new preview|US-002/003/004 source invariants; no fictional BQT verification, no correction/history import or source mutation|
|D10 retention/resources|No resident PII copy in DB. One active report per view; ephemeral preview/document dropped on filter change, close, logout, principal/role/login generation change; no restore/retrieve after relogin|Operator; bounded proposal for engineering validation: max1000 preview rows and4MiB encoded document, exact-limit accepted, +1 rejected whole request. These are technical safety bounds requiring Lead ACK before coding; no US-021 quota/TTL inheritance|

Source restrictions: only isolated synthetic TEST fixtures with verifiable source/manifest; prohibit production, BQT legacy copies and anonymized production. Default household selection empty. Status values are the existing `THUONG_TRU,TAM_TRU,TAM_VANG,DA_CHUYEN_DI,DA_MAT`; user selects explicitly, no inferred default. Inclusion of an ended synthetic record requires explicit matching status selection, not new lifecycle behavior. Household codes preserve source identity, <=20 characters, nonblank/no surrounding whitespace; unknown IDs=>NOT_FOUND. Resident code remains the actual repository identity, not a new identifier scheme. No added age/CCCD validation.

Stable order: apartment code ascending then resident code ascending. Report header includes synthetic-demo label, fixed receiver/unit/reference/purpose, asOf and count; table has exactly five allowlisted columns. Header never adds resident attributes. Safe HTML escaping covers &,<,>,quotes; no active content or network fetch. Copy-to-clipboard/save/share/print workflows are not added.

## Lifecycle, consistency, audit and failure contract

Preview uses one read-only source snapshot, applies explicit household/status sets and returns only allowlisted rows/count/asOf plus opaque preview token bound to session generation, scope, source fingerprint and exact row selection. Token never serves as authority by itself. Confirmation rechecks current source/scope/session; if source fingerprint differs, reject STALE_PREVIEW and require re-preview, not silent generation from different/current data. Concurrent readers must not see mixed membership/status. No long-lived global PII cache or snapshot persisted in DB.

Service checks trusted session under existing guard before I/O and after I/O, immediately before publication; report UI disposes old view on logout/relogin/role/principal change. Do not restore a session on a late callback. Off-FX workers only; cancellation marks view generation obsolete, and completion cannot resurrect stale content. Admin access to synthetic fixtures does not authorize real data.

Generation audit protocol: validate/authorize -> durable redacted STARTED -> create private temporary/staged document (or equivalent nonvisible memory render) -> recheck session/source -> append terminal SUCCESS -> reveal report. Audit failure at either point gives safe error, no report/success, releases staged content; best-effort FAILED audit must not replace original failure. There is no filesystem+DB atomicity assertion: a crash after terminal audit but before UI visibility may leave an audited generated report not viewed; SUCCESS means internal document generation completed, not externally delivered or saved. Retry/reconcile with same request UUID resolves metadata only; never automatically regenerate an ambiguous request or claim user delivery. Lead ACKs bounded request bookkeeping; store no resident payload or selections in audit/ledger. Concurrent double-confirm is coalesced/disabled.

Use existing private temporary-file staging/cleanup patterns where relevant (NoticeExportService is a pattern reference, not a drop-in resident exporter). File must be application-owned/private, no user-supplied path, staged without external visibility, released on report/session close; ensure deletion on cancellation/error. Do not launch an external browser that outlives session control. If file deletion fails, clear UI/revoke application access immediately, return/record safe cleanup failure without PII, do not report cleanup PASS; block further generation in that view and surface operator remediation. Crash recovery must remove only positively identified application-owned US-017 demo temporary files, not unrelated user files. No promise of secure physical erasure or reversal of data already seen. Lead must verify startup cleanup and lifecycle feasibility before ACK. Audit retention remains existing policy with specific purge period still PENDING; this does not block preserving logs without purge.

## Final AC — CONFIRMED PO; Lead review/merge pending

| AC | Measurable acceptance |
|---|---|
|US-017-S2-AC01|Given ADMIN and isolated synthetic source, explicit household/status filters and selected preview rows, confirming BM-US017-DEMO-001 produces exactly the selected rows in stable order, exact five fields and simulated header in controlled internal HTML, consistent with one verified source snapshot; source changes invalidate preview. No external delivery or source writes.|
|US-017-S2-AC02|Invalid/empty/duplicate/out-of-scope input, missing source or unverified/inconsistent history yields VALIDATION_ERROR/NOT_FOUND/INCOMPLETE_DATA with null output; stale source=>STALE_PREVIEW; generation/audit/I/O/cleanup failure never yields false success, partial content or payload in logs. Exact resource limits/over-limit rejection tested after Lead ACK.|
|US-017-S2-AC03|ACCOUNTANT/RESIDENT/no session denied before source I/O; forged actor/filter/token cannot widen scope. Logout/relogin/role/principal changes invalidate in-flight result and report; durable redacted audit semantics above; no resident payload/PII copy in DB, no business-source changes.|
|US-017-S2-AC04|Verified zero matches gives0/empty and disables confirmation; unknown verification gives error, not0. Off-FX loading/error/empty, stale rows cleared, temporary content released on report/session closure and safe cleanup-failure behavior. QA/PO verify isolated MySQL8 exact integration SHA with source-before/after, audit and internal-document evidence.|

## Existing twelve acceptance scenarios — finalized synthetic examples

Fixture H1/A1 has R101 “Nguyễn Demo Một” THUONG_TRU and R102 “Trần Demo Hai” TAM_VANG; H2 has R103. These are fictional; residence verification markers are synthetic fixture evidence, never BQT certification.

| ID / AC | Input | Expected output / refusal |
|---|---|---|
|T01 /01|ADMIN selects H1 +THUONG_TRU|Preview exactly R101,count1, five fields; no R102/R103; BM-US017-DEMO-001 simulated header|
|T02 /01|H1 with two selected statuses, confirm only R101; text containing HTML metacharacters|Internal HTML exactly R101, fixed five columns, escaped text/no active resources; no CSV or external delivery|
|T03 /01|Change membership/name/status after preview or stale row token|STALE_PREVIEW/no document; explicit new preview required; no mixed rows/count|
|T04 /02|Wrong request reference/receiver, blank/unknown/whitespace household or invalid enum|VALIDATION_ERROR/NOT_FOUND, no report/source disclosure|
|T05 /02|Empty filter/selection, duplicate IDs or injected R103 outside preview|Reject whole request; no partial artifact or automatic all-building fallback|
|T06 /02|Missing source relation/unverified synthetic baseline/inconsistent projection|NOT_FOUND/INCOMPLETE_DATA, null output, not0, no guessed history|
|T07 /02|STARTED/terminal audit failure, staged write failure, close deletion failure|No false generation/cleanup success; no visible partial output, safe metadata error, staged release/revocation; cleanup failure surfaced as specified|
|T08 /03|ADMIN vs ACCOUNTANT/RESIDENT/no session; forged actor/token|Only ADMIN allowed; unauthorized attempts have no source I/O/payload|
|T09 /03|Logout/same-user relogin/role change during read/confirm and after report display|No stale publication; visible report cleared, temp released, no post-login recovery|
|T10 /03|Success and refused request; compare source DB and audit|Business tables unchanged; audit trusted actor/reference/outcome/count only, no names/IDs/row payload/path. No additional resident-copy table|
|T11 /04|Valid H1/status with zero matches vs verification unavailable|First0/empty/confirm disabled, second INCOMPLETE_DATA; distinguish missing household from valid empty|
|T12 /04|Slow source, rapid filter/dispose/double-confirm;1000rows/4MiB vs+1; process interruption/startup cleanup|Responsive FX; no stale rows/duplicate generation; boundaries per Lead-ACKed caps; unknown outcome never auto-success; clean owned temp recovery, preserve unrelated files|

These are acceptance requirements, not executed test PASS claims.

## Reuse and contract boundaries

| Layer / owner | Contract responsibility / allowed reuse |
|---|---|
|DAO Dev-2|Read-only household/resident projection and verified status through caller snapshot; return five-field immutable rows/count/asOf/source fingerprint. Reuse HouseholdRepository/resident source and CurrentVerifiedResidenceSource→ResidenceTimeline; raw US-015 rows include gender/floor and must NOT be exposed as report DTO. Detect incomplete data rather than counting raw history rows.|
|Service/integration Dev-1|ADMIN authorization, synthetic-source admission, validation, consistent preview/selection token and source/session recheck, generation/audit protocol, request UUID and bounded lifecycle. Define DTO/outcome/action names in first contract ACK, no reinterpretation of business rules. AuditTrail/SessionAuditTrail and AuditLogDAO append semantics are reusable, not a distributed transaction proof.|
|UI Dev-3|Explicit household/status controls, five-column preview/selection, internal HTML viewer and loading/empty/error; no persistent save/external browser/network endpoint, no hidden PII; off-FX worker, late-result fencing and close/session cleanup.|

US-013 new combined increment is **not** a prerequisite: use existing approved SessionContext/Auth/RBAC contracts, preserving current generation guards. US-021 managed export is **not** required: no artifact database, backend/gateway, quota service, new TLS/ACL deployment subsystem or its open release gates are introduced. Existing US-019 redacted audit and source US-002/003/004/018 remain genuine dependencies. Missing real BQT history is not supplied by this synthetic baseline; real-data operation stays unauthorized. US-016 completion is independent.

## Exact WBS and coding handoff

Should priority unchanged; WBS rows150–156 /2.4.3 unchanged. Requirements PO2.4.3.1.1; DAO Dev-2 Nguyễn Hữu Gia Vinh2.4.3.2.1 (predecessors2.4.3.1.1,2.1.1.2.1,2.1.2.2.1); UI Dev-3 Bùi Bằng Nam2.4.3.2.2 (2.4.3.1.1); Service Dev-1 2.4.3.2.3 (2.4.3.2.1,2.4.3.2.2,2.1.1.2.3,2.1.2.2.3); QA Phạm Gia Kiên2.4.3.3.1 (2.4.3.2.3,2.1.1.3.2,2.1.2.3.2); fixes Dev-1 2.4.3.3.2 (2.4.3.3.1); PO2.4.3.4.1 (2.4.3.3.2). No workbook task/dependency/owner edits.

After Lead baseline approval+merge and contract ACK: DAO snapshot query/negative-source tests and mock UI can begin independently; Service guards/selection/audit tests can be prepared against ACKed DAO/UI contracts, real integration waits existing predecessors. No code starts from this document alone.

**Lead engineering review requested:** ACK HTML internal delivery vs existing controlled-file wording; exact1000rows/4MiB safety bounds; private temp/memory render and session/crash cleanup feasibility; trusted ADMIN action, source fingerprint isolation and audit-before-visibility/unknown outcome semantics. These are explicit technical review items, not outstanding receiver/mandate/PII stakeholder decisions. Any inability to satisfy them must be reported as contract blocker, not silently weakened. Business scope is complete under operator authority; **coding gate remains BLOCKED pending Lead review/ACK and merge**. No production navigation, real disclosure, implementation PASS or US-017 DONE.

Ownership amendment approved by project owner and recorded in [Lead coordination](https://github.com/ngocdg103/it3180-SE02/pull/108#issuecomment-7911164865): only US017 UI2.4.3.2.2 changes Dev-1→Dev-3. Service/API remains Dev-1, DAO Dev-2. Workbook01F152/G152 and03G21 updated; predecessor/effort/status unchanged. Dev-3 can consume PR107 ACKed mock API now without waiting DAO; no code branch edited by PO.
