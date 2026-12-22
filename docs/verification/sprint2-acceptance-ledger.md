# Sprint2 acceptance ledger / dashboard — current PO snapshot

**Committed denominator10, evidence-backed DONE8, current completion80%.** Story-count metric only (8/10), not test/AC pass percentage, weighted progress, production readiness or full Sprint closure. Human owner explicitly confirmed this exact10-US committed set in this session before publication:003,004,010,013,015,016,017,019,020,021. WBS planned12 includes Could022/023; these are explicitly UNCOMMITTED, excluded from denominator and never counted DONE. Historical “12planned” is not the committed denominator. No new scope/capacity decision inferred.

Source snapshot main940e3584c42376c788a2de9a9a92d211ace8efa8/treee2379d9b35406a567b7837b81e4a8a22c64d3af8. Current three separate PO milestones: [US017 ACCEPT](https://github.com/ngocdg103/it3180-SE02/pull/110#issuecomment-7954831096), [US013 ACCEPT](https://github.com/ngocdg103/it3180-SE02/pull/98#issuecomment-7954976641), [US021 ACCEPT](https://github.com/ngocdg103/it3180-SE02/pull/98#issuecomment-7954977233); [full reports/evidence](final-sprint-acceptance/). [Machine-readable story ledger](final-sprint-acceptance/sprint2-story-ledger.csv) records each source/scope. These three acceptance outcomes are independent; US013 historical local-process DONE is renewed for approved integrated scope, not counted twice.

|Committed US|Current dashboard status|Scope / remaining item|
|---|---|---|
|003|DONE|Existing confirmed update/eligibility acceptance; no new BQT evidence|
|004|PARTIAL, AC12 BLOCKED|Real BQT evidence external gate retained, no fractional DONE credit|
|010|DONE|Existing approved contribution scope|
|013|DONE|Merged trusted account Sprint scope, separate final PO verdict|
|015|FUNCTIONAL ACCEPT / final closure BLOCKED|PO4/4+integration6/6+regression142/142 PASS recovered; exact merged tree verified; QA/final cross-review evidence still to reconcile|
|016|DONE|Prior final105 PO acceptance; no reopening|
|017|DONE|Merged synthetic-only report final PO acceptance|
|019|DONE|Existing TEST audit/backup scope, no arbitrary retention/purge|
|020|DONE|Prior final campaign-report acceptance/merge, not rerun|
|021|DONE|Merged managed-export TEST Sprint scope, separate final PO verdict|
|022 (excluded)|IMPLEMENTATION AUTHORIZED / IN PROGRESS — not DONE|[Formal activation](https://github.com/ngocdg103/it3180-SE02/pull/112#issuecomment-7955244747): coding ACTIVE; Dev-2 VehicleDAO/test assignment ACTIVE; rolling implementation outside the original10-US acceptance denominator|
|023 (excluded)|UNCOMMITTED / BLOCKED FOR CODING|Approved design only; E2E/contract/capacity gates preserved|

Eight DONE values derive from existing accepted sources plus current three verdicts; no new acceptance is fabricated for003/010/016/019/020. [US004 AC12 exact handoff](final-sprint-acceptance/us004-ac12-closure.md): real BQT register/trusted verifier/targeted migration proof required, synthetic cannot substitute. [US015 closure reconciliation](final-sprint-acceptance/us015-closure-reconciliation.md): AC01–04 functional ACCEPT reused from #77, code merges #69/#74/#76 confirmed; remaining QA and cross-review references under DEC-12/13 are evidence gates, not an identified product defect or a request to repeat valid tests. Final story BLOCKED until satisfied. Remaining2/10 are not claimed completed stories. No new sprint-end date/available hours/capacity fabricated.

## Acceptance/WBS completion ledger

|WBS task|Owner|Current gate|Evidence|
|---|---|---|---|
|2.4.3.4.1 US017|PO Đỗ Gia Ngọc|COMPLETE / ACCEPT|[formal report](final-sprint-acceptance/us017-final.md), QA243PASS, original10POmethods reused+11targeted gaps PASS|
|2.3.1.4.1 US013|PO Đỗ Gia Ngọc|COMPLETE / ACCEPT|[formal report](final-sprint-acceptance/us013-final.md), QA/EV01+3new merged POmethods PASS|
|2.4.5.4.1 US021|PO Đỗ Gia Ngọc|COMPLETE / ACCEPT|[formal report](final-sprint-acceptance/us021-final.md), ME01–13TEST mappings/manual+2new POmethods PASS|
|2.1.2.4.1 US004|PO Đỗ Gia Ngọc|IN PROGRESS / AC12 BLOCKED|[external source/verifier/targeted proof handoff](final-sprint-acceptance/us004-ac12-closure.md); other accepted ACs retained|
|2.4.1.3.1 US015|QA Phạm Gia Kiên|IN PROGRESS / evidence reconciliation pending|Named QA verdict/results not located; provide existing evidence first, no automatic rerun|
|2.4.1.4.1 US015|PO Đỗ Gia Ngọc|IN PROGRESS / functional ACCEPT; final BLOCKED|[exact tree and reused PO evidence](final-sprint-acceptance/us015-closure-reconciliation.md); final QA/review references pending|

Closure reconciliation updates workbook Q92:Q96/Q98 and Q136:Q140/Q142: eight requirements/merged implementation task statuses Done; four QA/PO closure statuses In Progress (includes pending external evidence or missing evidence reconciliation, not a claim of newly executed QA). Existing fix tasks Q97/Q141 remain unchanged: no newly assigned defect or unsupported fix completion. Story formulas M8/M19 remain In Progress. These are scoped task updates, not US004/015 DONE. Owner, effort, cost, dates, dependencies and formulas unchanged; spreadsheet presentation normalization may affect all five sheets. US022/023 statuses/ownership and rolling implementation governance unchanged.

Workbook01 TASK THUC THI Q121:Q127,Q150:Q156,Q164:Q170 synchronized21 completed requirements/code/integration/QA/fix/PO task statuses to Done for these3US, based on approved baselines/merged components/QA closures/finalPO verdicts. Original02 THEO USER STORY M17/M21/M25 formulas retained and recalculated to Done, not overwritten. Nonblocking observations remain backlog, not falsely closed by completed blocking-fix tasks. Other workbook values/formulas/owner/dependencies/effort/date/cost retained; older workbook status cells outside these3US are historical, not the authoritative numerator. This linked dashboard/CSV reconciles their accepted narrative sources without inventing unrelated workbook completion updates. Presentation normalization across all5sheets may occur through the existing exporter; no byte-identical visual claim. This acceptance PR does not itself activate or reassign US022. The separately effective [owner-authorized Lead activation](https://github.com/ngocdg103/it3180-SE02/pull/112#issuecomment-7955244747), published2026-12-22T14:44:34Z by NHGVinh, supersedes earlier holds: Dev-2 VehicleDAO/private helpers/focused tests ACTIVE; Dev-1 sole shared API/Service/DDL/security-provisioning/billing owner; Dev-3 UI. Shared API/official DDL handoffs are dependencies, not renewed capacity/coding-approval gates. No main-merge, implementation acceptance or navigation authorization follows. Workbook ownership/effort/dependencies/formulas are unchanged by this documentation correction; historical workbook ownership labels are not a reversal of that effective named-slice assignment.

## Sprint acceptance is not production release

RG01 legacy provenance;RG02 installed principals/DEFINERs;RG03 production TLS;RG04 protected install/ACL;RG05 credential retirement/rollback;RG06 installed manual/final release/navigation all remain OPEN for applicable production scope. Sprint PO parts are complete, compositeRG06 is not closed. Navigation stays disabled. ENOSPC and actual8.4.13 CLI NOT RUN; manual7/8+partial, original OBS-UNIT-02 error and unavailable ephemeral logs, US017 OBS-PERF-01 timeout/OSkill/native-memory/cross-process limits all retained. No real resident data, production qualification or permissions granted.

Workbook00 HUONG DAN E9/E10 are existing whole-workbook task-count formulas, now cached29Done/165tasks (17.58% of currently synchronized workbook task cells), **not** this Sprint story-completion metric and not a newly certified whole-project completion rate. Historical task statuses elsewhere remain unreconciled; do not compare that different/stale task denominator with owner-confirmed committed-story8/10=80%. All formulas preserved. Closure reconciliation reopened-file check found12 additional task-status input changes plus dependent cached results only, no formula/other-input/owner/effort/date/cost/dependency changes. Target backlog status range visually reviewed; no new design/layout claim beyond exporter normalization disclosure.
