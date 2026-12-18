# US-013 / US-021 combined security integration — Dev-2 (PR #98)

## Candidate and dependency matrix

This is the final combined developer integration candidate on `integration/us013-us021-security` (PR #98) handed off to **QA for independent verification**. It does not merge into `main`, alter AC/WBS, enable production navigation, operate production credentials, or declare US-013/US-021 DONE.

| Dependency / Ref | Exact SHA | Status in PR #98 |
|---|---|---|
| `origin/main` (current) | `4ed896fd6e8ed79076ffcb177cf2ad098d08e209` | Includes docs-only US-016 baseline PR #99 (`2e42f51`) |
| Pre-US-016 `main` merge base | `a75c78c018e8264e9a4f0dd51f6f3c1487b6cd10` | Security stack ancestor |
| #89 production managed export | `06b5c1402a994d11ad51ae4ec013fc61eb999c44` | Ancestor via #93/#94/#96 |
| #90 approved Auth contract (immutable) | `3721957ec926f03e3a4c1799dad856b523db83a2` | Normative contract |
| #92 Dev-3 trusted Auth | `80d1a400c461e079ac188a07ff29f6182d14fd02` | Ancestor via #93/#95 |
| #93 Dev-2 persistence/HTTPS composition | `f24d52f11c12d9e13e371eb3a6e66b25044536fa` | Ancestor via #94/#95/#96 |
| #94 Dev-2 scoped desktop grants/retirement | `aac4061c87ed5a27a5eacdfdf99fe91daf8849bb` | Ancestor via #96 |
| #95 Dev-3 core/export binding (**streaming fix**) | `af5433b1534a44007de167abd2e9d8e7f1ab5423` | Merged cleanly (`68be405`); all 10 production paths byte-identical |
| #96 Dev-2 operator isolation & scoped grants | `6601b2b0d1082a83395a3c24b4657d507ad3798e` | Included; all 9 production paths byte-identical; `ProductionModules.java` unchanged |
| #97 Dev-1 P0 security regressions | `7cf61bd95a1e3653aa3639445c59adf694736c5d` | Both non-duplicate test commits integrated (`c3cc207` `test_retired_pool_mysql.py`, `a6cc519` 2 tests in `CoreExportAuthBindingMySqlIT`) |

- **Final tested code/tooling HEAD:** `50977a58ec758d4f623f66c0f5bebf1bc4cd3a4a`
- **Final tested tree SHA:** `d0a3ce73e68e0f7879e3cf36653871d2cd20f583`
- **Source tree listing (`src`, `database`, `tools`, `pom.xml`) SHA-256:** `48ee39a7e1273cbb73e3b13ed9cc4fe0105097cb6edcdc0d824017dd1822d4d7`
- Later handoff commits add documentation/evidence only. No force-push, no duplicate integration branch, and no edits to PR #102 (US-016 DAO).

## Verified fixes in combined tree

1. **Dev-3 mid-stream TLS close fix (`af5433b`, merged at `68be405`):**
   - `ExportHttpServer.download(...)` closes `HttpExchange` (`x.close()`) before `FixedLengthOutputStream.close()` on mid-stream abort after `sent == true`, so JDK 17 `ExchangeImpl.close()` catches the incomplete-stream `IOException` and closes the underlying TLS `HttpConnection` immediately instead of hanging.
   - `CoreExportAuthBindingMySqlIT#concurrentRevokeDuringActiveMultiChunkStreamingAbortsTransfer` uses per-scenario executors, fails explicitly on `TimeoutException`, resets/uses distinct password on `CROSS_PROCESS_PASSWORD`, and verifies all **5 triggers** (`CORE_LOGOUT`, `EXPORT_LOGOUT`, `RELOGIN_MINT`, `CROSS_PROCESS_PASSWORD`, `DB_DEMOTE`) plus `ExportClient.download` mid-stream core logout and `.part` cleanup.
2. **Dev-2 PyMySQL 1.2+ non-TLS probe fix (`ede433b`, `50977a5`):**
   - `tools/managed-export/run_auth_tests.py` and `tools/managed-export/test_operator_provision.py` explicitly force `ssl_disabled=True` on plaintext negative probes (verified under PyMySQL 1.4.6 on both MySQL 8.0.46 and 8.4.0).
3. **Owner production byte-identity:** All 10 PR #95 (`af5433b`) production paths and all 9 PR #96 (`6601b2b`) production paths are 100% byte-identical at `50977a5`; `ProductionModules.java` is unchanged from #96.

## Executed combined matrix on `50977a5` (MySQL 8.0.46 & MySQL 8.4.0)

Full sanitized JUnit XML (`268` XML files, zero `<properties>` tags), grants, probes, unique/repeated counts, and LF-normalized SHA-256 hashes are indexed in [combined-summary.json](evidence/combined-security/combined-summary.json).

| Executed suite at `50977a5` (`dirty=False`) | MySQL 8.0.46 | MySQL 8.4.0 | Real probes / run (separate) |
|---|---:|---:|---:|
| Linked core/export binding (15 #95 + 2 #97 = 17, incl. all 5 streaming revoke triggers) + Managed Export ME-T01..13 (21) (`v3-mysql*-export`, `ME_LINKED_CORE_TEST=1`) | **38 PASS** / 0 FAIL / 0 ERR / 0 SKIP | **38 PASS** / 0 FAIL / 0 ERR / 0 SKIP | 55 PASS |
| Trusted Auth US-012/013 + HTTPS/TLS + own account + Audit + JavaFX `ProductionNavigationMySqlIT` (`v3-mysql*-auth`) | **51 PASS** / 0 FAIL / 0 ERR / 0 SKIP | **51 PASS** / 0 FAIL / 0 ERR / 0 SKIP | 55 PASS |
| Operator isolation + scoped desktop grants + JavaFX `ProductionNavigationMySqlIT` + approved dataset registry (`v3-mysql*-maintenance`, `--maintenance-fixture`) | **20 PASS** / 0 FAIL / 0 ERR / 0 SKIP | **20 PASS** / 0 FAIL / 0 ERR / 0 SKIP | 57 PASS |
| **Combined MySQL JUnit subtotal (on `50977a5`)** | **109 PASS / 0 FAIL / 0 ERR / 0 SKIP** | **109 PASS / 0 FAIL / 0 ERR / 0 SKIP** | **167 / server (334 total PASS)** |
| Operator provisioner DCL + `ssl_disabled=True` checks (`v3-mysql*-provision`, Python `unittest`) | **5 PASS** / 0 FAIL / 0 ERR / 0 SKIP | **5 PASS** / 0 FAIL / 0 ERR / 0 SKIP | — |
| PR #97 retired checked-out prepared pool slots + uncommitted write rollback (`v3-mysql*-retired-pool`, Python) | **1 PASS** (`3` slots `[2013,2013,2013]`, rollback=true) | **1 PASS** (`3` slots `[2013,2013,2013]`, rollback=true) | — |

- **Non-DB targeted unit + JavaFX shell regression (`v3-unit`, DB env stripped):** **250 PASS / 0 FAIL / 0 ERROR / 0 SKIP** (`*Auth*Test,*Export*Test,*Tls*Test,*Session*Test,*Role*Test,*PersonalAccount*Test,*Audit*Test,*Login*Test,AppShellTest`), including `CoreExportAuthBindingTest` (`8/8 PASS`) and JavaFX `AppShellTest` (`10/10 PASS`).
- **Unique vs. repeated executions at `50977a5`:**
  - JUnit: **468 executions = 348 unique case IDs + 120 cross-version/selector repeats**.
  - Python: **12 executions = 6 unique test methods + 6 cross-version repeats**.
- **Reused verified unchanged regressions (`ff6c19d` baseline, byte-identical source equivalence verified):** Residence (`111`), legacy Backup/Approved Dataset v2 (`41`), and Supplemental Scoped Reports (`2`) production/test sources are byte-identical between `ff6c19d` and `50977a5` (`154/154 PASS` on MySQL 8.0.46 and `154/154 PASS` on MySQL 8.4.0, preserved under `prior_ff6c19d_baseline`).
- **Historical transparency (preserved, excluded from `50977a5` pass counts):**
  - `v2-*` (`ede433b`, PR #95 `86dd4a4`): preserved record of the previous mid-stream TLS close failure that drove Dev-3's fix `af5433b`.
  - `unit-attempt1-flake/` (`ff6c19d`): preserved transient JavaFX `ScrollPane` timing flake in `AppShellTest`, superseded by clean `unit/`, `v2-unit/`, and `v3-unit/`.
  - `mysql80-export-dev/` (`9a142d6`): pre-crash-child exploratory run.

## Findings classification

- **Product defects:** None (`0`).
- **Security defects:** None (`0`).
- **Test tooling issues:** None (`0`) — PyMySQL 1.2+ `ssl_disabled=True` fix verified on PyMySQL 1.4.6 across both MySQL 8.0.46 and 8.4.0; disposable schema cleanup recommended on long-lived local test hosts to prevent `C:` disk exhaustion.
- **Deployment / release gates (outside developer coding scope — all remain OPEN):**
  1. **Legacy BQT provenance & import verifier:** Unavailable; legacy residence history remains fail-closed. TEST new-resident registrations and TEST-only backup dataset (`SAMPLE-TESTONLY-0900c5a`) do not substitute for real BQT or production financial approvals.
  2. **Production TLS / ACL / credential retirement & topology cutover:** Real installed MySQL principal/alternate-host/role/`PROXY`/`DEFINER`/trigger inventory, effective grant diff, admission closure, pool drain, secret/config/cache/backup retirement and rotation, production DNS/CA/hostname certificate lifecycle, Windows OS accounts & ACLs, firewall/host restrictions, verified binaries/classpath, and an independently reviewed production rollback rehearsal.
  3. **Independent QA / PO / Lead governance:** Independent QA verification of this exact combined candidate (`50977a5`) on isolated MySQL 8.0.46 / 8.4.0, real OS save-dialog/cancel/disk/DPI qualification, required CI and Lead reviews, PO acceptance, and a separate production-navigation/activation decision.

## Technical readiness verdict & QA handoff

**Verdict: COMBINED DEVELOPER TECHNICAL PASS — READY FOR INDEPENDENT QA VERIFICATION.**

- QA should check out exact code/tooling HEAD `50977a58ec758d4f623f66c0f5bebf1bc4cd3a4a` (tree `d0a3ce73e68e0f7879e3cf36653871d2cd20f583`) or PR #98 HEAD (adds docs/evidence only) and execute independent verification on isolated disposable MySQL 8.0.46 and 8.4.0 TEST instances using fresh scratch directories.
- **Do NOT merge #93–#98, enable production navigation, or declare US-013/US-021 DONE** until independent QA, Lead, PO, and deployment gates are satisfied.
