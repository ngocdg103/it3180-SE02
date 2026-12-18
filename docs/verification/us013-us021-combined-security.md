# US-013 / US-021 combined security integration — Dev-2

## Candidate and provenance

This is an executable combined integration candidate for independent QA/PO and owner review, not a feasibility report. It does not merge the stack into `main`, alter AC/WBS, enable production navigation, operate production credentials, or declare US-021 DONE.

| Ref fetched before integration | Exact SHA |
|---|---|
| `origin/main` | `a75c78c018e8264e9a4f0dd51f6f3c1487b6cd10` |
| #89 production managed export | `06b5c1402a994d11ad51ae4ec013fc61eb999c44` |
| #90 approved Auth contract (immutable document) | `3721957ec926f03e3a4c1799dad856b523db83a2` |
| #92 Dev-3 trusted Auth | `80d1a400c461e079ac188a07ff29f6182d14fd02` |
| #93 Dev-2 persistence/HTTPS composition | `f24d52f11c12d9e13e371eb3a6e66b25044536fa` |
| #94 scoped desktop grants/retirement | `aac4061c87ed5a27a5eacdfdf99fe91daf8849bb` |
| #95 Dev-3 core/export binding (**updated HEAD**) | `86dd4a491cccb0ba0f8d1f049bdc765ce2a2e62c` (supersedes prior `d2ba6bc7e73f8b4e959ea0d0bafcbea8b750cb9d`) |
| #96 Dev-2 protected maintenance/scoped regressions | `6601b2b0d1082a83395a3c24b4657d507ad3798e` |
| #97 Dev-1 P0 security regressions (non-duplicate test commits integrated) | `7cf61bd95a1e3653aa3639445c59adf694736c5d` (cherry-picked `c3cc2075c1db11897d3bb0134cb36f7abcb61e93`, `a6cc519b97e33086178d834a938043628a94af1f`) |

### Branch progression

1. Initial combined baseline (`ff6c19dd4c4625230a1f4fe80e04a8a7118fa6f6`, tree `542cf1c70d2402af52827f45cfb3116bcd92c1e8`) merged #96 + old #95 (`d2ba6bc`) and its full dual-MySQL matrix + preserved `unit-attempt1-flake/` were committed at `b472656219903397544079befb5861fdaf5a52e3`. **No TECHNICAL PASS claim for the current HEAD relies on `ff6c19d`.**
2. Merged **new PR #95 HEAD `86dd4a491cccb0ba0f8d1f049bdc765ce2a2e62c`** cleanly at `50568313000518388caa8d90a7214de853d41b35` (no conflicts, preserving Dev-3 history).
3. Cherry-picked the two non-duplicate Dev-1 regression commits from **PR #97** (`7cf61bd`):
   - `9e55aba` (from `c3cc207`): `tools/managed-export/test_retired_pool_mysql.py` (retiring 3 checked-out prepared pool slots and rolling back uncommitted writes).
   - `64dd590` (from `a6cc519`): 2 distinct non-duplicate tests in `CoreExportAuthBindingMySqlIT` (`passwordCommittedAfterIntentBeforeArtifactCannotPublishOrReviveOnRelogin` using `ManagedStore.Point.AFTER_INTENT`, and `threeWayLogoutPasswordAndExportRaceCannotLeaveStaleAuthority` using `CyclicBarrier(3)`). Combined with Dev-3's 15 hardened tests in #95 `86dd4a4`, `CoreExportAuthBindingMySqlIT` executes **17 unique tests** with zero duplicates.
4. Fixed Dev-2 Python tooling non-TLS probes (`ede433bb22dfe705fdd002167f305254dc4a87c0`): forced `ssl_disabled=True` in `tools/managed-export/run_auth_tests.py` and `tools/managed-export/test_operator_provision.py` so PyMySQL 1.2.x+ (tested on PyMySQL 1.4.6) cannot auto-upgrade non-TLS negative probes to TLS and cause false failures.

The final tested code/tooling commit for this update is **`ede433bb22dfe705fdd002167f305254dc4a87c0`**, tree **`9121ceccb41fff9ee41e52b6871a6ff31b91f864`**. Later handoff commits add documentation/evidence only. No owner branch was edited or force-pushed.

## Integration work and contract review

