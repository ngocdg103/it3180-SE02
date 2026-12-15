# US-021 Service/CSV export — historical implementation handoff, AC03 BLOCKED

**P0: PO #79 AC03 FAIL at 3771ffce9f3c0efae954fbb09c0006a763dc2176. NOT READY
FOR RETEST; no production repair yet.** Sections below describe that implementation,
not SRS compliance. See [strict regression and protocol decision](us021-ac03-publication-decision.md).
AC01/02/04 PO PASS do not imply overall acceptance.

Lead subsequently authorized a managed artifact/gateway prototype. See
[transaction/API design](us021-managed-export-prototype.md) and
[MySQL prototype evidence](../verification/us021-managed-export-prototype-evidence.md).
It is not a replacement production contract or a fix to the API described below.

WBS `2.4.5.2.3`, authorized by Lead in the current task, based on #75
`d4f7e0d421c8863e0cd3d5116979555a4a96451f` and baseline #73 main
`8b983fdc8c54edefe6c43279bd8b6798655294cc`. No WBS/AC expansion, billing/debt
changes, tax calculation/filing, automatic delivery or production registration.
This is implementation for QA/PO review, not US-021 DONE.

## Historical implementation and API at the rejected candidate

The previous implementation put audit SUCCESS after verified publication. Its
claim that the handoff overrode the confirmed SRS is withdrawn. That ordering
leaves a public file on audit failure and fails AC03. Recipient/purpose remain
confirmation-only metadata. A different protocol/visibility boundary needs Lead
decision; no SRS/AC change is made.

- `new FeeCatalogService(DatabaseConnection, privateJournalRoot)` implements
  `FeeCatalogGateway` and is bound to the constructing login session. Construction
  opens no JDBC connection or files. Close it when the host closes/logs out.
- `preview(Filter) -> Result<Preview>` authorizes ADMIN/ACCOUNTANT before DAO;
  one immutable snapshot is held behind an opaque random token. A new preview
  revokes older tokens. Missing session, RESIDENT, changed login or closed Service
  is DENIED, including logout/relogin of the same account.
- `export(ExportRequest) -> Result<Integer>` accepts only a token issued by this
  Service/session, explicit nonempty selected codes and validated metadata/local
  `.csv` path. No client-provided snapshot is trusted. Unknown/revoked token is
  STALE_PREVIEW. Missing selected code is NOT_FOUND; source projection changes
  are STALE_PREVIEW; no silent refresh, zero substitution or partial selection.
  Concurrent requests are ordered by preview request start; a late JDBC response
  cannot recreate a revoked token after a newer preview starts.
- `discardPreview(UUID)` linearizes token revocation with the publish guard.
  UI filter change/dispose calls it. Tokens are consumed after a staged attempt.
- `reconcile() -> Reconciliation(outcome,List<Recovery>)` is a worker API.
  Recovery contains only request UUID and COMPLETE / FAILED /
  NEEDS_RECONCILIATION. Any unknown item returns SYSTEM_ERROR with diagnostic ids,
  not a successful export result. ACCOUNTANT can reconcile its own requests;
  ADMIN can reconcile all. Foreign pending entries block export without exposing
  another actor's details. Audit STARTED requests missing a journal are also
  reported unresolved, not assumed never published.

Direct FX-thread calls fail before JDBC/audit/files. `FeeCatalogModule` explicitly
composes the real controller and Service, owns both lifetimes and exposes worker
`reconcile()`. It is intentionally absent from `ProductionModules`/navigation.
UI workers and tests can inject the real Service. No permission-matrix change:
the new Service checks the two confirmed roles directly; existing guards remain.

## Snapshot and CSV

`selectedIfUnchanged` is called once immediately before the export attempt's
staging phase. The same selected immutable rows are then serialized; writes
committed after this revalidation read belong to a future preview and cannot mix
into the file. No lock until filesystem publication is claimed. The effective
date/current-status/missing-price/voluntary rules remain exactly those of #75.
The confirmed SRS AC01 explicitly permits a BAT_BUOC row without an effective
price to be exported as CHUA_CO_GIA with both price/date cells empty. This never
permits inventing a price, substituting zero or using so_tien_mac_dinh.

CSV is UTF-8 without BOM, CRLF records, exactly nine columns in baseline order.
Header is fixed; data cells are quoted with RFC4180 quote doubling. Dates are ISO;
BigDecimal uses exact scale2/plain decimal; missing price/date are empty cells.
No free notes, recipient, purpose, resident PII or extra columns. UTF-16 malformed
surrogates fail rather than being silently replaced during UTF-8 encoding.

For source text, the scanner skips Unicode whitespace/space characters, ISO
controls and BOM, then protects `= + - @` by prefixing an apostrophe before the
original content, before CSV escaping. Source objects and DB rows are unchanged.
Enum/code/date/price columns are typed allowlisted values. Golden byte assertions
and an independent Apache Commons CSV parser check the wire format.

## Journal, file publication and audit

The configured journal parent must exist; the Service creates an owner-only
journal directory when absent and rejects a permissive/symlink directory. Use a
stable private per-installation path, not a new random journal root on each login.
The same journal directory must be reused after restart for recovery. It contains
request id, original actor/session, row count, destination/stage paths, SHA-256,
file identity and state. It contains no CSV rows or recipient/purpose. Paths are
necessary private recovery metadata; they are never audit/UI/error payloads.

An exclusive OS file lock serializes journal/export/recovery operations across
instances/processes using that root. A pending journal OR unfinished catalog audit
blocks a fresh export. Terminal journals remain; no retention/purge policy is added.

