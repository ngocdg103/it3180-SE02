# Dev-2: remaining desktop grants gaps

Baseline: #94 `aac4061c87ed5a27a5eacdfdf99fe91daf8849bb`, stacked on #93/#90/#89. No merge, AC/WBS edit, production credential operation, navigation activation or US-021 DONE claim.

## Interrupted-session recovery (2026-12-17)

Fetched origin/main and PR heads #89/#90/#92/#93/#94 before editing. Main remains `a75c78c018e8264e9a4f0dd51f6f3c1487b6cd10`; #93 is `f24d52f11c12d9e13e371eb3a6e66b25044536fa`, #94 is `aac4061c87ed5a27a5eacdfdf99fe91daf8849bb`. All are unchanged from the supplied baseline. The interrupted branch was `fix/dev2-remaining-grants-gaps` at `c172e9b72ba689f90b7f1b5f319a3b2ec322e21b`, two unpushed commits above #94 (`3961d11`, `c172e9b`). There were no staged changes; the report, historical-report link and sanitized test evidence were still uncommitted.

The initial modified/untracked US-013 and US-021 files and tracked patch were archived outside tracked source at `.tools/resume-snapshots/us013-us021-20261217-231728.zip` before edits. All US-013/US-021 worktrees were inventoried without reset, clean, rebase or checkout replacement. US-021 production remains exactly #89 `06b5c1402a994d11ad51ae4ec013fc61eb999c44`; no unpushed production commits. The detached US-021 regression worktree remains at `4fa181e5969f96d0e0ca62e9df5976a9abe9e01b` with its existing `final84/` and `final-matrix84/` evidence untracked and preserved. No managed-export implementation was rewritten.

Completed inherited evidence was retained: maintenance/scoped and residence on both versions, plus backup on 8.0. The interrupted `gaps-confirm80-auth` has no final result and is excluded; its eight generated fixture identities were locked and their pools terminated during recovery (see `recovery.json`). A fresh independent Auth fixture replaced that run. No #94 882-case unit rerun or US-021 feasibility rerun was performed.

Resume found a partial-DCL defect in the new operator provisioner. `6d8688988b6b32cfc89b56112b35f4da39fb8325` creates identities locked, completes both sets of grants and exclusively publishes/fsyncs the private secrets file before enabling accounts. An exception relocks all identities created by that invocation, leaving any pre-existing colliding identity unchanged. Five real-MySQL tests per version cover second-user collision, exclusive-file failure, injected failure after the first unlock, successful scoped TLS credentials, and missing-CA rejection. DCL is nontransactional: a lost administrative connection still requires operator inventory/reconciliation; this does not qualify production recovery or Windows ACLs.

## Implemented boundary

Desktop grants are **unchanged** from #94. `desktop-grants.json` changes only the explanatory routing/blocker text. Desktop still has zero users/core_sessions/managed-store privileges and no DDL, role grants, direct source-audit INSERT or residence-event/evidence/request mutation. No credential escalation is used to make desktop regression pass.

`TrustedMaintenanceMain` is a separate console program for the protected operator host. It authenticates through the real MySQL trusted core repository/service with a fresh process epoch and destroys its session on exit. It reads the password from the console, never arguments or files. Database connections come only from explicit protected operator environment configuration, with VERIFY_IDENTITY validated before startup. There is no desktop configuration inheritance, server secret in a desktop bundle or production UI registration.

`TrustedMaintenanceOperator` composes existing services with live core-bearer authorization and server-derived audit actor. It never reads or modifies desktop SessionContext. A forged desktop ADMIN cannot authorize it; an authentic ADMIN is unaffected by a forged local RESIDENT cache. Every residence transaction rechecks the same authoritative actor before commit; backup intent/result audit also rechecks the required permission. Logout and role changes deny previously captured service handles.

### Backup/restore SQL inventory

Inspection found **no runtime CREATE/DROP/ALTER** in BackupRestoreService. DDL belongs to offline fixture/schema staging. The actual dependencies are:

- Source: SELECT approved dataset tables, including users; SELECT marker/metadata; INSERT source audit.
- Target: SELECT/INSERT each pre-created restore table, including placeholder-only users; SELECT marker/metadata. No UPDATE/DELETE/DDL or managed/core store access.
- Existing guards remain: ADMIN permission; TEST environment; exact trusted connected catalog; SAMPLE/RESTORE_TARGET markers; source and target identity differ; tracked approved dataset provenance and actual checksums; clean compatible target; transactional insert/re-read/checksum before commit; redacted passwords; durable STARTED/SUCCESS/FAILED audit.

