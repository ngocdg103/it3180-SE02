# US-023 Service implementation milestone

Recovered on 2026-12-23 after an interrupted workstation session.

## Scope and dependencies

`UtilityServiceImpl` implements the four frozen `UtilityService` methods over
`UtilityRepository` / `UtilityTx`. Backend dependency: PR #128 at
`ae7e2ee61880cc3ffef42a04c2a2bf2d3d3d3cea`; shared API milestone:
`0e7ea51915283299001ddf7e9ee9f1cd44c39ee9`. Shared session admission is inherited
from the US-022 service branch. The preceding integration correction resolves
committed merge markers while retaining vehicle and utility grants, permissions,
audit actions, trigger registration and TEST migrations.

The Service captures principal and generation atomically, checks permission before
protected calls, and checks session validity after reads and at commit admission.
JDBC work runs outside session locks. Record and confirmation operations use the
request ledger, immutable durable replay, locking business-key reconciliation,
full-amount confirmation and transaction-scoped audit writing. Audit after-data
contains only the approved request ID. DTO validation remains in the shared API.

Rev 5 handling preserves UNKNOWN for ambiguous commits, failed rollback and
unclassified repository runtime failures. Successful rollback of an audit failure
returns AUDIT_ERROR. Session revocation suppresses stale publication; authorized
same-actor replay can recover a durable result. No production composition or
navigation is added.

## Developer verification

The completed run on 2026-12-23, before the workstation interruption, recorded:

| Suite | Tests | Failures | Errors | Skips |
| --- | ---: | ---: | ---: | ---: |
| UtilityServiceTest | 20 | 0 | 0 | 0 |
| UtilityDAOTest | 6 | 0 | 0 | 0 |
| UtilityContractTest | 3 | 0 | 0 | 0 |
| SessionAuditTrailTest | 4 | 0 | 0 | 0 |
| Total | 33 | 0 | 0 | 0 |

Local log: `.tools/assignment-22172/us023-service.log` in the primary workspace.
The log ends with BUILD SUCCESS. This is recovered developer evidence, not a new
post-reboot execution or independent QA result.

The 20 Service tests cover authorization, normalization and money boundaries,
immutable UUID replay after confirmation, current-state business-key replay,
cross-actor denial, duplicate races, concurrent confirmation, audit rollback,
stale reads, commit admission rejection, ambiguous commit, rollback failure and
durable recovery after session loss. Test method labels u01-u20 identify local
Service scenarios; independent QA must map them to the frozen acceptance matrix.

## Remaining gates

Independent review of Lead-authored code, real Service/DAO/UI integration and
restricted MySQL execution for US-023 remain pending. In-memory transaction tests
do not establish MySQL locking, restricted grants or UI acceptance. The shared
provisioning correction must retain the fresh US-022 attestation guard when the
rolling branches are combined. US-022/023 main merges are not authorized; RG01–RG06
remain open and production navigation remains disabled.
