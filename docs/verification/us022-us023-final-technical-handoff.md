# US-022 / US-023 technical handoff and integration proposal

Recorded 2026-12-23 (+07:00). This is a Lead technical checkpoint, not QA/PO
acceptance or Owner merge authorization. QA candidates remain unchanged.

## Exact frozen candidates

| Candidate | HEAD | Tree |
| --- | --- | --- |
| Main | `96b141251fd7eff8512e45f573120b311feaeca3` | `ce40f5f2560898d3d5d8b4eca25e573c924d4539` |
| integration/us022-rolling | `7d520200762f7b10d61e6bab957203e05c2171f5` | `03e11784416eec712658c122e2a952aeed33ef35` |
| integration/us023-rolling | `0a8437b780a890420890b938f79fc8772e7d8f58` | `7b5536cab2b701fb9fb7787145f88d7e543b19f5` |
| PO PR #129 | `eb096b584b720c6229f485037fdfe94ad2139019` | `41a6bac10149b82776d2966ff9e0737b6090cc75` |

Remote references and ancestry were checked again during this checkpoint. Any
change to a QA candidate requires a new exact HEAD/tree and an affected-delta
handoff. This report and evidence are published on a separate documentation
branch; neither rolling candidate is advanced by this publication.

## US-022 milestone disposition

| Milestone | Lead disposition | Independent gate |
| --- | --- | --- |
| Trusted fixture attestation | Implemented at 7d52020; ephemeral runner-owned HMAC key/nonce, five-minute freshness; live server UUID/version/schema/principal, exact grants/manifest and 11 protective bodies; Java checks actual restricted JDBC identity through official runner | Review of Lead guard/probes requested, not yet received |
| BillingDAO F2 corrective review | Corrective source reviewed; existing 34 live probes plus five added F2 probes pass on each engine | Final independent candidate QA/review pending |
| F1 lifecycle defect | Original resurrection finding remains CLOSED on preserved exact reproduction evidence; no relevant source change since reviewed correction | Prior independent reproduction reused; no new regression evidence |
| OBS-US022-F1-01 canceled login / failedAttempts | No defect found against current contract; see rationale below | Not a new integrated acceptance claim |
| Rolling synchronization | Current main, #118, #119 and #120 verified ancestors of 7d52020 | UI approval is component-scoped; DAO COMMENT/HOLD is not final approval |
| Restricted dual-engine execution | 67 unique live cases per engine across 62-case full run and five-case supplemental run; zero failures/errors/skips in successful runs | These are developer results, not independent QA |
| Independent review of Lead corrections | Requested on #118 and #128; latest retrieved review records contain no approval for 7d52020 guard/probes | OPEN; author cannot self-approve |

US-022 is ready for independent review and QA execution. It remains MERGE HOLD.
It is explicitly retained in final project closure and is not DONE.

### Exact component ancestry

- PR #118 API/Service/billing correction: `a653cb04ebf7f1e89bf04cc40669fc1d71235448`, tree `439cfda1fc8fb12666671078f656d03a840fb5d6`.
- PR #119 UI: `d1bcfe207fbf1e66c49a2e390facf2a921dfd47c`, tree `f578a35453ab8e41ff15b8016e55f43532957dac`.
- PR #120 DAO: `0f42baae009b6c93fb37f2e528dc01618c2ade7b`, tree `00e258db5aa19170548c95c566a01709ff0ae307`.
- Main is merged by `03972bea394ac683ebcc1f5717c14d5afbd9b230`; #118 by `643cfe869554b74f413fe8f2c197955d8bfa7f03`; Lead fixture/probe correction is `7d520200762f7b10d61e6bab957203e05c2171f5`.

### F1 technical review

`SessionContext` increments lifecycleEpoch on login publication, logout/clear and
login start; successful login publication compares the captured epoch atomically.
Session generation/principal/role commit admission is an in-memory O(1) operation.
AuthService performs repository/BCrypt work outside AUTH_LOCK and the session
monitor. Session listener dispatch is outside these monitors. Logout invalidates
the local session immediately without waiting for the login JDBC operation.

