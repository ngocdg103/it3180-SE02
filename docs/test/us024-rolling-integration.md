# US-024 rolling integration preparation and QA freeze protocol

Preparation checkpoint: 2026-12-23 (+07:00). This is not a frozen QA candidate.

## Authorized documentation closure checkpoint - 2026-12-23

Owner now authorizes conditional documentation merges in order #137 then #138.
This authorization does not extend to US-024 implementation merges.

- QA was directly requested to publish corrective #137 commit `391194fc7f92dcc0fb86c9b56ddd10dc387cce8e`:
  [publication request](https://github.com/ngocdg103/it3180-SE02/pull/137#issuecomment-7986786016).
  Its remote HEAD still remains `cf285a7`; no correction or 19/19 verification
  of the unpublished commit is asserted. Preserve the existing REQUEST CHANGES
  until its exact source and three corrections have been inspected.
- #138 received a fresh formal non-author APPROVED review as authenticated
  `NHGVinh` (author `ngocdg103`), including a repeated six-cell/package audit:
  [review](https://github.com/ngocdg103/it3180-SE02/pull/138#pullrequestreview-6476362453).
  No #138 merge until corrected #137 is approved/merged and final combined-tree
  compatibility is verified. The previous COMMENT is not used as approval. Live GitHub API records that
  COMMENT under NHGVinh too; the earlier author-account explanation was
  inaccurate. No separate human inspection is claimed.
- Corrected UI milestone #136 is now published at
  `24c967d337481d99b2825ad078087a204e188c9f`, tree
  `6c165d72cccaf8c33e9c44274cc514fc2ea77c92` (`e859c6a` + `24c967d`).
  Preliminary Lead component verification: JDK 17 / Maven 3.9.9, `mvn -B test
  -Dtest=RateAnnouncementUiTest,RateAnnouncementExportAndFormatterTest,FeeRateControllerTest,FeeCategoryControllerTest,RoleBasedAuthorizationServiceTest`
  passed 204 tests, zero failures/errors/skips. This selector excludes the demo
  harness; developer-reported 205 uses a different selector and is not this run.
  All 5 historical E2E manifest checksums match committed blobs. ProductionModules,
  AuditAction, SessionAuditTrail and SessionContext are unchanged against branch base `9e06d49` (not all against current main). Preserve main's newer vehicle/utility audit actions, safe metadata and session lifecycle/commit-admission additions during integration; never copy old component files over them.
  This is component verification only, not integrated restricted dual-engine QA.
- The UI now uses explicit actor-bound export admission: pre-admission invalidation
  prevents publication; admitted work may complete after logout with original-actor
  audit attribution. Confirm this boundary in the applicable independent review
  and final QA; do not impose the superseded blanket post-logout denial semantics.
- Backend #135 remains `a475ef6` with mandatory B-01/B-02 corrections unpublished.
  No component implementation is integrated, no final QA HEAD/tree is frozen,
  and no rolling candidate PR is published at this checkpoint.

After documentation merges, merge latest origin/main into this rolling branch
while preserving this protocol, then integrate only the reviewed corrected
milestones. The older preparation sections below remain history and the detailed
merge/freeze protocol; the current checkpoint above supersedes stale availability
or documentation-authorization statements below.

## Source identities and gates

Branch `integration/us024-rolling` starts from current `origin/main`
`5e518b674644aafb9a4066b8ab826f4a2a7fb0f6`, tree
`9a35d12e6402c57fca0817bf6baf5c0fa3be1c0f`. Both accepted implementations
are ancestors: US-022 merge `6ab08e3f00eda0c901146a27aaa68d3d9b32d8fd`
and US-023 merge `5e518b674644aafb9a4066b8ab826f4a2a7fb0f6`.

Published component checkpoints inspected during preparation:

| Component | Published HEAD | Disposition |
|---|---|---|
| Backend #135 | `a475ef6884553ba17c8a78236d4abb9749a566a6` | B-01/B-02 still present; await Dev-1 assignment 22206 |
| UI #136 | `0426ffaeb0d0964bde24e1220b3cb13cfe6beb96` | Await Dev-3 assignment 22207 public-note/export-admission/reusable-evidence corrections |

Dev-3's backend cross-review identifies mandatory B-01/B-02 at
[#135](https://github.com/ngocdg103/it3180-SE02/pull/135#issuecomment-7981249257).
Dev-1's UI cross-review is at
[#136](https://github.com/ngocdg103/it3180-SE02/pull/136#issuecomment-7981187165)
and reviews the older `1f7218d` UI checkpoint. Existing cross-reviews do not
establish independent approval of unpublished corrections. Obtain independent
reviews of both corrected milestones, with exact reviewed commit IDs, before
freezing the integrated candidate. Do not merge component PRs separately.

Historical disposable merge `ab40807fcf3779cc334e23cbf5c5e453be06c714`
and tree `c0b400ed3db4dc6d133f951db8545385c068c30a` are supplementary developer
evidence on MySQL 8.4.13, not the final candidate or official dual-engine QA.
No component implementation is integrated by this preparation document.

## Required merge resolutions

A `git merge-tree --write-tree` preview of current main plus backend `a475ef6`
conflicts in `Permission.java`, `RoleBasedAuthorizationService.java`, and
`tools/managed-export/provision.py`. Its conflict-containing tree is not a
candidate and must never be used as one.

1. Start from main's provisioning implementation. Preserve `create_test_source`,
   `provision_desktop`, `--desktop-only`, delimiter-aware splitting/extraction,
   exact bounded audit-routine verification, rejection of unreviewed writable
   triggers, and the requirement that every expected protective trigger exists.
   Preserve US-022/023 migration registration and all existing grants.
2. Add `us024_fee_rate_announcements.sql` to the existing test-fixture migration
   sequence after fee-rate DDL and to `expected_triggers`. The existing generic
   missing-trigger check must then cover `trg_fra_immutable_update` and
   `trg_fra_no_delete` as well as every existing protective trigger. Do not
   replace the provisioner with the older component copy or add a second parser.
3. Add only the announcement table's reviewed SELECT and column-scoped INSERT
   grants. Preserve every existing manifest entry exactly. No announcement
   UPDATE/DELETE/TRIGGER grant and no broader database privileges.
4. Preserve `fixture_guard.py`, `run_fixture.py` and their tests. Extend trusted
   snapshot coverage additively for the new protective bodies if required;
   retain runner-owned secrets/nonces, fresh verification, exact schema/engine/
   principal/grant checks and existing US-022/023 attestations. Do not disable
   attestation or substitute a self-asserted runtime fixture.
5. Reconcile the six duplicated shared API/RBAC files into one canonical version.
   Preserve all existing vehicle and utility permissions/mappings, then add
   announcement VIEW for ADMIN/ACCOUNTANT/RESIDENT and EXPORT for staff only.
   The current base has 37 permissions; the expected additive result is 39.
   Keep all existing tests, including separate vehicle/utility tests. The old
   exhaustive RBAC test still hardcodes 29 base permissions; the component copy
   hardcodes 31. Expand its independently specified matrix to all 39 permissions
   with unchanged existing role rules rather than retaining either stale count.
6. Preserve all prior migrations and source/test/evidence blobs outside the
   necessary US-024 changes. Existing US-023 evidence from #132 is already in
   main; do not introduce historical evidence as a new UI change.
7. Confirm `ProductionModules.java` and production navigation/resources remain
   byte-identical to main. An isolated TEST/DEMO harness is the only UI entry.

## Mandatory safety evidence

- B-01: missing announcement table or announcement INSERT failure must roll back
  the fee-rate write and audit together; UI must not report publication success.
  No silent skip on the production path. Cover both initial fee-type creation
  and subsequent rate creation; migrate legacy fixtures explicitly as needed.
- B-02: bind announcement `created_by`, audit actor, and authorized mutation to
  the same captured session. Test logout and replacement at deterministic
  boundaries in both initial and subsequent rate paths; a second unguarded
  SessionContext lookup in the DAO is insufficient.
- Close/disposition B-03 through B-06 against corrected source and tests:
  exception contract, deterministic timestamps/invalid stored dates, injected
  rollback and retrospective/concurrent snapshot invariants, and public notes.
- Public-note safety must be explicit before saving: new notes are resident
  visible; no historical free-text backfill. Verify PII/internal-note handling
  against the corrected milestone and its independent review.
- Export admission must keep the captured actor/session authoritative through
  STARTED, publication of the file, and terminal audit. A check followed by an
  unguarded SessionAuditTrail lookup can attribute a row to a replacement actor.
  Test replacement during admission/audit as well as before/after file writing.

## NOTICE_EXPORT compatibility decision

Retain `AuditAction.NOTICE_EXPORT` with `pham_vi="RATE_ANNOUNCEMENT"` and a
`TB-DG-<announcement-id>` object identifier. Current main's
`append_desktop_audit` already admits NOTICE_EXPORT and STARTED/SUCCESS/FAILED;
`SessionAuditTrail` already retains `pham_vi`, `ma_thong_bao`, `ma_loai_thu`,
`ngay_ap_dung`, `request_id`, and `loi`. This is an additive use of the existing
capability. Do not replace the audit procedure or lose vehicle/utility actions
merely to introduce a new action enum. Preserve existing notice exports and
filter announcement evidence by scope/object, not action alone.

This compatibility decision is conditional on corrected session admission,
independent review, and real restricted desktop STARTED/SUCCESS/FAILED evidence.
No HTML, free-text reasons, local paths or credentials belong in audit metadata.

## Commands and final QA handoff

These are preparation commands, not executed results. Reconfirm selectors against
the corrected milestones before freezing; add their new regression tests.
Use JDK 17 and Maven 3.9.x from the final candidate checkout.

```powershell
git rev-parse HEAD
git rev-parse 'HEAD^{tree}'
git merge-base --is-ancestor 6ab08e3f00eda0c901146a27aaa68d3d9b32d8fd HEAD
git merge-base --is-ancestor 5e518b674644aafb9a4066b8ab826f4a2a7fb0f6 HEAD
# Repeat for BOTH exact independently reviewed corrected component commits.
git diff --check origin/main...HEAD
mvn -B -DskipTests test-compile
mvn -B test '-Dtest=FeeRateAnnouncementContractTest,FeeRateAnnouncementServiceTest,FeeRateServiceTest,FeeTypeServiceTest,RoleBasedAuthorizationServiceTest,RateAnnouncementUiTest,RateAnnouncementExportAndFormatterTest,RateAnnouncementDemoHarnessTest,FeeRateControllerTest'
python -m unittest discover -s tools/managed-export -p 'test_provision_triggers.py'
python -m unittest discover -s tools/managed-export -p 'test_us023_provision.py'
python -m unittest discover -s tools/managed-export -p 'test_fixture_guard.py'
```

Execute separately on **MySQL 8.0.46** and **MySQL 8.4.0**, on fresh exclusive
synthetic TEST schemas, with the exact final candidate checkout. Record actual
server versions rather than infer them from port or binary labels. Use distinct
schema/principal/private config paths for each engine. The existing trusted guard
requires source names beginning `us022_dev2_` and ending `_test`; retain this
validation until an independently reviewed additive extension changes it.

```powershell
# Repeat for each engine with real port/CA and NEW names/private paths.
# ME_ADMIN_USER / ME_ADMIN_PASSWORD are supplied privately to the operator.
python tools/managed-export/provision.py --desktop-only --test-fixture --host 127.0.0.1 --port <engine-port> --source <us022_dev2_us024_engine_run_test> --managed <us024_engine_run_me_test> --prefix <unique-prefix> --ca <absolute-ca.pem> --secrets <private-outside-repo.json>
# Prepare private runner config: provisioning result plus absolute `ca` field.
# Point this private properties file at that SAME source and desktop identity;
# use verified TLS/CA JDBC settings. Never use the operator account for runtime.
$env:BLUEMOON_DB_CONFIG = '<private-outside-repo-db.properties>'
$env:BLUEMOON_MYSQL_TEST = '1'
$env:BLUEMOON_US024_IT_ISOLATED = '1'
python tools/managed-export/run_fixture.py --config <private-runner-config.json> -- mvn -B test '-Dtest=FeeRateAnnouncementMySqlIT'
```

`DatabaseConfig`'s explicit username override is `BLUEMOON_DB_USERNAME`, not
`BLUEMOON_DB_USER`. Clear conflicting DB URL/username/password overrides before
using the private properties file. Provisioning is operator-only; runtime uses
scoped desktop credentials. The published old IT's UPDATE/DELETE exceptions on a
restricted account prove grant denial, not that immutable triggers fired. Add
separately attributed operator trigger checks; do not relabel admin DDL/setup or
admin trigger drills as restricted-runtime execution.

QA must also run the corrected reusable real E2E harness, AC01-AC05 matrix,
B-01/B-02 adversarial cases, additive upgrade/rollback, no-history-backfill,
chronological/retrospective/concurrent announcements, unchanged populated US-007
invoice snapshots, restricted exports/audits, unchanged old notices, and affected
US-022/023/navigation regressions on both engines. Exact commands for new harnesses
remain pending assignment 22207 publication; do not invent a selector or a PASS.

Only after corrected commits and independent cross-reviews are available: merge
backend then UI into this branch, resolve the above additively, run focused
compilation/regressions, verify ancestry and exact source tree, and publish a
Draft rolling integration PR. Publish full HEAD/tree, both reviewed components,
base, commands, reports and evidence checksums. Any later source change invalidates
the frozen identity and requires affected re-verification.

## Other review checkpoints and governance

Closure PR #138 passed formal read-only Lead review at exact HEAD `975331f`:
[review](https://github.com/ngocdg103/it3180-SE02/pull/138#pullrequestreview-6476145890).
No closure merge authorization is inferred.

Evidence PR #137 still publishes `cf285a730cd5b90c102abcf0cf11e6b226bfb7a9`
at this checkpoint. Corrective commit `391194fc7f92dcc0fb86c9b56ddd10dc387cce8e`
(expected tree `6a975cfe54f25ad7ed6847f42d700550adf7474d`) was not available via
GitHub's commit API. Once published, review all three corrections from the
[prior review](https://github.com/ngocdg103/it3180-SE02/pull/137#issuecomment-7981215954),
recompute 19/19 committed-blob checksums, preserve original historical reports,
and publish a new formal review. No evidence merge authorization is inferred.

Original baseline 23/23 academic acceptance and committed Sprint 2 10/10 remain
separate from this unfinished extension. No US-024 implementation merge before
independent QA and Owner authorization. No production navigation activation.
RG01-RG06 OPEN; authentic BQT AC12 BLOCKED; no production-ready declaration.
