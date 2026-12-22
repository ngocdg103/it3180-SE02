# US022 VehicleDAO incremental developer verification

Dependency: PR118 branch `feature/us022-api-service`, exact HEAD `23b9b2428c327536415cbc6c7b54074f7281fbdb`, tree `4aa2c197e417116ed8ca09ea89d5ad5ed8a0167f`. DAO branch `feature/us022-vehicle-dao`, Draft PR120. Initial compilable increment `c2559ae1cab20a002e84a37432f8fb34d132ee3c` had6/6 unit PASS. This report accompanies the subsequent real-MySQL/regression increment; exact final HEAD/tree are published on PR120 after commit.

**Disposition: incremental implementation available; BLOCKED for integration/acceptance on two official-DDL regression failures and shared Service/audit dependencies.** No full-green claim or main merge. Mandatory failing assertions are retained, not skipped/weakened.

## Scope and ownership

Dev-2 changes only VehicleDAO, VehicleDAOTest, VehicleMySqlIT and this sanitized verification evidence. Shared ports/Service/SessionContext/BillingDAO/configuration/readers/grants/provisioning and executable migrations remain Dev-1-owned and unchanged. No UI or ProductionModules edit. No production migration or navigation activation. US023 untouched.

VehicleDAO owns fresh RR connections, network timeout5000ms, server lock-wait timeout5s, fence guards and capability checks, ordered canonical/household locks, current ledger/revision reads, append/retirement persistence, complete immutable result reconstruction, rollback-only/incomplete-PENDING refusal, commit admission hooks and ambiguous commit propagation. Caller-owned source loading reenters the fence and clamps network I/O to<=5000ms without opening a configuration connection. The caller must acquire its fence before its first consistent read; this method cannot repair an already-created stale publication snapshot. Service still owns authorization, original request identity, conflict mapping, freeze rules and audit; no duplicate policies added here.

## Fresh developer results (2026-12-22, JDK17.0.17+10/Maven3.9.9 offline)

|Run|PASS|FAIL|ERROR/SKIP|
|---|---:|---:|---|
|VehicleDAOTest, unit/proxy fault cases|6|0|0/0|
|VehicleMySqlIT, real MySQL8.4.0|15|2|0/0|
|VehicleMySqlIT, real MySQL8.0.46|15|2|0/0|

These are36 passing executions and4 failing executions across23 distinct methods, not40 unique cases or QA acceptance. The same two DDL cases fail on both versions. Earlier green10/12/14-case development subsets are superseded by the complete mandatory17-case matrix and are not added again to totals. Official migration execution itself PASS on both versions; DDL behavior is NOT fully PASS.

[MySQL8.4.0 case results](evidence/us022-vehicle-dao/mysql84.json), [sanitized Maven result](evidence/us022-vehicle-dao/mysql84.txt); [MySQL8.0.46 case results](evidence/us022-vehicle-dao/mysql80.json), [sanitized Maven result](evidence/us022-vehicle-dao/mysql80.txt); [exact migration hashes/fixture identities](evidence/us022-vehicle-dao/migration-inputs.json). JSON deliberately excludes system properties/environment/credentials. Raw working logs and private portable server data remain local/untracked under `.tools/us022-mysql/`.

Verified green coverage:

