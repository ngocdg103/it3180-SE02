# Dev-2 P0 desktop grants and credential migration

Historical #94 evidence. The protected backup/residence operator follow-up and current remaining gates are documented in [remaining grants gaps](dev2-p0-remaining-grants.md). Counts and limitations below retain their original baseline meaning.

Date: 2026-12-17 (Asia/Ho_Chi_Minh). Baseline: #93 `f24d52f11c12d9e13e371eb3a6e66b25044536fa`; approved boundary #90. This follow-up addresses the incomplete desktop provisioning gate; it does not repeat the US-021 feasibility or claim release acceptance.

## Code and effective privilege manifest

Production code/provisioning: `acb5f5a`; final test source: `3701bad`. Each immutable result JSON records its tested commit, tree, dirty flag, manifest SHA-256, actual SHOW GRANTS, SQL denials and JUnit counts. Final delivery HEAD adds documentation and sanitized evidence only.

Authoritative machine-readable manifest: [desktop-grants.json](../../database/managed-export/desktop-grants.json). Every INSERT/UPDATE is column-scoped. No schema/global grant, DELETE, DDL, GRANT OPTION, FILE, account administration or role grant. `users`, `core_sessions` and every managed-store object have **zero desktop privileges**. SELECT is table-scoped on the listed non-auth base tables; provisioning rejects views and unreviewed triggers on writable objects. Mandatory roles and pre-existing principal names are refused.

Inventory is based on `ProductionModules.createModules`, each registered module factory, DAO SQL and the accepted isolated US-010 factory. No registrations or navigation flags changed.

| Supported path | SQL dependencies and authority | Scoped evidence |
|---|---|---|
| Household/apartment | SELECT + allowed INSERT/UPDATE on apartments/households; no code changes/deletion | Create, update, lookup, transaction rollback on audit failure |
| Resident create/update/search through household | SELECT + allowed INSERT/UPDATE on residents; SELECT residence_changes/baseline evidence for update preconditions; no version/identity writes | Add household head, name update with optimistic version trigger, search. Baseline is explicitly synthetic operator-only test setup |
| US-005 fee types | SELECT; INSERT named business columns; UPDATE mutable descriptive/status columns | Create with initial rate, rename, deactivate, audit; denied code rewrite/delete |
| US-006 fee rates | SELECT; INSERT business columns only | Initial rate and later effective rate/history; denied UPDATE |
| Billing | SELECT/column INSERT billing_periods, invoices, invoice_lines; UPDATE only period counts/total and invoice payment/status | Generate stored monthly snapshots, actual users FK without users privileges |
| Receipt | SELECT/column INSERT phieu_thu; SELECT/column INSERT + UPDATE(so_du) apartment_credit; invoice payment/status UPDATE | Record/history, concurrent same-request replay gives one receipt/audit, surplus credit |
| Debt | SELECT existing billing/household/resident tables | Actual loadPeriod plus scoped production screen factory |
| Notice | SELECT billing snapshots/residents; bounded audit capability | Build notices, export actual HTML with durable STARTED/SUCCESS audit; scoped production screen factory |
| Audit | SELECT audit_logs; EXECUTE append_desktop_audit for business events only | Read/search, business audit, same-transaction failure rollback; direct insert/update/delete and protected action calls refused |
| US-010 (accepted isolated component) | SELECT/column INSERT contribution_campaigns/contributions; household lookup | Production factory create campaign, record, idempotent replay, audit; UPDATE/DELETE denied. No navigation added |
| US-012/013 | No desktop SQL on users; HTTPS adapters -> separate core identity | Three-role login/profile, password change, logout/relogin; wider existing Auth/account regression separately |