The canceled successful login returns INVALID_CREDENTIALS without publishing an
account. This preserves the existing AuthStatus contract and does not resurrect
the session. It is cancellation semantics, not a claim of a wrong password or a
new failed-attempt increment. AccountDAO serializes account-state transitions
with `SELECT ... FOR UPDATE` and commits the updater in that same transaction;
removing the process-wide auth lock does not remove failedAttempts serialization.

The exact preserved late-login/FX probe previously passed 1/1 with logout and
heartbeat true, resurrected false and listenerUnderAuth false; see
[formal corrective review](https://github.com/ngocdg103/it3180-SE02/pull/118#pullrequestreview-6464945952).
AuthService, SessionContext and AccountDAO have no delta from that corrected
source to a653cb0. Current developer AuthServiceTest 12/12 and
SessionCommitAdmissionTest 4/4 are recorded separately in the 81-case run.
UI stale callback/pending behavior retains the exact approved #119 component:
[independent UI approval](https://github.com/ngocdg103/it3180-SE02/pull/119#pullrequestreview-6464795836).
These unchanged checks were not rerun merely to create this report.

### F2 technical review

BillingDAO uses REPEATABLE_READ on one caller-owned transaction. BillingServiceImpl
acquires the publication fence before inserting the period and loading its first
consistent business snapshot. Configuration, effective vehicle extraction,
calculator inputs, invoice lines, vehicle snapshots and source references use
that connection. The invoice/snapshot/source writes commit together or roll back.

The corrective extraction starts from effective unsuperseded membership rows;
LEFT JOIN keeps missing identity/type visible. wasNull checks prevent zero IDs
from substituting for absent rows; unknown/null type and repeated vehicle IDs
fail closed. Active MOTO/CAR mapping must resolve to active fee categories with
the expected charge methods. Incomplete configuration retains legacy fees and
returns IncompleteData; valid active configuration alone suppresses its approved
replacement codes. Preactivation/disabled configuration retains legacy billing
and removes vehicle fee categories. Missing config with active vehicle fees
fails closed. Effective intervals use inclusive start/exclusive end and the
Asia/Bangkok month-start instant. Query timeout is five seconds on the new fence,
config and source statements; this is not a five-second whole-transaction SLA.

VehicleDAO.loadVerifiedSources uses the same membership/time window and
unsuperseded identity/type semantics, duplicate rejection, caller RR transaction
and publication fence. It also rejects references to unknown households. Normal
official FK/ENUM constraints protect those rows in both paths; no constraint or
runtime privilege was weakened. BillingDAO's extraction adds explicit unknown
type rejection. Healthy-schema source semantics are compatible.

Existing actual restricted probes establish fence waiting, verified/empty source
loading, active generation and legacy suppression, preactivation, disabled and
missing configuration, snapshots/source persistence and rollback/replay. Added
probes establish missing effective type, missing identity, overlapping type and
membership rejection, wrong fee-method mapping without legacy suppression, and
inclusive cutoff/duplicate publication without rewriting issued source counts.
VehicleMySqlIT covers source/reference integrity and historical persistence.
Source review and scoped evidence support closing the Lead F2 implementation
finding; independent approval and final integrated QA remain separate gates.

### US-022 executed evidence and correction to previous summary

| Suite/run | MySQL 8.0.46 | MySQL 8.4.0 |
| --- | ---: | ---: |
| VehicleMySqlIT | 28 PASS | 28 PASS |
| LeadBillingWiringMySqlIT original executed methods | 34 PASS | 34 PASS |
| Five additional F2 methods | 5 PASS, completed during this checkpoint | 5 PASS, recovered completed run |
| Unique live methods per engine across the two invocations | 67 | 67 |

All successful rows have 0 FAIL/ERROR/SKIP. The original 34-method report does NOT
contain the five added methods. The prior recovery document incorrectly called
the supplemental five an overlapping subset. This report supersedes that count
statement: they are disjoint methods, verified from JUnit testcase names. Only
the missing five on 8.0.46 were run now; passing historical suites were reused.
The initial 8.4 fixture run had 59 PASS/3 FAIL; its log remains preserved locally
as `us022-live84-initial-fixture-failure.log`. The corrected runs are separately
named; failure history is not replaced by a claim of first-run success.

Additional developer run: AuthServiceTest 12, BillingCalculatorTest 18,
BillingServiceTest 47, SessionCommitAdmissionTest 4 = 81 PASS, 0 FAIL/ERROR/SKIP.
Guard Python 4/4 and trigger parser 4/4 were previously executed after recovery.
Historical independent 185/185 belongs only to b33d7cd and is not current QA.

## US-023 complete integration handoff

The candidate **depends on unmerged US-022 commits**. It is not an independent
US-023-only diff against main. Exact inherited dependencies:

| Component | Commit |
| --- | --- |
| Service implementation/tests/notes | `801083b0aefed6aa84f3d3889415f2eaf0a479b7` |
| Shared permission/grants/audit conflict resolution | `2e9a070e84645ea5fbf983e8eeda6b7998ac872e` |
| API milestone | `0e7ea51915283299001ddf7e9ee9f1cd44c39ee9` |
| DAO/API #128 | `ae7e2ee61880cc3ffef42a04c2a2bf2d3d3d3cea` |
| UI #127 | `f4f09c480648af02974fec4245d4d5e54e04e8b4` |
| US-022 rolling parent | `7d520200762f7b10d61e6bab957203e05c2171f5` |
| Shared provisioning merge (parents Service and US-022) | `f5bf617a106d3272092bdc97edefcba4d69dfdae` |
| UI merge | `176000753ae2fbf1a496a026e9f1d85efea3d9dc` |
| Restricted Service live test | `4283af6ac8ab5b1cd116682990c2b0e7add5715f` |

Provisioning preserves a single delimiter-aware parser and routes both official
TEST paths through create_test_source. Both migrations, restricted grants,
utility/vehicle audit actions and required protective trigger inventories survive
the merge. The runner adds all four utility protective bodies to its existing
11-body inventory. Operator setup is separate from restricted application work;
the runtime has no TRIGGER privilege. No competing UtilityTxHooks seam is added.

Actual integrated Java run: UtilityServiceTest 20, UtilityDAOTest 6,
UtilityContractTest 3, UtilityUiTest 15, ProductionNavigationTest 4,
SessionAuditTrailTest 4 = 52 PASS / 0 FAIL/ERROR/SKIP. Python guard/parser/utility
provisioning = 4+4+2 = 10 PASS. Real MySQL: UtilityMySqlIT 1 and
UtilityServiceMySqlIT 1 = 2 PASS on EACH engine, 0 FAIL/ERROR/SKIP.

Coverage: authorization before protected calls, immutable UUID receipt replay,
current-state business-key reconciliation, full confirmation, amount/key bounds,
duplicate/concurrent fake-transaction scenarios, session/admission invalidation,
audit rollback, UNKNOWN on failed rollback/ambiguous commit, and Rev5 pending UI
classification. Live smoke proves restricted DAO case/zero preservation and
immutable replay plus the real Service/DAO/audit commit path, confirmation,
UNPAID/v0 original receipt versus PAID/v1 current reconciliation and two redacted
audit rows. It does not establish the entire frozen acceptance matrix.

NOT RUN / NOT ESTABLISHED: real UI→Service→MySQL end-to-end; the complete
U01–U20/UI-U01–U12 integrated mapping; all six Rev5 outcome oracles with real
JDBC faults/concurrency on both engines; complete US-007/008/016 invariance matrix;
independent exact-candidate review/QA and PO final acceptance. Local Service test
labels u01-u20 do not certify the frozen U01–U20 matrix.

ProductionModules.java and DashboardView.fxml are byte-identical to current main
in this candidate; no utility/vehicle factory registration or navigation activation
is added. No production migration was executed. Existing module tests use mock
Service/UI ports; production composition remains deferred.

## PO PR #129 focused technical review

Review target is exactly eb096b5/tree41a6bac above. Full diff is one workbook and
six documentation/CSV files; no application or migration file changes.
The existing [independent workbook review](https://github.com/ngocdg103/it3180-SE02/pull/129#pullrequestreview-6472731724)
is at the same full HEAD and is reused for its 15 changed input cells, all 25
unchanged formulas, cached-value reconciliation, unchanged planned effort/cost,
owners and dependencies. No duplicate formula execution, workbook rewrite or
Excel-engine recalculation is claimed here.

Focused textual review agrees with separate PO sign-offs on actual 2026-12-23
(+07:00), 10/10 committed, 10/12 original Sprint 2 backlog, 21/23 full baseline,
and 37/165 task progress as distinct measures. Academic-only US-004 acceptance,
authentic BQT AC12 BLOCKED, OBS-HARNESS-US004-01 OPEN LOW, historical review
deviation and unavailable actual effort/cost remain disclosed. Verdict: APPROVE
for this exact documentation snapshot, not merge authorization. Its US-023
NOT RUN text is a dated earlier snapshot; this later technical handoff records
subsequent implementation results without backdating the PO snapshot.

## Dependency-aware integration proposal — no execution authorized

1. PR #129 can land independently once its applicable Owner authorization is
   supplied. Supporting approval and Lead review do not grant merge authority.
2. US-022 must pass non-author review of Lead guard/probes and final DAO/shared
   correction dispositions, independent full candidate QA, Lead gate check,
   separate PO acceptance/DoD disposition and explicit Owner merge authorization.
   Prepare a reviewed integration PR for the full rolling candidate; merging only
   #118/#119/#120 omits 7d52020. Preserve component ancestry and avoid squash or
   cherry-pick substitution without a newly verified candidate/authorization.
3. US-023 follows accepted/authorized US-022 integration because its candidate
   inherits those commits and shared session/provisioning semantics. Require
   non-author Service/shared integration review, corrected DAO/UI review, full
   independent dual-engine/outcome/invariance QA, PO acceptance/DoD disposition
   and explicit Owner merge authorization for the final candidate. Component
   PRs alone omit Lead Service and shared integration corrections.
4. Before any approved merge, fetch current main, reconcile concurrent changes
   without overwriting them, publish the resulting exact candidate/tree and run
   only affected checks plus required gates. A changed candidate needs review/QA
   disposition; never transfer approvals silently from these frozen hashes.
5. Refresh final acceptance/WBS/RTM/risk records after actual story decisions on
   a separately reviewed documentation delta. This handoff/evidence branch also
   needs applicable review and Owner authorization before main integration.

No merge is performed by this proposal. RG01–RG06 remain OPEN. Production
navigation remains DISABLED; authentic BQT AC12 remains BLOCKED. No production
migration, real-data verification, production readiness or full-project DONE
declaration follows from developer test results.

## Evidence and reproduction

[Case-level results](../test/evidence/lead-closure-20261223/case-results.json)
list exact suite/method names extracted from local completed JUnit XML reports.
The adjacent eight completed Maven logs are copied byte-for-byte;
SHA256SUMS.txt hashes those exact committed bytes (explicit -text attributes).
Private configuration, passwords, ephemeral HMAC keys/nonces and raw JUnit
environment/property dumps are excluded. Known private fixture passwords were
checked against every published log with zero hits.

US-022 execution uses Java17/Maven offline and official disposable provisioning
on each supported engine, `BLUEMOON_MYSQL_TEST=1`, explicit `us022.mysql.url`,
`us022.mysql.version`, `us022.scoped.properties`, and the same branch's
`tools/managed-export/run_fixture.py --config PRIVATE.json -- mvn ...`.
Run full `VehicleMySqlIT,LeadBillingWiringMySqlIT` for independent candidate QA;
the historical 62-case run predates addition of five methods, so a new full run
will contain 67 cases. For the missing-only invocation used here, select the five
supplemental method names listed in case-results.json. Never reuse old attestations.

US-023 reproduction uses its own official fresh combined fixture, synthetic
actor71 plus actor2 and H-DEMO/P0001, verified TLS and restricted BLUEMOON_DB_*
credentials; enable BLUEMOON_US023_IT_ISOLATED=1 and select
UtilityMySqlIT,UtilityServiceMySqlIT through its guarded runner. Private config
must remain outside Git. These recipes are TEST-only, not production instructions.
