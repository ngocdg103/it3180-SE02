# US-013 / US-021 combined security integration — Dev-2

## Candidate and provenance

This is an executable combined integration candidate for independent QA/PO review, not a feasibility report. It does not merge the stack into main, alter AC/WBS, enable production navigation, operate production credentials or declare US-021 DONE.

| Ref fetched before integration | Exact SHA |
|---|---|
| origin/main | a75c78c018e8264e9a4f0dd51f6f3c1487b6cd10 |
| #89 production managed export | 06b5c1402a994d11ad51ae4ec013fc61eb999c44 |
| #90 approved Auth contract (read from its immutable document) | 3721957ec926f03e3a4c1799dad856b523db83a2 |
| #92 Dev-3 trusted Auth | 80d1a400c461e079ac188a07ff29f6182d14fd02 |
| #93 Dev-2 persistence/HTTPS composition | f24d52f11c12d9e13e371eb3a6e66b25044536fa |
| #94 scoped desktop grants/retirement | aac4061c87ed5a27a5eacdfdf99fe91daf8849bb |
| #95 Dev-3 core/export binding | d2ba6bc7e73f8b4e959ea0d0bafcbea8b750cb9d |
| #96 protected maintenance/scoped regressions | 6601b2b0d1082a83395a3c24b4657d507ad3798e |

Created branch `integration/us013-us021-security` and worktree `.worktrees/us013-us021-combined` from #96. Merge `4aa8b09602c35d1bc3475ab5c6e9d9de3e9286a5` has parents #96 and #95, with no conflict. Both owner histories are preserved. #95 production Auth/export files are byte-identical to #95; #96 operator/residence/grants production changes are retained. No owner branch was edited or force-pushed.

The final tested code/tooling commit is **ff6c19dd4c4625230a1f4fe80e04a8a7118fa6f6**, tree **542cf1c70d2402af52827f45cfb3116bcd92c1e8**. Later handoff commits add documentation/evidence only. An additional detached MySQL-8.0 test worktree at this exact SHA uses its own Maven target and fresh schemas; its evidence is copied byte-for-byte into this handoff. No previous #95/#96 standalone PASS is counted as a combined result.

Preflight archived modified/untracked US-013/US-021 work and status/patch inventories at `.tools/resume-snapshots/combined-preflight-20261217-234124.zip`. The two untracked US-021 regression evidence directories and owner worktrees were preserved. The archive is local, outside tracked deliverables; it contains no production configuration.

## Integration work and contract review

`run_auth_tests.py` now supports `--export-binding --evidence-group combined-security`. It stages fresh owned TEST source/store schemas, real limited runtime identities, MySQL VERIFY_IDENTITY trust, loopback HTTPS material and a server-only fingerprint key. Secrets and unsanitized environment/JUnit properties remain outside the workspace. It records each case identity and outcome so unique tests can be separated from repeated executions.

The existing ME-T01..ME-T13 assertions (and later ME cases) remain intact. `ME_LINKED_CORE_TEST=1` changes only the TEST composition: production core login and mint supply the export token; `ExportAuth` receives the real durable core-fence connection; HTTPS test servers receive the production core service. Crash-boundary child processes also use core mint and the durable fence. This closes a test-composition gap in which an otherwise combined source tree could still exercise only the legacy three-argument ExportAuth constructor. The first exploratory 8.0 run at `9a142d6` is retained but excluded from final totals; final export runs include the child-process follow-up at `ff6c19d`.

Reviewed against the immutable #90 contract:

- ADMIN, ACCOUNTANT and RESIDENT retain core login and own-account access. `/auth/export-session` independently requires staff; denying RESIDENT mint does not revoke the resident core session. Allowlisted wire fields derive actor, role, original login ID and credential stamp on the server. No desktop SessionContext/hash is backend authority and no JDBC Auth fallback is introduced.
- Core expiry is not changed to the export eight-hour TTL. Logout targets the initiating core login. Password mutation updates hash/version/audit and revokes the initiating core row in one source transaction; other accepted core processes retain their contract behavior while the old export credential stamp loses payload authority.
- Source account mutation locks `users FOR UPDATE` before `core_sessions FOR UPDATE`. Export guard locks `users FOR SHARE` before `core_sessions FOR SHARE` and holds these locks through the protected commit/unsent chunk. Managed-store and source connections remain distinct; the source mutation commits before best-effort managed-session cleanup. Logout locks only its core row and commits before invoking the managed cleanup hook. The concurrency tests exercise these paths; this is not proof of every possible schedule.
- Mint verifies the original core login/epoch/stamp before and after managed publication. Per-request and per-chunk/commit checks use durable source state. Cleanup-hook success is not required for the fence. Restart changes the backend epoch and cannot resurrect a cached or revoked identity. Used login IDs cannot be reminted to adopt earlier artifacts.
- Desktop grants are unchanged from #96: no users/core_sessions/managed-store rights, DDL, role/grant authority or raw source-audit INSERT. Backup and residence mutation use separate provisioned operator credentials and authoritative core actor resolution. Legacy BQT provenance stays unavailable/fail-closed; newly registered TEST residents do not substitute for real BQT evidence.

