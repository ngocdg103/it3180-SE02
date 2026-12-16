# P0 US-013 / US-021 — trusted Auth boundary contract v1

Lead decision, 16/12/2026. **Architecture APPROVED for the contract below; implementation starts only after both Dev-2 and Dev-3 ACK this version. Release / merge #89 / production navigation remain BLOCKED.** No production credential operation is authorized by this document.

## Evidence and limits

- Reviewed #81 final baseline `cdc72372aa5a8358fb422e9bbb100c2aab4e370c`, merged as `645d695be62802da323564b2f9d83a6cbe21b7fc`; #83 architecture `9cd6e3d1cda814e310da3ccb2558b7546f8705cf`; #89 implementation `06b5c1402a994d11ad51ae4ec013fc61eb999c44`, its runbook, production Auth code and provisioning.
- Current main at review: `a75c78c`. US-013 final baseline, P01..P15 plan, PersonalAccountDAO/Repository/ServiceImpl and ManagedAuthenticationService reviewed. DAO directly selects/updates password_hash; legacy login uses AccountDAO. Removing only one path cannot close the boundary.
- Dev-1 report `docs/design/us013-security-boundary-blocker.md` at supplied `b546061fc8f3e324d5b861e1edbaae5ffd7123d8` is **NOT AVAILABLE / NOT REVIEWED**: absent locally, origin fetch reports "not our ref". Its reported findings are independently confirmed in source, but exact report/WBS reconciliation is a remaining handoff gate. Do not claim its review or silently replace its evidence.
- #89 developer test results are historical developer evidence, not independent acceptance of this new contract. All new tests and migration/rollback drills below are NOT RUN.

## Decision and compatibility

Move login, current-password verification, password/profile mutation and their audit transaction into a separately deployed trusted HTTPS backend. Desktop has no users-table grants and receives no hash, BCrypt operation, DB auth writer or backend secret. Keep existing Java UI interfaces and result semantics through HTTPS adapters. AccountDAO and PersonalAccountDAO become server-only persistence; exclude them and their construction paths from the desktop Auth composition. No JDBC fallback if HTTPS fails.

Core application authentication and managed-export authorization are separate scopes. All ADMIN/ACCOUNTANT/RESIDENT accounts retain login and own-profile/password access. Export routes still require ADMIN/ACCOUNTANT. Do not reuse ExportAuth.require() unchanged for core Auth: it rejects RESIDENT. Do not map all backend DENIED responses to INVALID_CREDENTIALS as ManagedAuthenticationService currently does.

Core sessions preserve current-process logout/relogin semantics. A fresh login attempt clears/revokes the old session of that process, including failed attempts; it must not log out another desktop process. No new global single-login rule or 8h application timeout is introduced. Export sessions retain #81/#89's original-login binding, 8h expiry, epoch/restart invalidation and existing export relogin policy; do not broaden them into application policy. A backend restart may invalidate transport authority and require secure reauthentication; it must never resurrect an identity from client cache. Any proposed additional application expiry or cross-process logout behavior requires a separately reviewed AC decision before release.

On successful password change, logout the initiating application process. Other application processes retain the accepted US-013 behavior; do not add global application logout. All managed-export sessions with the previous credential stamp immediately lose payload authority, as already required by #81/#89. Separate core session validity from export credential stamps so this rule does not silently change US-013. Role/status are always rechecked on trusted operations; desktop SessionContext is a display cache, never backend authority.

## Normative service / transport contract

Use verified HTTPS, strict bounded versioned allowlisted wire fields consistent with ExportWire; no Java deserialization. Authorization bearer is random >=256 bits, server stores only a digest and owns actor/login/scope/revocation state. No bearer in URL, journal, logs or audit. Separate core and export scopes; a core token alone cannot satisfy an export download's original-login binding. Export scope is minted/bound by the server from authenticated core authority, never by submitting actor/role/login IDs. Keep existing isolated export acceptance login available without changing production navigation.

