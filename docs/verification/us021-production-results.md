# US-021 production verification and independent acceptance handoff

PR: https://github.com/ngocdg103/it3180-SE02/pull/89 (Draft). Branch: `feature/us021-production-managed-export`. Baseline main remains `645d695be62802da323564b2f9d83a6cbe21b7fc`; #81 is merged, architecture approved, WBS unchanged. No SRS/AC/WBS edits, old PR merge, production navigation registration, production deployment or DONE declaration is part of this implementation.

Final developer code commit: `9b166c3fdd4c710c7ace8578393e0dae68249a75`. Tested integration tree: `ef01a2f9017680d2ab38eae224be9ebca7caf7aa`. Both production matrices start with a clean executable/source tree. Commits after this revision contain only handoff documentation/evidence; final PR HEAD/tree are reported on the PR and in delivery, without a self-referential SHA inside this document. **Independent QA/PO acceptance is NOT RUN by this developer report.** Historical failed attempts remain in evidence, with their real counts. A later successful run does not rewrite those outcomes.

## Final counts (same tested code)

Every row below has Maven exit0. PASS means developer execution, not PO acceptance. Folder names `accepted80`/`accepted84` refer to accepted developer runs only.

| Suite | MySQL | PASS | FAIL | ERROR | SKIP |
|---|---|---:|---:|---:|---:|
| ManagedExportMySqlIT + ExportCodecTest | 8.0.46 | 24 | 0 | 0 | 0 |
| ManagedExportMySqlIT + ExportCodecTest | 8.4.0 | 24 | 0 | 0 | 0 |
| Unit/UI regression (*Test) | No DB opt-in | 927 | 0 | 0 | 1 |
| FeeTypeMySqlIT | 8.0.46 | 6 | 0 | 0 | 0 |
| FeeRateMySqlIT | 8.0.46 | 6 | 0 | 0 | 0 |
| FeeRateServiceMySqlIT | 8.0.46 | 4 | 0 | 0 | 0 |
| FeeCategoryCompletionUiMySqlIT | 8.0.46 | 5 | 0 | 0 | 0 |
| InitialFeeRateUiMySqlIT | 8.0.46 | 1 | 0 | 0 | 0 |
| AuthMySqlIT | 8.0.46 | 6 | 0 | 0 | 0 |
| AuditLogMySqlIT | 8.0.46 | 9 | 0 | 0 | 0 |
| AuditLogUiMySqlIT | 8.0.46 | 2 | 0 | 0 | 0 |
| ProductionNavigationMySqlIT | 8.0.46 | 5 | 0 | 0 | 0 |

Final unit skip: `ResidenceChangeUiTest.screenshot`, because optional system property `bluemoon.evidence` is absent; it is not a skipped managed-export assertion. Nine database regression suites total44/44 PASS. Earlier regression on8.4.0 also passed44/44, plus927 PASS/1 optional screenshot SKIP at candidate `d5454d73a9a0352078904cc9601d5c65a137b851`; it is retained as earlier evidence, not substituted for the final-code8.0 regression.

[Final summary JSON](evidence/us021-production/final-summary.json), [MySQL8.0 results and grants](evidence/us021-production/accepted80/results.json), [MySQL8.4 results and grants](evidence/us021-production/accepted84/results.json), [final regression](evidence/us021-production/final-regression80/results.json), [actual runtime settings](evidence/us021-production/runtime-config.json). Sanitized Surefire XML and Maven logs are adjacent to each result.

The retained `final-matrix80` attempt has24 passing methods but Maven exit1 (fork infrastructure error), so it is **not** an accepted suite PASS. `final-matrix84` was aborted after a refused worktree checkout and is likewise not acceptance evidence. The final sequential runs above have both zero test failures/errors and exit0. Historic compile/fixture/cleanup/disk failures are retained with original outcomes; whitespace normalization does not change them.

## Production implementation

18 new Java production files plus one private schema; full path manifest: [us021-production-files.txt](us021-production-files.txt). No existing production Java file is modified. Selectively reuse #75 catalog model/query concepts; do not bring in #78 filesystem publisher. Existing root Maven dependencies suffice: JDK17 HTTP/TLS, Connector/J8.4.0, BCrypt0.4 and OpenJFX17.0.18. Python/PyMySQL is administrator-side provisioning/TEST tooling, never a production gateway dependency.

