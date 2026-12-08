# US-003 Service — mock repository development handoff

Owner: Nguyễn Quang Minh (Dev-1), WBS **2.1.1.2.3**. Source baseline main
`86d84517da2e1aa68bce1f01e99b9b968d014981`; requirements proposal
[PR #35](https://github.com/ngocdg103/it3180-SE02/pull/35), head `e56c0d4`.
**Not production integration; no integration PR until dependencies are met.**

The supplied `SE_02_Implementation_WBS (1).xlsx` was read using shared file access
because Excel holds it open. SHA-256: `5b128cfa0701df127e9042366aea8ef4a5efd011d1dcf71b72b4c152df9afbaa`.
All cell values on all five sheets match the repository workbook (whose hash is
`d8441de1c811a272146d5662a769260dd937bf7f48972aef16cc41c544629b7d`).
This confirms assignments, not approval of the contracts marked “Chưa chốt”.

## Implemented for mock development

- Additive `ResidentUpdateService extends ResidentService`: `get(long)`,
  `update(ResidentEditForm)`. Original create/list methods delegate to the existing
  US-002 service. No production factory is changed and no mock is wired into the app.
- `ResidentSnapshot(Resident, version)` and allowlisted `ResidentEditForm` prevent
  caller changes to ID, household, move-in date, or residence status.
- ADMIN-only update before any reads, session actor, field validation, age-14 CCCD
  boundary, Unicode name normalization, stale versions, confirmed same-household
  head replacement, sanitized failures. Recheck permission/session before write.
- `ResidentUpdateRepository` is a **proposed interface** for Dev-2; no replacement
  for Dev-2's DAO, no migration, and no home-grown audit implementation.

US-003-S2-AC01/02/03/04/05 have Service tests against a scripted repository.
AC04 atomic concurrency and AC05 two-row head invariant still require real DAO tests.
AC06 audit rollback/redaction remains blocked on Dev-3 US-019 and the DAO transaction.
Mock exceptions show Service error handling; they do not prove MySQL rollback.

## Proposed transaction contract for Dev-2 / Dev-3

`findById(id)` returns the DB version. `apply(UpdateRequest)` checks both versions,
household membership and uniqueness under household-before-resident locks. On head
transfer it demotes the old head to KHAC and promotes the selected person in the
same transaction as the personal update, version increments and required audit.
Audit failures roll back every write. Audit uses the session actor passed by the
Service; payloads exclude full names/birth dates and mask CCCD. Never serialize the
whole UpdateRequest into a log. All other resident writers (US-002/004) must follow
the version protocol, including head demotion, so stale editors are detected.

Outcomes: Updated(snapshot), Missing, Stale, Rejected(fieldErrors), or checked
ResidentDuplicateException / SQLException. Nothing is written on refusal/error.
The Service never separately commits an audit call or performs a second update to
complete a head transfer. This proposal requires acknowledgment; it is not an
agreed team contract yet. Coordinate on Dev-2 [PR #37](https://github.com/ngocdg103/it3180-SE02/pull/37).

`changeStatus` remains with US-004 according to PO-confirmed US-003 in PR #35;
the workbook method name is a proposal. Lead must reconcile this with the Wave 1
instruction before acceptance. Do not invent status mutations in US-003.

## Verification

JDK 17.0.21, Maven 3.10.2. Enforcer enabled. Targeted command:

```powershell
mvn -o test "-Dmaven.repo.local=C:\Users\NITRO\.m2\repository" "-Dsurefire.useManifestOnlyJar=false" "-Dtest=ResidentUpdateServiceTest,ResidentServiceTest,RoleBasedAuthorizationServiceTest"
```

**189 tests, 0 failures/errors/skips**: 35 new Service cases, 57 US-002 cases,
97 RBAC cases. No full regression. MySQL US-003 integration: **BLOCKED / NOT RUN**
because main has no update/version/audit DAO or migration. No QA approval claimed.

## Remaining delivery gates

PR #35 Lead approval + merge; Dev-2 DAO/migration and agreed DTO/outcomes; Dev-3
transactional audit contract; production composition with UI; MySQL success,
duplicate/stale/concurrent head-transfer and audit-failure rollback tests; QA on
the delivered SHA; dry merge and required checks. Only then open the complete
Service/integration PR into main. PO owns merge. No tags or main changed here.