No Dev-3-owned Auth service/handler/interface/export implementation was changed after merging #95. Any failing owner-code scenario must be handed back with exact class/method, fixture and immutable SHA; independent suites continue separately. Test/harness changes here are Dev-2 integration work.

## Executed matrix

Final results, exact per-run tree, selectors, grants, negative probes, sanitized JUnit XML, unique/repeated case counts and canonical artifact hashes are indexed in [combined-summary.json](evidence/combined-security/combined-summary.json). Only executions at `ff6c19d` qualify for the final matrix. The initial candidate is identified separately.

| Executed suite at `ff6c19d` (JUnit unless stated) | MySQL 8.0.46 | MySQL 8.4.0 | Probes per run (separate) |
|---|---:|---:|---:|
| Linked core/export binding + Managed Export (`CoreExportAuthBindingMySqlIT,ManagedExportMySqlIT`, `ME_LINKED_CORE_TEST=1`) | 28 PASS / 0 FAIL / 0 ERROR / 0 SKIP | 28 PASS / 0 FAIL / 0 ERROR / 0 SKIP | 55 |
| Protected maintenance + scoped desktop grants + navigation + approved registry | 20 PASS / 0 FAIL / 0 ERROR / 0 SKIP | 20 PASS / 0 FAIL / 0 ERROR / 0 SKIP | 57 |
| Auth US-012/013 + HTTPS/TLS + own account + Audit/navigation | 51 PASS / 0 FAIL / 0 ERROR / 0 SKIP | 51 PASS / 0 FAIL / 0 ERROR / 0 SKIP | 55 |
| Residence history/completion/head reconciliation/candidates | 111 PASS / 0 FAIL / 0 ERROR / 0 SKIP | 111 PASS / 0 FAIL / 0 ERROR / 0 SKIP | 55 |
| Legacy backup/restore + approved dataset v2 (`--legacy-fixture-admin`) | 41 PASS / 0 FAIL / 0 ERROR / 0 SKIP | 41 PASS / 0 FAIL / 0 ERROR / 0 SKIP | 55 |
| Supplemental US-015/US-020 scoped report factories | 2 PASS / 0 FAIL / 0 ERROR / 0 SKIP | 2 PASS / 0 FAIL / 0 ERROR / 0 SKIP | 57 |
| **MySQL JUnit subtotal (6 suites per server)** | **253 PASS / 0 FAIL / 0 ERROR / 0 SKIP** | **253 PASS / 0 FAIL / 0 ERROR / 0 SKIP** | **334 / server (668 total)** |
| Operator provisioner failure checks (Python `unittest`, separate from JUnit) | 5 PASS / 0 FAIL / 0 ERROR / 0 SKIP | 5 PASS / 0 FAIL / 0 ERROR / 0 SKIP | — |

- **Independent non-DB full unit/UI suite (`-Dtest=*Test`, DB environment removed, at `ff6c19d`):** **963 PASS / 0 FAIL / 0 ERROR / 1 SKIP (964 total)**. The single skip is the pre-existing conditional `ResidenceChangeUiTest.screenshot` (optional `bluemoon.evidence` system property unset). An initial automated `*Test` attempt hit a transient JavaFX `ScrollPane` layout-pulse timing `NullPointerException` in `AppShellTest.loginModuleHomeLogoutPreserveSceneAndReleaseListeners`; that run is preserved in `unit-attempt1-flake/` and excluded from final totals, while standalone `AppShellTest` (10/10 PASS) and the clean full `*Test` rerun in `unit/` both passed with 0 failures and 0 errors on the identical immutable tree `542cf1c70d2402af52827f45cfb3116bcd92c1e8`.
- **Unique vs. repeated executions (indexed in `combined-summary.json`):**
  - JUnit: **1,470 total executions = 1,203 unique case IDs + 267 repeat executions** (cross-version MySQL 8.0.46/8.4.0 runs and overlapping selectors across suites; repetitions are not counted as distinct scenarios).
  - Python operator provisioner: **10 total executions = 5 unique test methods + 5 cross-version repeats**.
- **Excluded runs (preserved and hashed in `combined-summary.json`):** `mysql80-export-dev` (28/28 PASS at `9a142d6`, before linked crash-child follow-up `ff6c19d`) and `unit-attempt1-flake` (962 PASS / 0 FAIL / 1 ERROR / 1 SKIP at `ff6c19d`, superseded by the clean `unit/` rerun).
- **Owner immutability and source-tree verification:** All 10 PR #95 production paths (`src/main`, `database`) and all 9 PR #96 production paths are byte-identical to their owner PR heads at `ff6c19d`. `ProductionModules.java` is unchanged from #96. Source tree listing (`src`, `database`, `tools`, `pom.xml`) SHA-256: `66662b620399569dc31048d8e811a015c3b19316e705ee0f87351f0e066cf1aa`.

