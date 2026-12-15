# US-021 AC03 P0 — reproduction, counterexamples and unchanged-source regression

**Verdict: BLOCKED / AC03 FAIL / NOT READY FOR RETEST. No production fix or
FAIL-before/PASS-after repair is claimed. No merge.** This fulfills the task's
explicit fallback: retain the strict failing test, prove why the current
architecture cannot satisfy all invariants, and present a concrete design for Lead.

Lead subsequently selected managed artifact/gateway evaluation and authorized an
isolated prototype. Its final [15/15 MySQL technical tests](us021-managed-export-prototype-evidence.md)
PASS; that does not repair or reclassify the four filesystem API failures below.
Product contract decisions remain pending; prototype is ready for QA review.

## Baselines and source

Fetched #78 `3771ffce9f3c0efae954fbb09c0006a763dc2176` and PO #79
`e57ea6a9f9c39cb7050be1660337782f36bff5cc`. Read the confirmed AC03 and its
publication/audit business rule verbatim. Main remained
`d9250c9be59294663a77ba9c1b493d7ef1c27da1`.

[Root cause, state-transition proof and proposed Service-owned artifact/gateway](../design/us021-ac03-publication-decision.md).
The old handoff's claimed SRS override has been withdrawn; SRS/RTM/AC are untouched.
Production files, dependencies, migrations, source DAO/model/UI/CSV and permission
matrix are byte-identical to #78. Only tests, evidence and implementation-status
documents change. AC01/02/04 PO PASS remain their baseline verdict, not a new signoff.

## Exact run, not Developer evidence reused

JDK17.0.17+10 / Maven3.9.9 / Enforcer PASS; new private MySQL8.4.0 datadir,
loopback33334, mysqlx OFF, random test account; a fresh *_test schema for every
invocation. No existing DB was reused. Export root `.tools/us021-ac03/files` plus
JUnit per-case TEST directories. Real NTFS moves/files and MySQL audit commits.
Harness and selectors/schemas: [run.py](evidence/us021-ac03/run.py),
[results.json](evidence/us021-ac03/results.json).

Commands from the #78 checkout, with isolated DB environment:
`mvn -o -Dtest=<selector> -Dsurefire.useManifestOnlyJar=false -Djava.io.tmpdir=<TEST root> test`.
No invocation was rerun. No tests were disabled. No secrets are committed; XML
process properties removed; Maven trailing whitespace normalized; raw local logs retained.

| Invocation | PASS | FAIL | ERROR | SKIP | Meaning |
|---|---:|---:|---:|---:|---|
| FeeCatalogAc03MySqlIT | 0 | 4 | 0 | 0 | Strict confirmed AC03 remains red |
| FeeCatalogAuditFirstProofMySqlIT | 2 | 0 | 0 | 0 | Counterexamples proving reorder is insufficient, NOT acceptance |
| Catalog/CSV/Service/UI/Auth/session/RBAC/audit/US005/006 unit/FX | 276 | 0 | 0 | 0 | Existing regression |
| FeeCatalogMySqlIT | 6 | 0 | 0 | 0 | DAO real MySQL |
| FeeCatalogServiceMySqlIT | 8 | 0 | 0 | 0 | Existing protocol E2E, not AC03 compliance |
| AuthMySqlIT | 6 | 0 | 0 | 0 | Related regression |
| FeeTypeMySqlIT | 6 | 0 | 0 | 0 | US005 regression |
| FeeRateMySqlIT | 6 | 0 | 0 | 0 | US006 regression |

Total executed **314: 310 PASS / 4 FAIL / 0 ERROR / 0 SKIP**.
Of these, unchanged-source regression308 PASS; experimental counterexample2 PASS;
strict AC03 regression4 FAIL. Do not report the overall result as PASS. Unit/FX276
is separate from MySQL38 (34 PASS/4 FAIL). Not a full repository run.

## Reproduction facts

1. A real MySQL BEFORE INSERT trigger rejects FEE_CATALOG_EXPORT/SUCCESS.
   Service returns SYSTEM_ERROR; actual final CSV is readable; STARTED1/SUCCESS0.
2. An adapter throws SQLTimeoutException specifically at SUCCESS (STARTED uses
   real MySQL). Same exposed CSV and audit state. This models timeout; it is not a
   claim to have induced physical network timeout or power loss.
3. An adapter throws IOException at SUCCESS. Same failure. An observer inside
   the real publisher reads destination bytes after rename and BEFORE audit is
   attempted. Deleting the file later cannot undo that observation.
4. Closing/restarting Service and using the same private journal later reconciles
   the published request to COMPLETE/SUCCESS. The strict assertion still fails:
   that does not undo the already-exposed bytes. No production file deletion fix.

Facts saved without CSV content/path: [MySQL refusal](evidence/us021-ac03/mysql-refusal.txt),
[timeout](evidence/us021-ac03/timeout.txt), [exception](evidence/us021-ac03/exception.txt),
[restart](evidence/us021-ac03/before-restart.txt). Logs/XML retain exact assertions.

## Reorder counterexample and crash/failure coverage

The test-only candidate commits SUCCESS before native no-replace publication.
Another writer wins the target race: target sentinel is intact, private stage
still matches identity/hash, but SUCCESS remains. Appending FAILED cannot erase
that earlier false final-result claim.

A separate JVM Runtime.halt(33) happens after real audit commit/before rename.
On parent/restart inspection: SUCCESS1, no public CSV, intact private stage. The
current recovery records FAILED and removes only its owned stage; SUCCESS still
exists. These are the two proof tests, not a proposed deployed implementation.

Existing Service unit coverage re-exercises all12 IOException/Error checkpoints,
permission/disk injection, target collision/no overwrite, logout/relogin/close,
tamper/missing files and ownership checks. Existing MySQL E2E re-exercises actual
Runtime.halt(21) at AFTER_STAGE_WRITE/AFTER_RENAME/AFTER_SUCCESS, audit errors/lost
commit acknowledgement, parser, UI workers and read-only business data. The old
tests deliberately retain public files on audit error, so their passing result
does NOT satisfy the stricter AC03 regression. There is no new protocol to certify.

Owner-only staging ACLs protect other OS accounts; they do not stop the same OS
account from reading its own private files. No claim of same-account isolation,
joint DB/filesystem atomic transaction, physical power-loss certification or
exactly-once delivery is made. The new gateway design needs a real access boundary.

## Handoff and next gate

Keep #75/#78 Draft/unmerged and AC03 BLOCKED. Lead must choose the visibility/
audit architecture described in the design proposal; no unilateral semantics
change was implemented. QA should assess the red regressions/counterexamples and
the proposed boundary now. PO retests AC03 plus affected failure paths only after
an approved implementation exists, while rechecking AC01/02/04. No READY FOR
RETEST claim or production navigation change. Final diff-check/dry-merge recorded
in the PR update; these gates cannot turn AC03 FAIL into PASS.
