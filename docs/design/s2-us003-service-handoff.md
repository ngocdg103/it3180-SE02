# US-003 Service — mock repository development handoff

> Historical preparation record. DAO #46 is now composed with the default production
> factory; current integration/QA status is in [integration handoff](s2-us003-integration-handoff.md).
> The old dependency and NOT RUN statements below describe the earlier preparation SHA.

Owner: Nguyễn Quang Minh (Dev-1), WBS **2.1.1.2.3**. Source baseline main
`f1a9ec2fbb7e6c9581695f17b5914c65f7ad6219`; official requirements
[PR #35](https://github.com/ngocdg103/it3180-SE02/pull/35) **merged**.
Verified six CONFIRMED US-003 AC on origin/main. The old source snapshot
`86d8451` and tests below remain historical evidence. Main was merged into this
branch without rebasing or removing `5ca2438` or its preceding commits.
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
- ADMIN-only update before any reads, session identity guard, field validation, age-14 CCCD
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
Audit failures roll back every write. The DAO injects Dev-3's `AuditTrail` from
[PR #42](https://github.com/ngocdg103/it3180-SE02/pull/42), head `047238a`,
and calls `record(connection, action, objectId, before, after)` before commit.
**Actor is not passed by the Service or in UpdateRequest**; `SessionAuditTrail`
resolves it from SessionContext. This corrects the earlier `actorId` proposal.
Pass allowlisted raw field maps; Trail handles redaction. Never serialize the
whole UpdateRequest into a log. All other resident writers (US-002/004) must follow
the version protocol, including head demotion, so stale editors are detected.

Outcomes: Updated(snapshot), Missing, Stale, Rejected(fieldErrors), or checked
ResidentDuplicateException / SQLException. Nothing is written on refusal/error.
The Service never separately commits an audit call or performs a second update to
complete a head transfer. This proposal requires acknowledgment; it is not an
agreed team contract yet. Coordinate on Dev-2 [PR #37](https://github.com/ngocdg103/it3180-SE02/pull/37).

The existing signature is retained except for removing `actorId`:
`UpdateRequest(expected, replacement, replacementHead)`; no second Repository or
alternative audit contract is introduced. `findById` returns a real DB version;
`apply` must recheck both versions in its write transaction, not merely rely on
the Service precheck. Dev-2 owns the version migration/backfill and US-002/004
writer participation. Proposed error mapping: Missing -> NOT_FOUND, Stale ->
CONFLICT, Rejected -> VALIDATION_ERROR with field keys, duplicate exception ->
DUPLICATE; SQL/audit error -> sanitized SYSTEM_ERROR. Permission denial remains
AccessDeniedException before reads/writes.

For `RESIDENT_UPDATE`, use resident ID as objectId and the existing ResidentDAO
audit field keys (ma_nhan_khau, ma_ho, ho_ten, ngay_sinh, gioi_tinh, so_cccd,
quan_he_chu_ho, ngay_chuyen_den). For `HOUSEHOLD_HEAD_CHANGE`, reuse #42's
objectId=maHo and keys `ma_ho`, `ma_chu_ho_cu`, `ma_chu_ho_moi`. Those keys
already exist in SessionAuditTrail.PLAIN; no allowlist expansion is needed.
Production must inject SessionAuditTrail, not AuditTrail.NONE. Null CCCD maps
need null-tolerant construction, matching #42 ResidentDAO (Map.of rejects null).

Direct coordination: [Dev-2 thread](https://github.com/ngocdg103/it3180-SE02/pull/37#issuecomment-7511569651),
[Dev-3 thread](https://github.com/ngocdg103/it3180-SE02/pull/42#issuecomment-7511572183).
At inspection #37 remains documentation-only at `5d0ab57`; no acknowledgment or
DAO implementation has been received. #42 supplies a concrete audit contract,
but is not merged. Do not report either dependency as integrated into US-003.

`changeStatus` remains with US-004 according to PO-confirmed US-003 in PR #35;
the workbook method name is a proposal. The continuation instruction explicitly
confirms this scope; there is no remaining status-scope decision blocking US-003.

## AC comparison against official main f1a9ec2

| CONFIRMED AC | UI / Service implementation | Remaining real integration evidence |
|---|---|---|
| AC01 allowlisted update, immutable identity/household/date/status/invoices | Form allowlist, immutable values from persisted snapshot, existing create delegates | DAO round trip/read back; invoice snapshot unchanged |
| AC02 missing/invalid/duplicate data leaves all records unchanged | Field validation, age-14 boundary, duplicate mapping, retained UI draft | Unique constraint and rollback including head rows |
| AC03 permission denial before DB write, ACCOUNTANT read | Existing permission checks before reads and apply; session change guard | MySQL before/after denied requests |
| AC04 reject second write using same version | UI retains expected version; Service precheck and Stale mapping | DAO compare under lock and concurrent requests |
| AC05 confirmed same-household atomic head replacement | Form confirmation, two expected versions, same-household precheck | Two-row/version transaction and concurrent US-002 invariant |
| AC06 audit transaction, redacted before/after | Align with #42 actor-free AuditTrail; no separate Service audit commit | Actual update/head/audit rollback, actor and redaction assertions |

The real difference found against #42 was actor ownership and is corrected.
The six AC do not require a redesign of the existing UI or a residence-status API.

## Verification

JDK 17.0.21, Maven 3.10.2. Enforcer enabled. Targeted command:

```powershell
mvn -o test "-Dmaven.repo.local=C:\Users\NITRO\.m2\repository" "-Dsurefire.useManifestOnlyJar=false" "-Dtest=ResidentUpdateServiceTest,ResidentServiceTest,RoleBasedAuthorizationServiceTest"
```

Historical result at `5ca2438`: **189 tests, 0 failures/errors/skips**: 35 Service cases, 57 US-002 cases,
97 RBAC cases. No full regression. MySQL US-003 integration: **BLOCKED / NOT RUN**
because main has no update/version/audit DAO or migration. No QA approval claimed.

Current verification after merging `f1a9ec2` and removing the actor payload:
the same targeted command passed **190 tests, 0 failures/errors/skips**
(ResidentUpdateServiceTest 36, ResidentServiceTest 57, RBAC 97). The added case
rejects a different ADMIN session appearing during the initial read, before apply.
The unit repository observes session identity at its write boundary; it does not
implement AuditTrail or prove audit storage/rollback. This is current mock-boundary
evidence, not DAO/AuditTrail integration acceptance.

### Targeted MySQL acceptance plan once Dev-2 delivers

Use a disposable `_test` database and the agreed US-003 migration plus #42's
`us019_audit_log.sql`. Production-equivalent wiring injects SessionAuditTrail.
Run real ResidentUpdateService -> delivered DAO, not the unit repository:

1. AC01: seed through US-002, read version, update and independently read DB back;
   compare immutable fields, row identity and existing billing snapshot records.
2. AC02: invalid/missing fields and duplicate CCCD; capture both head rows and
   versions, audit row count and whole resident state before/after refusal.
3. AC03: ACCOUNTANT/RESIDENT/no session direct update leaves DB/audit unchanged;
   ACCOUNTANT get remains permitted.
4. AC04: two requests with the same version, controlled separate connections;
   one commits, the second returns CONFLICT and preserves the first commit.
5. AC05: reject absent confirmation, self/other household/stale replacement;
   valid transfer updates two relations/versions with exactly one head. Race
   with a US-002 head replacement and assert no stale success/duplicate heads.
6. AC06: actual audit rows have session actor, correct action/object/allowlisted
   before/after and masked PII. Force audit SQLException after the business
   updates and assert rollback of personal fields, both relations/versions and
   both audit events. Test missing session at the audit boundary similarly.

Only execute these assertions against the delivered DAO/contract. Do not invent
SQL table/column names or count the mock error-handling tests as these results.

## Remaining delivery gates

Requirements merge gate is **resolved** at `f1a9ec2`. Remaining: Dev-2
acknowledgment and DAO/migration; #42 approval/merge (or an explicitly stacked
integration baseline); production composition with UI; MySQL success,
duplicate/stale/concurrent head-transfer and audit-failure rollback tests; QA on
the delivered SHA; dry merge and required checks. Only then open the complete
Service/integration PR into main. PO owns merge. No tags or main changed here.
