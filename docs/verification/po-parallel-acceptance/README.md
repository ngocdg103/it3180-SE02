# PO parallel acceptance and fixture package

**Prepared scenario matrix remains NOT RUN. Limited actual US017 preliminary executions are recorded separately below.** No acceptance, scope commitment, coding authorization or DONE. Source main977dac188b5daac0011fff4a91ec26fdc8f64dbe; approved baseline#106/#108/#111 and their Lead approval bindings govern. No production/BQT data or legal authority. This is a reusable preparation artifact, not a new requirements baseline or SQL seed. Existing US016/#98 governance unchanged.

[Case matrix](acceptance-matrix.csv) contains exactly T01–T12,V01–V20,U01–U20 with expected outcomes and empty actual/evidence fields. [Fixtures](synthetic-fixtures.json) use exact decimal strings and valid P+4digit apartment codes. R101 etc are conceptual labels; implementation fixture loader maps to valid resident PKs, preserving expected rows. Owners must bind full mandatory schema fields and explicit synthetic verified residence history using approved validation, never relax schema/create fake BQT evidence. Record schema/source commit, generated dataset checksums, fixture mapping and cleanup ownership in the eventual run manifest. Separate clean `_test` namespaces per run/US; destructive/error variants isolated, no Developer/production DB reuse.

## US017 formal PO checklist

Authoritative [AC/T cases](../../design/us017-requirements-draft.md). The merged baseline's historical pending-ACK wording is not reopened; consult actual Lead/integration approvals for executable contract binding. Prepare now: fixtures/expected output, role matrix, negative/fault variants, evidence paths and sign-off form. Execution requires exact integrated implementation SHA, isolated MySQL8, current reviewed API/DDL, successful required QA and authorized merge gate; premerge candidate trials may be recorded as trials only, not final merged acceptance.

|AC|Checklist / expected|Cases|
|---|---|---|
|01|ADMIN explicit H-DEMO-1+THUONG_TRU preview returns R101 only,count1; select/confirm exactly5fields, stable order and simulated BM-US017-DEMO-001 header; source changes invalidate preview, internal HTML only|T01/02/03|
|02|Invalid reference/filter/selection/missing/inconsistent history safely rejects entire request; audit/write/cleanup fault has no false success/PII log or partial visible report|T04/05/06/07|
|03|ADMIN only; ACCOUNTANT/RESIDENT/no-session deny before source I/O, forged scope denied; logout/relogin/principal/role change clears late/visible content and temporary data; source tables unchanged, metadata audit only|T08/09/10|
|04|Verified empty is0/empty with confirm disabled, unverified source errors; off-FX/loading/error/stale/drop; close/cancel/crash/cleanup ownership and approved resource limits|T11/12|

Expected report table (headings localized per existing UI; semantic fields/order fixed):

|Resident code|Full name|Household code|Apartment code|Residence status|
|---|---|---|---|---|
|R101 (bound actual synthetic PK)|Nguyễn Demo Một|H-DEMO-1|P0001|THUONG_TRU|

No R102/R103, CCCD/birth/contact/account/financial fields or hidden DTO/HTML payload. Header says synthetic academic demo, simulated ward police/residence management unit, requestBM-US017-DEMO-001,purpose residence verification/reporting, snapshot time,count1. T02 selects only R101 from two eligible H1 rows; HTML metacharacter variant must escape literal text, no active resources. T11 H1+DA_MAT gives verified0; a missing/unverified timeline is not0. T12 exact1000row/4MiB and+1 tests apply according to the approved executable contract, never truncate or add resource policy here.

Evidence per execution: exact commit/tree/merge ancestry; approved AC/API and QA reference; OS/JDK/JavaFX/MySQL version; sanitized command/config identity, TEST schema and fixture source/checksum; selected rows/actual HTML5fields and screenshot; audit redaction/outcome, source-before/after comparison; session/lifecycle/error/cleanup observations, precise PASS/FAIL/ERROR/SKIP and reason. No password/hash/raw environment/Surefire secret properties or real PII. Execution time/runner identity required; prepared matrix never relabelled PASS. Failed cleanup keeps artifact issue and blocks required claim; don't hide failure by rerun/reset.

## US022 calculation oracles and engineering variants

Normative [BR22/C22/M22/V13–20](../../design/us022-review-resolution.md), [V01–12 candidate with current overrides](../../design/us022-us023-readiness-candidate.md). Matrix explicitly binds V04/V07/V08 to approved freeze/config decisions rather than stale candidate prose. Rates MOTO100000,CAR1000000 from TEST config, effective2027-01-01, not constants. Full month, explicit Asia/Bangkok cutoff, start<=cutoff<end. Expected below are parking subtotals; unrelated fees remain unchanged.