These rights live in a **separate operator backup principal**, never the desktop or Auth runtime. `operator_provision.py` requires three distinct source/target/residence catalogs, backup TEST names, pre-existing base tables/markers, a new globally unique principal, verified TLS and no mandatory roles. INSERT triggers on backup schemas are refused. The operator process cannot create a restore database/schema; the offline migration operator must stage it.

The existing approved dataset `SAMPLE-TESTONLY-0900c5a` is rebuilt from its exact tracked commit/recipe. The registry, approval reference and checksums are not changed. This approved sample contains empty financial tables; it does not become approval of arbitrary financial or real resident data. Existing financial backup tests remain separately labelled TEST mechanism evidence.

### Residence SQL inventory

ResidenceDAO/ResidenceCompletionDAO/ResidenceReconciliation write residents' household/head fields, append residence_changes and append idempotency requests, with same-connection business audit. Household/resident locks serialize writers. ResidenceTimeline and idempotency reads now use FOR SHARE for immutable event/request rows, avoiding UPDATE rights on append-only history. Original event rows remain immutable; corrections append linked records and revalidate reconciliation/version confirmations.

These operations use a **separate operator residence principal**: SELECT apartments/households/residents/events/evidence/requests; column INSERT residents/events/requests; UPDATE only residents(ma_ho,quan_he_chu_ho), and households(ngay_nhan_nha) solely to permit the existing FOR UPDATE household serialization lock; EXECUTE only the checked business audit procedure. No users/core_sessions/managed-store grants, event UPDATE/DELETE, evidence INSERT, DDL or grant option. Provisioning rejects unreviewed INSERT triggers on writable residence objects and validates the business audit capability/version triggers through the existing guard.

The operator exposes the existing ResidenceService contract with authoritative RBAC. Its baseline verifier is deliberately UNAVAILABLE. Legacy residents without verified BQT evidence remain blocked; no synthetic evidence, automatic baseline, guessed prior status or relabelled TEST proof is introduced. Positive integration tests create genuinely new TEST residents through register(), whose first event legitimately has NOT_REQUIRED_NEW_RESIDENT provenance. Existing inherited residence regressions keep their explicitly synthetic mechanism fixtures and are not presented as BQT acceptance.

### Migration compatibility repair

#94 appended its audit procedure to `us019_audit_log.sql`, which is part of the checksum-pinned approved sample recipe. This follow-up restores that historical migration byte content and places the capability in additive `us019_desktop_audit.sql`. Provisioning and the one affected legacy fixture apply the additional migration. Old assertions, tracked registry, approved recipe and file-hash assertions are unchanged. Existing installations can apply the new migration after the historical one; the same routine body is verified before any EXECUTE grant. A substituted body is refused rather than silently replaced.

## Operator execution and provisioning

On the offline migration host, pre-stage the approved SAMPLE, clean RESTORE_TARGET and current residence/core source. Run:

```powershell
python tools/managed-export/operator_provision.py --host <db-host> --port <port> --source <sample_test> --target <restore_test> --residence <app-source> --prefix <new-prefix> --ca <verified-ca> --secrets <new-private-file>
```

New identities remain locked while grants and private-file publication are pending; failed provisioning leaves the created identities locked and reports no success. A partial file may remain for protected operator inspection. No existing principals or managed ledgers are recreated. Keep the result only on the protected operator host with reviewed OS ACLs; never pass it to desktop_bundle.py. Configure ME_CORE_URL/USER/PASSWORD, BM_OPERATOR_SOURCE_URL/USER/PASSWORD, BM_OPERATOR_TARGET_URL/USER/PASSWORD and BM_OPERATOR_RESIDENCE_URL/USER/PASSWORD. All JDBC URLs require VERIFY_IDENTITY; install trusted CA material. Configure the unchanged BackupPolicy TEST/catalog/registry settings.

Launch `com.bluemoon.config.TrustedMaintenanceMain` with the deployed Java classpath, using one command:

- `backup <operator-directory>` or `restore <operator-directory>`.
- `residence-history <resident-id>`; `residence-record <resident-id> <event> <ISO-date>` for events requiring no additional fields.
- `residence-register <operator-properties-file>`: exact fields request, household, name, birth, gender, cccd, relation, date, event. No actor/role/provenance fields are accepted.
- `residence-correct <event-id> <event> <ISO-date> <source-household> <target-household>`: server computes before/after, operator explicitly confirms each household and chooses an eligible head if necessary. The service revalidates snapshots under locks. More complex forms remain available through the protected operator service contract; no UI activation is implied.

