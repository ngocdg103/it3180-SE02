# US-003 UI — draft handoff

Nguyễn Quang Minh (Dev-1), WBS **2.1.1.2.2**. Baseline main `86d8451`.
Requirements: PO-confirmed US-003 at [PR #35](https://github.com/ngocdg103/it3180-SE02/pull/35),
head `e56c0d4`, still awaiting Lead approval/merge at inspection on 08/12/2026.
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
the WBS proposes `changeStatus` for US-003. This draft follows that allowlist and
does not implement status mutation. Lead must resolve the Wave 1 wording before
acceptance. ID, household, move-in date and status are not editable here.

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

**72 tests PASS, 0 failures/errors/skips:** 9 US-003 JavaFX cases, 6 existing
US-002 JavaFX cases, 57 existing resident Service cases. Tests cover field errors,
success/list refresh, duplicate click, stale retained draft/version, Service
exception/retry, missing profile/retry, empty list, revoked permission, loading,
dispose, and explicit head confirmation. A prior run found a save notice being
overwritten by list reload; fixed and the targeted selection passed.

Screenshot from real JavaFX controls with synthetic mock data:

![Resident editor](../test/evidence/s2-us003-editor.png)

AC01 UI behavior and AC02/03 presentation have mock evidence. AC04/05 atomic
concurrency/head transfer and AC06 audit rollback need DAO/Service MySQL evidence.
No MySQL integration or manual QA approval is claimed. No full regression run.

## QA and merge gates

After requirements/DAO/audit dependencies merge, integrate the real Service and
run related MySQL tests. QA reviews the resulting exact SHA and manual business
flow, then dry merge/checks and PO signoff. A local conflict-free dry merge is
only a structural check, not QA approval. PO need not repeat the full suite if
the approved SHA/baseline/checks remain applicable; retest affected parts if they
change. No automatic merge, force push or Sprint 1 tag change.