| Operation | Trusted request / response | Required behavior |
|---|---|---|
| POST /auth/session | username,password -> AuthStatus + safe Account + opaque core bearer | Preserve AuthenticationService.login(String,String). No trim; existing username/password validation, collation, exact user-facing messages and login audit behavior. SUCCESS only after DB commit and server session publication. Missing/invalid -> VALIDATION_ERROR; unknown/wrong -> INVALID_CREDENTIALS; lock -> ACCOUNT_LOCKED; safe failure -> SYSTEM_ERROR. No identity/bearer on failure. |
| GET /auth/me | bearer -> safe current Account | Resolve actor from server session; check authoritative status/role; return no hash. Local currentUser() remains Optional<Account>, refreshed only by a current successful callback. |
| DELETE /auth/session | bearer -> revoked/already revoked | Idempotent. Revoke server core session and linked export authority for that login, not another process. Clear local identity/bearer immediately even on network failure. Failed remote revocation is not reported as confirmed; no durable bearer recovery. |
| GET /account/me | core bearer -> PersonalAccountProfile | Own actor from server; all three roles; locked/missing/unauthenticated denied consistently with existing result contract. |
| PATCH /account/me | bearer,expectedVersion,name -> PersonalAccountResult | Only name; 1..50 code points, nonblank. Immutable id/username/role/status. Name + version + redacted audit commit atomically. Refresh local safe Account after commit without replacing the login identity. |
| POST /account/me/password | bearer,expectedVersion,currentPassword,newPassword,confirmation -> PersonalAccountResult | Preserve PasswordChangeForm and changePassword signature; server verifies current password inside locked/version-checked operation, never calls login(). Success -> SIGNED_OUT after commit; wrong current -> VALIDATION_ERROR with currentPassword field error; stale -> CONFLICT; unauthorized -> DENIED; generic fault -> SYSTEM_ERROR. |

Reject unknown security fields (actorId,owner,role,status,session/login IDs) rather than accepting client authority. expectedVersion is a concurrency precondition, never identity. Responses carry safe Account/Profile/status/field errors only. No standalone reusable "current password verified" token/boolean endpoint: verification and password update occur in one operation to avoid replay/TOCTOU.

Login lockout remains sixth consecutive wrong password -> 5 minutes; attempts while locked do not extend deadline; expiry resets failures; successful login resets counter; locked without deadline requires administrative intervention. Serialize account checks/counters and session publication so concurrent login/password/role changes cannot publish stale authority. Wrong current password does not alter login counters, locks, profile, version or session.

New password: nonblank, >=6 code points, <=72 UTF-8 bytes, different from current input, exact confirmation, no trim, BCrypt cost12 on server. Preserve accepted field messages/validation precedence. Use existing US-013 version migration/trigger; do not increment version twice. Profile/password + existing source audit use one physical source DB connection/transaction. Do not split the audit into the managed-export schema or claim cross-connection atomicity.

Password commit is the revocation linearization point for old export credential stamps. Source row locks coordinate with export guarded commit/each unsent chunk. Core initiating-session revocation must be durable with the password/audit transaction, or use a same-transaction login-specific revocation fence checked on every core request. A later best-effort write to the separate managed session store is cleanup only. Never restore old authority on partial failure. Already transmitted bytes cannot be recalled.

Lost response after possible password commit: clear initiating local authority, show a safe uncertain-result message and require login; never announce success without confirmation or automatically retry the password mutation. A stale profile/password callback cannot restore a logged-out/replaced session: bind callbacks to local generation and server login. All network/JDBC/BCrypt off JavaFX thread; bounded work and login admission/rate controls live server-side without changing accepted lockout policy.

## Ownership and parallel boundaries

WBS unchanged: Dev-2 US-013 2.3.1.2.1/.2; Dev-3 2.3.1.2.3; Dev-1 2.3.1.3.2. US-021 ownership remains Dev-2 per 2.4.5.2.1/.2/.3; Dev-3's task here is the shared Auth integration dependency, not ownership of export.