Core-binding cases cover three-role login/mint, resident-core preservation, TTL separation/login-ID non-resurrection, logout/relogin, password changes during multi-chunk download, backend restart, login/logout/mint/commit races and demoted/locked/forged identities. The linked ME suite covers original ME-T01..13 plus crash checkpoints, rollback/audit failures, UNKNOWN/idempotency, quotas/concurrency, TTL/cleanup, ownership, revocation before and between chunks, digest tampering, source invariance and real HTTPS/JavaFX/off-FX paths. Nested race trials and SQL probes are not counted as extra JUnit test methods.

Each DB group uses independent newly created TEST schemas because legacy residence/backup regressions own destructive fixture lifecycle. Fixture administration is labelled separately and is never evidence of a desktop/runtime grant. Retirement/rollback/re-forward operates only randomly generated TEST identities and preserves the sentinel hash/version/audit and revoked fence. Generated identities are locked after child processes exit. Raw probe execution counts remain separate from JUnit and Python totals.

## Reproduction

On dedicated disposable MySQL 8.0.46 and 8.4.0 loopback servers with SAN-verified CA material, invoke from the exact code SHA. Use a new protected scratch directory and evidence label for every invocation. For example:

```powershell
python tools/managed-export/run_auth_tests.py --port <test-port> --ca <ca.pem> --scratch <new-private-directory> --tools <jdk-maven-root> --label <new-label> --evidence-group combined-security --desktop-migration --export-binding --selector CoreExportAuthBindingMySqlIT,ManagedExportMySqlIT
```

Use separate invocations for:

- `TrustedMaintenanceMySqlIT,ScopedDesktopGrantsMySqlIT,ProductionNavigationMySqlIT,ApprovedDatasetRegistryTest` with `--maintenance-fixture`.
- `Dev2TrustedAuthMySqlIT,TrustedAuthBackendAndRemoteTest,DatabaseTlsTest,AuthMySqlIT,PersonalAccountMySqlIT,PersonalAccountServiceMySqlIT,AuditLogMySqlIT,ProductionNavigationMySqlIT`.
- `ResidenceMySqlIT,ResidenceCompletionMySqlIT,ResidenceHeadReconciliationMySqlIT,ResidenceCandidatesMySqlIT`.
- `BackupRestoreMySqlIT,ApprovedDatasetV2MySqlIT` with `--legacy-fixture-admin`; this grants fixture setup/teardown authority only, never service authority.
- `SupplementalScopedReportsMySqlIT` with `--maintenance-fixture`.

Run `tools/managed-export/test_operator_provision.py` with the explicit ME_OPERATOR_PROVISION_TEST/PORT/CA TEST configuration on each server. Run `mvn -o -Dtest=*Test test` once independently with MySQL enable flags and DB configuration removed. A raw private environment is not part of the handoff; never commit it or pass secrets as CLI arguments.

## QA/PO handoff and deployment limits

**Technical gate verdict: COMBINED DEVELOPER TECHNICAL PASS — independent QA/PO review and production deployment activation remain pending.** At immutable commit `ff6c19dd4c4625230a1f4fe80e04a8a7118fa6f6` (tree `542cf1c70d2402af52827f45cfb3116bcd92c1e8`), all 12 real-MySQL JUnit suites (253/253 PASS on MySQL 8.0.46 and 253/253 PASS on MySQL 8.4.0, including linked core/export and crash-child boundary checks), both real-MySQL Python operator provisioning suites (5/5 PASS per server), all 668 recorded negative/TLS/retirement probes, and the independent non-DB `*Test` suite (963 PASS / 0 FAIL / 0 ERROR / 1 expected conditional SKIP) passed with all PR #95 and PR #96 production paths byte-identical and `ProductionModules.java` unchanged.

These are developer executions on isolated loopback TEST systems, not independent QA/PO acceptance or permission to activate production. Remaining gates:

- Real installed principal/alternate-host/role/PROXY/DEFINER/trigger inventory, effective grant diff, admission closure, pool drain, installed secret/config/cache/backup retirement and rotation, with an independently reviewed production rollback rehearsal.
- Deployed HTTPS/MySQL DNS/CA/hostname and certificate lifecycle, backend/routine-owner secrets, OS accounts and Windows ACLs, firewall/host restrictions, verified binaries/classpath and protected operator distribution. Script-created TEST credentials do not prove those properties.
- Real legacy BQT provenance/import verifier; production residence history for unverified legacy residents remains blocked. The approved backup dataset is TEST-only; no production/financial sample approval is inferred.
- Independent OS save-dialog/cancel/disk behavior and visual/DPI qualification, real deployment load/sizing/monitoring and retention. Automated JavaFX and TEST filesystem checks are limited to their executed paths.
- Required CI/reviews, Lead review of the combined immutable code/schema/tooling, QA/PO acceptance and a separate production-navigation/activation decision. This Draft candidate does not merge #89/#92/#93/#94/#95/#96 or declare US-021 DONE.
