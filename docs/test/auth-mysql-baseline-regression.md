# Auth MySQL baseline display-name regression — 09/12/2026

Branch: `fix/auth-mysql-baseline-display-name`, based directly on latest fetched main
`b12f081d9831823a1bdecda6a2cdd13f1f4b11c8`. Test/fixture fix only; no production Java,
seed/schema, credentials, hashes, login/security behavior or SRS changes.

## Reproduction and provenance

On unchanged main, a newly created empty `bluemoon_auth_before_test` schema produced:

```text
AuthMySqlIT: Tests run: 5, Failures: 1, Errors: 0, Skipped: 0
schemaAndSeedCanBeReappliedAndSrsAdminCanLogin
expected: Admin
actual: Ban Quản Trị Hệ Thống
```

The four other tests pass: persisted lock/expiry, rollback, concurrent row-lock updates and literal
prepared lookup. Login succeeds in the failing test; only the display-name assertion fails.

- SRS EP06 was added at `64605dd7f769224619e8377458d6b04c2b788059`; its relevant text is unchanged.
- `c7ffd0f8e7851b80535e5cabc6bf0d770813bd04` introduced both the test's fixed `Admin` expectation
  and a matching one-account seed.
- `fc0167e340d7c23d467967aed4bd0f637da0cc2e` changed the demo admin display name to Vietnamese
  and added accountant/resident demo accounts, without updating the test's fixture assumptions.
  The admin username/hash stayed the same. The seed inserts missing accounts only and preserves
  existing account fields. This explains why old databases retaining `Admin` can conceal the failure.

## Contract interpretation and fix

[EP06 US-012 §1.1](../srs/EP06_VanHanhHeThong.md) defines `ho_ten` as required account display data,
String(50), without prescribing `Admin` for every admin account. BR-20 requires the stored account's
userId/username/hoTen/role in SessionContext. Therefore the current Vietnamese name is a valid
display-name value; login must return that stored value, rather than substitute a fixed username label.

However, AC-01 still literally says the greeting is `Xin chào: Admin`. This fix does not delete or
rewrite that assertion as a business requirement. The original test mixed the configurable demo seed
with that literal SRS example. It is split into two meaningful scenarios:

1. Capture the seeded admin account before schema/seed reapplication. Verify successful login returns
   that exact identity/display name/role in both AuthResult and SessionContext, with one admin row.
   This tests seed preservation and BR-20 independently of a particular demo label.
2. Establish an explicit `Admin` display-name fixture in the dedicated test DB, reapply schema/seed,
   and verify login/session retain `Admin` and ADMIN role. Restore the original name in `finally` and
   logout. Only the fixture's display-name column is updated; credentials and security state are not
   changed by the fixture helper. This preserves backend coverage of the literal AC-01 example.

No login/DAO/seed change is needed for the test regression. This is not UI acceptance or a decision
that the current demo greeting literally matches the SRS example. If Lead/PO require the demo dataset
itself to produce the exact AC-01 greeting, they must decide whether to align demo display data or
clarify the SRS example. No such business change is made here.

## Verification

Environment: JDK Temurin 17.0.21.1+2, Maven 3.10.2, Enforcer enabled, MySQL Community 8.4.13.1.
MySQL is a separate workspace datadir bound only to 127.0.0.1:33326. Before/after use different freshly
created schemas, `bluemoon_auth_before_test` and `bluemoon_auth_after_test`, with a test DB account
granted only those schemas. No production/demo instance or installed service is modified.
Executable lock on an earlier local JDK extraction was resolved by extracting another local JDK copy;
Enforcer was never disabled.

```powershell
# BLUEMOON_MYSQL_TEST=1 and BLUEMOON_DB_* point to the exclusive *_test schema.
# Before change, unchanged main:
mvn -q '-Dtest=AuthMySqlIT' test
# After change, another fresh schema:
mvn -q '-Dtest=AuthMySqlIT,AuthServiceTest,AuthenticationContractTest,RoleBasedAuthorizationServiceTest' test
```

| Suite | Before | After |
|---|---|---|
| AuthMySqlIT (entire class) | 4 PASS / 1 FAIL | 6 PASS |
| AuthServiceTest | not rerun in reproduction | 12 PASS |
| AuthenticationContractTest | not rerun in reproduction | 2 PASS |
| RoleBasedAuthorizationServiceTest (main matrix) | not rerun in reproduction | 109 PASS |

After: **129 tests, failures/errors/skips 0**. Direct DB read after tests confirms admin's original
Vietnamese display name is restored, with role ADMIN and status ACTIVE. Raw Surefire reports are local
in target/surefire-reports; baseline failure report was retained outside the repo for comparison.
Diff check and dry merge results are recorded in the fix PR against its exact SHA. No merge performed.