| Owner | Exclusive edit boundary and delivery |
|---|---|
| Dev-2 | AccountDAO/AccountRepository and PersonalAccountDAO/PersonalAccountRepository server-only persistence; source schema/version/revocation-fence migration; transactional audit hooks; DB tests. PersonalAccountController, LoginController, related views/FXML and validation/loading/callback UI tests. `tools/managed-export/provision.py`, additional migration/inventory/retirement/verification/rollback tooling and grant manifest, operator runbook. Coordinate required auth-store tables via agreed DTO/schema; do not edit service policy/HTTP handlers. |
| Dev-3 | AuthenticationService/AuthResult/AuthStatus compatibility; AuthService and PersonalAccountServiceImpl trusted business logic; HTTPS core session/account handlers and safe codec DTOs; desktop remote service adapters, SessionContext generation integration and application composition. Shared Auth extension/refactoring in ExportAuth, ExportHttpServer/ExportServerMain and core-to-export scope binding. Integration/concurrency tests; do not edit Dev-2 DAO/UI/provisioning or rewrite export artifact lifecycle. |
| Dev-1 | Fix specific QA/regression defects after triage, coordinated with module owner; regression reproduction and targeted patches. No wholesale Auth rewrite, no implicit transfer of DAO/UI/Service ownership. |
| QA / PO / Lead / deployment operator | QA independent functional/security evidence; PO accepted AC regression; Lead reconciles contract and release gates; authorized operator executes reviewed migration, deployment and rollback. Dev-2 authors provisioning, does not thereby gain authorization to operate production. |

Parallel work after both ACKs: Dev-2 implements DAO transaction/revocation interfaces and UI against mocks; Dev-3 implements adapters/backend against fake repositories and wire contract. Repository DTO/interface revisions proposed by Dev-2 and service/wire DTO revisions by Dev-3 require the other's ACK before shared file edits. Integration into actual DAO follows availability; do not mutate WBS dependencies. Each ACK includes contract version, paths, required repository operations, core/export session separation, grant manifest and any deviation. A deviation needs a new contract revision, not silent implementation.

## Credential and grant retirement contract

Inventory every installed DB principal as exact `user@host`, credentials in env/local files/packages/backups, inherited/default/mandatory roles, views, DEFINER routines and alternate desktop accounts. No actual deployed principal names/grants are yet verified. An SQL file with guessed usernames is not an executable retirement plan.

Revoke or disable at DB, for **every desktop-reachable identity**:

- All SELECT/INSERT/UPDATE/DELETE on users, especially password_hash and role; status, counters, username and version also become backend-only. Remove schema/global grants that imply these rights, not just column grants.
- Roles and WITH GRANT OPTION that restore those privileges; CREATE/ALTER/DROP/TRIGGER/EVENT, CREATE ROUTINE/ALTER ROUTINE/EXECUTE paths or writable DEFINER views enabling account or managed-store access; administrative privileges including CREATE USER/ROLE_ADMIN/SUPER/SYSTEM_USER/FILE and any equivalent bypass actually discovered.
- All managed-schema table/view/routine privileges and grant chains (sessions, epoch, previews, requests, chunks, capacity, audit, leases). Desktop must not forge sessions, actors, artifacts or SUCCESS audit.
- Old shared/broad/root desktop credentials: replace dependencies, then rotate secrets and lock/drop retired `user@host` variants. Lock alone does not terminate existing connections: drain/terminate old sessions under the reviewed plan and prove existing pools plus fresh connections cannot bypass. Remove leaked backend/admin secrets from client distribution and rotate affected server secrets.

Retain other accepted modules through explicit reviewed non-auth table grants on new desktop principals. Never restore broad schema grants to make regressions pass. If an unrelated legacy module needs protected access, move that operation behind a separately scoped trusted API or keep release blocked.

Backend principals: source auth reader selects necessary account columns; narrowly scoped counter/status updater preserves login lockout; account writer updates only ho_ten/password_hash plus explicitly needed version/fence state and appends source audit in the same transaction. No backend runtime UPDATE(role), DDL, user administration or audit UPDATE/DELETE. Source fence/session tables get only necessary scoped rights. Keep export runtime/worker/auth-store/source identities separated as #89; migration administrator is offline/operator-only. Server secrets remain OS protected, unavailable to desktop; DB host/network restrictions enforce this even for copied client binaries.

