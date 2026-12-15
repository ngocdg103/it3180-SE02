# US-021 Service/export — Dev-2 technical evidence, 15/12/2026

**Historical protocol-test evidence only. PO #79 subsequently found AC03 FAIL;
readiness is withdrawn. No merge performed.** See [P0 decision and strict red
regression](../design/us021-ac03-publication-decision.md). Counts below are not
evidence of AC03 compliance; they include assertions of the rejected behavior.
Ownership WBS 2.4.5.2.3. Implementation commit `fef574259ce49bf2cc995ce1a38948cf65572916`.
Base PR #75 `d4f7e0d421c8863e0cd3d5116979555a4a96451f`; baseline #73 merged at
`8b983fdc8c54edefe6c43279bd8b6798655294cc`. Fetched main
`d9250c9be59294663a77ba9c1b493d7ef1c27da1`. These HEADs were verified before work.
The subsequent evidence commit changes documentation/evidence only; source remains the tested implementation.

## Scope and current contract

[Handoff, API and recovery rules](../../design/us021-service-export-handoff.md).
Opaque random preview tokens are held by Service and bound to the login session.
New preview invalidates old tokens, including delayed concurrent JDBC responses.
No session/RESIDENT denied before repository, audit or filesystem; ADMIN/ACCOUNTANT
allowed directly through Service. Session and token checks linearize with native publish.
DAO revalidation freezes the original confirmed selection before staging; stale data
requires a new preview/confirmation. No client snapshot or silent refresh.

Nine columns, UTF-8 without BOM, CRLF, RFC4180 quote escaping, exact BigDecimal,
Unicode and formula prefixes (including tab/NBSP/BOM) covered by golden bytes and
Apache Commons CSV parser. SRS AC01 explicitly allows missing effective price as
CHUA_CO_GIA plus empty price/date cells; zero/default-price fabrication is rejected.

The task's explicit SUCCESS-after-publish instruction supersedes the earlier
pre-rename audit proposal. Audit action FEE_CATALOG_EXPORT is separate; no
existing permission matrix, audit writers, DAO/model, WBS/AC, or ProductionModules
changed. Business tables unchanged by report generation.

## Environment and commands

JDK17.0.17+10; Maven3.9.9; Enforcer passed; MySQL Community8.4.0, new isolated
datadir `.tools/us021-complete/mysql-data`, loopback33330, mysqlx OFF.
Random TEST user/password, schema grants; no Developer/demo/production database.
Each invocation starts with a new empty *_test schema. File test temp root is
`.tools/us021-complete/file-test`; each JUnit case gets its own directory.
NTFS native no-replace rename and owner-only staging ACLs exercised on this Windows host.

Harness [run.py](evidence/us021-service/run.py) records exact selectors and schema names.
Run from the chosen worktree using JDK17:
`mvn -o -Dtest=<selector> -Dsurefire.useManifestOnlyJar=false -Djava.io.tmpdir=<TEST root> test`.
The harness provisions its own isolated schema via loopback MySQL before each command.
No credentials are committed. XML properties were removed; tests/assertions/outcomes retained. Maven log trailing
whitespace was normalized for diff-check; raw local logs remain under .tools.

## All invocations in this execution

The first branch run preceded two extra test methods (foreign/random token and
real MySQL direct role coverage); source implementation did not change between
the two runs. The final run includes those tests and main's merged US-015 code.
These are repeated suite executions, not additive unique coverage. No failed,
errored or skipped invocation occurred in this execution. Older inherited local
development logs under V:/bluemoon-tools are not counted as these new runs.

| Suite | First branch PASS | Final integrated PASS | FAIL / ERROR / SKIP (each run) |
|---|---:|---:|---|
| Unit/FX: catalog model/CSV/Service/UI, Auth/session, US005/006, audit/RBAC | 275 | 276 | 0 / 0 / 0 |
| Catalog DAO MySQL | 6 | 6 | 0 / 0 / 0 |
| Catalog Service/UI/DAO/MySQL/files/audit E2E | 7 | 8 | 0 / 0 / 0 |
| Auth MySQL | 6 | 6 | 0 / 0 / 0 |
| US005 FeeType MySQL | 6 | 6 | 0 / 0 / 0 |
| US006 FeeRate MySQL | 6 | 6 | 0 / 0 / 0 |
| Total per run | 306 | 308 | 0 / 0 / 0 |

