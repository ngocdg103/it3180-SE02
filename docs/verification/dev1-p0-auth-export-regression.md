# Dev-1 P0 Auth/export regression

Fetched main: `a75c78c018e8264e9a4f0dd51f6f3c1487b6cd10`.
Test-only branch: `test/dev1-auth-export-regression`, stacked on #95
`d2ba6bc7e73f8b4e959ea0d0bafcbea8b750cb9d`. Draft PR targets the #95 branch so its diff contains only tests and evidence. Retarget after integration; this does not claim to validate Dev-2's future combined integration HEAD.
Retirement module tested separately is byte-exact #96
`6601b2b0d1082a83395a3c24b4657d507ad3798e`, blob SHA-256
`7899ac8d3bda42e323bd7ea906b3c4435bad8b6fd4b6bb8cba17b739dae59a15`.

## Coverage audit before implementation

| Requested boundary | Existing coverage reviewed | Addition |
| --- | --- | --- |
| 1. Valid RESIDENT core cannot mint export | #95 CoreExportAuthBindingTest.mintExportSessionBindsAdminAndAccountantDeniesResidentAndPreservesResidentCoreSession; CoreExportAuthBindingMySqlIT.coreLoginThreeRolesCoreToExportBindingAndResidentDeniedPreservesCore | None; already covered |
| 2. Logout/relogin cannot revive old token | #95 logoutReloginSameAccountAndDurableFenceWithoutCleanupRow | None; already covered |
| 3. Password changes during create/download | #95 passwordChangeDuringMultiChunkDownloadAbortsAtCommitAndPreservesOtherCoreProcess; concurrentLoginLogoutMintAndCommitRacesHaveNoDeadlocksOrStaleAuthority (BEFORE_COMMIT) | Password commits at AFTER_INTENT, before artifact creation |
| 4. Restart cannot restore revoked authority | #95 backendRestartFencesActiveAndRevokedSessionsWithoutResurrection | None; already covered |
| 5. Concurrent logout/password/export | #95 concurrentLoginLogoutMintAndCommitRacesHaveNoDeadlocksOrStaleAuthority covers pairwise races | Three simultaneous operations with separate same-account core sessions |
| 6. Client-supplied ADMIN identity | #95 exportSessionEndpointRejectsForgedBodyFieldsAndInvalidTokens; staleDemotedOrLockedAccountAndForgedTokensOrFieldsDenied | None; already covered |
| 7. Desktop protected tables/store denied | #94/#96 ScopedDesktopGrantsMySqlIT.negativeProtectedSqlAndRestrictedAuditCapability; run_auth_tests.py protected SQL loop enumerates managed tables | None; already covered |
| 8. Retired legacy pool cannot continue | #94/#96 run_auth_tests.py checks one established autocommit connection and fresh reconnect | Three checked-out physical slots retain server-prepared statements; one holds an uncommitted write |

## New tests (three distinct scenarios)

1. `passwordCommittedAfterIntentBeforeArtifactCannotPublishOrReviveOnRelogin`: latch stops export after durable INTENT. Password change must finish before release. Assert DENIED, zero chunks/COMMITTED requests/export SUCCESS audit; fresh login/mint succeeds while old core/export remain denied.
2. `threeWayLogoutPasswordAndExportRaceCannotLeaveStaleAuthority`: three-party barrier releases create/logout/password change together. Password changes through another same-account core login, so logout cannot turn password change into a trivial invalid-session refusal. Bound completion times; accept only linearizable SUCCESS or DENIED export. After both invalidations, old tokens remain denied even after fresh login/mint. A denied create must leave zero chunks and zero export SUCCESS audit.
3. `test_retired_pool_mysql.py`: positive controls execute server PREPARE/EXECUTE for users, core_sessions and managed sessions on three retained physical connections. One starts a write transaction. #96 cutover must kill every slot; subsequent EXECUTE returns connection-termination errors, the write rolls back, repeated cutover succeeds and old-secret reconnect fails. This models pool checkout/return at physical-connection level; it does not claim coverage of a particular pool library's retry policy.

No Service/DAO, navigation, WBS or AC changes. No application bug was found; no failing security reproduction or implementation fix is claimed. Future core/export failures belong to Dev-3 (#95); grants/retirement failures belong to Dev-2 (#94/#96).

## Reproduction and evidence

| MySQL | PASS | FAIL | ERROR | SKIP | Newly added scenario executions |
| --- | ---: | ---: | ---: | ---: | ---: |
| 8.0.46 | 13 | 0 | 0 | 0 | 3 |
| 8.4.0 | 13 | 0 | 0 | 0 | 3 |

Each row includes 12 Java tests (10 inherited, 2 new) plus 1 new Python pool scenario. The two versions execute the same three new scenarios; these are not six distinct tests.

Use fresh independent loopback TEST datadirs on ports 33580 / 33584; exact server versions are recorded by SQL. Synthetic source/store schemas and principals are random per run. Existing `run_tests.py` provisions scoped identities, TLS and sanitizes JUnit properties. Private environment files remain outside Git. The local adapter uses JDK 17.0.21.1 and Maven 3.10.2 via the harness's expected tool directory names; Python 3.14 and PyMySQL 1.2.4.

```powershell
python tools/managed-export/run_tests.py --port <port> --ca <datadir>/ca.pem --scratch <new-private-dir> --tools <tool-root> --label <unique-label> --selector CoreExportAuthBindingMySqlIT,CoreExportAuthBindingTest
# Materialize the retirement module with binary subprocess output from:
# git show 6601b2b0d1082a83395a3c24b4657d507ad3798e:tools/managed-export/retire_test_credentials.py
python tools/managed-export/test_retired_pool_mysql.py --port <port> --ca <datadir>/ca.pem --version <8.0.46-or-8.4.0> --retirement-module <exact96.py> --output <new-result.json>
```

Java evidence: [8.0.46](evidence/us021-production/dev1-p0-80b/results.json), [8.4.0](evidence/us021-production/dev1-p0-84/results.json).
Retirement evidence: [8.0.46](evidence/dev1-auth-export/pool80-exact96.json), [8.4.0](evidence/dev1-auth-export/pool84-exact96.json).
The earlier `pool80.json`/`pool84.json` also passed but used a PowerShell-transcoded module; exact96 files are authoritative.

Infrastructure attempts excluded from test counts: initial offline Maven dependency resolution failed; an initial Python launch could not read elevated-installed packages; first fixture runner stopped on Git worktree ownership before starting tests. Dependencies were resolved, execution used the correct account and a process-scoped safe.directory setting, then fresh fixtures were created. These are infrastructure errors, not security FAIL or SKIP.

Java 8.0.46 evidence is at `a6cc519` (two new Java tests committed); Java 8.4.0 is at `c3cc207` (adds the independent pool test script). Java source is identical between those commits. Later commits add evidence/report only.
