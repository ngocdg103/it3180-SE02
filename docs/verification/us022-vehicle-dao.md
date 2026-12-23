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


## Exact a982cc8 corrective dependency ? fresh dual-engine verification

Merged a982cc8b5dd64ff0a15543d97736680f8e42097d/tree93df4403167299d643b35b11b3d42442c91f5476 preserving all DAO commits (merge596749d912d703d44b89a67aa61b85a6db0fe0c0). API/DTO signatures unchanged; DAO production source unchanged from864faf5. Remote later8b44ff7 observed, not silently adopted into these results. Applied the exact complete official us022 migration on existing isolated8.0.46/8.4.0 catalogs; no independent migration or production execution. Initial8.0 connection-before-server-ready refusal occurred before any SQL and was retried once ready; recorded locally, not a product test result.

Fresh VehicleMySqlIT: each engine25run/24PASS/1FAIL/0ERROR/SKIP. The18 existing DAO cases include both formerly failing case-only retirement tests, now PASS with unchanged assertions, immutable replay/current RR, actual observed concurrent fence waits, rollback winner, UNKNOWN recovery, bounded I/O, source integrity and composite FKs. Seven additional real Service-to-DAO-to-official-procedure tests cover same-canonical correction + exact seven-key CORRECT audit metadata, real audit insert then injected failure rollback, admission-denied rollback, same-household transfer/adjacent membership, finite-original-interval reuse, open-ended registration/end/reuse, and post-commit UNKNOWN reconciliation without duplicate domain/audit. Results are48passing and2failing executions across25distinct methods, not50unique tests. Operator credentials: NEVER substitute these for restricted desktop acceptance.

**V13 OPEN**: originally open-ended register?end?reuse returns UNKNOWN on both engines. Service end leaves the original type interval open; reuse appends a new type with no predecessor, correctly rejected by DAO overlap validation. Finite originally bounded type reuse now succeeds, preserves same vehicle and exact original replay; it does not prove the open-ended case. Service owner must reconcile immutable type intervals without weakening overlap/history invariants. Original15PASS/2FAIL artifacts remain unchanged and distinct from [a982 MySQL8.4.0](evidence/us022-vehicle-dao/a982-mysql84.json) and [a982 MySQL8.0.46](evidence/us022-vehicle-dao/a982-mysql80.json). Minimal sanitized command-result summaries are adjacent.

