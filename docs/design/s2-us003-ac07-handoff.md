# US-003 AC07 — Dev-1 integration, 2026-12-09

> Follow-up: [final #48 synchronization and QA evidence](../test/us003-pr49-sync48-qa.md)
> supersedes the old dependency head and pending-ACK statements below. Dev-2 has
> ACKed the scoped preflight contract; #49 now merges #48 `0ce5f74` and retains
> the explicit household overload with `ResidenceErrors.INELIGIBLE`.

Branch `integration/s2-us003-prep` / PR #49. Main fetched at `98660ae` contains
US-003 AC07 and S2-HEAD-01/02 from #50. No PR merge, QA acceptance or DONE claim.

## Shared contract and ownership

Consumed Dev-2 #48 implementation `a006812`, exact PR head
`0ab5a44fee64c21bd9b57ce7b34606fc90f77d80` (includes evidence `0edaaff`),
by merging that dependency into #49; this does not merge #48 into main.
[Dev-1 ACK / scoped preflight proposal](https://github.com/ngocdg103/it3180-SE02/pull/48#issuecomment-7525227449)
was sent to Dev-2. The existing helper/replay/verification contract is reused;
the new US-003 repository preflight extension awaits Dev-2 review/ACK.

```java
ResidentUpdateRepository.HeadEligibility headEligibility(ResidentSnapshot expected);
// ELIGIBLE / INELIGIBLE / STALE; SQLException remains checked.
```

The interface default is INELIGIBLE: legacy repository adapters cannot silently
authorize a head transfer. Production ResidentUpdateDAO overrides it. Personal
updates without a replacement do not require history or call this method.

Both preflight and apply call Dev-2's existing
`ResidenceHeadEligibility.blocked(connection, residentId, household, instant)`
overload from the DAO package. Passing the server-read household explicitly
ensures history proves membership in the intended household, rather than inferring
it from whichever household history currently projects. No changes to that helper,
ResidenceTimeline, ResidenceDAO, ResidenceCompletionDAO, ResidenceReconciliation,
ResidenceServiceImpl or verification policy were made by Dev-1.

Service performs existing permission, confirmation, same-household and two-version
checks, then invokes the preflight. STALE maps to CONFLICT; INELIGIBLE maps to
VALIDATION_ERROR with field `eligibility`. SQL errors retain sanitized SYSTEM_ERROR.
Permissions/session identity are rechecked before apply. No actor/status/proof is
accepted from UI. UI only maps the server's eligibility error to the existing
replacement-head error label and preserves the draft; it implements no policy.

## Transaction and race behavior

Preflight opens its own transaction, locks household before candidate resident,
compares the complete expected snapshot/version, calls the shared verified-history
helper and rolls back without writes or audit. It cannot authorize later writes.

`apply` independently locks household then residents by ID and rechecks both
snapshots/versions, history eligibility and household membership before any write.
It uses the same Dev-2 helper on the business connection. This accepts only
THUONG_TRU/TAM_TRU proved at replacement time and final replay; TAM_VANG, absent/
unverified history and ended residence fail closed. New valid registration needs
no invented BASELINE. No extra age/CCCD criterion is added for the candidate.

If a residence writer or personal update commits after preflight, its changed
resident version causes CONFLICT. If a caller bypasses preflight with a fresh
snapshot of an ineligible resident, apply still refuses eligibility. Source personal
fields, old/new head relations and versions, and required RESIDENT_UPDATE /
HOUSEHOLD_HEAD_CHANGE events remain in one transaction. Audit failure or session
loss rolls back all writes. S2-HEAD-02 correction/reconciliation remains entirely
Dev-2's implementation, inherited unchanged.

## Fixture and evidence boundary

Use JDK17.0.21, Maven3.10.2, Java enforcer enabled; real MySQL8.4.13 at task-owned
`127.0.0.1:33319`. Separate `bluemoon_dev1_us003_integrated_test`,
`bluemoon_dev1_us003_dao_test` and regression `_test` databases, external private
config and schema-scoped test user. Both BLUEMOON_MYSQL_TEST=1 and
BLUEMOON_US003_IT_ISOLATED=1 are set for integration.

The original thirteen AC01..06 test bodies are unchanged. Only their fixture
adapter installs Dev-2 US-004 migrations and creates explicitly typed
SYNTHETIC_TEST_ONLY histories via BaselineEvidenceVerifier.syntheticTestOnly.
Disposable cleanup drops only fixture evidence/request tables before clearing
history/parents in FK order; no FK/append-only trigger is disabled. Do not run
these fixtures on shared/demo/production data.

No synthetic proof is labelled VERIFIED_BQT. No actual BQT register is supplied
or fabricated. These results prove engineering behavior on isolated synthetic
data, not independent acceptance of real resident verification.

## Reproduction

Set external BLUEMOON_DB_CONFIG for the corresponding dedicated database and the
two integration opt-ins above. Add the local Maven cache argument if needed:

```powershell
mvn -o test "-Dsurefire.useManifestOnlyJar=false" "-Dtest=ResidentUpdateServiceTest,ResidentUpdateWiringTest,ResidentEditUiTest,ResidentPanelUiTest,ResidentServiceTest,RoleBasedAuthorizationServiceTest,SessionAuditTrailTest"
mvn -o -Pmysql-it test "-Dsurefire.useManifestOnlyJar=false" "-Dtest=ResidentUpdateIntegratedMySqlIT,ResidentEligibilityMySqlIT,ResidentUpdateUiMySqlIT"
mvn -o -Pmysql-it test "-Dsurefire.useManifestOnlyJar=false" "-Dtest=ResidentUpdateMySqlIT"
```

Targeted Service/UI/RBAC: **229 PASS**, zero failures/errors/skips (update Service
40, editor UI 10, wiring 3, US-002 panel 6, US-002 Service 57, RBAC109, AuditTrail4).
Local log: `C:\SE-web\.tools\us003-ac07-targeted.log`.

Real MySQL acceptance: **16 AC07 + 13 unchanged AC01..06 PASS**, zero failures/
errors/skips. Initial two UI/MySQL cases also passed in that selection;
`C:\SE-web\.tools\us003-ac07-mysql.log`. DAO regression: **9 PASS**, zero
failures/errors/skips, `us003-ac07-dao.log`.

Final JavaFX/MySQL selection: **3 PASS**, zero failures/errors/skips,
`us003-ac07-ui-final.log`: personal save with masked audit; confirmed eligible
head transfer; real absent-candidate rejection displays the server error, keeps
the edited draft, and leaves the head snapshot and US-003 audit count unchanged.
The two original cases overlap the earlier selection; do not count reruns as
additional distinct coverage. Distinct US-003 MySQL acceptance cases: **32**
(13 original + 16 AC07 + 3 UI), plus the separate nine DAO cases.

Shared contract regression: **28 PASS**, zero failures/errors/skips
(`ResidenceHeadReconciliationMySqlIT` 25, `ResidenceSyntheticBoundaryTest` 3),
`us003-ac07-shared-regression.log`, on the separate regression database.
Command: `mvn -o -Pmysql-it test -Dtest=ResidenceHeadReconciliationMySqlIT,ResidenceSyntheticBoundaryTest`
with the same external config/opt-ins/Java flags above.
Exact PR #48 head was fetched via `refs/pull/48/head`; its final commit only
normalizes evidence line endings, with no source/migration difference from the
tested dependency. It was merged to preserve exact dependency ancestry.

| US-003 AC | Engineering result on this composition |
|---|---|
| AC01 | PASS — allowlisted personal read-back; immutable identity/household/date and committed billing snapshots |
| AC02 | PASS — invalid/missing/duplicate refusals keep complete business/audit state |
| AC03 | PASS — unauthorized Service writes denied; ACCOUNTANT read preserved |
| AC04 | PASS — stale/sequential/concurrent versions preserve committed winner |
| AC05 | PASS — confirmed two-row/version head transfer, one head, US-002 demotion invalidates old editor |
| AC06 | PASS — masked session audit; first/second audit error and session loss roll back fields/heads/versions/logs |
| AC07 | PASS in isolated synthetic integration — shared history eligibility, preflight and transaction recheck, status/version race refusal |

This is **7/7 engineering AC coverage**, not QA acceptance or proof of actual BQT
data verification. #39/#48 merge and preflight ACK/independent QA gates still apply.

The sixteen AC07 cases cover THUONG_TRU/TAM_TRU; TAM_VANG/DA_CHUYEN_DI/DA_MAT;
missing history; legacy baseline without evidence; foreign household; valid new
permanent/temporary registration without BASELINE; no extra candidate age/CCCD
rule; status and personal-version races after preflight; direct DAO refusal when
preflight is bypassed; stale expected snapshot; and missing residence schema.
Refusals compare full resident/household/history/evidence/request/audit/invoice
state; race refusals preserve the other writer's committed database state.

## QA / merge gates

Engineering AC01..07 are assessed separately from QA acceptance. #39 remains a
separate UI QA/PO merge dependency. #48 supplies the shared history/eligibility
implementation and migrations and is still a separate review/merge dependency.
The US-003 preflight extension is sent for Dev-2 ACK; no approval is invented.
#49 remains Draft until those gates are resolved, final main is reconciled and
QA receives the exact final SHA and affected-test evidence. Do not auto-merge.

Deploy only after agreed US-002/version, US-004 history/completion and US-019 audit
migrations are applied by an authorized operator in a maintenance window; DDL is
not transactional. With missing history/schema eligibility fails closed. Never
disable version triggers, infer verification or seed synthetic proof in production.