Receipt intent reads now use FOR SHARE. The invoice remains FOR UPDATE; unique request IDs and the same business transaction remain intact. This removes the need for UPDATE authority on immutable receipts. MySQL documents that FOR UPDATE needs additional write/lock authority, whereas FOR SHARE needs only SELECT on both tested versions: [MySQL locking reads](https://dev.mysql.com/doc/refman/8.0/en/innodb-locking-reads.html).

### Audit capability and limits

The additive/rerunnable `us019_audit_log.sql` installs `append_desktop_audit` with an exact static INSERT SELECT and an allowlist of business actions/roles/outcomes. No dynamic SQL, users access, managed-store access or transaction control. Provisioning checks the exact body/security mode and approved writable triggers before granting only this procedure's EXECUTE. Unknown or substituted DEFINER routines/triggers fail provisioning. The offline migration identity owns the routine; its lifecycle, ACL and definition must remain operator-controlled.

`AuditLogDAO` routes business audit through the capability on the caller's connection. Account and backup events keep the trusted raw INSERT path; desktop has no such grant. Forbidden calls insert zero rows and the DAO requires exactly one affected row. Client-derived business SessionContext/redaction semantics remain as previously accepted: shared JDBC business credentials do not provide server-authoritative per-human RBAC or cryptographic audit provenance. This change does not claim otherwise. Auth remains server-authoritative and isolated.

## Migration and retirement

1. Offline operator applies additive source migrations, including reviewed audit capability. Stage backend separately. Use `provision.py --desktop-only` against the existing source/managed schemas to create a fresh desktop identity without rotating backend identities or recreating managed ledgers. REQUIRE SSL is mandatory; provisioning verifies CA and hostname.
2. `desktop_bundle.py --provisioning <private-json> --endpoint https://<trusted-auth> --destination <new-private-dir>` writes only the desktop credential, VERIFY_IDENTITY JDBC URL, config path and public Auth endpoint. It refuses existing destinations and paths in any shared Git workspace. No backend password enters the bundle. Install verified JVM MySQL/HTTPS CA trust separately; configure OS ACLs before distribution.
3. Inventory **every exact old user@host**, grants, inherited roles and established pools. The guarded executable retirement rehearsal accepts explicit loopback TEST catalogs and synthetic bt_ identities only. It refuses omitted alternate-host identities or mandatory roles. It is not a production retirement tool and does not pretend synthetic names are the installed inventory.
4. Under external maintenance/admission closure, lock all inventoried host variants and kill all existing pools before per-principal secret rotation, role removal and REVOKE ALL PRIVILEGES, GRANT OPTION. Verify locked + no roles + no pools + only USAGE after retirement. DCL is nontransactional; rerun inventory/cutover after interruption. Maintenance/admission closure is an operator precondition, not a flag this CLI controls.
5. Failed cutover rollback completes retirement and revokes core sessions. Never unlock legacy credentials, restore broad grants, revert passwords/versions/audit or deploy JDBC Auth. Re-forward repeats postconditions; deploy the tested compatible trusted build and run smoke before reopening admission.

TEST harness stages a replacement desktop identity/bundle, proves it contains no backend passwords, retires representative old inherited-role identities at all three host variants, injects cutover failure, checks all variants locked/pools killed, rolls back and re-forwards. It also checks old-password login refusal for users, managed store, SET ROLE and real DEFINER view/routine attempts at each phase. Replacement credentials remain functional for non-auth reads and continue denying users. Hash/version/audit sentinels survive; core fence remains revoked. Actual installed desktop secret removal/rotation remains a deployment gate.

TLS probes use the correct passwords without TLS for **every new runtime identity** and require denial 1045, then connect via verified hostname/CA and require a nonempty cipher. TEST certificates have SANs for 127.0.0.1/localhost. This evidence does not establish deployed DNS, CA, certificate rotation, firewall or OS ACL correctness.

## Evidence and status

| Final suite at clean `3701bad` | MySQL 8.0.46 | MySQL 8.4.0 |
|---|---|---|
| Scoped modules + production screen factories + audit unit checks | **16/16 PASS**, p0-confirm80-scoped | **16/16 PASS**, p0-confirm84-scoped |
| Existing trusted Auth/HTTPS/account/Audit/navigation regression | **51/51 PASS**, p0-confirm80-auth | **51/51 PASS**, p0-confirm84-auth |
| Credential cutover failure / rollback / re-forward, protected SQL, TLS and DEFINER probes | **PASS**, 55 probe records per invocation | **PASS**, 55 probe records per invocation |

All four matrices have 0 failures, errors or skips. The 16- and 51-test suites share navigation cases; counts describe executions, not 67 distinct scenarios. Raw probe records are not included in JUnit totals. Final manifest SHA-256: `8e4aeed9e23ae13809b409452e4411e71cffc6edf4767d02bb5ab61585c787dd`.

Targeted unit/UI/RBAC/remote regression at the same code SHA: **882/882 PASS**, 0 failures/errors/skips (`p0-unit`). Selectors cover Auth, own account, login, audit, household/resident, fees, contributions, receipts, notice, billing, debt and authorization. The unit selector and sanitized JUnit XML are in the evidence index. This is not a rerun of the full feasibility.

Final dual-version results and commands are indexed in `evidence/us013-trusted-auth/p0-summary.json`. Scoped and wider legacy regression fixtures run in separate fresh schemas because legacy audit fixtures deliberately drop receipt tables. Operator credentials are used only for schema/data setup and the explicitly labelled legacy tests; all operations in ScopedDesktopGrantsMySqlIT and all production navigation module loads use the actual replacement desktop credential. Legacy regression success alone is not proof of scoped module operation.

Reproduce each suite on each TEST server (use a new label/private scratch path for every invocation):

```powershell
python tools/managed-export/run_auth_tests.py --port <test-port> --ca <SAN-verified-ca.pem> --scratch <new-private-dir> --tools <jdk-maven-root> --label <unique-label> --desktop-migration --selector ScopedDesktopGrantsMySqlIT,ProductionNavigationMySqlIT,SessionAuditTrailTest
python tools/managed-export/run_auth_tests.py --port <test-port> --ca <SAN-verified-ca.pem> --scratch <another-new-private-dir> --tools <jdk-maven-root> --label <another-unique-label> --desktop-migration --selector Dev2TrustedAuthMySqlIT,TrustedAuthBackendAndRemoteTest,DatabaseTlsTest,AuthMySqlIT,PersonalAccountMySqlIT,PersonalAccountServiceMySqlIT,AuditLogMySqlIT,ProductionNavigationMySqlIT
```

Only synthetic TEST fixture identities/catalogs are created or retired. Admin credentials come from the operator environment, never command-line arguments or evidence. Generated backend/desktop secrets and unsanitized runner environment stay in the private scratch directory. After JUnit children exit the generated identities are locked; sanitized result JSON/XML omit secrets and JVM properties.

Development failures remain preserved: pre-existing grants-complete80-first/second/third; p0-80-dev; p0-80-preflight (test-only routine restoration lost EXECUTE); p0-final80-scoped (a future-effective synthetic fee contaminated the earlier billing period). These are not counted as final passes. The harness restores the exact routine grant and the fee fixtures now cover the earlier period.

## BLOCKED paths and remaining deployment gates

- Backup/restore: requires users reads, DDL and operator audit. Migrate to a separately authenticated trusted operator service with scoped backup/restore policy; no desktop grant or navigation activation.
- Residence-history event mutation: absent from current ProductionModules. No desktop mutation privilege on residence_changes/evidence. Its owner must hand off scoped trusted event/baseline operations and real baseline evidence. The synthetic resident fixture does not establish deployment data readiness or US-004 acceptance.
- Other untested/unregistered modules (including isolated reporting/export variants): no PASS claim. Inventory/review their actual SQL and run scoped regression before enabling them.
- Existing #89/#92 linked core/export token mint and durable original-login fence integration remains blocked. No new feasibility run, managed-export acceptance or release/DONE claim is made here.
- Actual deployed principal/alternate-host/role/PROXY/DEFINER/trigger inventory, grant diff, installed secret/config/cache/backup retirement and rotation of any exposed backend secret; reviewed production operator procedure.
- Deployed HTTPS/MySQL hostname/CA, protected backend secrets and routine owner, Windows ACLs, firewall/host restrictions, verified client distribution, maintenance/admission controls, production rollback rehearsal and smoke on final compatible binaries.
- Independent QA/PO acceptance and Lead review on final combined immutable code/schema/tooling SHA; required CI/reviews. QA #89 Security/Deployment stays BLOCKED until these gates are independently satisfied.

No merge of #89/#92/#93; no AC/WBS edits; no production SQL or production navigation activation.
