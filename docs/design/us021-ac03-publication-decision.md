# US-021 AC03 P0 — BLOCKED: publication protocol decision

Status: **Filesystem API AC03 FAIL / NOT READY FOR PRODUCT RETEST**, 15/12/2026.
This document preserves the initial evidence and proposal under the task's
fallback condition. Direction approval and the subsequent executable prototype
are recorded below; SRS/AC and production contract are not changed.

**Subsequent Lead decision in this task:** managed artifact/gateway direction is
approved for design/prototype evaluation. [Executable DB prototype and remaining
production-contract decisions](us021-managed-export-prototype.md) now exist in
test source only. The old filesystem API still fails; this status is not a claim
that the prototype direction or PO/QA acceptance was rejected.

Baseline #78 `3771ffce9f3c0efae954fbb09c0006a763dc2176`; PO #79
`e57ea6a9f9c39cb7050be1660337782f36bff5cc`: AC01/02/04 PASS, AC03 FAIL.
The earlier handoff's claim that its ordering superseded the SRS is withdrawn.
Historical passing tests below that expected a retained public file after audit
failure validate that old protocol, not AC03.

## Confirmed requirement, unchanged

US-021-S2-AC03 in `docs/srs/SPRINT2_RequirementsBaseline.md`:

> Given RESIDENT/no session/session đổi hoặc lỗi DB/file/audit, When gọi Service
> trực tiếp hoặc UI export, Then deny hoặc fail an toàn, audit đúng actor/outcome
> redacted, không công bố file chưa đủ gate; test audit đầu/cuối lỗi, I/O lỗi,
> logout/relogin, escaping/formula text, không SQL/PII/secret leak. ADMIN và
> ACCOUNTANT cùng được phép, các permission khác không thay đổi.

The same confirmed section explicitly requires durable SUCCESS before publication
and no public final file on final audit error. The current task also prohibits a
false SUCCESS for supported file/publish/crash failures and disallows treating
publish-then-delete as proof of no exposure. Those conditions are all retained.

## Root cause and observed exposure

Current `FeeCatalogService.export` writes and forces a private payload, saves
PUBLISHING, enters the session/token guard, calls `publisher.move(stage,target)`,
verifies target identity/hash, saves PUBLISHED, then calls `audit.append(SUCCESS)`.
The native rename is the visibility boundary. A noncooperating filesystem reader
can open the user-selected path immediately after that rename; UI SYSTEM_ERROR
does not protect that path. The real audit append commits through a separate
JDBC connection. The two operations do not share a transaction.

Regression `FeeCatalogAc03MySqlIT` retains four strict failing AC03 assertions:
actual MySQL SUCCESS insert rejection using a test-schema trigger; final audit
SQLTimeoutException; final audit IOException; and restart/reconciliation after
the failure. An observer reads the real destination immediately after native
rename in the first three cases. It witnesses bytes before the later audit error.
The first three requests remain PUBLISHED with STARTED=1/SUCCESS=0. The restart
case later reaches COMPLETE, but cannot undo the earlier exposure.

No production repair is claimed. No final file was deleted as a putative fix.
Only JUnit-owned TEST directories are cleaned by the test framework.

## Why a simple reorder does not satisfy the whole task

Let F mean the final CSV is visible at the arbitrary user-selected filesystem
path, and A mean an append-only, durable SUCCESS that truthfully represents the
completed export. Initially (A,F)=(0,0); successful completion requires (1,1).
With the current two independent commits:

| First irreversible operation | Reachable failure/crash window | Violation |
|---|---|---|
| Rename/publication, then audit | (0,1): audit throws/times out or process halts | Public CSV without SUCCESS; reproduced against current Service |
| Audit SUCCESS, then rename | (1,0): collision/permission error or process halts before rename | SUCCESS without published export; reproduced by test-only reorder experiment |
| Publish then delete on audit error | Reader may already have copied bytes | Deletion cannot establish that exposure never occurred |
| Journal + later reconciliation | Records/reports uncertainty after either window | Does not prevent prior visibility or erase append-only SUCCESS |
| Stage + uncommitted audit + rename + DB commit | Crash/audit commit error after rename | Same public-before-audit window |

`FeeCatalogAuditFirstProofMySqlIT` is a test-only counterexample, NOT a fix or AC
acceptance suite. It commits a real SUCCESS, then induces an actual target race
(existing sentinel preserved by native no-replace rename), and separately halts
a child process after audit commit/before rename. An intact private stage/no
export exists while SUCCESS remains. Restart appends FAILED but cannot erase
the prior SUCCESS. Both assertions proving this counterexample pass.

The argument applies to the current ordinary file API + independent MySQL append
and the supported failure model. It is not a claim that no architecture can
provide a common visibility/commit boundary. MySQL XA requires a transaction
manager and participating resource managers; ordinary native rename here is not
enlisted. See [MySQL XA](https://dev.mysql.com/doc/refman/8.4/en/xa.html).
Do not silently introduce Transactional NTFS: Microsoft recommends alternatives
to an API platform that may be unavailable in future Windows versions; see
[Microsoft guidance](https://learn.microsoft.com/en-us/windows/win32/fileio/deprecation-of-txf).

## Concrete design — subsequently authorized for isolated prototype evaluation

Use a Service-owned export repository and access gateway as the publication
boundary rather than an arbitrary filesystem path:

1. Authorize current ADMIN/ACCOUNTANT session; validate opaque token, selection,
   metadata; revalidate the confirmed source. Keep exact CSV bytes private.
2. Store the immutable artifact (BLOB, identity, digest, row count and request id)
   and truthful artifact-availability SUCCESS in the SAME InnoDB transaction.
   Do not put CSV/free text/paths in the audit row. A rollback exposes neither
   artifact nor SUCCESS. Resolve lost commit acknowledgements by request id.
3. Make bytes retrievable ONLY through a gateway that checks committed artifact
   state and the live bound session/permission; no raw .csv path bypass. Revoke
   access for expired/logout sessions. Recovery reads the transaction result;
   it never independently publishes an orphan filesystem payload.
4. Treat user-controlled local saving as a separate delivery operation with its
   own accurately scoped result. Do not label artifact availability as proof
   that an arbitrary local save completed. No automatic retry or overwrite.

This changes the local-path/output and audit-event semantics and needs Lead/PO
decision before production implementation/acceptance. It is not asserted to satisfy the
unchanged local-file contract automatically. A gateway in the same OS account
with a supposedly private folder is insufficient against that account reading
the folder directly; isolation requires an actual service boundary/access model.

If arbitrary path publication remains mandatory AND SUCCESS must prove that
publication already occurred AND no CSV may ever be exposed when that SUCCESS
cannot commit, the current architecture stays BLOCKED. A genuine supported
cross-resource transactional substrate/coordinator would need explicit selection,
deployment requirements and independent crash certification; none exists in this
repository. No SRS edit or semantics reinterpretation is performed here.

## Handoff

Keep #75/#78 unmerged. Lead must choose/authorize a coherent visibility boundary
and audit meaning. QA should review these concrete counterexamples and the
proposed access model. PO must retest AC03 after a real implementation exists,
including each changed failure path, and recheck AC01/02/04. There is no
FAIL-before/PASS-after repair result yet; the strict regression is intentionally
red and the overall verdict remains BLOCKED.
