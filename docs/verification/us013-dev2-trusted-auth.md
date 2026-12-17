# Dev-2 trusted Auth implementation — contract #90

**Historical #93 baseline report.** Current desktop-grants/credential-migration follow-up, scoped module inventory, dual-MySQL evidence and remaining gates: [Dev-2 P0 report](dev2-p0-desktop-grants-migration.md). The minimal-catalog limitation below describes the baseline and is superseded by that report; historical test counts remain unchanged.

Draft PR: https://github.com/ngocdg103/it3180-SE02/pull/93. Owner: Dev-2 / Nguyễn Hữu Gia Vinh. Codex implemented this under the user's instruction; comments do not impersonate a human signature.

## Baselines and code

Branch `feature/us013-trusted-auth-boundary` combines main `a75c78c018e8264e9a4f0dd51f6f3c1487b6cd10`, unchanged #89 `06b5c1402a994d11ad51ae4ec013fc61eb999c44`, and unchanged #92 `80d1a400c461e079ac188a07ff29f6182d14fd02`. Contract #90 `3721957ec926f03e3a4c1799dad856b523db83a2` and reconciled report #91 `b546061fc8f3e324d5b861e1edbaae5ffd7123d8` remain authoritative.

Production implementation commit: `665a0133ff365f14b507da80e58d953beec0c756`, combined tree `ac82f61dddb6f0c82c82bde6e100df78e130c109`. Follow-ups harden provisioning/test tooling and update the navigation regression fixture. Each result JSON records its exact tested SHA/tree. Final documentation/evidence HEAD is in the PR.

- `MySqlTrustedAuthRepository` implements the exact #92 interface with real MySQL transactions. Mutations resolve actor without locking, lock `users FOR UPDATE`, then `core_sessions FOR UPDATE`, and recheck identity/role/state/epoch/version. User mutation, redacted source audit and initiating password-session revocation share one physical connection. Existing version trigger increments once. Callback-bound, single-use mutation writers force rollback even after a swallowed failed mutation.
- `us013_core_sessions.sql` is additive/rerunnable after the US-013 version and US-019 source audit migrations. No core TTL or per-actor uniqueness rule. Rollback retains passwords, versions, audit and durable fences.
- `DesktopAuthComposition` pairs #92's remote Auth/account adapters over verified HTTPS. `BlueMoonApplication` requires `BM_AUTH_ENDPOINT` and verified MySQL hostname TLS and constructs no Auth/PersonalAccount JDBC DAO. No JDBC fallback. The existing own-account component can receive `personalAccount()` without adding navigation.
- Dashboard/window-close remote logout runs off JavaFX; remote Auth participates in dashboard session fencing. Own-account uncertain-password responses clear fields and route to login when the adapter has cleared local authority. Module registrations remain unchanged.
- `TrustedAuthServerMain` composes the DAO and unchanged #92 service/server in a separate protected process. A random backend epoch invalidates old transport sessions after restart. No shared Dev-3 service/handler/interface or #89 artifact lifecycle code was edited.
- Provisioning adds a separate limited `core` identity. Every generated principal requires SSL. Provisioning verifies the supplied MySQL CA, rejects mandatory roles and DEFINER views in the desktop allowlist, checks session schema/version-trigger preconditions, and prevents truncated principal-name collisions. Core cannot update user role, rewrite session identity or delete audit.
- Desktop receives only catalog base-table reads listed in `database/managed-export/desktop-grants.json`. No users/core-session/source-audit/managed-store/role/DDL/EXECUTE grants.
- `retire_test_credentials.py` inventories exact legacy user@host variants, grants, inherited roles and active pools. It refuses omitted host variants. Cutover locks/rotates identities, removes roles/grants and terminates established connections. Rollback keeps hashes/version/audit and only reduces authority. This executable rehearsal tool accepts TEST loopback catalogs and `bt_` fixture identities only; it cannot operate production.

## TEST rehearsal and configuration

Use fresh isolated MySQL 8.0.46 / 8.4.0 with sufficient free disk. Recovered runs use `--skip-log-bin` to avoid binary-log exhaustion during large-payload/quota stress. Apply source schema, `us013_account_version.sql`, `us019_audit_log.sql`, then `us013_core_sessions.sql` with an offline operator. Stage managed schema separately. Runtime accounts receive no migration privileges.

Provision NEW principals with `provision.py --ca <mysql-ca> --secrets <new-private-path> ...`. Desktop configuration contains only the replacement scoped identity, public HTTPS endpoint and trust material. `ME_CORE_*`, other backend DB identities, TLS private key/password and fingerprint key remain server-side.

The retirement CLI phases are `inventory`, `cutover`, `rollback`, `re-forward`; supply `--manifest`, `--ca`, and a new `--evidence` path. Manifest fields: `test_only`, `host`, `port`, `source`, `managed`, exhaustive `legacy: [{user,host}]`. Interrupted cutover keeps admission closed. After retirement, rollback means maintenance until a compatible trusted client/backend is deployed; never unlock old credentials, restore broad privileges, roll back passwords/audit or deploy a JDBC-Auth binary. Re-forward repeats retirement postconditions; it does not reopen admission automatically.

Reproduction:

```powershell
python tools/managed-export/run_auth_tests.py --port <test-port> --ca <mysql-ca> --scratch <new-private-dir> --tools <jdk-maven-root> --label <unique-label> --selector Dev2TrustedAuthMySqlIT,TrustedAuthBackendAndRemoteTest,DatabaseTlsTest,AuthMySqlIT,PersonalAccountMySqlIT,PersonalAccountServiceMySqlIT,AuditLogMySqlIT,ProductionNavigationMySqlIT
python tools/managed-export/run_tests.py --port <test-port> --ca <mysql-ca> --scratch <new-private-dir> --tools <jdk-maven-root> --label <unique-label>
```

Harnesses create fresh schemas/principals, keep secrets outside Git, save sanitized XML/JSON and lock generated runtime identities afterward. Auth JDBC TEST uses VERIFY_CA; export TEST uses REQUIRED plus server-side REQUIRE SSL because generated MySQL certificates lack the deployed hostname. Production desktop/backend configuration requires VERIFY_IDENTITY. Loopback evidence does not establish deployed hostname/CA, firewall or OS ACL correctness.

## Actual evidence

See `evidence/us013-trusted-auth/` and `evidence/us021-production/auth-boundary*`.

Default unit suite at `9f1060b`: **960 PASS / 0 FAIL / 0 ERROR / 1 pre-existing SKIP** (961 total). Includes Auth, RBAC, login/own-account UI, uncertain-password UI and remote HTTPS. MySQL IT runs separately.

Initial scoped DAO/HTTPS runs: 8.0.46 12/12; 8.4.0 13/13. The fixed-production-code 8.0.46 run passed 14/14, including separate Auth process startup/restart/logout. These development runs do not replace final matrix evidence.

The first wider 8.4 run retained one failing legacy navigation fixture: it attempted removed JDBC Auth without an HTTPS backend. The updated fixture uses real DesktopAuthComposition and a real TLS backend; navigation registrations are unchanged. Later V: exhaustion caused DDL/binlog failures and truncated JUnit XML. Failed/infra-blocked evidence is retained. Original TEST instances were shut down and fresh instances created on C: without binary logging. One completed synthetic export fixture was removed during diagnosis; no production or pre-existing user worktree data was changed. Unit XML was copied with hash verification to a private C: archive before sanitization.

| Suite | MySQL 8.0.46 | MySQL 8.4.0 |
|---|---|---|
| Auth/DAO/HTTPS/session + US-012/US-013/audit/navigation regressions | 51/51 PASS (`46d2ff7`) | 51/51 PASS (`91689b9`) |
| Raw SQL, all legacy host variants, inherited roles, actual DEFINER view/routine denial, active-pool termination, migration/cutover/rollback/re-forward | PASS (`6026f91`, mysql80-definer) | PASS (`6026f91`, mysql84-definer) |
| Managed export ME-T01..T13 plus additional scenarios and codec | 24/24 PASS (`6026f91`, auth-boundary80-confirmed) | 24/24 PASS (`46d2ff7`, auth-boundary84-recovered) |

The raw SQL probes run before JUnit and are listed individually in each result JSON; they are not falsely counted as extra JUnit tests. Recovered Auth/regression matrices have 0 failures/errors/skips. The 8.4 child-startup assertions initially passed but Windows TempDir cleanup failed on an open process log; the test now drains/closes and joins its log collector. The complete 51-case suite passed after that fix. The original error remains in mysql84-recovered evidence.

All production Java/schema files remain identical to `665a013`; final provisioning/retirement files are identical across the recovered Auth and final DEFINER runs. Test-fixture/tooling-only follow-ups have distinct SHAs; none of these developer runs constitutes independent QA/PO acceptance of final PR HEAD.

## Remaining release blockers

1. #92 exposes `authorizeExportScope`/`ExportScopeBridge` but no linked export token minter/HTTPS route or durable core-login check in #89's request/chunk guards. Standalone core bootstrap explicitly uses NO_OP and mints no export authority. Immediate password-stamp denial against #89 is tested; linked core logout/export semantics are not claimed. Coordination: https://github.com/ngocdg103/it3180-SE02/pull/92#issuecomment-7774341786.
2. Minimal replacement desktop grants cover catalog acceptance only. Other accepted modules need a reviewed per-table non-auth manifest and regression with those replacement credentials. Navigation regression uses a TEST fixture operator for non-auth data; it does not prove every module under the minimal desktop principal. Source-audit/backup and other privileged dependencies must be separately scoped or remain blocked. Broad privileges will not be restored to pass regressions.
3. No deployed identity/alternate-host/role/DEFINER inventory, installed-secret retirement, production migration, deployment rollback, OS/TLS/firewall qualification, sizing/monitoring qualification or independent QA/PO acceptance was performed. Retirement evidence is synthetic TEST rehearsal.
4. Dev-2 lane ACKs explicitly distinguish Codex implementation ACK from a personal human signature: https://github.com/ngocdg103/it3180-SE02/pull/90#issuecomment-7767437555 and https://github.com/ngocdg103/it3180-SE02/pull/89#issuecomment-7767438086.

No PR merge, WBS/AC edits, production navigation activation, production credential change or US-021 DONE declaration.
