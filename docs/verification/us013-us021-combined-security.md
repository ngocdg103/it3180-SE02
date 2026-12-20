# US-013 / US-021 combined security integration — Dev-2 (PR #98)

## Current OBS-UNIT-01 integration — 2026-12-20

**Current developer result: targeted PASS; final combined candidate requires independent QA retest.** BLK-01 is already independently closed by QA per the requesting handoff. This update does not reopen that closure or claim QA closure of OBS-UNIT-01.

Normal merge commit `416d4ef93510fe67f039538a5c8449a88a425552` has parents `ce819aa107a2c1c3c04475123c6c4765ef5ff240` and PR #95 `b6c7877dfc128001bf8f48616b1b9c891b61baab`. Its complete tree is **`59517b8c419e35aefdf8e9127bbe49b249e95d07`**, exactly Dev-3's dry-merge tree. Only `src/test/java/com/bluemoon/services/CoreExportAuthBindingTest.java` changes against `ce819aa` (+93/-20). The following documentation/evidence commit changes only `docs/verification/`; the published PR comment records its exact final HEAD/tree.

| Dependency | Current exact identity | Verification |
|---|---|---|
| Latest main / merged US-016 | `92e8d17662d380c1c511fd61d79dec94983ee7a4` | Separate clean dry merge, tree `e5171681218b265f044d7cf8a61844b39f79e568`; latest main retained as parent/base, no main integration into PR #98 required |
| PR #95 OBS-UNIT-01 | HEAD `b6c7877dfc128001bf8f48616b1b9c891b61baab`, tree `74331b5bbd8b41160bd5a26af274ef53e036e417` | Exact fetched identity; normal merge; prior HEAD `d9e631ba9a9779afb4215aa5f93869d0e4b0b3a5` preserved as ancestor |
| PR #98 pre-update | HEAD `ce819aa107a2c1c3c04475123c6c4765ef5ff240`, tree `1f0f7758f1088a72347b786adc85fe3519289b5b` | First merge parent; only the approved unit-test file changed |
| PR #97 coverage | HEAD `7cf61bd95a1e3653aa3639445c59adf694736c5d`; selected commits `c3cc2075c1db11897d3bb0134cb36f7abcb61e93`, `a6cc519b97e33086178d834a938043628a94af1f` | Both selected commits retained; tooling/MySQL sources unchanged |
| BLK-01 / TOOL-01 | `d9e631ba9a9779afb4215aa5f93869d0e4b0b3a5` / `299e7a6e2b70f8fedda0f9f0573fdc9ab4af2dc2` | Ancestors preserved; no MySQL IT/tool changes |
| PR #100 | Excluded | No integration |

`src/main`, `database`, `pom.xml`, `tools` and every tracked `*MySqlIT.java` have identical Git object IDs before/after this merge. All **17 unique** `CoreExportAuthBindingMySqlIT` cases are unchanged, including BLK-01 and both PR #97 cases. `ProductionModules.java` is unchanged; production navigation is not activated. Exact per-path identities and unique case names are recorded in [OBS-UNIT-01 results](evidence/combined-security/obs-unit01/results.json).

Fresh DEV-2 verification, Java17.0.17/Maven3.9.9 offline:

- `mvn -o test-compile`: PASS (131 test sources compiled).
- `mvn -o -Dtest=CoreExportAuthBindingTest test`: **8/8 PASS**, 0 failures/errors/skips, on merge HEAD `416d4ef` / tree `59517b8`.
- Separate latest-main dry merge: compiles 264 production / 138 test sources; `mvn -o -Dtest=CoreExportAuthBindingTest,FinanceReportServiceTest,FinanceReportGatewayAdapterTest,FinanceReportDAOTest test`: **35/35 PASS**, 0 failures/errors/skips, on dry-merge tree `e517168`. The 27 US-016 cases pass alongside all 8 binding cases; merged US-016 remains preserved in the prospective integration.