| Durable phase | Operation / permitted next step |
|---|---|
| INTENT | Save request metadata, then commit audit STARTED; no CSV stage exists yet |
| STAGING | Create random sibling directory with owner-only ACL/0700 and request-owner marker; CREATE_NEW payload.part, write and force bytes |
| READY | Persist file identity + SHA-256 of fully written payload |
| PUBLISHING | Persist before entering same-session/token/close guard and attempting native rename |
| PUBLISHED | Rename returned, stage is gone, final identity/hash match; persist observation and flush metadata |
| COMPLETE | Append durable audit SUCCESS, clean only owned staging, save terminal journal, then permit UI success |
| FAILED | Known pre-publication failure, durable FAILED audit and owned-stage cleanup complete |
| UNKNOWN | Missing/conflicting evidence; no auto-publish or target deletion, explicit reconciliation required |

An exception/uncertain commit before completion returns SYSTEM_ERROR (or DENIED
when safely refused before publication). A file already published is NEVER
deleted to compensate for an audit/journal error. No attempt is made to undo or
repeat an uncertain rename. Cleanup is nonrecursive, requires the owner marker,
and never removes a final target or unknown directory children.

Publication uses native same-volume no-replace rename via JNA 5.16.0: local NTFS
MoveFileExW without COPY_ALLOWED or REPLACE_EXISTING; Linux renameat2 with
RENAME_NOREPLACE on allowlisted ext4/xfs/btrfs/tmpfs. Unknown filesystem/platform,
cross-volume move, missing primitive or failure installing private access fails
closed. Only private journal updates use replacement. Existing destinations,
including a writer winning a race after validation, are never overwritten.

Rationale: Java's [Files.move ATOMIC_MOVE](https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/nio/file/Files.html#move(java.nio.file.Path,java.nio.file.Path,java.nio.file.CopyOption...))
has implementation-specific behavior for an existing target; it is insufficient
by itself for the no-overwrite requirement. Native flags follow
[MoveFileEx](https://learn.microsoft.com/en-us/windows/win32/api/winbase/nf-winbase-movefileexa).
Windows identity uses volume serial + file index from
[GetFileInformationByHandle](https://learn.microsoft.com/en-us/windows/win32/api/fileapi/nf-fileapi-getfileinformationbyhandle),
because this JDK's basic file key was not sufficient. Identity plus content hash
is recovery evidence under the trusted local filesystem/OS-account model, not an
adversarial tamper-proof publication receipt.

Only `AuditAction.FEE_CATALOG_EXPORT("FEE_CATALOG")` is added. Existing US-019
writers, redaction, triggers and reconciliation are unchanged. Catalog audit
uses original actor/time/action/outcome/object request id and JSON allowlist
request_id/row_count/phase only. No CSV text, recipient/purpose, full path, secret
or preview token. MySQL per-request advisory lock and lookup make repeated
catalog outcome append idempotent after a lost commit acknowledgement.

## Reconciliation rules and unresolved boundaries

- Known complete/failed requests retain their historical outcome.
- A pending target matching the saved identity/hash, with stage absent and
  STARTED evidence present, can finish SUCCESS audit and COMPLETE journal.
- A verified intact private stage proves no successful rename of that stage;
  recovery records FAILED and removes only that owned stage. It never resumes
  export under a later login, even the same account.
- Missing stage AND missing target, different target identity/content, damaged
  journal, missing audit evidence or cleanup/write/audit failure remains unknown.
  A matching hash with a different file identity is insufficient. An orphan
  STARTED without journal/paths is explicitly unresolved. No terminal outcome is
  fabricated to unblock it.

There is no shared DB/filesystem transaction and no exactly-once-publication
claim. Process-crash behavior and NTFS syscall failure windows are tested, including
actual child `Runtime.halt`; sudden power loss, failing storage controllers,
malicious code running as the same OS account/admin, journal/DB rollback from
external backups and all Linux filesystems are not certified by these tests.
Unknown evidence is handled conservatively with SYSTEM_ERROR/manual review;
neither a missing file nor an error return is proof that publication never occurred.
Do not remove pending evidence or re-export to a new path as an automatic retry.
No automatic deletion of a published file, retention duration or startup recovery
that publishes under the next user's session is introduced.

## QA/PO handoff and acceptance coverage

| AC | Technical evidence supplied | Acceptance remaining |
|---|---|---|
| AC01 | Real UI -> Service -> DAO -> MySQL -> parser, exact price/missing/voluntary rows, confirmed snapshot preserved through later price commit, source table equality | QA exact-SHA independent run; PO independent file/DB inspection |
| AC02 | Existing filter/date/code/Unicode metadata tests, explicit selection, token revocation, changed price -> STALE_PREVIEW, no partial output or overwrite | QA boundary/validation review on stacked PR pair |
| AC03 | Direct deny-before-access, session/close guard, CSV injection, private stages, audit redaction, all crash/I/O checkpoints, actual process halts, lost audit ACK, orphan journal detection | QA native/filesystem review and unknown-state operational exercise; PO authorization/signoff |
| AC04 | Loading/empty/error/dispose tests, real worker integration, direct FX guard, unknown result message, no production navigation | QA UI regression and independent PO acceptance |

Merge dependency: #75 first; this Service/export PR is stacked on its exact
expected HEAD. Keep both unmerged until acceptance/Lead decision. QA Phạm Gia
Kiên owns technical `.3.1`; Dev-1 Nguyễn Quang Minh fixes `.3.2` findings; PO Đỗ
Gia Ngọc performs `.4.1`. Dev-2 owns this implementation/handoff, not their signoff.
A new Lead protocol/visibility decision is required for the P0 blocker. The old
protocol's passing tests and recovery limits are not grounds to accept AC03.