| Module | Files / responsibility | Owner |
|---|---|---|
| Trusted backend | ExportServerMain, ExportHttpServer, ExportDatabase, BackendLease, ExportAuth | Dev-2 existing WBS |
| Application/store | CatalogExportService, ManagedStore | Dev-2 existing WBS |
| Bounded protocol/CSV/domain | ExportContract, ExportWire, ExportCsv, FeeCatalog | Dev-2 existing WBS |
| Read-only source | FeeCatalogRepository, FeeCatalogDAO | Dev-2 existing WBS |
| Desktop integration | ExportClient, ManagedAuthenticationService, FeeCatalogController, ManagedCatalogLogin | Dev-2 existing WBS |
| Explicit QA launch | ManagedExportAcceptanceMain; absent from normal navigation | Dev-2 existing WBS |
| Provisioning/test | schema.sql, provision.py, run_tests.py, run_regressions.py, diagnose_py82.py; three Java test classes | Dev-2 existing WBS |

[Topology, credential model, API contract, exact limits, startup and QA launcher](us021-production-managed-export.md). Raw SHOW GRANTS is in each final matrix `results.json`; there are six separately provisioned identities, with desktop unable to perform any artifact DML, runtime unable to mutate audit, and no managed writer credential given to JavaFX. Administrator operations target newly owned TEST schemas and explicitly identified disposable TEST-instance settings; administrator credentials are not the runtime privilege model.

An additional real-credential probe denies desktop SELECT of authentication hash and UPDATE role/password, INSERT and DELETE account rows: [desktop-auth-authority-probe.json](evidence/us021-production/desktop-auth-authority-probe.json). **Actual integration condition:** current `PersonalAccountDAO` has a direct password-hash UPDATE path. Keeping a legacy desktop credential with that permission would undermine the backend's authoritative authentication source. Before activation, Lead must settle retirement of those grants and trusted handling of the affected legacy account operation, within formally approved scope. No other member's WBS is changed here. The new standalone managed client/provisioned identity does not have this permission.

## PO case traceability

This maps developer evidence to unchanged ME-T01..13. A mapping is not a PO acceptance signature. `meXX` methods are in `ManagedExportMySqlIT`; codec assertions are in `ExportCodecTest`.

| PO case | Production evidence / checks | Independent gate |
|---|---|---|
| ME-T01 | me01 / me01b: separate HTTPS process, actual UI create/download, nine columns, effective price/markers, CSV digest, one committed SUCCESS; codec UTF8/noBOM/CRLF/formula | QA/PO |
| ME-T02 | me02 + me04: payload/STARTED/SUCCESS/role-change rollback guards, no chunks or SUCCESS; actual process halt before commit; source business rows unchanged | QA/PO |
| ME-T03 | me03 / me03b / me19: lost commit reply, actual HTTPS cancellation after commit, intent/reservation lost ACK, same receipt, fingerprint conflict | QA/PO |
| ME-T04 | me04 / me14: six real child-process halt checkpoints, new backend epoch, simultaneous same UUID, active-writer UNKNOWN, atomic absent-request fence | QA/PO |
| ME-T05 | me05 / me10 / me17: owner ADMIN and ACCOUNTANT, resident/forged/no-session/foreign denied, ADMIN foreign revoke without payload read | QA/PO |
| ME-T06 | me01 / me06 / me16: backend restart and relogin deny old bytes; before-first and second-chunk role/status revocation; no claim of recalling already sent bytes | QA/PO |
| ME-T07 | me07 / me15:1000/1001 rows;4MiB/+1;16MiB/+1;256MiB/+1 from fresh actor; exact residual1byte accepted; eight concurrent4MiB requests race for8MiB, only2 accepted | QA/PO |
| ME-T08 | me08 / me14 / me19:12 same-actor admissions ->1;16 actors ->8; eight real4MiB concurrent commits; UNKNOWN keeps admission/bytes until durable resolution; off-FX UI network enforced | QA/PO |
| ME-T09 | me09 / me18: expiry denied before cleanup; exact server commit+24h, one microsecond before and at deadline, frozen TEST session clock; stored bytes remain charged until actual deletion | QA/PO |
| ME-T10 | me09 / me10: audited cleanup/delete rollback, retry, foreign deny/admin revoke, preserve creation audit and ledger; abandoned intent recovery requires free physical-connection lock | QA/PO |
| ME-T11 | me01b / me11 / me16: STARTED audit failure before bytes, disconnect, completion-audit failure, no false delivery/save; creation SUCCESS unchanged. Manual OS cancel/write-denial acceptance remains QA | QA/PO |
| ME-T12 | me05 / me12 + grants: separate process, real desktop credential rejects SELECT/INSERT/UPDATE/DELETE, forged claims rejected, digest tamper fails closed; installed OS/service secret boundary must still be verified | Deployment + QA |
| ME-T13 | me01 / me01b / me13 / me17 + codec + regression: actual UI preview/create/download/delete and relogin while old view remains, stale source/preview/selection, raw snapshot digest distinguishes CSV-protection collision, read-only fees/prices | QA/PO |