Existing MySQL regression evidence below remains attributed to its original runs, never relabelled as executions on the new HEAD. Reuse is justified by identical production, database, build, tooling, MySQL IT and runtime/configuration artifacts; this unit-only update changes no DB configuration. No MySQL matrix was rerun. Historical non-DB results do not substitute for fresh OBS-UNIT-01 verification. Dev-3's 20/20 affected-method, 40/40 class, 203/203 regression and two slow-BCrypt reproductions remain attributed to [Dev-3's handoff](https://github.com/ngocdg103/it3180-SE02/pull/98#issuecomment-7888640645).

QA should independently retest OBS-UNIT-01 on the final published PR #98 candidate, including repeated affected-method/full-class runs and the reported slow-BCrypt scenarios. Preserve all assertions and confirm no source/config changes before reusing the independently closed BLK-01/MySQL evidence. QA/PO/Lead and deployment decisions remain separate; no US-013/US-021 DONE declaration or main merge is authorized by this report.

The PO US-016 MySQL TEST server remains listening on `127.0.0.1:33326`; no connection to its schema, fixture, credentials or configuration was made during this task.

## Historical pre-OBS-UNIT-01 candidate and dependency matrix

This is the final combined developer integration candidate on `integration/us013-us021-security` (PR #98) with **BLK-01** (`#95 d9e631b`) and **TOOL-01** (`#98 299e7a6`) integrated, handed off to **QA for independent verification**. It does not merge into `main`, integrate PR #100, alter AC/WBS, enable production navigation, operate production credentials, or declare US-013/US-021 DONE.

| Dependency / Ref | Exact SHA | Status in PR #98 |
|---|---|---|
| `origin/main` (latest, incl. US-016 #99/#102/#103/#101) | `92e8d17662d380c1c511fd61d79dec94983ee7a4` | Dry-merge verified clean (`0` conflicts, tree `8b3f553042a4e2bc15aa141a2b585348e7c95101`, 264 main + 138 test files compiled) |
| `origin/main` merge base on PR #98 | `4ed896fd6e8ed79076ffcb177cf2ad098d08e209` | Includes US-016 baseline PR #99 (`2e42f51`) |
| Pre-US-016 `main` merge base | `a75c78c018e8264e9a4f0dd51f6f3c1487b6cd10` | Security stack ancestor |
| #89 production managed export | `06b5c1402a994d11ad51ae4ec013fc61eb999c44` | Ancestor via #93/#94/#96 |
| #90 approved Auth contract (immutable) | `3721957ec926f03e3a4c1799dad856b523db83a2` | Normative contract |
| #92 Dev-3 trusted Auth | `80d1a400c461e079ac188a07ff29f6182d14fd02` | Ancestor via #93/#95 |
| #93 Dev-2 persistence/HTTPS composition | `f24d52f11c12d9e13e371eb3a6e66b25044536fa` | Ancestor via #94/#95/#96 |
| #94 Dev-2 scoped desktop grants/retirement | `aac4061c87ed5a27a5eacdfdf99fe91daf8849bb` | Ancestor via #96 |
| #95 Dev-3 core/export binding (**BLK-01 fix**) | `d9e631ba9a9779afb4215aa5f93869d0e4b0b3a5` (tree `7366d24ae3c44f7596dc986e1d7d564da53cdfa6`) | Normal merge at `850139c` (previous #95 `af5433b` is ancestor); 1 test file changed (`CoreExportAuthBindingMySqlIT.java`), 0 production code changes |
| #96 Dev-2 operator isolation & scoped grants | `6601b2b0d1082a83395a3c24b4657d507ad3798e` | Included; all 9 production paths byte-identical; `src/main/java/com/bluemoon/views/ProductionModules.java` unchanged |
| #97 Dev-1 P0 security regressions | `7cf61bd95a1e3653aa3639445c59adf694736c5d` | Both non-duplicate test commits preserved (`c3cc207` `test_retired_pool_mysql.py`, `a6cc519` 2 tests in `CoreExportAuthBindingMySqlIT`) |
| TOOL-01 CLI patch-version fix on #98 | `299e7a6e2b70f8fedda0f9f0573fdc9ab4af2dc2` | Preserved (`SUPPORTED_VERSION_RE = ^8\.(0|4)\.(0|[1-9][0-9]*)$` in `tools/managed-export/test_retired_pool_mysql.py`) |
| #100 timing hardening | *Not integrated* | Explicitly excluded (separate PR, no approved requirement) |

- **Final tested code/tooling HEAD (after BLK-01 merge):** `850139cab73c64395876d2bf855f429bbbec129d`
- **Final tested code/tooling tree SHA:** `2b5514618aed94310088fe5b08c7c16efe6d35c3` (**bit-for-bit identical** to Dev-3's tested dry-merge tree `2b5514618aed94310088fe5b08c7c16efe6d35c3`, zero differences)
- **`src/main` tree SHA:** `a242e99f0096c821c5687b203c6578f25c4abe44` (**100% identical** across `50977a5`, `299e7a6`, and `850139c` — zero production code changes)
- **Source tree listing (`src`, `database`, `tools`, `pom.xml`) SHA-256:** `81fac76969f978250da81cd035f3c4a1d62db81af6dd0f9d43cf47e2d10e2ecf`
- **Core/export binding IT count:** Exactly **17 unique `@Test` cases** in `CoreExportAuthBindingMySqlIT.java` (15 from #95 including corrected BLK-01 case `failuresBetweenDbCommitAndHttpResponseReconcileCleanly` + 2 from #97 `a6cc519`).
- The subsequent handoff commit adds documentation/evidence files under `docs/verification/` only (`src/`, `database/`, `tools/`, and `pom.xml` remain byte-identical to `850139c` / tree `2b551461`).

## Verified fixes in combined tree

1. **Dev-3 BLK-01 post-commit password drop harness synchronization (`d9e631b`, merged at `850139c`):**
   - `CoreExportAuthBindingMySqlIT#failuresBetweenDbCommitAndHttpResponseReconcileCleanly` synchronizes post-commit export cleanup via `CountDownLatch` hooks (`pwCommitted`, `cleanupEntered`, `allowCleanup`, `cleanupFinished`, `holdBeforeResponse`), verifies the **durable authorization fence rejects export access immediately after DB commit and BEFORE best-effort cleanup finishes**, then deterministically completes cleanup and closes `dropServer` before the HTTP response is written.
   - Zero production code changes (`af5433b..d9e631b` touches only `CoreExportAuthBindingMySqlIT.java`).
2. **Dev-2 TOOL-01 CLI version validation fix (`299e7a6`):**
   - `tools/managed-export/test_retired_pool_mysql.py` validates `^8\.(0|4)\.(0|[1-9][0-9]*)$`, accepting MySQL 8.0.x and 8.4.x patch versions (including 8.4.13) while rejecting unsupported versions.
3. **Dev-3 mid-stream TLS close fix (`af5433b`, merged at `68be405`):**
   - `ExportHttpServer.download(...)` closes `HttpExchange` (`x.close()`) before `FixedLengthOutputStream.close()` on mid-stream abort after `sent == true`, preventing JDK 17 TLS hang across all 5 streaming revocation triggers.
4. **Dev-2 PyMySQL 1.2+ non-TLS probe fix (`ede433b`, `50977a5`):**
   - `tools/managed-export/run_auth_tests.py` and `tools/managed-export/test_operator_provision.py` explicitly force `ssl_disabled=True` on plaintext negative probes.
5. **Owner production byte-identity:** All 10 PR #95 (`d9e631b`) production paths and all 9 PR #96 (`6601b2b`) production paths are 100% byte-identical at `850139c`; `src/main/java/com/bluemoon/views/ProductionModules.java` is unchanged from #96.

## Targeted BLK-01 & current-main verification on `850139c` (tree `2b551461`)

| Executed verification at `850139c` (`dirty=False`) | Environment | Result | Notes |
|---|---|---|---|
| `mvn -o test-compile` (131 test files) | JDK 17.0.17 / Maven 3.9.9 offline | **PASS** (0 errors) | Clean compile after BLK-01 merge |
| `v4-mysql80-blk01`: `CoreExportAuthBindingMySqlIT#failuresBetweenDbCommitAndHttpResponseReconcileCleanly` | Isolated MySQL 8.0.46 TLS (`VERIFY_IDENTITY`) | **1 PASS / 0 FAIL / 0 ERR / 0 SKIP** (`24.99s`) | 55 real probes PASS; sanitized XML & `results.json` committed (`tested_head=850139c`, `tree=2b551461`) |
| `v4-mysql84-blk01`: `CoreExportAuthBindingMySqlIT#failuresBetweenDbCommitAndHttpResponseReconcileCleanly` | Isolated MySQL 8.4.0 TLS (`VERIFY_IDENTITY`) | **1 PASS / 0 FAIL / 0 ERR / 0 SKIP** (`25.53s`) | 55 real probes PASS; sanitized XML & `results.json` committed (`tested_head=850139c`, `tree=2b551461`) |
| Dry-merge compatibility with latest `origin/main` (`92e8d17`, incl. merged US-016 #99/#102/#103/#101) | Detached worktree dry-merge (`merge_tree_exit=0`, tree `8b3f553042a4e2bc15aa141a2b585348e7c95101`) | **Compile PASS** (264 main + 138 test files); Smoke rerun **35/35 PASS** (`CoreExportAuthBindingTest` 8 + `FinanceReportServiceTest` 16 + `FinanceReportGatewayAdapterTest` 3 + `FinanceReportDAOTest` 8) | Attempt 1 had 1 transient unit-test harness race at `CoreExportAuthBindingTest:747` (classified below; all 27 US-016 tests PASS on both attempts) |

## Reused verified regression evidence (source-identity justified)

Because merged code tree `2b5514618aed94310088fe5b08c7c16efe6d35c3` is **bit-for-bit identical** to Dev-3's tested dry-merge tree and `src/main` (`a242e99f0096c821c5687b203c6578f25c4abe44`) is **100% unchanged** since `50977a5` and `299e7a6`, the following prior verified matrices remain valid without unnecessary full-matrix repetition:

1. **Dev-3 BLK-01 & Export regression on exact identical tree `2b5514618aed94310088fe5b08c7c16efe6d35c3`:**
   - BLK-01 repeated test: **3/3 PASS** per version (MySQL 8.0.46 and 8.4.13).
   - Combined export regression (`CoreExportAuthBindingMySqlIT` 17 + `ManagedExportMySqlIT` 21): **38/38 PASS** per version (MySQL 8.0.46 and 8.4.13).
   - Durable authorization fence verified before cleanup; 0 production code changes.
2. **Dev-2 TOOL-01 verification (`299e7a6`):**
   - `test_retired_pool_mysql.py` CLI verified on MySQL 8.0.46 and 8.4.13 (all 3 retired physical slots terminated, uncommitted transaction rolled back; unsupported versions rejected).
3. **Dev-2 Combined Matrix at `50977a5` (identical `src/main` `a242e99f`):**
   - Combined MySQL JUnit (`v3-mysql*-export/auth/maintenance`): **109 PASS / 0 FAIL / 0 ERR / 0 SKIP** on MySQL 8.0.46 and **109 PASS** on MySQL 8.4.0 (334 real probes PASS), plus Python provisioner (**5/5 PASS** x2) and retired-pool (**1/1 PASS** x2).
   - Targeted non-DB unit + JavaFX shell (`v3-unit`): **250 PASS / 0 FAIL / 0 ERR / 0 SKIP**.
   - Unchanged legacy regression equivalence (`ff6c19d` baseline): Residence (`111`), Backup/Approved Dataset v2 (`41`), Supplemental Scoped Reports (`2`) = **154/154 PASS** on both MySQL 8.0.46 and 8.4.0.
4. **Historical transparency (preserved, excluded from current pass counts):**
   - `v2-*` (`ede433b`, PR #95 `86dd4a4`): preserved record of the previous mid-stream TLS close failure that drove Dev-3's fix `af5433b`.
   - `unit-attempt1-flake/` (`ff6c19d`): preserved transient JavaFX `ScrollPane` timing flake in `AppShellTest`, superseded by clean `unit/`, `v2-unit/`, and `v3-unit/`.
   - `mysql80-export-dev/` (`9a142d6`): pre-crash-child exploratory run.

Full sanitized JUnit XML, grants, probes, unique/repeated counts, and LF-normalized SHA-256 hashes are indexed in [combined-summary.json](evidence/combined-security/combined-summary.json).

## Findings classification

- **Product defects:** None (`0`).
- **Security defects:** None (`0`).
- **Test tooling issues (non-blocking observation):**
  - During current-`main` dry-merge smoke attempt 1, `CoreExportAuthBindingTest:747` (`failureBetweenDbCommitAndHttpResponsePreservesServerHealthAndClearsLocalClient`) hit a transient unit-test harness timing race (`postCommitHook` calls `server.close()` immediately after DB commit, racing `assertEquals(1, passwordCleanupCalls.get())` before the server handler thread runs `bridge.onPasswordCommitted`). Clean rerun passed `35/35` (8/8 `CoreExportAuthBindingTest`). Untouched in this BLK-01 merge to preserve exact Dev-3 tested tree `2b551461` and avoid unrelated scope expansion.
- **Deployment / release gates (outside developer coding scope — all remain OPEN):**
  1. **Legacy BQT provenance & import verifier:** Unavailable; legacy residence history remains fail-closed. TEST new-resident registrations and TEST-only backup dataset (`SAMPLE-TESTONLY-0900c5a`) do not substitute for real BQT or production financial approvals.
  2. **Production TLS / ACL / credential retirement & topology cutover:** Real installed MySQL principal/alternate-host/role/`PROXY`/`DEFINER`/trigger inventory, effective grant diff, admission closure, pool drain, secret/config/cache/backup retirement and rotation, production DNS/CA/hostname certificate lifecycle, Windows OS accounts & ACLs, firewall/host restrictions, verified binaries/classpath, and an independently reviewed production rollback rehearsal.
  3. **Independent QA / PO / Lead governance:** Independent QA verification of this exact combined candidate (`850139c` / tree `2b551461`) on isolated MySQL 8.0.46 / 8.4.x, real OS save-dialog/cancel/disk/DPI qualification, required CI and Lead reviews, PO acceptance, and a separate production-navigation/activation decision.

## Technical readiness verdict & QA handoff

**Verdict: COMBINED DEVELOPER TECHNICAL PASS (BLK-01 + TOOL-01 INTEGRATED) — READY FOR INDEPENDENT QA VERIFICATION.**

- QA should verify exact code/tooling HEAD `850139cab73c64395876d2bf855f429bbbec129d` (tree `2b5514618aed94310088fe5b08c7c16efe6d35c3`) or PR #98 HEAD (adds docs/evidence only under `docs/verification/`).
- **Do NOT merge #93–#98, integrate #100 without approved requirement, enable production navigation, or declare US-013/US-021 DONE** until independent QA, Lead, PO, and deployment gates are satisfied.