[Incremental shared review](https://github.com/ngocdg103/it3180-SE02/pull/118#pullrequestreview-6463219152): retirement, seven-key correction metadata and duplicate Set construction findings CLOSED for this delta; V13 remains OPEN. Existing AUTH_LOCK/FX and missing runtime BillingDAO fence/config/source composition remain OPEN. Restricted1142/provisioning are not cleared by these operator runs; later8b44 requires separate verification. No integration-ready/QA ACCEPT declaration. Dev2 tests exercise shared Service behavior but do not edit Dev1 files.

Fresh focused VehicleDAOTest6/6 and SessionAuditTrailTest4/4 PASS (0FAIL/ERROR/SKIP); audit privacy/masking assertions unchanged. These10 unit executions overlap prior evidence and are not added as unique acceptance cases.


## Exact8b44ff7 scoped-privilege/provisioning verification

Dependency8b44ff7ee23e5f24316ec8ae75b706a15be77331/tree25c45657f8bab2192e85b4af1cbfd269794d46a5 merged preserving all prior commits (merge5b891b8a4450da77e65f339cf1689ad43cdea893). DAO production source unchanged. Official complete migration applied to existing isolated MySQL8.0.46/8.4.0 schemas; test fixture now requires all8official US022 trigger names, including both protective triggers. All8US022 and3existing us003/us019 trigger bodies match actual ACTION_STATEMENT on each engine. Parser2/2unitPASS. Local loopback test TLS uses a private fixture CA and localhost/127.0.0.1 certificate; PyMySQL and restricted Connector/J use CA+hostname verification, no system trust change or production qualification.

**Important credential distinction:** official provision_desktop fails on BOTH engines because grant_desktop rejects manifest column payload_sha256 with its [a-z_]+ validator. The partial principal is locked (verified), then removed. To verify unaffected restricted runtime behavior, separate TEST principals were manually issued EXACTLY the published manifest table/column/procedure grants, with REQUIRE SSL, no extra privileges. These are actual restricted accounts, not administrator runtime connections, but are NOT successful official provisioning. Setup/reset/lock observation use operator connections; explicitly named restricted tests use only scoped application connections. Secrets remain outside the repository and are absent from tracked evidence.

Fresh28-case JDBC suite on EACH engine:26PASS/2FAIL/0ERROR/SKIP. Two scoped runtime cases PASS real Service/DAO register/correct/audit/rollback/replay, exact seven-key metadata, observed concurrent UUID fence waiting and committed UNKNOWN recovery on fresh scoped connections. Former retirement failures, legitimate retirement-only transitions, source composite FKs/history and original recovery cases remain PASS. Additional invoice-source assertion reconstructs original raw identity/version/type/membership/count from retained composite source IDs after a later DAO append; this is persistence isolation, NOT proof that Service permits changing issued cutoffs. Its targeted execution is recorded separately, not added as unique cases.

The2FAIL per engine are independent: V13 originally-open registration?end?reuse still returns UNKNOWN; actual restricted BillingDAO transaction returns from acquireFence while another restricted connection still owns the fence. The latter confirms the previously reported actual default no-op wiring with a real holder/observer, not mock counts. Billing config/source/invoice composition remains Dev1-owned and incomplete; no full integrated billing PASS claimed. Scoped SQL checks per engine:3positive (fence lock, plate INSERT, plate lock) PASS;16prohibited mutations/DELETE/protected reads rejected with1142/1143 or protective1644. Effective SHOW GRANTS captured; inherited/default/mandatory roles and schema-wide/proxy grants absent. No privilege broadened to make a failing query succeed.

Provisioning completeness has another OPEN counterexample: remove required trg_vpk_immutable_update in the isolated fixture and desktop_manifest ACCEPTS on BOTH engines because it only iterates present triggers. Official migration restored in finally. An unexpected writable trigger is correctly rejected. Delimiter BODY EXTRACTION is verified; mandatory inventory admission is NOT. Dev1 must require expected trigger presence as well as exact bodies, and permit safe non-leading digits in explicit reviewed column identifiers. Do not skip mismatches or change independent expected results.

Evidence: [8.4.0 cases](evidence/us022-vehicle-dao/8b44-mysql84.json), [8.0.46 cases](evidence/us022-vehicle-dao/8b44-mysql80.json), [scoped grants/negatives/provision results](evidence/us022-vehicle-dao/8b44-scoped-provisioning.json), [exact inputs](evidence/us022-vehicle-dao/8b44-inputs.json). Original15PASS/2FAIL and a98224PASS/1FAIL artifacts are unchanged; repeats are not summed as unique tests. Fresh DAO6+audit-redaction4unit tests10/10PASS; previous focused integration10/10 evidence preserved for unchanged units. Actual AUTH_LOCK/FX finding remains OPEN with applicable prior deterministic evidence (no relevant Java change). Full official desktop issuance, managed-export full provisioning, vehicle billing E2E, complete V01?V20/Eng-S1?S6 and final independent acceptance remain NOT RUN/blocked. No main merge, production migration/navigation or DONE.

Current full focused reproduction also requires -Dus022.scoped.properties=<private external properties file> alongside explicit isolated URL/version. Properties include the scoped user/password, sslMode=VERIFY_IDENTITY and fixture truststore settings. Never pass real credentials in a published command or point this fixture-reset suite at a non-test catalog. Official provisioning failure and manually issued manifest-equivalent fixture credentials must remain separately labelled.