CLI interaction/OS distribution is not independently qualified by JUnit. Error output is generic and never prints credentials or bearer tokens. Maintenance tooling is not a general-purpose desktop SQL tunnel.

## Verification

Module status applies only to the executed paths indexed below, not independent acceptance or production activation:

| Module/path | Status and evidence scope |
|---|---|
| Approved TEST backup/restore through protected operator | PASS: real tracked registry/recipe, per-table operator credentials, round trip/checksums/redaction, ADMIN and audited results; direct desktop calls refuse |
| Residence history for newly registered residents through operator | PASS: register/read/record/correction, immutable originals, concurrent idempotent replay, rollback on audit failure, authoritative RBAC and role/logout denial |
| Legacy resident BQT baseline/import | BLOCKED: real provenance/verifier unavailable; claims and writes fail closed, no synthetic substitution |
| Scoped #94 modules/navigation factories | PASS for existing scoped regression paths: fees, household/resident, billing/receipts/debt/notice, US-010, Auth/account and Audit |
| Unregistered US-015 statistics and US-020 contribution-report factory data paths | PASS for scoped JDBC reads, staff access, resident/logout denial and incomplete-provenance handling; no UI/navigation activation or independent GUI qualification |
| Production desktop residence/backup UI activation | BLOCKED/unactivated; supported execution is the protected operator host; no new navigation |
| Untested module/OS/deployment behavior | No PASS claim; independent deployment/QA gates below |

| Executed suite (JUnit unless stated) | MySQL 8.0.46 | MySQL 8.4.0 |
|---|---:|---:|
| Protected maintenance + scoped modules + production navigation + approved registry | 20 PASS / 0 FAIL / 0 ERROR / 0 SKIP | 20 PASS / 0 FAIL / 0 ERROR / 0 SKIP |
| Residence history/completion/head reconciliation/candidates | 111 PASS / 0 FAIL / 0 ERROR / 0 SKIP | 111 PASS / 0 FAIL / 0 ERROR / 0 SKIP |
| Legacy backup/restore + approved dataset mechanism regression | 41 PASS / 0 FAIL / 0 ERROR / 0 SKIP | 41 PASS / 0 FAIL / 0 ERROR / 0 SKIP |
| Auth US-012/013 + HTTPS/TLS + own account + Audit/navigation | 51 PASS / 0 FAIL / 0 ERROR / 0 SKIP | 51 PASS / 0 FAIL / 0 ERROR / 0 SKIP |
| Supplemental US-015/US-020 report factories | 2 PASS / 0 FAIL / 0 ERROR / 0 SKIP | 2 PASS / 0 FAIL / 0 ERROR / 0 SKIP |
| New Python provisioner failure checks (separate from JUnit) | 5 PASS / 0 FAIL / 0 ERROR / 0 SKIP | 5 PASS / 0 FAIL / 0 ERROR / 0 SKIP |

The five JUnit suites execute 225 cases per server, with overlapping navigation cases; these are executions, not 225 distinct user scenarios. Existing completed residence and backup80 runs are retained at `c172e9b`; Java/schema/test source and pom.xml are byte-identical to `6d86889`. The provisioning repair changes Python only; it is covered by both real-MySQL Python runs and new maintenance runs on each server. The manifest records the exact SHA and tree per invocation. Raw SQL, TLS and retirement/rollback/re-forward probes run separately before each selected JUnit invocation, with every denial recorded individually; probe records are not added to JUnit counts.

The additional report-factory suite uses the actual provisioned desktop identity with existing grants. It registers a genuinely new TEST resident through the protected operator, verifies the US-015 production service factory returns that resident to staff, then adds an unverified legacy resident and verifies INCOMPLETE_DATA even through a filter for the verified household. It creates/records a TEST contribution with the scoped service and verifies the US-020 production gateway's exact totals/details. Both deny RESIDENT and logged-out callers. This is factory/data-path regression, not live module/GUI or production navigation acceptance. The added test is pinned to `1486586`; pre-existing production Java/schema and previous test sources remain unchanged.

Changed-area unit/UI/audit regression at `6d86889`: **39 PASS / 0 FAIL / 0 ERROR / 1 SKIP (40 total)**, selector `BackupPolicyTest,ApprovedDatasetRegistryTest,ResidenceSyntheticBoundaryTest,ResidenceChangeUiTest,SessionAuditTrailTest`. The one existing conditional `ResidenceChangeUiTest.screenshot` requires optional `bluemoon.evidence`; it was not enabled. No screenshot/visual-layout acceptance is claimed. This targeted run is separate from #94's retained 882/882 baseline.