## Migration, deployment and safe rollback

1. Dev-2 supplies a reviewed exact-principal grant diff, dependency inventory, additive schema migration and pre/postconditions. Dev-3 supplies compatible backend/client build and core/export session migration. Capture sanitized SHOW GRANTS and role graph, backup/restore evidence, deployed versions and secure operator-only secret recovery. Preserve source audit and managed request/artifact ledgers.
2. Rehearse on isolated MySQL 8.0.46 and 8.4.0 with representative grants, inherited roles, active old pools and old client binaries. Run forward migration, failures at each cutover boundary, rollback and re-forward; record immutable SHAs and negative probes. Production retirement cannot precede a passing drill and reviewed rollback.
3. Stage separate backend identity/ACL/TLS/firewall and new principals; no activation/no new privileges for old desktop accounts. Additive schema must coexist until coordinated cutover. Verify other accepted modules with replacement scoped credentials.
4. In a controlled maintenance cutover, stop old clients/admission and drain DB pools; deploy trusted Auth backend and compatible client configuration; rotate/disable retired DB identities and terminate their existing connections; verify actual effective grants and negative raw SQL probes. Open admission only after login/password/RBAC/export smoke and fault checks pass. Export production navigation remains separately gated.
5. Before retirement, an aborted staging may leave legacy service operating only in its previously approved state with export disabled; this is not security closure. After retirement, rollback uses a tested compatible trusted-Auth build, keeps legacy credentials disabled and preserves current hashes, versions, fences and audit. Never roll back password data, resurrect sessions, restore broad grants or reenable legacy JDBC Auth. If no compatible trusted build is available, maintenance/deny admission is the safe rollback. Restoring an old app that requires password grants is not an approved rollback.

## Mandatory evidence and release gates

| Gate | Required independent evidence | Current state |
|---|---|---|
| Handoff | Exact Dev-1 report available/reconciled; Dev-2 + Dev-3 explicit ACK v1 and paths; no implementation before ACK | BLOCKED / pending |
| US-013 | Repeat P01..P15 on trusted path: all roles/own account, name/version/audit atomicity, password boundaries/no trim/cost12, wrong-current no counter/lock change, rollback/stale races, logout/relogin/stale callbacks, off-FX UI and redaction | NOT RUN |
| Login / core Auth | Existing AuthServiceTest, AuthMySqlIT, AuthenticationContractTest, LoginUiTest, RBAC tests plus HTTPS status/message parity, unknown user, sixth failure/expiry/concurrent counters, no identity on error, no JDBC fallback; another process retains approved behavior | NOT RUN |
| Trust / DB | Raw SQL using every old/new desktop principal denies hash read/write, role write, session/audit forgery, DEFINER/role bypass; prove old established connections and cached binaries fail after retirement; copied/tampered SessionContext/actor/owner/role/token cannot authorize; backend runtime cannot update role | NOT RUN |
| Session concurrency | Password commit vs logout/login/profile/export commit/download; wrong-current and rollback leave authority unchanged; initiating session fenced at commit; old export bytes denied including unsent chunks; RESIDENT core allowed/export denied; second application process not globally logged out | NOT RUN |
| US-021 | Independent ME-T01..13 on final combined SHA, including password/role/status/expiry/restart/logout/relogin and original-login binding; OS save/cancel/digest/completion, UNKNOWN/idempotency, quotas/concurrency, 24h TTL/15-minute cleanup; preserve AC01/02/04 | NOT RUN |
| Deployment / rollback | Both MySQL versions, real topology/OS ACL/TLS/firewall/secrets, actual effective grants and denied probes, resource sizing/monitoring/retention, failed-cutover and post-retirement rollback drills, other accepted module regression | NOT RUN |
| Release | QA + PO acceptance on immutable combined code/schema/tooling SHA, required checks/reviews, Lead final evidence review and separate explicit production activation decision | BLOCKED |

Architecture approval closes the design choice only. It does not close the credential vulnerability or QA blocker. No merge #89, credential retirement on a running environment, production navigation or US-021 DONE declaration follows from this handoff.