- Denied admission, rollbackOnly, setup/runtime failure cleanup, closed transaction handles, deterministic before/after admission hooks; lost commit reply is propagated/aborted, not called definite rollback.
- Actual fixed5000ms network setting; actual held fence exhausts lock/network budget and returns within bounded future, rolls back and permits a subsequent fresh request. No sleep-based scheduling or Future.cancel-as-rollback proof.
- Atomic ledger completion; incomplete owned PENDING cannot commit; disabled capability cannot claim/write. Existing UUID never overwrites actor/action/version/payload identity; Service compares the returned original tuple before stale-version rules.
- Original complete immutable VehicleViewRow replays after later raw-display correction; RR test explicitly asserts that its old snapshot still sees0requests before the locking/current winner/result reads succeed.
- Concurrent same UUID waits behind an observed real performance_schema fence lock wait, then replays one result; rollback of first claimant allows second to execute once. Coarse fence serializes compliant writers before their UUID claims; this is not falsely described as observing a compliant writer's separate PK wait.
- Lost acknowledgement AFTER real commit recovers original result on a fresh connection without duplicate effect; disconnect BEFORE commit can reexecute the original UUID after actual rollback. These are deterministic faults around real JDBC, not production network qualification.
- Official MySQL triggers reject explicit self-reference on all3revision tables with US022_SELF_SUPERSEDE_FORBIDDEN, ordinary payload updates, predecessor edits and repeated retirement. Composite FKs reject foreign-vehicle predecessor/ledger and each invoice-source revision; unique predecessor rejects branching.
- Caller-transaction source refs preserve exact IDs/type/cutoff, distinguish verified empty from missing type and never create another source/configuration connection. Source loading only reads source data; fixture setup/reset is confined to guarded synthetic schemas.

## QA-DDL-01 failures — Dev-1 official migration fix required

`retirementCannotAlsoChangeImmutableRawPlateCase` and `retirementCannotAlsoChangeImmutableHouseholdCase` fail on both versions: a case-only change combined with setting superseded_at is accepted instead of throwing. Current text comparisons in the official trigger use case-insensitive column collations; the persisted historical payload changes. Plain updates without retirement still reject, so testing only those would miss the defect. Require byte-exact/null-safe immutable text comparisons in Dev-1's sole migration; keep FK/chain/retirement requirements. Do not change these tests to accept mutation or author an independent migration.

