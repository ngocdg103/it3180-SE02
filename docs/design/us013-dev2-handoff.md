# US-013 Dev-2 DAO/UI handoff

Baseline main `b12f081d9831823a1bdecda6a2cdd13f1f4b11c8`; #55 merge `0046b9eff29b361e5eea350745fe75f1aed0e25e`, #56 merge `b12f081d9831823a1bdecda6a2cdd13f1f4b11c8`. Code SHA `b8c9472984d7d89938e26f8a70ee9aa0e91f8c38`.

WBS Dev-2 DAO/UI 2.3.1.2.1–2 only. [Proposed exact contract](us013-dao-ui-contract.md); [Dev-3 ACK request](https://github.com/ngocdg103/it3180-SE02/pull/55#issuecomment-7554017558). ACK is **pending**, not fabricated. New Service file is an interface only; no Dev-3 implementation or production navigation/integration is supplied.

## Delivered components

- Additive account version migration after schema.sql, idempotent backfill; trigger invalidates old snapshots on every account update including Auth counters/locks. Use maintenance window for MySQL DDL.
- PersonalAccountDAO: safe view excludes hash; locked backend-only snapshot; one write per transaction; active/stale checks and version predicate; name/password-hash write plus SessionAuditTrail on same connection; failures including caught writer/audit failure roll back. Identity source/authorization/password verification are Service obligations. Only valid cost12 BCrypt hashes can reach the password writer; no plaintext/hash ever sent to UI or audit.
- New ACCOUNT_PROFILE_UPDATE / ACCOUNT_PASSWORD_CHANGE audit actions use existing ACCOUNT payload redaction for name; password action has empty before/after and no secret. No audit allowlist change needed.
- Injectable PersonalAccountController: all three roles, own account only, immutable identity display, async calls, name/password input boundaries, generic safe errors, no SQL/BCrypt, no double-submit, clear password controls, discard old-session/disposed callbacks. UI does not write SessionContext. No production registration.

## Dev-3 next steps / required ACK

Implement PersonalAccountService behind the reviewed contract: derive identity from live session, deny absent/locked/foreign requests, validate authoritative fields/passwords without trimming, verify current password without login() or counter writes, hash cost12, enter DAO transaction. Coordinate Auth/login/logout with one local-process critical section and session identity/epoch. Do not publish a name until commit. Return the exact Account published in the safe success profile; clear current process session after committed password change and return SIGNED_OUT. UI callback routes Login only while session remains absent.

These session and concurrency requirements are **not implemented by the DAO/UI component**. No cross-device/global revocation is supported or claimed. Do not treat fake-Service UI tests as proof of integrated AC02/04 session behavior. Review any contract amendments with Dev-2 before integrating; keep Draft until ACK, integration and review gates are met.

## Verification and limitations

JDK17.0.17 / Maven3.9.9 / MySQL8.4.0, new isolated synthetic `bluemoon_us013_dev2_1209_test` and `bluemoon_us013_baseline_1209_test`; explicit BLUEMOON_MYSQL_TEST=1; private DB config outside git.

```powershell
mvn '-Dtest=PersonalAccountMySqlIT,PersonalAccountUiTest,AuthServiceTest,AuthenticationContractTest,RoleBasedAuthorizationServiceTest,SessionAuditTrailTest,LoginUiTest' test
```

**154/154 PASS, zero failure/error/skip**. New coverage: 8 MySQL DAO cases (roles, name boundaries, immutable identity/counters/hash, redacted audit, audit/runtime/double-write rollback, same-version concurrent writers, Auth invalidation, cost12 credential persistence/Auth, locked/missing, migration reapply) and 7 fake-Service UI cases (three roles, byte/Unicode/whitespace/password boundaries, local logout callback, stale session, conflict reload, sanitized exception/double-submit and screenshot). Visual render at 850x650 inspected: all controls visible.

Separate unchanged `mvn '-Dtest=AuthMySqlIT' test` comparison: candidate **4 PASS / 1 FAIL**, clean main `b12f081` **4 PASS / 1 FAIL**, both zero errors/skips. `schemaAndSeedCanBeReappliedAndSrsAdminCanLogin` line68 expects `Admin`; tracked seed supplies `Ban Quản Trị Hệ Thống`. This pre-existing mismatch is not fixed by changing another US or weakening its assertions. Initial run also had one UI screenshot fixture error (duplicate Scene root); fixed fixture and reran all seven UI tests. Historical failed results are retained.

[Structured results](../test/evidence/us013-dev2/results.json), [final passing selection](../test/evidence/us013-dev2/final.txt), [unmodified-main Auth result](../test/evidence/us013-dev2/auth-main-baseline.txt), [initial run](../test/evidence/us013-dev2/initial.txt), [inspected UI](../test/evidence/us013-dev2/profile-ui.png). Do not add overlapping reruns into unique coverage counts. No full Maven/CI PASS claimed. Diff-check and dry merge checked before handoff.

## PO independent acceptance

AC01–04 remain **NOT RUN as integrated acceptance**, with persistence/UI component evidence only. After Dev-3 integration, PO should run P01–P15 from the [approved plan](../test/us013-po-independent-acceptance.md) on exact resulting SHA, including direct Service tamper/no-session/locked denial, old/new/confirm verification and cost12, 72-byte Unicode boundary, local-process logout/login, profile callback vs logout/login race, audit failure rollback and Auth regression. Report the existing Auth seed mismatch separately to Lead/owner. No US DONE claim or merge of code is authorized/performed here.