Machine-readable final matrix, exact tested SHA/tree, manifest hashes, sanitized grants, individual SQL/TLS/retirement probes and JUnit reports: [gaps-summary.json](evidence/us013-trusted-auth/gaps-summary.json). Each run uses fresh isolated fixtures; no previous feasibility suite is rerun. Earlier failed development runs are preserved and excluded from final passes.

The new integration suite uses the exact provisioned desktop for direct backup/restore refusals and raw negative SQL; provisioned backup/residence identities for actual protected operations; the real limited core repository for authentication. Operator credentials never replace desktop credentials in the existing scoped module/navigation regression.

Legacy backup harnesses create/drop their own databases/users. Their runner explicitly labels a separate TEST setup/teardown administrator; the service identities remain limited and unchanged. The administrator is not a runtime identity or evidence of desktop privilege compatibility, and is locked after the run. No old assertion is weakened: the only old-test edit adds the new additive migration to fixture setup.

Reproduction on each MySQL TEST server, with a new private scratch directory/label per run:

```powershell
python tools/managed-export/run_auth_tests.py --port <port> --ca <ca> --scratch <new-private-dir> --tools <jdk-maven-root> --label <label> --desktop-migration --maintenance-fixture --selector TrustedMaintenanceMySqlIT,ScopedDesktopGrantsMySqlIT,ProductionNavigationMySqlIT,ApprovedDatasetRegistryTest
python tools/managed-export/run_auth_tests.py --port <port> --ca <ca> --scratch <new-private-dir> --tools <jdk-maven-root> --label <label> --desktop-migration --legacy-fixture-admin --selector BackupRestoreMySqlIT,ApprovedDatasetV2MySqlIT
python tools/managed-export/run_auth_tests.py --port <port> --ca <ca> --scratch <new-private-dir> --tools <jdk-maven-root> --label <label> --desktop-migration --selector ResidenceMySqlIT,ResidenceCompletionMySqlIT,ResidenceHeadReconciliationMySqlIT,ResidenceCandidatesMySqlIT
```

The provisioner failure suite is independently reproducible against each disposable loopback TEST server:

```powershell
$env:ME_OPERATOR_PROVISION_TEST = '1'
$env:ME_OPERATOR_TEST_PORT = '<test-port>'
$env:ME_OPERATOR_TEST_CA = '<SAN-verified-ca.pem>'
python tools/managed-export/test_operator_provision.py
```

This suite creates new isolated schemas/principals and locks its generated identities in teardown. It uses TEST administration solely for fixture staging and verifies actual limited credentials for the positive/negative runtime checks. Supply TEST administration through protected environment configuration; never pass secrets in command-line arguments or evidence.

Use the Auth/US-013/Audit selector from #94's report in another fresh fixture. Run `SupplementalScopedReportsMySqlIT` with `--desktop-migration --maintenance-fixture` in another fresh fixture to reproduce the supplemental factory checks. Probe counts are recorded separately from JUnit executions; inherited cases and repeated navigation tests are not falsely counted as unique scenarios.

## Remaining BLOCKED / deployment gates

- Real legacy BQT baseline provenance and reviewed import/verifier remain unavailable. Those residents cannot mutate residence history. TEST new-resident success and synthetic legacy regression do not replace BQT evidence.
- Production desktop navigation/remote UI integration remains unactivated. The delivered supported maintenance route is the protected operator process, not a desktop database grant or generic remote SQL endpoint.
- Actual topology, installed identities/alternate-hosts/roles/PROXY/DEFINER inventory, installed secret/config/cache/backup retirement and operator-secret OS ACLs/host restrictions remain to be reviewed and executed by deployment owners.
- Deployed HTTPS/MySQL CA/hostname, firewall, routine-owner lifecycle, verified operator binaries/classpath, console/filesystem behavior, maintenance admission controls and production rollback/smoke require qualification.
- The fetch discovered Dev-3's separate Draft [PR #95](https://github.com/ngocdg103/it3180-SE02/pull/95), `d2ba6bc7e73f8b4e959ea0d0bafcbea8b750cb9d`, containing a core/export-binding candidate above #93. It is not in this #94-based branch or this matrix. This is now a combined-baseline integration/review gate, not a claim that no upstream implementation exists. No Dev-3 Auth service/handler/interface/export files were changed or merged here. Independent QA/PO/Lead review, CI and release decisions remain required. No US-021 DONE declaration.
