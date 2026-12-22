# US-015 — confirmed Service session race; closure BLOCKED

**Latest progress supersedes the corrective-to-do/Owner-policy-pending aspects of earlier snapshots below:** [readiness record](closure-readiness.md): current corrective122 HEAD7c02/tree120471a8 engineering APPROVED, full Owner-forwarded QA22/22 narrative received; raw publication review, authorized integration/final identity and renewed PO still pending. Owner explicitly approved D-US015-DEC12-13-REMEDIATION as recorded122/7960685210; policy decision is no longer unanswered, but operational conditions remain. Original main defect/history and prior failures are preserved, not a claim that an unmerged corrective candidate is still unfixed or already DONE.

**Current story verdict: BLOCKED by a confirmed Service session race.** Historical QA/PO acceptance remains valid evidence of its tested scenarios, not current readiness or a waiver of this newly demonstrated defect. The earlier missing-reference-only assessment is superseded by [formal REQUEST CHANGES6462986158](https://github.com/ngocdg103/it3180-SE02/pull/76#pullrequestreview-6462986158) and [PO status correction7957375752](https://github.com/ngocdg103/it3180-SE02/pull/76#issuecomment-7957375752). No new PO test execution is claimed.

## Current review dispositions and actionable closure gates

- [DAO #69 APPROVE6462980084](https://github.com/ngocdg103/it3180-SE02/pull/69#pullrequestreview-6462980084), exact component18e20dd2: independent retrospective engineering review, not backdated pre-merge approval.
- [UI #74 APPROVE6462956796](https://github.com/ngocdg103/it3180-SE02/pull/74#pullrequestreview-6462956796), exact componente0379cd9: independent retrospective engineering review, not approval of Service.
- [Service #76 REQUEST CHANGES6462986158](https://github.com/ngocdg103/it3180-SE02/pull/76#pullrequestreview-6462986158), exact head09ab677ba41ef649a8fe5e8c8fe935cdf1ce44cd/tree3249f8de8a4691c152bcc2e1c63888ecf4d50acf, merge d9250c9be59294663a77ba9c1b493d7ef1c27da1. Reviewer reports deterministic1test/1FAIL/0ERROR/0SKIP; no live DB needed. This is reviewer evidence, not a fresh PO run.

**P1 reproduction:** original ADMIN authorization succeeds; logout occurs before principal capture; actorBefore becomes null and repository is invoked without a captured live principal; repository installs a replacement ADMIN; null-original continuity branch plus final authorization returns SUCCESS across session generation. `ResidentStatisticsServiceImpl.summarize` and `isSessionStillAuthorized` are affected (review lines76–80/140–143). Existing tests that log out only after actor capture do not cover this interleaving. AC04 continuity is now concretely blocked; historical AC04 PASS is not a current acceptance disposition for this race.

1. **Corrective Service implementation:** Dev-3 Service owner coordinates with Lead and existing Dev-1 fix-task responsibility; no ownership transfer/overlapping edits inferred. Capture/validate real original principal and positive generation before protected repository I/O; require original principal/generation at return. No production null-principal continuity bypass for injected tests; preserve explicit test seams and valid same-session profile refresh.
2. **Targeted independent QA:** Phạm Gia Kiên verifies the before-capture logout/relogin schedule and affected denial/continuity cases against exact fix SHA/tree; confirm no protected repository I/O without original valid principal and no stale SUCCESS. Reuse unaffected QA/PO scenarios; no blanket matrix rerun. Record commands and PASS/FAIL/ERROR/SKIP, not readiness by source inspection alone.
3. **Final engineering approval:** independent non-author review of corrected Service/integration and affected shell contract. DAO/UI retrospective approvals are retained, not automatically reopened or extended to Service.
4. **DEC-12/13 governance remediation:** PO/Owner/Lead record disposition of the prior missing pre-merge review sequence, actual retrospective reviews and corrective gates; no backdating or silent waiver of DoD. Historical QA artifact binding remains a traceability action, not the sole closure blocker.
5. **Updated PO acceptance:** only after corrective code, targeted QA, final approval and governance gates are satisfied. No US015 DONE or numerator increase before this.

Review acknowledges recovered original independent QA ACCEPT143/143 automated+8/8 probes as reported by Owner, separately from prior PO4/4+6/6+142/142. Preserve original artifacts/limitations, including four initial PO fixture ERRORs; do not sum these overlapping/reused executions or treat the new counterexample as erasing earlier results. This correction does not fabricate original QA artifact links.

## Candidate identity and merge gates

|Artifact|Verified identity/status|
|---|---|
|Approved business baseline|[#56](https://github.com/ngocdg103/it3180-SE02/pull/56), SRS US-015-S2-AC01–04 CONFIRMED PO|
|DAO #69|Merged; head `18e20dd2ff4df15f4ce95f659f7c553e5085c05f`; merge `47b0b547da5b474b6f002c1d1c98e63409f1b82d`|
|UI #74|Merged; head `e0379cd97eed659b9bfdf43efb3726801a14aa25`; merge `afcfc0edf54dd55a3cfe2bc201447d57dec71662`|
|Service/integration #76|Merged; final head `09ab677ba41ef649a8fe5e8c8fe935cdf1ce44cd`; merge `d9250c9be59294663a77ba9c1b493d7ef1c27da1`|
|Independent PO candidate|`8d878b53aebb20f32f0fe6acc58fa9b539531e88`|
|Exact tree equivalence|PO candidate, final #76 head and merge all `3249f8de8a4691c152bcc2e1c63888ecf4d50acf`; no file differences|
|Current main|`940e3584c42376c788a2de9a9a92d211ace8efa8`; all three dependency merges are ancestors|
|Current relevant content|ResidentStatistics implementation/tests, CurrentVerifiedResidenceSource, VerifiedResidenceSource and SessionContext have no diff against PO candidate. Later ResidenceTimeline lock-mode change affects the locking branch; statistics uses `current(..., false)` read branch. No statistics regression demonstrated.|

Reconciliation commands: `git rev-parse <candidate>^{tree}`, `git diff --name-only <PO-candidate> <final-head>`, `git merge-base --is-ancestor <dependency-merge> origin/main`, targeted `git diff <PO-candidate> origin/main -- <statistics/source/session paths>`. GitHub pull metadata confirms all merges by NHGVinh. Code presence/merge is not fabricated QA or review approval.

## Historical independent PO acceptance evidence — preserved

[#77](https://github.com/ngocdg103/it3180-SE02/pull/77), evidence head `70599b176df9118bef8edbfabb927f4010a463c1`, remains an open evidence PR, not an unmerged code dependency. [Original PO verdict](https://github.com/ngocdg103/it3180-SE02/pull/76#issuecomment-7707416384), [full report](https://github.com/ngocdg103/it3180-SE02/blob/70599b176df9118bef8edbfabb927f4010a463c1/docs/test/us015-po-independent-acceptance.md), results/logs under `docs/test/evidence/po015/`.

Independent MySQL 8.4.0, loopback33328, dedicated `po015_accept_test`, `po015_integration_test`, `po015_regression_test`, JDK17.0.14+7/Maven3.9.9. Original invocations: `mvn -o -Dtest=PoUs015AcceptanceMySqlIT -Dsurefire.useManifestOnlyJar=false test`; `ResidentStatisticsServiceMySqlIT`; targeted ResidentStatisticsServiceTest/DAOTest/UiTest/ModuleTest/RoleBasedAuthorizationServiceTest. Reused results respectively 4/4, 6/6, 142/142 PASS, each zero FAIL/ERROR/SKIP. These overlap and are not a unique-test aggregate. Initial fixture run had four ERRORs, retained in the original report; only fixture setup was corrected. No test executed anew in this reconciliation. Developer evidence is not relabelled independent QA.

|AC|Historical PO result (not renewed verdict)|Actual evidence|
|---|---|---|
|AC01|PASS|Five synthetic new-registration residents/two households/two floors; four filters independently and combined; default IDs1/2, household1→1, floor2→2, female→2, explicit TAM_VANG+male→3; list/count consistent; UI count2 then1.|
|AC02|PASS|Verified empty →0/empty; added unverified legacy resident →INCOMPLETE_DATA; UI “Chưa đủ”, count “—”, empty list, never false0.|
|AC03|PASS|Invalid floor31 rejected before I/O; resident/event counts5/8 unchanged; integration dump/concurrency coverage. Read-only; no age/as-of/export added.|
|AC04|PASS|ADMIN/ACCOUNTANT allowed; RESIDENT/no-session denied before repository I/O; real auth/session/module lifecycle integration.|

Legacy BQT absence limits real-data coverage, not the correctness of fail-closed AC02. PO happy paths use valid new registrations, not invented BQT approval. A developer integration fixture labelled VERIFIED_BQT is a branch simulation only and does not close US-004 AC12.

## Historical pre-review missing-evidence assessment — superseded

The following records the earlier assessment before retrospective reviews/new P1 evidence. Its missing-reference-only/no-fix conclusions are no longer current. Use the five gates above for implementation and acceptance decisions; retain this history without backdating approvals.

Workbook `04 QUYET DINH`, DEC-12 requires 100% QA test cases, cross review and PO acceptance; DEC-13 requires at least one approval. WBS task2.4.1.3.1 is independent QA (Phạm Gia Kiên), final2.4.1.4.1 is PO. GitHub review lists for #69/#74/#76 were empty at this check; the located #69/#74 Dev-3 comments ACK compatibility, while #76's located comment is the PO evidence above. Authorized merges do not prove an unrecorded review/QA verdict. No final independent QA verdict for this US was located in repository evidence or these PR discussions. This is a missing-evidence finding, not proof QA never tested.

1. **QA Phạm Gia Kiên:** provide the existing US-015 case/results + ACCEPT reference and tested SHA/tree, including known defects/limitations. If evidence does not exist, execute only missing QA coverage; do not blindly repeat the whole engineering matrix. PO's tests remain valid and independent but cannot impersonate the named QA role.
2. **Lead/reviewer:** reconcile the existing cross-review/approval reference for the exact merged content with DEC-12/13. If absent, record the actual review/disposition now; do not backdate or invent a historical approval. Existing Dev-3 DAO/UI compatibility ACKs remain useful but are not converted to a formal approval automatically.
3. **PO:** after these references satisfy the approved DoD, close WBS2.4.1.4.1, publish final story ACCEPT/DONE and update numerator to9/10. Until then: functional ACCEPT, final story BLOCKED; 8/10 DONE (80%). No new business decision or implementation fix is currently identified. Any actual new defect goes to Dev-1 DAO/fix, Dev-2 UI, Dev-3 Service according to WBS.

Production navigation stays disabled; RG01–RG06 are unchanged. US-015 is independent of US-004 real BQT certification for its approved verified/synthetic test acceptance. US-022 rolling work is unaffected; US-022/023 remain excluded from the committed denominator.