Final: **276 unit/FX + 32 MySQL tests = 308 PASS**, 0 FAIL, 0 ERROR, 0 SKIP.
Not a full repository test run and not independent QA/PO acceptance.
[First results](evidence/us021-service/final-results.json),
[final integrated results](evidence/us021-service/integrated-results.json).
Per-suite maven.txt and sanitized TEST XML reside beside those result files.

## AC technical coverage / remaining signoff

| AC | Technical checks | Independent acceptance |
|---|---|---|
| AC01 | Effective-date before/on/after boundary, required/voluntary/missing price, current status, exact nine-column parser round trip, unchanged fee/billing/receipt/credit sentinels; UI -> real Service -> DAO -> MySQL -> CSV; updates after cutoff cannot mix into confirmed CSV | QA + PO pending |
| AC02 | Invalid input/code/metadata boundaries, explicit atomic selection/dedup, missing selection NOT_FOUND, random/foreign/revoked/replayed/stale tokens, source price change STALE_PREVIEW; old in-flight preview cannot resurrect token | QA + PO pending |
| AC03 | Direct deny-before-effects spies and real MySQL roles; logout/relogin/close before publish; redacted original actor audit; formula protection; private staging/no overwrite/target race; audit failures/lost acknowledgement/recovery | QA + PO pending |
| AC04 | UI loading/empty/error/clear/dispose/session tests; real UI worker integration and direct-FX JDBC/I/O rejection | QA + PO pending |

## Failure / crash verdict

Unit failure harness exercises all 12 Point checkpoints both as IOException and
as process-like Error. Additional targeted permission and disk failure injection,
unsupported atomic operation, target collision/race, changed payload, same bytes
with different file identity, missing published file and orphan STARTED are covered.
These loops are assertions inside tests, not inflated counts of independent tests.

MySQL E2E launches actual child processes and Runtime.halt(21) at AFTER_STAGE_WRITE,
AFTER_RENAME and AFTER_SUCCESS. Recovery does not republish. Real database audit
commits with a lost reply are retried idempotently; business tables remain unchanged.

Known pre-publish failures: no final file; append FAILED/cleanup owned staging.
Published then audit/journal failure: SYSTEM_ERROR, retain final file and durable
pending request; reconcile by identity+SHA256 and original actor, never delete the
published target or report fake success. Unknown evidence stays NEEDS_RECONCILIATION
and blocks fresh exports; private stage is never treated as a completed CSV.

No atomic transaction exists across MySQL/filesystem. Actual power loss, physical
disk exhaustion/controller failure, malicious same-OS-account tampering and Linux
syscalls/filesystems were not independently exercised. Disk/permission failure
tests here are injected at native-publish boundary. Unsupported platform/filesystem
fails closed. Reuse the same private journal root after restart; do not remove
pending evidence or auto-retry to another destination.

## Diff / dry merge and handoff

Diff-check PASS. Dry merge on fetched main was clean, using a separate detached
worktree; no branch/main merge was published. Code-bearing dry tree
`b0113543d98675520a09ed1d441b0831f9fd2544` matched git merge-tree and was used for
the final 308-test run. Evidence/documentation additions do not change tested code.
No production navigation enabled. Stack dependency: #75 first, then Service/export
PR after QA technical review and PO exact-HEAD 4-AC acceptance. No self-merge or
self-approval. QA/PO must rerun against the final Draft PR HEAD, considering both PRs.

PO #79 reproduced a P0 implementation/contract blocker on this same platform:
public CSV remains on final audit failure. AC03 FAIL, protocol decision required;
independent QA/PO retest and Lead merge remain release gates. US-021 is not DONE.
