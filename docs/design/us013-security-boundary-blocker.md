# US-013 legacy authentication boundary — Lead decision required

2026-12-16. Status: BLOCKED; proposal only, no backend contract ACK or production revocation claimed.

Inspected main b9f410f36f2abf663b62f5466eb78ba932e86d77 and PR #89
06b5c1402a994d11ad51ae4ec013fc61eb999c44. No AC/WBS changes.

## Ownership and findings

The checked-in sprint2-wbs-ownership and us013-final-baseline-handoff assign
DAO/UI 2.3.1.2.1–2 to Dev-2, Service/integration 2.3.1.2.3 to Dev-3 and
defect correction 2.3.1.3.2 to Dev-1. Direct workbook revalidation is pending.

PersonalAccountController calls PersonalAccountService; PersonalAccountServiceImpl
uses PersonalAccountRepository.inTransaction for BOTH name and password changes.
PersonalAccountDAO.inTransaction selects password_hash FOR UPDATE even for a name
change. Its writer updates password_hash or ho_ten with expected version and ACTIVE
predicate, then writes redacted audit on the same connection. The service verifies
current password, hashes BCrypt cost12 and clears the local session after commit.
view/find returns safe profile fields. No production PersonalAccount construction
was found on main; tests instantiate the real DAO/service and injected controller.

BlueMoonApplication independently constructs AuthService(AccountDAO), whose login
reads password_hash and updates lock/failure counters. Revoking only the personal
account DAO permission leaves hash reads exposed or breaks production login.

PR #89 ExportAuth refuses RESIDENT, replaces active sessions on login and compares
credential stamps on authorization. A password change therefore invalidates old
backend sessions. US-013 accepted behavior supports all three roles and only
signs out the current process. Reusing ExportAuth unchanged violates that boundary.

## Contract proposed for Dev-2 / Dev-3 ACK

Use a trusted HTTPS own-account API with server-issued opaque session credentials;
derive actor and role exclusively from server session plus authoritative account.
Reject supplied actor/role/status fields. Desktop receives no hashes or database
authentication authority. Support ADMIN, ACCOUNTANT and RESIDENT for own account;
export authorization remains restricted to ADMIN/ACCOUNTANT.

Preserve PersonalAccountService result/field-error semantics. Password request holds
expectedVersion/currentPassword/newPassword/confirmation only; transport must never
log these fields. Preserve no-trim, min6/max72 UTF-8 bytes, cost12, distinct password,
wrong-current behavior without modifying login counters. Lock authoritative account,
check session/ACTIVE/version/current password, update hash and redacted audit in one
transaction. Publish SIGNED_OUT only after commit. Rollback/audit failure/stale must
not publish success. Lock ordering and concurrent login/change/export must be specified
with backend owners before implementation. Do not automatically retry ambiguous commits.

Lead must settle session compatibility with #89 credential-stamp invalidation and
approve a shared auth deployment dependency; Dev-2 ACK covers DAO/API/client contract,
Dev-3 ACK covers Service/Auth/session integration. ACK is currently NOT RECEIVED.

## Migration / revocation plan (not executed)

Inventory actual desktop MySQL user@host identities, global/schema/table/column grants,
inherited roles, routines/views, GRANT OPTION and existing connections. Provision a
separate backend identity and minimal desktop allowlist; never ship backend secrets.
Move login and all profile mutations before retiring legacy authentication privileges.
Column REVOKE alone cannot override table/schema/global SELECT or UPDATE.

In a coordinated deployment window, lock/retire old desktop identities, rotate secrets,
terminate their existing connections and verify they cannot reconnect. Check fresh
replacement desktop connections cannot SELECT/UPDATE password_hash, mutate role or
invoke a definer routine that bypasses these restrictions. Verify no old shipped
credential remains usable. Actual deployment identities/access and operator evidence
are missing; no production SQL was executed. Rollback must not restore exposed grants;
keep affected clients unavailable until compatible backend/client deployment succeeds.

Existing direct-JDBC login and profile clients become incompatible after revocation.
Other DatabaseConfig consumers require an explicit grant matrix and regression;
changing DatabaseConfig globally or revoking an unknown shared account is unsafe.

## Verification gate

NOT RUN for a security implementation: no executable code changed. Required fresh
tests: desktop hash SELECT/UPDATE and role escalation denial; forged ADMIN/actor and
expired/revoked tokens; three-role own-account; wrong current password; concurrent
same-version writes; audit rollback/redaction; logout/login races; ambiguous response;
US-013 P01–P15, Auth lockout, US-021 ME-T01–13 and DatabaseConfig consumers.

Do not treat PR #89 tests or historical US-013 results as validation of this proposal.
No security-fix PR is ready, no credential revocation is complete and production
activation remains BLOCKED until owner decisions and fresh implementation evidence.