|Isolated fixture variant|Expected|
|---|---|
|2MOTO+1CAR at2027-01 cutoff|1200000 VNĐ|
|3MOTO /1CAR /verified0vehicles|300000 /1000000 /0 respectively|
|One MOTO starts exactly cutoff /cutoff+1second|Included100000 /excluded0 for that period; later cutoff includes if still eligible|
|One CAR ends exactly cutoff /cutoff+1second|Excluded0 /included1000000; no prorate|
|MOTO transfer H1→H2 exactly cutoff, no previously issued-cutoff meaning changed|H1 parking0,H2 parking100000; adjacency allowed, no two-household billing|
|MOTO transfer just after cutoff, neither period issued|Current cutoff H1=100000,H2=0; next qualifying cutoff H1=0,H2=100000|
|Any transfer/end/register/type/canonical correction altering an issued cutoff|CONFLICT/FROZEN_ISSUED_CUTOFF, history/version/invoice unchanged|
|Raw plate correction AB-12.34→ab 1234, same canonical and billed meaning|Allowed under approved correction/version rules; no new vehicle or fee|
|Concurrent equivalent AB-12.34 vs ab 1234 overlapping interval|One valid registration, one safe conflict, not two charges; future overlaps rejected too|
|Reused plate after end /adjacent end=start|Allowed; old interval retained, no overlap|
|Future TEST configured rateR_new effective after cutoff|Current line100000; future eligible lineR_new read exactly from declared config; issued line remains100000 after change. R_new is fixture parameter, not new tariff approval|
|2026-12 before activation|Original legacy calculator/control totals unchanged; new rates not-yet-effective must not abort legacy path|
|2027-01 valid mapping+legacy replace[PHI_GUI_XE]|1200000 vehicle subtotal; exact old code suppressed, unrelated fees retained|
|Missing/ambiguous legacy map/rate or old+new selected together|INCOMPLETE_DATA, whole publication rollback; never default0/double charge|

V01/02/03/04/17 map numeric/date oracles; V05/06 validation; V07/18 config failure; V08 freeze; V09 concurrency; V10 authorization; V11 atomic audit; V12 empty/UI; V13/14 reuse/correction; V15 retry same/changed payload; V16 all-publication fence race; V19/20 additive compatibility/immutable-source/rollback. All20 normative scenarios retained, NOT RUN. For V16 test both lock orders for preactivation/enabled/feature-disabled/empty issued period with registry writes available: mutation-first commits before publisher snapshot; publication-first commits issued cutoff then meaning-changing mutation rejects. Unfenced-writer coexistence blocks mutation admission. Legacy arithmetic stays identical.

Supplemental engineering probes are **subcases**, not new business AC or replacements: repeat counts/timeouts/seed permutations; absent-key vs existing-key race; deterministic barrier schedules; rollback/deadlock injection; Unicode/format parser permutations; migration upgrade/downgrade reader matrix. Map each to V09/V15/V16/V19/V20, report separate executed counts, do not inflate20 normative scenario count or treat required normative V16 coverage as optional. API/DDL details stay bound to corrected PR112 and Lead/owner ACK; this package does not endorse its currently disputed implementation contract.

Handoff: Dev-1 API/Service/shared BillingTx/calculator and reviewed contract; **effective DAO Dev-1 until explicit capacity-backed reassignment**, preferred Dev-2 conditional. Dev-2 consumes oracle for assigned DAO/fix work only when authorized; retain Lead reserve/one implementation slot. Dev-3 UI consumes same fixture through ACKed mock port, never computes alternate totals. QA independently binds/tests exact integrated SHA, reviews race/snapshot/migration evidence. No actual Sprint deadline/hours or coding activation assumed.

## US023 synthetic oracles

Normative [approved U01–20/C01–09](../../design/us023-requirements-draft.md) and Lead engineering bindings: canonical UTF-8 binary invoice identity,50codepoints/<=200bytes, positive whole max17digits DECIMAL(19,2). Codes PWR_DEMO/WATER_DEMO/NET_DEMO only; no implicit aliases. Separate obligation UNPAID vs one explicit full confirmation PAID; ACCOUNTANT writes, ADMIN/ACCOUNTANT read, no RESIDENT/no-session. Source entry apartment P0001 stored immutable; relocation fixture P0002 is setup through existing validated source mechanics, not a new product feature.

