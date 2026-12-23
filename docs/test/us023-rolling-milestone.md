# US-023 isolated rolling milestone — 2026-12-23

## Components

- Service: `801083b0aefed6aa84f3d3889415f2eaf0a479b7`.
- API/DAO: PR #128 `ae7e2ee61880cc3ffef42a04c2a2bf2d3d3d3cea`.
- UI: PR #127 `f4f09c480648af02974fec4245d4d5e54e04e8b4`.
- US-022 guard/probes: `7d520200762f7b10d61e6bab957203e05c2171f5`.
- Main baseline: `96b141251fd7eff8512e45f573120b311feaeca3`.

All components are inherited through merges. The shared provisioning conflict
was resolved by retaining one delimiter-aware parser, routing both TEST entry
points through `create_test_source`, and applying both vehicle and utility
migrations. The runner now binds all required utility trigger bodies in addition
to the existing US-022 inventory; desktop grants remain restricted. Production
composition and navigation are unchanged.

## Fresh developer verification

The merged candidate passed 52/52 focused Java tests, zero failures/errors/skips:
UtilityServiceTest 20, UtilityDAOTest 6, UtilityContractTest 3, UtilityUiTest 15,
ProductionNavigationTest 4 and SessionAuditTrailTest 4. The JavaFX unnamed-module
warning was non-fatal. Python guard/provisioning tests passed 10/10 (4 + 4 + 2).

`UtilityServiceMySqlIT` verifies a real Service → restricted UtilityDAO →
append_desktop_audit transaction, confirmation, original UNPAID/v0 UUID replay,
current PAID/v1 business-key reconciliation, and exactly two redacted audit
events. It verifies the actual JDBC identity with the trusted runner first.
`UtilityMySqlIT` independently exercises case/leading-zero separation, immutable
receipt reconstruction and rejection of direct immutable-entry updates.

The two live tests run against freshly provisioned official disposable schemas,
using separate restricted runtime identities and verified TLS on MySQL 8.0.46
and 8.4.0. Both completed runs passed 2/2, zero failures/errors/skips per engine.
Raw private provisioning material is outside Git. Local logs and JUnit
reports are under `.tools/assignment-22172/us023-live80` and `us023-live84` in the
primary workspace. Consult their completed totals before reporting execution
status; this document does not replace the raw logs.

To reproduce, provision a new TEST fixture with this branch's `provision.py`,
seed synthetic actor 71 and household H-DEMO/P0001 as operator, then run
`UtilityMySqlIT,UtilityServiceMySqlIT` through `run_fixture.py --config PRIVATE.json`.
Set `BLUEMOON_MYSQL_TEST=1`, `BLUEMOON_US023_IT_ISOLATED=1`, Java 17 and restricted
`BLUEMOON_DB_*` settings. The existing DAO test also uses synthetic actor 2.
Keep the ephemeral attestation and credentials outside tracked evidence.

## Limits and next gates

The JavaFX UI suite uses a mock Service. This does not constitute a real UI →
Service → MySQL end-to-end run. The two live smoke cases do not establish all
U01–U20 concurrency/outcome oracles on both engines. Independent review of
Lead-authored Service, shared provisioning, guard and probes remains required.
Full restricted integration/QA matrix, F1/F2 disposition and PR #129 technical
review remain outstanding. No final story acceptance or production readiness
is claimed. No US-022/023 main merge authorization exists; RG01–RG06 remain open
and production navigation remains disabled.