- **Owner production byte-identity verified at `ede433b`:** All production paths (`src/main`, `database`) changed by PR #95 (`86dd4a4`, 10 files) and PR #96 (`6601b2b`, 9 files) are byte-identical to their owner PR heads. `ProductionModules.java` is unchanged from #96. Source tree listing (`src`, `database`, `tools`, `pom.xml`) SHA-256: `bafe1eaf73816ba7c9d24176b664daa13989f78f5fec90dae7105e8966bd70a9` (indexed in [combined-summary.json](evidence/combined-security/combined-summary.json)).
- **Dev-2 tooling fix (`ssl_disabled=True`):** Under PyMySQL 1.2.x+/1.4.6, omitting `ssl` allows automatic TLS negotiation against MySQL servers supporting SSL, breaking `REQUIRE SSL` negative assertions. Explicit `ssl_disabled=True` in `run_auth_tests.py` (all provisioned runtime roles + desktop) and `test_operator_provision.py` forces genuine plaintext handshakes that MySQL rejects with `1045`. Verified PASS on both MySQL 8.0.46 and MySQL 8.4.0.
- **No Dev-3 production edits:** Per ownership rules, no Dev-3-owned Auth/export production file was altered after merging #95 `86dd4a4`. The deterministic failure discovered in Dev-3's updated #95 is documented and handed back below with exact class/method, immutable SHA, and JDK 17 bytecode root cause.

## Executed matrix on new combined HEAD (`ede433b`)

Machine-readable results, exact per-run SHA/tree, selectors, grants, negative probes, sanitized JUnit XML, unique/repeated counts, and canonical LF-normalized SHA-256 hashes are indexed in [combined-summary.json](evidence/combined-security/combined-summary.json).

