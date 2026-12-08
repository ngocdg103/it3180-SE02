# US-003 UI — draft handoff

> Historical UI preparation record. Current production wiring, MySQL evidence and
> outstanding QA/merge gates are in [integration handoff](s2-us003-integration-handoff.md).
> The dependency statements below describe the earlier UI-only SHA.

Nguyễn Quang Minh (Dev-1), WBS **2.1.1.2.2**. Current baseline main
`f1a9ec2fbb7e6c9581695f17b5914c65f7ad6219`.
Requirements: six CONFIRMED US-003 AC at [PR #35](https://github.com/ngocdg103/it3180-SE02/pull/35),
**merged and verified on origin/main**. The old merge blocker is resolved.
Baseline was merged into the UI branch, preserving all pushed commits through `2d4d581`.
Development with mock Service is authorized by the Wave 1 instruction.
**Draft only; not complete production US-003 or QA-approved.**

## Behavior and contract

The existing household resident list supports selecting a person and opening a
versioned editor when injected with `ResidentUpdateService`. The modal reads a
fresh snapshot, edits name/birth date/gender/CCCD, supports confirmed head transfer,
and keeps input on validation, stale, or Service errors. Loading disables duplicate
submission and navigation; dispose closes the modal and ignores late callbacks.
Missing records support explicit retry. ACCOUNTANT remains read-only, RESIDENT is
denied by the existing module/Service permissions. The original create flow is kept.
No production mock or connection is created by a controller.

Proposed additive API: `ResidentUpdateService extends ResidentService` with
`get(long residentId)` and `update(ResidentEditForm)`. `ResidentSnapshot` carries
the DB version. `ResidentEditForm` contains only the editable personal fields,
expected version and optional replacement-head ID/version/confirmation. A second
explicit confirmation follows reading the replacement person's version. Result
uses existing `ResidentResult`, plus `CONFLICT` for stale edits.

UI/Service shared contract files are identical on the two branches. Dev-2/3 have
not yet acknowledged them. Dev-2 [PR #37](https://github.com/ngocdg103/it3180-SE02/pull/37)
contains only a proposed DAO contract, not the update implementation.

The PO-confirmed allowlist in PR #35 assigns **status changes to US-004**, while
the WBS proposes `changeStatus` for US-003. The continuation instruction explicitly
confirms the allowlist; no status-scope decision remains. ID, household, move-in
date and status are not editable here.

Production factories still supply the Sprint 1 Service; the edit button stays
disabled until a real `ResidentUpdateService` is supplied by integration. Do not
interpret this draft PR as a working MySQL update feature in the shipped app.

## Files

- `ResidentEditController`: asynchronous modal, draft preservation, retry,
  head confirmation, permission/lifecycle checks, current theme stylesheet.
- `ResidentPanelController`: selected-row edit action and preserved save notice.
- `ResidentUpdateService`, `ResidentSnapshot`, `ResidentEditForm`,
  `ResidentResult`: additive shared contract.
- `ResidentEditUiTest`: nine JavaFX cases against a scripted Service.

## Test evidence

JDK 17.0.21 / Maven 3.10.2, Enforcer enabled:

```powershell
mvn -o test "-Dmaven.repo.local=C:\Users\NITRO\.m2\repository" "-Dsurefire.useManifestOnlyJar=false" "-Dtest=ResidentEditUiTest,ResidentPanelUiTest,ResidentServiceTest"
```

Historical evidence before requirements merge: **72 tests PASS, 0 failures/errors/skips:** 9 US-003 JavaFX cases, 6 existing
US-002 JavaFX cases, 57 existing resident Service cases. Tests cover field errors,
success/list refresh, duplicate click, stale retained draft/version, Service
exception/retry, missing profile/retry, empty list, revoked permission, loading,
dispose, and explicit head confirmation. A prior run found a save notice being
overwritten by list reload; fixed and the targeted selection passed.
Historical theme-only verification: **9 JavaFX tests PASS**, after commit `ba2099c`
and before the `2d4d581` commit. These results do not establish new DAO/audit integration.

Current verification after merging official main `f1a9ec2`: **15 tests PASS,
0 failures/errors/skips** (ResidentEditUiTest 9, ResidentPanelUiTest 6), Enforcer
enabled. Only the relevant JavaFX selection was rerun:

```powershell
mvn -o test "-Dmaven.repo.local=C:\Users\NITRO\.m2\repository" "-Dsurefire.useManifestOnlyJar=false" "-Dtest=ResidentEditUiTest,ResidentPanelUiTest"
```

This verifies the UI against its mock Service and the existing US-002 flow after
baseline sync. MySQL, real Service/DAO composition and audit acceptance remain
NOT RUN / BLOCKED. No PR is claimed Ready for QA acceptance of full US-003.

Screenshot from real JavaFX controls with synthetic mock data:

![Resident editor](../test/evidence/s2-us003-editor.png)

AC01 UI behavior and AC02/03 presentation have mock evidence. AC04/05 atomic
concurrency/head transfer and AC06 audit rollback need DAO/Service MySQL evidence.
No MySQL integration or manual QA approval is claimed. No full regression run.

## QA and merge gates

Requirements are now on main. #37 is still documentation-only at `5d0ab57`, with
no Dev-2 acknowledgment of the proposed versioned boundary. #42 at `047238a`
supplies the AuditTrail API but is not merged. Service removes the old actorId
request parameter to follow that contract; audit actor comes from SessionContext
inside SessionAuditTrail. No UI change is needed for that internal adjustment.

The official AC01..06 comparison and integration gates are recorded in the
[Service handoff](https://github.com/ngocdg103/it3180-SE02/blob/feature/s2-us003-resident-service/docs/design/s2-us003-service-handoff.md).
Direct [contract discussion on #37](https://github.com/ngocdg103/it3180-SE02/pull/37#issuecomment-7511569651)
and [AuditTrail discussion on #42](https://github.com/ngocdg103/it3180-SE02/pull/42#issuecomment-7511572183)
track the remaining technical handoff. UI behavior already matches the six AC;
no additional residence-status business logic or competing API is introduced.

After DAO/audit dependencies are delivered and agreed, integrate the real Service and
run related MySQL tests. QA reviews the resulting exact SHA and manual business
flow, then dry merge/checks and PO signoff. A local conflict-free dry merge is
only a structural check, not QA approval. PO need not repeat the full suite if
the approved SHA/baseline/checks remain applicable; retest affected parts if they
change. No automatic merge, force push or Sprint 1 tag change.
