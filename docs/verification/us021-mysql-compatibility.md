# US-021 MySQL compatibility / backend decision evidence — 16/12/2026

**Verdict: BLOCKED for production.** The 12 Java prototype failures are reproduced
and fixed without changing production/AC. The architecture approval and missing
integration work remain blockers; an additional Python #82 connection failure on
8.0.46 is retained, not relabeled PASS.

**Subsequent Lead decision, 16/12/2026:** the Java 8.0.46/8.4.0 matrix below is
accepted as the compatibility baseline, and the #83 backend/gateway direction is
approved in principle. Do not wait for additional historical QA logs. Formal
architecture/AC03-R1 approval and merge of #81 still gate production implementation.
See the [recorded decision and privilege model](../design/us021-minimal-backend-integration-decision.md).
The retained Python failure is a separate TEST limitation, not a replacement for
the selected Java baseline or a newly imposed requirement to use Python.

## Environment and source

Two independent local TEST instances, distinct processes/datadirs/ports, no shared
production schema or credentials:

| Instance | Port | Datadir under local ignored `.tools/us021-compat/` |
|---|---:|---|
| MySQL Community 8.0.46 | 33480 | `data80` |
| MySQL Community 8.4.0 | 33484 | `data84` |

MySQL 8.0.46 official ZIP:
`https://cdn.mysql.com/Downloads/MySQL-8.0/mysql-8.0.46-winx64.zip`;
download SHA-256 `28e9eda019d88eff4478d811ea2110b83f02a3966be157fe91cc55def3ab0d4d`.
8.4.0 uses existing portable distribution. Both start with no-defaults, bind
127.0.0.1, mysqlx OFF, max_allowed_packet=16MiB; binary logging remains ON.
Connector/J **8.4.0**, JDK **17.0.17+10**, Maven **3.9.9** are identical in every
Java invocation. Strict SQL mode and observed schema/column collations/settings
are recorded in each results.json. Every invocation gets a fresh unique schema
and TEST account, locked at completion; no existing schema is dropped.

Original code is exactly #78 `35215fdbd2cda8d68b0ec5f778884598700e3749`.
All Java runs select the same **15 original tests**, unchanged:
`ManagedFeeCatalogExportPrototypeMySqlIT`. The fix changes only its TEST prototype
implementation, one audit-link equality expression. Results record implementation
SHA-256 because fixed runs used an uncommitted patch over the baseline source_head;
the final PR includes that exact patch. No production Java/migration/POM edits.

## Reproduction matrix (each row is a separate invocation)

| Source | Schema collation | 8.0.46 | 8.4.0 |
|---|---|---|---|
| Original #78 | utf8mb4_unicode_ci | **3 PASS / 12 FAIL** | **3 PASS / 12 FAIL** |
| Original #78 control | utf8mb4_0900_ai_ci | 15 PASS | Not run; no claim |
| Fixed TEST prototype | utf8mb4_unicode_ci | **15 PASS** | **15 PASS** |
| Fixed TEST prototype | utf8mb4_0900_ai_ci | **15 PASS** | **15 PASS** |

All 15-test invocations have zero ERROR/SKIP. Do not sum repeated runs as distinct
tests or conflate these with the 13 PO acceptance cases. See per-test XML and
results in [evidence/us021-compat](evidence/us021-compat).

User reports QA 12/15 FAIL on 8.0.46. This execution reproduces that count and
lists all 12 names below on exact original source. The actual QA log/environment
was not present in #78/#81/#82 comments/reviews when checked; correspondence to
QA's exact names/settings still requires their report. This is an independent
reproduction with explicit conditions, not a claim to have inspected unavailable
QA evidence.

## Root cause and fix

`audit_logs` declares `DEFAULT CHARSET=utf8mb4` explicitly and resolves to
`utf8mb4_0900_ai_ci` on these servers. The prototype artifact table omits charset
and inherits schema `utf8mb4_unicode_ci`. The audit authorization query compares
two equally coercible text columns:

```sql
a.object_id=e.request_id
-- 1267: Illegal mix of collations (utf8mb4_0900_ai_ci,IMPLICIT)
-- and (utf8mb4_unicode_ci,IMPLICIT) for operation '='
```

This fails even when rows are absent, affecting rollback/not-found assertions as
well as successful downloads/retries. Prototype catches SQLException and returns
SYSTEM_ERROR, hiding SQL detail from callers. Direct DB diagnostics record 1267
on **both versions**. It is a schema-default/SQL collation defect, not evidence
that MySQL 8.0 lacks atomic transactions or that Connector/J must be downgraded.
Changing only the schema default to get green would hide the defect.

Fix:

```sql
CAST(a.object_id AS BINARY)=CAST(e.request_id AS BINARY)
```

UUID linkage now uses exact bytes independent of text collation. The same
COMMITTED, owner, original session, role, SUCCESS and integrity predicates remain;
no fallback permits bytes on SQL failure. No audit trigger/grant is removed and
no SRS rule changes. Diagnostics also assert that case/padding differences are
unequal. MySQL documents [collation coercibility](https://dev.mysql.com/doc/refman/8.0/en/charset-collation-coercibility.html)
and recommends [CAST AS BINARY](https://dev.mysql.com/doc/refman/8.0/en/cast-functions.html)
for binary comparisons. No production schema normalization is performed here.
Casting columns can inhibit index use; these small TEST fixtures do not qualify
query performance against a growing retained audit log. Production schema/index
design must address that separately.

### The 12 failures, original unicode schema on both versions

| Test method | Original observed mismatch | Fixed both versions |
|---|---|---|
| downloadErrorIsNotExportDeliverySuccessAndLogoutCannotLeakReturnedBytes | DENIED → SYSTEM_ERROR | PASS |
| rolesPreviewExportDownloadUseExactCsvAndOneCommonCommit | SUCCESS → SYSTEM_ERROR | PASS |
| concurrentSameIdFromTwoInstancesCommitsOnlyOneArtifactAndSuccess | SUCCESS → SYSTEM_ERROR | PASS |
| actualCrashesBeforeAfterEveryCommitCheckpointHaveAtomicArtifactAuditState | NOT_FOUND → SYSTEM_ERROR | PASS |
| commitFailureAndLostCommitReplyNeverReturnSuccessAndResolveActualState | NOT_FOUND → SYSTEM_ERROR | PASS |
| failedOrUnresolvedRequestIdsCannotBeAdoptedByFreshRetry | NOT_FOUND → SYSTEM_ERROR | PASS |
| eachPrecommitExceptionOrTimeoutHasNoObservableArtifactOrSuccess | NOT_FOUND → SYSTEM_ERROR | PASS |
| capacityIntegrityAndMissingAuditGateFailClosed | NOT_FOUND → SYSTEM_ERROR | PASS |
| retryIdempotencyReturnsSameArtifactAndRejectsDifferentSelection | SUCCESS → SYSTEM_ERROR | PASS |
| realSuccessAuditInsertFailureRollsBackArtifactAndNeverExposesBytes | NOT_FOUND → SYSTEM_ERROR | PASS |
| realArtifactInsertFailureLeavesNoSuccessAuditOrArtifact | NOT_FOUND → SYSTEM_ERROR | PASS |
| logoutBeforeCommitRollsBackAndNewLoginCannotReadOldSessionArtifact | NOT_FOUND → SYSTEM_ERROR | PASS |

The three original passing methods are directDeniedRolesPerformNoJdbcAndNoRepositoryAccess,
staleRandomAndMissingSelectionDoNotCreateArtifactsOrSuccess and
independentReadCannotSeeArtifactOrSuccessInsideUncommittedTransaction.

## Separate setup finding: binlog/trigger provisioning

First 8.0 invocation (`before80`) never reached the 15 scenarios: BeforeAll failed
creating the audit append-only trigger, MySQL error 1419 (SUPER required with
binlog enabled and log_bin_trust_function_creators=0). This is **one fixture
ERROR**, not 12 assertion failures. Suite XML retains original error evidence;
initial JSON classification was corrected to ERROR with an explanatory note.

For subsequent invocations, TEST administrator explicitly sets
`SET GLOBAL log_bin_trust_function_creators=1` on these dedicated TEST instances.
Binlog stays enabled; fixture account gets schema-local ALL, never SUPER. This
permits fault-injection trigger provisioning only. No production setting or client
grant is proposed: production migrations need a separate privileged provisioning
identity, and runtime must use scoped grants as described in the backend plan.
Setting is reset to 0 and both TEST servers shut down after evidence collection.

## Additional #82 cross-version run — unresolved Python blocker

Unmodified `gateway.py`, `schema.sql`, `test_mysql.py` from #82 were copied to
scratch directories, source hashes recorded, and run on these instances:

| #82 suite | Result |
|---|---|
| 8.4.0 | 13/13 feasibility scenarios PASS, source-generated results retained |
| 8.0.46 initial run | 8 PASS, error at eight_concurrent_real_4MiB_commits_memory_sample; 4 later scenarios not run |
| 8.0.46 independent rerun | Same 8 PASS then same connection error; full raw log and invocation retained |

Error: `pymysql.err.InternalError: Packet sequence number wrong - got 1 expected 2`,
from `_request_authentication` during `g.connection()` in the eight-commit barrier
scenario. Each worker uses its own connection; this is not evidence of sharing a
connection between threads. Root cause is **not established**. No retries,
timeout increases, auth-plugin downgrade, lower concurrency or skipped scenario
were added to mask it. Java's separate concurrent/crash tests pass; that does not
convert Python concurrency evidence into PASS or qualify a future production
backend. Keep #82 8.0 full-capacity/concurrency compatibility unresolved until this
driver/server-auth interaction is diagnosed. Security SELECT-denial and broad-grant
bypass scenarios completed successfully on both versions before the abort.

Reproduction, with dedicated TEST server on port 33480:

```powershell
python tools/us021-compat/run_feasibility.py --port 33480 --label unique80 `
  --source V:/it3180-SE02/.worktrees/us021-feasibility/prototypes/managed-export `
  --scratch V:/it3180-SE02/.tools/us021-compat/unique80
```

It requires Python 3.12 / PyMySQL 1.1.2 and cryptography as in #82, TEST root
credentials via ME_TEST_ROOT_PASSWORD if nonempty. See
[retained rerun log](evidence/us021-compat/feasibility80-rerun/run.txt).
The Python fixture briefly changes TEST innodb_lock_wait_timeout to 1 and restores
50; never run it against shared/production MySQL.

## Java suite reproduction

Install PyMySQL for provisioning. With the dedicated servers configured as above,
run from this worktree (unique output label required):

```powershell
python tools/us021-compat/run.py --port 33480 --label unique-fixed80 `
  --collation utf8mb4_unicode_ci --tools V:/it3180-SE02/.tools
python tools/us021-compat/run.py --port 33484 --label unique-fixed84 `
  --collation utf8mb4_unicode_ci --tools V:/it3180-SE02/.tools
```

Use original #78 prototype source to reproduce 12 FAIL, or this PR's fixed source
for 15 PASS. Use `--collation utf8mb4_0900_ai_ci` for the matched-collation control.
The fixture's guard enforces fresh empty TEST schema naming. The harness retains
sanitized suite XML (system-property section removed), Maven log, per-test counts,
server settings, source hash and direct SQL diagnostics. No credentials committed.
Maven console logs are transcoded to UTF-8 where Windows emitted cp1252 and
trailing whitespace is normalized; test outcomes/SQL messages are unchanged.

## Integration decision

See [minimum integration plan](../design/us021-minimal-backend-integration-decision.md)
for credentials/process boundary, APIs, bounded chunk streaming, reuse limits,
UNKNOWN/cleanup/scheduler requirements, unchanged WBS ownership and estimate
**about 32 files**. No production backend was built. Architecture/official
baseline, deployed grants, trusted auth, bounded streaming/resource tests and
operator ownership remain gates; #81/#75/#78 are not merged and US-021 is not DONE.