The four old negative AC03 requirements are retained as production equivalents within me02: payload insertion failure; STARTED audit failure; SUCCESS audit failure; authorization change before common commit. Each asserts zero published chunks, zero committed creation SUCCESS and denied download, rather than accepting a local CSV left behind.

## Limits and practical evidence

Logical payload maximum is256MiB, including reservations and stored committed bytes. Tests actually fill that boundary with64 real4MiB artifacts, then reject an extra byte for an actor with unused personal quota. After audited deletion frees8MiB, eight parallel4MiB creates must produce exactly2 commits and6 CAPACITY outcomes. Admission races independently prove1/user and8/global. Exact residual1byte is accepted, so the implementation is not reserving an incompatible worst-case4MiB per small artifact.

The tests run with `-Xmx256m`, real <=64KiB inserts/stream writes and bounded1001-row source query. The printed `EIGHT_CREATE_HEAP_USED_BYTES` is a sample **after** eight commits, not a measured process peak or a production memory sizing guarantee. Backend concurrency, source objects, TLS/JDBC and JVM overhead still need deployment sizing. Logical byte tests use synthetic component payloads: the business CSV also enforces narrower field lengths; no claim that1000 valid current domain rows naturally produce4MiB.

Both isolated MySQL instances use packet16MiB, connect_timeout10, binary logging enabled, trust_function_creators0 for the managed-export matrix. Runtime JDBC is connect5s/socket10s. Stream and transaction limits are tested with actual server-prepared binary chunk inserts, not whole-payload escaped SQL. A store-full physical disk incident occurred during an earlier TEST run; it is retained as an infrastructure-aborted run, not PASS. Prior owned fixture databases and closed TEST binlogs were cleaned to continue; final fixture accounts are locked. Physical tables/indexes/redo/undo/binlog plus persistent audit/ledger exceed the logical quota and require monitored free disk.

Python #82 diagnosis has separate [sanitized logs](evidence/us021-production/python82-diagnostic/). Original instrumented run exposed server1159 in the authentication response masked by PyMySQL packet-sequence failure. Timeout60 with tracing and timeout10 without tracing each passed the eight-commit scenario; diagnostics deliberately stop there. Do not call them a full prototype suite PASS or a proven stack trace for lost historical QA logs. Java matrix does not increase MySQL connect_timeout.

## Release gates and handoff

| Gate | Developer implementation evidence | Remaining release condition |
|---|---|---|
| TF01 trust/session | Separate HTTPS server, scoped grants, no caller role/owner trust, server-issued session and authoritative rechecks | Verify installed server OS identity, ACLs, TLS/hostname, firewall; remove every legacy broad/root credential and desktop authority to modify authentication columns; settle affected direct-account integration |
| TF02 bounded resources | Bounded rows, CSV encoder,64KiB chunks, logical exact boundaries, constrained-heap runs | Size real JVM/disk/TLS load; do not infer total memory from32MiB payload or one heap sample |
| TF03 MySQL | Same production suite on8.0.46 and8.4.0, SQL1267 avoidance retained, actual runtime grants | Re-run on deployment JDK/driver/configuration and verify free disk/packet/timeouts |
| TF04 atomicity/recovery | Common InnoDB artifact+SUCCESS transaction, durable intent/UUID, crash/ACK loss/races | Independent fault/restart/network acceptance against the installed process |
| TF05 retention | Server TTL, fixed15min independent scheduler, audited batch cleanup, no audit/ledger purge | Observe actual scheduler operation/monitoring and operational retention/backup; no new audit purge policy invented |
| TF06 UI/integration | Actual JavaFX -> HTTPS -> DB flow and regression; explicit QA launcher | Independent QA/PO ME-T01..13, manual OS cancel/write failures, lifecycle/late-result UX; final Lead release decision |

Verdict: **implementation FEASIBLE for independent QA; production release BLOCKED until deployment and QA/PO gates pass**. This does not request a new architecture/WBS decision. QA remains WBS .3.1, Dev-1 fix .3.2, PO .4.1; Dev-2 supplies this implementation and evidence without assigning new scope. Keep PR Draft and navigation disabled until the authorized acceptance/integration process finishes.