|Cases|Concrete expected result|
|---|---|
|U01/02|Enter PWR_DEMO+000Ab-01/H1/2027-01/250000.00=>one UNPAID obligation,0confirmations. Explicit full confirm=>one250000.00 confirmation and PAID, no internal receipt|
|U03/04|Same business key/equal canonical payload returns original/current state; changed household/period/amount conflicts, no reset/overwrite|
|U05/06|Invalid provider/household/date/identity rejects;250000 and250000.00 equal;0,-1,0.01,18integerdigits,partial200000,excess300000 reject without mutation/rounding|
|U07/08|Two confirm UUIDs=>one success/one ALREADY_CONFIRMED; same UUID/payload resolves original, changed payload/action/actor conflicts; UNKNOWN resolves same UUID only|
|U09/10|ADMIN write denied, RESIDENT/no-session denied, session changes no stale response; audit/SQL/version failure rolls back all related obligation/confirmation/status/ledger effects|
|U11/12|Verified empty vs missing source distinction/off-FX; internal invoices,lines,periods,phieu_thu,credit,contributions/US016 totals unchanged before/after success/failure|
|U13/14|“ 000Ab-01 ” and NBSP-surrounded form trim to000Ab-01;000ab-01 andAb-01 are distinct; lowercase provider/alias reject; Unicode composed/decomposed and case/accent variants remain binary-distinct|
|U15|Old invoice created atP0001 continues displayingP0001 after household movesP0002; old same-payload replay/confirmation uses original snapshot; new invoice bindsP0002|
|U16|99999999999999999.00 exact accepted;100000000000000000/nonzero fraction rejected; no float/long intermediary|
|U17/18|Unique provider+binary invoice and UUID constraints resolve races; one full confirmation; audit/commit-reply fault no duplicate/false success; original request resolves before stale-version check|
|U19/20|Relocation/create two-session linkage is coherently old/new, not mixed; missing relation INCOMPLETE_DATA. Additive compatibility test preserves old US016/fee totals, history/ledger retained on rollback|

U05/U13/U14 supplemental parameterization: valid50Unicode codepoints vs51, well-formed multibyte UTF-8, NBSP trim, reject internal control, reject ill-formed Unicode, preserve case/zeros/inner whitespace/no NFC rewriting. Dataset fixtures/manifest still need review; provider allowlist approval is not dataset certification. No batch/partial/excess/refund/cancel/bank/settlement/export or new payment platform. U01–20 NOT RUN. US023 remains uncommitted/BLOCKED FOR CODING; preserve all WBS integration/E2E predecessors, do not borrow an unrelated production gate as domain dependency or waive #98.

## Final sign-off template (copy per US; intentionally blank)

- US / PO / execution timestamp:
- Approved baseline and required owner/API/DDL ACK references:
- Exact tested commit/tree, final merged main/tree, source equivalence proof:
- Independent QA ACCEPT and required reviews/checks/merge evidence:
- TEST engine/version/schema, synthetic source/manifest/checksum, command/log links:
- Cases: expected vs actual; PASS __ /FAIL __ /ERROR __ /SKIP __ /NOT RUN __:
- AC01 __;AC02 __;AC03 __;AC04 __; rationale/evidence per AC:
- Source-data invariance, audit/redaction, session/lifecycle/temporary cleanup evidence:
- Open defect/blocker/owner and remaining gate:
- Formal verdict ACCEPT/REJECT/BLOCKED (no default selected):
- Merge/Sprint acceptance vs production/navigation authorization separately recorded:

Only issue final PO sign-off after required QA, exact merged-tree and acceptance gates; candidate/premerge trials remain provisional. Do not infer DONE or navigation from this prepared template. Reuse prior unaffected evidence with exact-source attribution, not as fresh PO test execution.

## Current handoff / actual evidence (separate from prepared matrix)

[US017 preliminary executions:8selected Service/UI+2MySQL methods](us017-preliminary.md) — actual10PASS/0FAIL/ERROR/SKIP at exact87818d4/tree6098166, not formal acceptance or complete T01–12. [US022 business fixture ACK and US013/021 readiness checklist](fixture-ack-and-release-readiness.md) — contract F1/F2/F4/F5 and EV01 remain explicit gates; no final contract ACK, test-history rewrite or evidence-transfer duplication.


## Final US022 contract-dependent fixture delta ACK

[Exact approved ff474514 contract binding](us022-final-fixture-delta-ack.md): immutable identity/type/membership and original response replay; before-vs-after atomic commit admission/logout outcomes; immediate UI revoke/stale suppression and authorized fresh-connection UNKNOWN recovery. F1–F5 CLOSED at design level per Lead review; supersedes prior provisional fixture binding, not implementation evidence. V01–V20 and Eng-S1–S6 NOT RUN; no coding/scope/merge/nav/DONE. US017 preliminary and formal US013/021 acceptance remain independent priorities.
