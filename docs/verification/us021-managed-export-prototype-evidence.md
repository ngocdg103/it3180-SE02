# US-021 AC03 — managed artifact/gateway prototype evidence

**Prototype technical review ready; product AC03 still BLOCKED pending business
boundary decision and real integration.** Lead authorized evaluation/prototype
after the initial red-regression/counterexample report. No production API, SRS,
AC, RTM, migration or navigation change; implementation lives in test source.

[Transaction boundary / API / capacity / cleanup / deployment / PO decisions](../design/us021-managed-export-prototype.md).
The old arbitrary-path API and its strict4 red cases remain unchanged. This is
not a drop-in repaired version of that API and not independent PO/QA acceptance.

## Real MySQL evidence

JDK17.0.17+10, Maven3.9.9, MySQL8.4.0 dedicated loopback33334 from the prior new
datadir; every prototype invocation used a different new empty TEST schema and
new random TEST user. File TEST root remains `.tools/us021-ac03/files`. The
prototype does not create any CSV/staging path; tests use files only for child
process output logs. No public output is created by artifact export/download.

Command: `mvn -o -Dtest=ManagedFeeCatalogExportPrototypeMySqlIT
-Dsurefire.useManifestOnlyJar=false -Djava.io.tmpdir=<TEST root> test`.
[Harness](evidence/us021-ac03/prototype-run.py), [final results](evidence/us021-ac03/prototype-results.json),
[final log/XML](evidence/us021-ac03/prototype/maven.txt).

| Invocation | Schema | PASS | FAIL | ERROR | SKIP |
|---|---|---:|---:|---:|---:|
| Initial prototype | bm_us021svc_gateway_proto_test | 14 | 0 | 0 | 0 |
| Final prototype after unfinished/failed request retry guard + added test | bm_us021svc_gateway_final_test | 15 | 0 | 0 | 0 |

These are overlapping reruns; do not sum them as unique coverage. Initial result
and log retained. Final15 tests each passed; there was no failing prototype run.
Original arbitrary-path AC03 baseline remains0 PASS/4 FAIL/0 ERROR/0 SKIP, while
unchanged-source regression308 PASS and reorder counterexample2 PASS remain
separate results in [the original evidence](us021-ac03-evidence.md). No test was
disabled, assertion weakened or original4 FAIL reclassified as prototype success.

## Final15 methods and observed invariants

1. ADMIN and ACCOUNTANT preview/export/download: exact same CSV bytes as real
   FeeCatalogDAO snapshot, immutable defensive copies, business source equality,
   COMMITTED artifact + exactly one redacted SUCCESS, no filesystem writes.
2. Real MySQL trigger rejects SUCCESS audit insert: artifact and SUCCESS both
   absent after rollback, gateway NOT_FOUND/no data.
3. Real MySQL trigger rejects artifact insert: no SUCCESS or artifact.
4. IOException and SQLTimeoutException at every precommit checkpoint: no artifact
   or SUCCESS. Timeout here is injected; not a physical network-failure claim.
5. Independent read-committed connection at AFTER_ARTIFACT/AFTER_SUCCESS/
   BEFORE_COMMIT sees neither uncommitted artifact nor SUCCESS, then sees both
   after the common commit.
6. JDBC commit refuses before delegation, or commits then throws a lost-reply
   exception: export returns SYSTEM_ERROR in both cases. Resolve/download check
   actual durable state; unknown intent stays SYSTEM_ERROR, only committed state
   can return receipt/bytes. No fabricated FAILED after an uncertain commit.
7. Lost reply/retry returns the same committed artifact with one SUCCESS; changed
   selection fingerprint rejected, no duplicate publication.
8. Two actual concurrent instances using the same request id commit only one
   artifact and one SUCCESS (request lock + primary key).
9. Logout/relogin at commit guard rolls back; old instance DENIED. New session
   cannot download an old session's committed artifact.
10. RESIDENT/no session denied before any JDBC or repository call for all APIs.
11. Gateway error returns SYSTEM_ERROR/null data, not delivery SUCCESS. Logout
    immediately before bytes return yields DENIED/null data. Existing artifact
    commit audit is not misrepresented as proof that delivery succeeded.
12. Size cap rejects before artifact/SUCCESS; corrupt bytes/digest fail closed;
    a test-inserted orphan COMMITTED row without SUCCESS cannot be downloaded.
13. Five real child JVM Runtime.halt(44) windows: AFTER_STARTED/AFTER_ARTIFACT/
    AFTER_SUCCESS/BEFORE_COMMIT leave no committed artifact or SUCCESS;
    AFTER_COMMIT leaves both. Parent/new-process session cannot inherit a prior
    process's capability. These loops are assertions inside one test method.
14. Stale, random/revoked preview and missing selected codes cannot create
    artifact/SUCCESS. No silent source refresh or marker/price rule change.
15. Failed or unresolved request ids cannot be adopted by a fresh retry; pending
    intent remains unresolved, not falsely declared aborted/successful.

The orphan/corruption test deliberately uses privileged SQL to violate stored
integrity; its fail-closed gateway result is not a claim that privileged admins
cannot tamper with database rows. No physical power-loss or storage-controller
failure was induced. Actual child process halt and actual transactional rollback
were exercised.

## What SUCCESS means here / limits

Prototype SUCCESS truthfully means committed artifact storage, not an arbitrary
local file or completed transfer. Artifact/state/audit commit together in InnoDB.
No SUCCESS can survive a rollback of its artifact; a crash after their common
commit leaves a real artifact, not a fictitious file. Download can still fail or
be revoked later; it does not issue a false delivery-success audit.

Prototype cap4 MiB is configurable/test-only; no approved product cap or retention
duration is invented. No automatic purge or unsafe retry/cleanup. Unfinished
STARTED intents require diagnosis; reauthenticated download of old process
artifacts, cleanup authorization, quotas/streaming and backend credential
isolation remain design gates. See design for memory/transaction-size analysis.

The SRS's explicit choice of a local save destination is a confirmed behavior.
Lead selected the new technical direction, but production promotion still needs
PO/Lead to settle artifact availability vs local-save/transfer semantics and
session/retention/capacity policy. QA can retest this isolated prototype now;
PO product AC03 retest waits for that decision and integrated implementation.
No US-021 DONE, production navigation, merge or SRS/AC edits.