Per testing scope, standard regression ran on **MySQL 8.0.46**, while DB-specific/security suites (`export` linked core/export binding + `ME-T01..13`, `provision` `ssl_disabled=True` checks, and PR #97 `retired-pool` prepared-slot retirement) ran on **both MySQL 8.0.46 and MySQL 8.4.0** without duplicating unchanged residence/backup/report regressions.

| Executed suite at `ede433b` (JUnit unless stated) | MySQL 8.0.46 | MySQL 8.4.0 | Probes per run (separate) |
|---|---:|---:|---:|
| Linked core/export binding (15 #95 + 2 #97 = 17) + Managed Export ME-T01..13 (21) (`v2-mysql*-export`, `ME_LINKED_CORE_TEST=1`) | **37 PASS / 1 FAIL** / 0 ERR / 0 SKIP | **37 PASS / 1 FAIL** / 0 ERR / 0 SKIP | 55 (PASS) |
| Auth US-012/013 + HTTPS/TLS + own account + Audit/navigation (`v2-mysql80-auth`) | **51 PASS** / 0 FAIL / 0 ERR / 0 SKIP | *(unchanged DB-generic; primary 8.0.46)* | 55 (PASS) |
| Protected maintenance + scoped desktop grants + navigation + registry (`v2-mysql80-maintenance`) | **20 PASS** / 0 FAIL / 0 ERR / 0 SKIP | *(unchanged DB-generic; primary 8.0.46)* | 57 (PASS) |
| **New-HEAD MySQL JUnit subtotal** | **108 PASS / 1 FAIL** / 0 ERR / 0 SKIP (109) | **37 PASS / 1 FAIL** / 0 ERR / 0 SKIP (38) | **222 total (all PASS)** |
| Operator provisioner + `ssl_disabled=True` non-TLS checks (`v2-mysql*-provision`, Python `unittest`) | **5 PASS** / 0 FAIL / 0 ERR / 0 SKIP | **5 PASS** / 0 FAIL / 0 ERR / 0 SKIP | — |
| PR #97 retired checked-out prepared pool slots + write rollback (`v2-mysql*-retired-pool`, Python) | **1 PASS** (`3` slots killed `[2013,2013,2013]`, write rolled back) | **1 PASS** (`3` slots killed `[2013,2013,2013]`, write rolled back) | — |

- **Targeted non-DB unit/UI regression at `ede433b` (`v2-unit`, DB env stripped):** **250 PASS / 0 FAIL / 0 ERROR / 0 SKIP** (`*Auth*Test,*Export*Test,*Tls*Test,*Session*Test,*Role*Test,*PersonalAccount*Test,*Audit*Test,*Login*Test,AppShellTest`), including Dev-3's expanded `CoreExportAuthBindingTest` (8/8 PASS) and `AppShellTest` (10/10 PASS).
- **Unique vs. repeated executions at `ede433b` (`combined-summary.json`):**
  - JUnit: **397 total executions = 348 unique case IDs + 49 repeat executions**.
  - Python (`provision` + `retired-pool`): **12 total executions = 6 unique test methods + 6 cross-version repeats**.
- **Unchanged regression baseline (not duplicated on `ede433b`):** Residence (`111`), legacy Backup/Approved Dataset v2 (`41`), and Supplemental Scoped Reports (`2`) production/test sources are byte-identical between `ff6c19d` and `ede433b` (verified in `combined-summary.json`); their prior dual-MySQL PASS evidence at `ff6c19d` (`253/253` per version) is retained under `prior_ff6c19d_baseline` for traceability only and is **not** counted as a TECHNICAL PASS for `ede433b`.
- **Flake transparency (preserved, never hidden):**
  - `unit-attempt1-flake/` (at `ff6c19d`): initial full `*Test` run hit 1 transient JavaFX `ScrollPane` layout-pulse timing `NullPointerException` in `AppShellTest.loginModuleHomeLogoutPreserveSceneAndReleaseListeners` (`962 PASS / 0 FAIL / 1 ERR / 1 SKIP`); preserved in git and indexed under `excluded_development_runs`.
  - Clean reruns: `unit/` at `ff6c19d` (`963 PASS / 0 FAIL / 0 ERR / 1 expected conditional SKIP` for `ResidenceChangeUiTest.screenshot`), standalone `AppShellTest` (`10/10 PASS`), and `v2-unit/` at `ede433b` (`250/250 PASS`, including `AppShellTest` `10/10 PASS`).

## Active technical blocker (Dev-3 owner-code handback on PR #95 `86dd4a4`)

**Technical gate verdict: BLOCKED ON DEV-3 OWNER-CODE FAILURE AT `ede433b` (PR #95 HEAD `86dd4a4`) — NOT TECHNICAL PASS.**

- **Failing test (deterministic on both MySQL 8.0.46 and MySQL 8.4.0):**
  - Class / Method: `com.bluemoon.export.backend.CoreExportAuthBindingMySqlIT#concurrentRevokeDuringActiveMultiChunkStreamingAbortsTransfer` (line 1041)
  - Failure: `org.opentest4j.AssertionFailedError: Stream did not reach chunk #2 for EXPORT_LOGOUT ==> expected: <true> but was: <false>` (`28.82s` on MySQL 8.0.46 `v2-mysql80-export`, `29.02s` on MySQL 8.4.0 `v2-mysql84-export`)
  - Exact immutable SHAs: Combined `ede433bb22dfe705fdd002167f305254dc4a87c0`, PR #95 `86dd4a491cccb0ba0f8d1f049bdc765ce2a2e62c`.
  - Note: All **14 other Dev-3 tests** in `CoreExportAuthBindingMySqlIT`, both **PR #97 tests** (`passwordCommittedAfterIntentBeforeArtifactCannotPublishOrReviveOnRelogin` and `threeWayLogoutPasswordAndExportRaceCannotLeaveStaleAuthority`), and all **21/21 `ManagedExportMySqlIT`** tests (ME-T01..13 + crash-boundary linked core) **PASSED** on both MySQL 8.0.46 and MySQL 8.4.0.
- **Bytecode-verified root cause (JDK 17.0.17 `jdk.httpserver`):**
  1. In `ExportHttpServer.download(...)` (`src/main/java/com/bluemoon/export/backend/ExportHttpServer.java:98-104`), the server sends fixed-length headers (`x.sendResponseHeaders(200, transfer.entry().bytes())`) and streams inside `try (var out = x.getResponseBody())`. When `service.store.stream(...)` aborts mid-stream on revocation (`Rejected(DENIED)` after chunk #1), try-with-resources invokes `FixedLengthOutputStream.close()` **before** `HttpExchange.close()`.
  2. Verified via `javap -p -c` on JDK `17.0.17+10`: `FixedLengthOutputStream.close()` sets `this.closed = true` (offset 10), detects `remaining > 0`, and calls `ExchangeImpl.close()` (offset 26). `ExchangeImpl.close()` sets `this.closed = true` (offset 10) and calls `this.uos.close()` (offset 74), which re-enters `FixedLengthOutputStream.close()`, sees `this.closed == true` (offset 1), and returns silently without throwing `IOException`. Therefore `ExchangeImpl.close()` exits at offset 88 **without executing `HttpConnection.close()` (offset 82)**. The subsequent `finally { x.close(); }` in `ExportHttpServer.handle` is a no-op because `ExchangeImpl.closed` is already `true`.
  3. Consequently, the aborted TLS/TCP socket stays open instead of closing immediately; the client's `in.readAllBytes()` blocks until timeout.
  4. In `CoreExportAuthBindingMySqlIT` (lines 1010 & 1065-1071), `pool = Executors.newSingleThreadExecutor()` has only 1 thread, and iteration 0 (`CORE_LOGOUT`) catches `TimeoutException` from `downloadFuture.get(15, TimeUnit.SECONDS)` inside `catch (Exception expected)` without cancelling/closing the blocked stream, starving iteration 1 (`EXPORT_LOGOUT`) until `entered.await(10, TimeUnit.SECONDS)` fails on line 1041.
- **Recommended Dev-3 fix on PR #95:**
  - In `ExportHttpServer.download(...)`, call `x.close()` **before** closing `out` on mid-stream failure after `sent == true` (so `ExchangeImpl.close()` catches `FixedLengthOutputStream.close()`'s `IOException` and closes `HttpConnection` immediately), and avoid hiding `TimeoutException` / starving a single-threaded executor in `CoreExportAuthBindingMySqlIT.concurrentRevokeDuringActiveMultiChunkStreamingAbortsTransfer`.

## Reproduction

On isolated loopback MySQL 8.0.46 (port 33680) and MySQL 8.4.0 (port 33684) TEST servers with SAN-verified CA material and PyMySQL 1.4.6, from `ede433bb22dfe705fdd002167f305254dc4a87c0`:

```powershell
python tools/managed-export/run_auth_tests.py --port 33680 --ca <mysql80-ca.pem> --scratch <new-private-dir> --tools <jdk-maven-root> --label <new-label> --evidence-group combined-security --desktop-migration --export-binding --selector CoreExportAuthBindingMySqlIT,ManagedExportMySqlIT
python tools/managed-export/run_auth_tests.py --port 33684 --ca <mysql84-ca.pem> --scratch <new-private-dir> --tools <jdk-maven-root> --label <new-label> --evidence-group combined-security --desktop-migration --export-binding --selector CoreExportAuthBindingMySqlIT,ManagedExportMySqlIT
python tools/managed-export/run_auth_tests.py --port 33680 --ca <mysql80-ca.pem> --scratch <new-private-dir> --tools <jdk-maven-root> --label <new-label> --evidence-group combined-security --desktop-migration --selector Dev2TrustedAuthMySqlIT,TrustedAuthBackendAndRemoteTest,DatabaseTlsTest,AuthMySqlIT,PersonalAccountMySqlIT,PersonalAccountServiceMySqlIT,AuditLogMySqlIT,ProductionNavigationMySqlIT
python tools/managed-export/run_auth_tests.py --port 33680 --ca <mysql80-ca.pem> --scratch <new-private-dir> --tools <jdk-maven-root> --label <new-label> --evidence-group combined-security --desktop-migration --maintenance-fixture --selector TrustedMaintenanceMySqlIT,ScopedDesktopGrantsMySqlIT,ProductionNavigationMySqlIT,ApprovedDatasetRegistryTest
```

Run Python checks on each MySQL version (`8.0.46` and `8.4.0`):

```powershell
$env:ME_OPERATOR_PROVISION_TEST = '1'; $env:ME_OPERATOR_TEST_PORT = '<port>'; $env:ME_OPERATOR_TEST_CA = '<ca.pem>'
python tools/managed-export/test_operator_provision.py
python tools/managed-export/test_retired_pool_mysql.py --port <port> --ca <ca.pem> --version <8.0.46|8.4.0> --output <new-output.json>
```

Run targeted non-DB unit regression with `ME_*`, `BLUEMOON_DB_*`, and `BLUEMOON_MYSQL_TEST` unset:

```powershell
mvn -o "-Dtest=*Auth*Test,*Export*Test,*Tls*Test,*Session*Test,*Role*Test,*PersonalAccount*Test,*Audit*Test,*Login*Test,AppShellTest" test
```

## Release blockers outside coding scope

Independent of resolving the Dev-3 mid-stream close defect above, the following non-coding release gates remain open and block production activation:

- **Real legacy BQT provenance & import verifier:** Unavailable; production residence history mutation for unverified legacy residents remains fail-closed. TEST new-resident registrations and the TEST-only approved backup dataset (`SAMPLE-TESTONLY-0900c5a`) do not substitute for real BQT or production financial approvals.
- **Production TLS / ACL / credentials & topology cutover:** Real installed MySQL principal/alternate-host/role/`PROXY`/`DEFINER`/trigger inventory, effective grant diff, admission closure, pool drain, installed secret/config/cache/backup retirement and rotation, production DNS/CA/hostname certificate lifecycle, backend/routine-owner secrets, Windows OS accounts & ACLs, firewall/host restrictions, verified binaries/classpath, and an independently reviewed production rollback rehearsal.
- **Independent QA / PO / Lead acceptance & release governance:** Required CI, Lead review of the combined immutable code/schema/tooling, independent QA/PO acceptance (including real OS save-dialog/cancel/disk and visual/DPI qualification), and a separate production-navigation/activation decision. This Draft PR does not merge #89/#92/#93/#94/#95/#96/#97, enable production navigation, alter WBS/AC, or declare US-021 DONE.