[Immediate finding and reproducible SQL](https://github.com/ngocdg103/it3180-SE02/pull/118#issuecomment-7956048976). No failed case relabelled PASS. Rerun the two cases against the corrected official schema, then the relevant DAO suite; do not substitute editing an already-applied trigger by hand for the published handoff.

## Shared integration findings and limits

[Early handoff](https://github.com/ngocdg103/it3180-SE02/pull/118#issuecomment-7955884262) and [actual diagnostic results](https://github.com/ngocdg103/it3180-SE02/pull/118#issuecomment-7956048976) bind these findings to23b9b24:

- SessionAuditTrail drops vehicle metadata keys except request_id. With actual official us019 audit table/procedure and default AuditLogDAO, vehicle registration returns AUDIT_ERROR because the old routine excludes VEHICLE_* actions.
- Same-canonical display correction throws IllegalArgumentException from Set.of duplicate entries.
- Successful register/end followed by nonoverlapping reuse of the canonical plate returns UNKNOWN: the current register path requests a new vehicle identity row despite global canonical uniqueness and an existing ended registry identity. Existing Service/API owner must supply the approved reuse/type-history implementation; no weakening of uniqueness or inference of incompatible identity semantics in DAO.

The real-Service lifecycle diagnostic used a captured/no-op AuditWriter only to isolate those paths; that is NOT durable audit acceptance. The default-audit diagnostic used the real procedure and failed as above. DAO generic SQL-failure rollback checks are not called successful Service-to-durable-audit verification.

During work Dev-1 published84002b6aa39b0384e9dffd42ece6b26bd0b17b77/tree7bb016a33472f6644967fe2def6e30c759021e0a. Its4-file delta adds routine/grant/provisioning/config-test work and has zero shared Java API changes; it does not change the failing revision triggers, SessionAuditTrail or Service lifecycle code. Historical checkpoint: this DAO candidate was initially pinned to the requested23b9b24 dependency; the newer audit routine is not falsely reported as still missing on that newer HEAD, nor are its restricted-principal/provisioning guarantees claimed verified by root fixture tests here. Review/adopt exact corrected shared handoffs explicitly before integration.

NOT RUN: complete Service/DAO/durable-audit/billing path, scoped-principal provisioning and grant negatives, full V01–V20/Eng-S1–S6 integrated acceptance, UI, installed production/deployment. Session monitor availability at the DAO commit seam is tested; full logout/login/role semantics remain shared Service/session integration acceptance. No unrelated full regression rerun. Early local Maven command quoting produced a lifecycle invocation failure and a fixture setup failure before DAO cases; corrected command invocation without weakening assertions. They are harness diagnostics, not included as product PASS or erased by a full-green claim.

## Reproduction and review gate

Apply exactly the official schema.sql, us001_household_apartment.sql, us005_fee_types.sql, us007_billing.sql and us022_vehicles.sql to a NEW `us022_dev2_*_test` schema on each exact MySQL version. Test BeforeAll verifies guarded catalog and actual version before destructive fixture resets. Never point at shared acceptance/production data. No replacement schema is embedded in tests.

Set `BLUEMOON_MYSQL_TEST=1`, use JDK17 and Maven, then run (substitute explicit isolated URL/version; pass user/password privately where needed):

```text
mvn -o test -Dsurefire.useManifestOnlyJar=false -Dtest=VehicleDAOTest,VehicleMySqlIT -Dus022.mysql.url=jdbc:mysql://127.0.0.1:33422/us022_dev2_84_test -Dus022.mysql.version=8.4.0
mvn -o test -Dsurefire.useManifestOnlyJar=false -Dtest=VehicleMySqlIT -Dus022.mysql.url=jdbc:mysql://127.0.0.1:33423/us022_dev2_80_test -Dus022.mysql.version=8.0.46
```

Current expected status is FAILURE solely for the two mandatory upstream DDL regressions. Test setup can inspect performance_schema.data_lock_waits to establish actual lock ordering; these operator-owned isolated fixtures are not a desktop-grants qualification. No schema reset should run concurrently on the same test catalog. Revision/source mutations in fixture/probe setup are synthetic test inputs only.

Independent non-author formal reviews requested from Dev-1 and Dev-3 on PR120; Dev-2 cannot self-approve authored changes as Lead. No merge authorization exercised. Await reviewed official migration/Service/audit handoffs and independent review before integration/QA readiness.


## Rolling dependency refresh and least-privilege DAO correction

Latest shared dependency84002b6aa39b0384e9dffd42ece6b26bd0b17b77/tree7bb016a33472f6644967fe2def6e30c759021e0a was merged preserving existing DAO commits (mergec2200b8d413086ceb9b9df975d1172e0b51ca103). No API or revision-trigger drift; prior evidence remains explicitly attributed to its original candidate. New DAO correction replaces no-op ON DUPLICATE KEY UPDATE with plain INSERT, catches only1062, then retains the ordered locking read. This removes an unnecessary UPDATE privilege requirement without broadening grants or changing fence ordering.

Fresh focused verification: VehicleDAOTest6/6 plus new existingPlateKeyCanBeLockedWithoutNoopUpdate1/1 on8.4.0; the new method1/1 on8.0.46. No FAIL/ERROR/SKIP in these8 executions (7 distinct methods). The prior mandatory retirement failures remain unresolved, not overwritten by these focused green runs. Reused earlier17-case-per-engine evidence applies subject to this narrow delta; no claim of a newly rerun full suite.

Actual scoped-account SQL probes on BOTH engines: SELECT-only billing_vehicle_fence FOR UPDATE fails1142; old no-op plate upsert fails1142; plain INSERT succeeds with SELECT+INSERT-only plate-key permissions, but its subsequent FOR UPDATE also fails1142 (confirmed follow-up probe). The DAO SQL correction removes the no-op upsert requirement; it does NOT establish that the remaining locking operation is usable under those grants. Shared least-privilege locking capability remains required for fence and plate keys. All six official revision-trigger bodies also differ from provisioning regex output because it truncates at the first internal semicolon. [Immediate owner handoff](https://github.com/ngocdg103/it3180-SE02/pull/118#issuecomment-7956509995), [formal shared implementation REQUEST CHANGES](https://github.com/ngocdg103/it3180-SE02/pull/118#pullrequestreview-6462896415). Shared fence capability/provisioning remain Dev1 blockers. No fence privileges broadened in response; temporary synthetic principals removed. Sanitized machine-readable probe results are adjacent to this report. Full provisioning and integrated durable audit remain NOT RUN, not replaced by these narrow SQL checks.
