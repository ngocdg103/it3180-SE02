**CURRENT:** [Lead review resolution and approved R1/R2 business rules](us022-review-resolution.md) supersede unresolved-policy/unchanged-US017-owner passages below. This analysis is retained as history; effective US017 UI is Dev-3. US022 DAO remains conditional, capacity and engineering ACK open.

# US-022 candidate baseline / US-023 parallel readiness

**Requirements-only draft. Both remain Could / NOT YET COMMITTED / BLOCKED FOR CODING. Current operator decisions below confirm selected US022 business rules and synthetic fixture prices only; unresolved policy remains PROPOSED.** This task authorizes preparation, not a Sprint commitment, pricing approval or implementation. PO Đỗ Gia Ngọc recommends preparing US-022 first while preparing US-023 decisions in parallel; operator requests commitment of BOTH only after Lead capacity/dependency/engineering ACK. No AC or ownership is promoted silently.

## Source and commitment evidence

Reviewed main `d65a06f35fb73185460ff839b37d99e52b8d611f`, including merged US-017 baseline #106. [SRS](../srs/SPRINT2_RequirementsBaseline.md) US-022/023 and US02216/12 candidate; [RTM](sprint2-requirements-traceability.md); [Decision Log](sprint2-decision-log.md) D-US-022/D-US-023; [ownership mapping](sprint2-wbs-ownership.md); [existing next-US handoff](sprint2-next-us-handoff.md). WBS `02 THEO USER STORY` rows26/27 identify Could; implementation rows106–120 supply owners/task predecessors. Planning assignment is not a commitment to deliver. DEC-11 is cited by SRS for Could; do not infer a new decision from task presence.

Tracked Sprint Backlog is the WBS workbook, not a separate current backlog file. Referenced upstream Product Backlog/US/Features/WBS source files in D-SOURCE are not in the reviewed main tree; no unseen version or stakeholder approval is asserted. GitHub title search at preparation found no separate US-022/023 PR baseline. Existing SRS candidate is reused/refined here, not replaced by a second competing CONFIRMED specification.

## Readiness and dependency matrix

| Dimension | US-022 vehicle parking fees | US-023 utility collection |
|---|---|---|
|Priority/commit|Could, no confirmed commit|Could, no confirmed commit|
|Business evidence|Existing detailed SRS candidate; vehicle registry + monthly fees planned|Provider/period/household collection planned; provider/input/settlement policies open|
|Existing sources|US-001 household; US-005/006 fee/rate; US-007 invoices; US-018 security; US-019 audit for new writes|US-001 household; US-007 invoice and US-008 payment concepts; US-018 security; US-019 audit|
|Missing capability|No vehicle registry/migration found in tracked main; ChargeMethod has no vehicle quantity; BillingInputs has no vehicle membership|No utility provider invoice/import model found in tracked main; provider invoice semantics not established by internal invoices|
|US-017 dependency|No direct business/technical dependency in stated US022 task predecessors; same owners create capacity conflict|No direct provider-domain code dependency, but WBS E2E2.2.3.3.3 explicitly includes US017 fix2.4.3.3.2|
|Between stories|US022 implementation need not wait US023|US023 DAO/UI/service may be independent, but final E2E/PO gates depend on US022 fix2.2.2.3.2 per WBS|
|Acceptance blocker|Commit/capacity, vehicle lifecycle/cutoff/pricing, billing contract/double-charge avoidance|Commit, provider/dataset/schema, duplicate/reconciliation/cancel/refund/payment scope, batch policy and E2E prerequisites|
|Current verdict|Best next candidate for requirements/Lead review; NOT READY FOR CODING|Prepare decisions only; defer implementation commitment|

Security and session/audit contracts already in main can be reused. No blanket prerequisite on #98 combined US013/021 gates or managed export is added. Any actual shared-code contract/security change still needs its own review. No export/navigation/real-data access is proposed.

## Recommendation and resource-aware parallel strategy

Business value: US022 is the more concrete extension of existing household fee/rate/invoice concepts. US023 has additional external provider/reconciliation uncertainty and an explicit cross-story E2E tail. Relative effort only: both require persistence and UI/service integration; US022 adds vehicle temporal source/calculator integration, US023 adds provider invoice identity/collection/import semantics. No story-point/date/capacity estimate is fabricated.

1. Continue US017 implementation uninterrupted. Prepare US022 decisions, synthetic examples and Lead contract review now. Request explicit Could commitment only after Lead checks remaining Sprint capacity and owner availability.
2. US022 DAO and service are Dev-1, already US017 UI/service; US022 UI Dev-3 can potentially work independently after approvals using mock contract, but Dev-1 availability remains the critical path. Dev-2 can review shared fee/billing implications and perform the assigned fix role when needed; do not reassign DAO/service to idle Dev-2.
3. Prepare provider questions/fixtures for US023 without coding. US023 uses Dev-1 DAO and Dev-3 UI too, so implementing both simultaneously is not cost-free. Service Dev-2 can plan contracts after approval, but real integration waits original predecessors. US023 final E2E still waits workbook gates including US017/022; no waiver by claiming domain independence.
4. If capacity is insufficient, leave both Could uncommitted. Do not delay committed Must/Should completion or modify US016 sign-off/#98 gates to manufacture capacity.

## US-022 proposal matrix — every new choice needs approval

| ID | Existing source | Candidate choice / unresolved approval |
|---|---|---|
|22-D01 commitment|Could, D-US-022 pending|Recommend commit US022 only after PO/operator selects scope and Lead confirms capacity; US023 deferred. No decision yet.|
|22-D02 registry|SRS16/12 proposal|Immutable system vehicleId; existing household code<=20; MOTO/CAR only; raw plate<=20, ASCII uppercase strip spaces/dots/hyphens then require2..20 A–Z/0–9. Active canonical plate unique across system. This is app validation, not legal plate validation. No bicycle/no-plate/other types without explicit scope approval.|
|22-D03 lifecycle|SRS candidate intervals|Registration, effective end and atomic household transfer, preserving old interval/history. start<=cutoff<end, end null open; start<end; no overlapping plate intervals. Optimistic version conflict rejects; no hard-delete. Before-issued cutoff edits require explicit policy; recommend reject backdating into issued periods and keep future-only corrections. Still pending PO/Lead.|
|22-D04 monthly rule|SRS candidate|First-day00:00 Asia/Bangkok cutoff; full-month per eligible vehicle, no prorate. A change exactly at cutoff follows half-open interval; midmonth add/end affects next cutoff, no recalculation of issued invoices. Exclude quotas/discounts/fines/space allocation unless approved separately.|
|22-D05 pricing|Existing US006 latest-effective lookup concept|No actual price approved. Require approved MOTO/CAR→fee-code mapping and effective rate<=cutoff; no zero/default fallback. Synthetic numeric examples below are not real pricing. Human must choose synthetic demo vs real operational scope and provide approved rate source.|
|22-D06 billing|US007 single-period transaction/snapshots|Reuse one billing pipeline; no parallel invoice generator. Lead ACK explicit vehicle-quantity representation/calculator input/rate mapping and snapshot persistence. Do not disguise per-vehicle charge as fixed THEO_CAN_HO. Ensure legacy fixed parking charge and new per-vehicle charge cannot both bill for same approved period/scope. Migration/effective switch and compatibility require approval.|
|22-D07 permissions|SRS proposed|ADMIN manages registration/end/transfer; ADMIN/ACCOUNTANT view calculation; RESIDENT/no session deny. Final period posting must preserve existing US007 permission rather than infer ADMIN billing authority from vehicle write. New operation permissions/guards require Lead ACK.|
|22-D08 integrity/audit|Existing US019 atomic write/audit patterns|Vehicle mutations + redacted audit one transaction; audit failure rolls back, stale/denied no write. Log safe internal IDs/action/outcome, not raw plates/name/free text. Issued invoice data immutable; billing retry preserves existing idempotence/unique-period rule.|
|22-D09 empty/errors|Existing generic AC02/04|No eligible vehicles is verified0/count0, not missing-source0. Missing rates/mapping/inconsistent intervals=>INCOMPLETE_DATA for affected calculation; missing household=>NOT_FOUND. No mixed/partial successful invoice publication, no stale UI success.|

All22-D02..09 are proposed refinements of existing SRS candidate, not CONFIRMED. No invented real tariff/credit/refund policy.

## US-022 draft data and contract boundary

Candidate registry projection: vehicleId, householdCode, vehicleType, raw/canonical plate, effectiveStart/effectiveEnd, version; transfer represented by linked/nonoverlapping membership intervals rather than overwriting history. Exact SQL lengths/types/keys/constraint strategy require Lead/DAO ACK; no migration written. Use synthetic household/vehicle data; historical issued invoices remain existing snapshots.

Calculation input should be a period-scoped verified vehicle quantity per household/type plus approved effective rates, loaded on the same BillingTx JDBC transaction/snapshot as fee/household inputs. BillingInputs currently supplies area/residentCount only; ChargeMethod only area/resident/apartment/voluntary. This is a real model gap, not a ready drop-in feature. Snapshot invoice lines must retain enough approved quantity/type/rate/effective source to reproduce old totals without live registry reads. Owner contract must define safe version/digest linkage before coding.

`FeeRateLookup.getEffectiveRate` can inform display/tests, but its own contract explicitly prohibits using separate per-call connections for billing generation. Reuse `BillingTx.loadInputs` transaction and BillingCalculator shared VND HALF_UP-per-line convention after Lead approves extension. Keep existing fixed-fee/resident/area methods unchanged. Never duplicate formulas in UI/DAO or a second US022 invoice engine.

## US-022 proposed AC and measurable scenarios

These refine four still-PROPOSED SRS AC; not implementation tests or scope approvals.

| AC | Candidate acceptance contract |
|---|---|
|22-AC01|Approved actor registers/ends/transfers synthetic vehicles; canonical uniqueness and effective membership hold; monthly preview/invoice uses exactly eligible counts and approved effective rates once through shared billing, correct snapshots and no double parking charge.|
|22-AC02|Invalid plate/type/household/date/overlap/missing rate or mapping rejected safely; whole write/period publication atomic, no partial mutation, no invented0, no backdated issued-invoice rewrite.|
|22-AC03|Approved role/action/session only; direct Service and UI calls guarded, version races have one winner, audit failure rolls back registry/billing effects; no SQL/credential/raw-plate audit leakage.|
|22-AC04|Verified no vehicles returns0/empty; unverified input errors. Loading/error/stale session responses safe/off-FX. QA/PO validate exact integration SHA/MySQL8 synthetic TEST and before/after source/invoice invariants.|

| Case | Synthetic input | Expected under proposed policy |
|---|---|---|
|V01 /01|H-DEMO with2 MOTO+1 CAR at cutoff; approved synthetic MOTO100000/CAR1000000|Parking subtotal1200000 VNĐ, correct3 vehicle quantities and single approved fee mapping; **fixture values only**|
|V02 /01|MOTO100000 effective before cutoff, configured future synthetic rate R_new after cutoff|Current period100000; next qualifying cutoff exactly R_new loaded from fixture configuration, latest<=cutoff only; do not hardcode a new tariff|
|V03 /01|Add at cutoff; end at cutoff; add one second after|Added at cutoff included; ended at cutoff excluded; later add not included until next eligible cutoff|
|V04 /01|Transfer H1→H2 at cutoff then midmonth|At each cutoff exactly one household; no overlap, no issued snapshot rewrite|
|V05 /02|Plate “AB-12.34” vs “ab 1234”; invalid symbol/blank/21chars|Both valid examples canonicalAB1234 collide while active; malformed input rejected before mutation|
|V06 /02|Missing household/invalid enum/interval start>=end|Typed NOT_FOUND/validation, no partial history write|
|V07 /02|Missing rate/mapping; conflicting legacy fixed parking mapping|INCOMPLETE_DATA/explicit contract rejection, no partial invoice or fallback0|
|V08 /02|Backdate registration/change across issued period|Reject per proposed freeze policy; existing invoice header/lines unchanged|
|V09 /03|Two concurrent registrations for same active canonical plate; stale version transfer|One commit, one conflict; no simultaneous households or silent lost update|
|V10 /03|ACCOUNTANT attempts write, RESIDENT/no session, logout during request|Denied/no stale success; existing billing authorization preserved|
|V11 /03|Force audit/transaction failure on mutation or posting|Registry/history/invoice write rolled back with no success audit mismatch|
|V12 /04|Verified0 vehicles vs unavailable registry; slow source/filter/dispose|0/empty only verified case; other safe error; off-FX/stale rows cleared, source read unchanged|

## US-023 outstanding decisions (no implementation baseline approval)

| Decision | Concrete candidate to evaluate, not an approved rule |
|---|---|
|Commit/provider scope|Defer until US022 capacity decision; choose exactly which electricity/water/internet providers, official or synthetic source, reference and field authority. No real provider guessed.|
|Entry format|Prefer small manual provider-invoice entry first if human agrees, versus reviewed fixed CSV import schema; this is a scope choice, not permission to drop an approved import. Define providerCode/invoiceNumber/household/period/amount/dueDate/identity/limits before contract.|
|Identity/idempotence|Candidate unique(provider,externalInvoiceNumber), repeat same key+same payload resolves existing, changed payload rejects. Confirm whether provider numbers are unique across periods/accounts before accepting key. Request UUID separate from provider invoice identity.|
|Collection semantics|Clarify record-only vs payments, partial/full/overpayment, cash receipt, settlement to provider and debt ownership. Recommend no bank/provider API, no new tax/remittance/settlement flows; do not equate contribution, internal invoice and provider liability.|
|Import atomicity|If batch chosen, propose whole-batch validation+atomic commit with row-error report, exact duplicate handling and no partial state. Need actual volume/format decisions; do not silently implement row-by-row commits.|
|Correction/cancel/refund|Human chooses permitted correction, cancellation/rollback and refund behavior; propose immutable accepted records and separately approved compensating workflow if needed, not hard-delete. No assumption refunds are already supported by US008.|
|RBAC/audit|SRS proposes ACCOUNTANT entry and ADMIN view; confirm actions. Reuse trusted role/session and atomic redacted audit; no payload/provider account PII in logs.|

US023 reuse: ReceiptRepository.record/findByRequestId/listOutstanding and US008 transaction/idempotence/error conventions are patterns for **internal** invoices. Do not call existing record to pay an external bill until Lead approves invoice/reference/payment ownership and representation; otherwise it can pollute US008/US016/US020 totals. Household foreign keys and immutable financial snapshot conventions are reusable; new provider records need explicit exclusion/inclusion rules across finance reports. No new debt/payment integration approved by this document.

Candidate US023 tests to finalize after decisions: correct provider/household/period mapping; unknown provider/household; duplicate key same vs changed payload; one invalid batch row; independent concurrent retry; amount/date validation; partial/overpayment/cancel rules once approved; role/session/audit rollback; before/after internal invoice/receipt/report invariance. Numeric limits/scenarios intentionally not labelled CONFIRMED absent policy.

## WBS ownership and exact scheduling dependencies

| Task | US022 / owner / original predecessor | US023 / owner / original predecessor |
|---|---|---|
|Requirements|2.2.2.1.1 PO /none|2.2.3.1.1 PO /none|
|DAO|2.2.2.2.1 Dev-1 /2.2.2.1.1|2.2.3.2.1 Dev-1 /2.2.3.1.1|
|UI|2.2.2.2.2 Dev-3 /2.2.2.1.1|2.2.3.2.2 Dev-3 /2.2.3.1.1|
|Service/integration|2.2.2.2.3 Dev-1 /2.2.2.2.1,.2.2|2.2.3.2.3 Dev-2 /2.2.3.2.1,.2.2|
|QA|2.2.2.3.1 Phạm Gia Kiên /2.2.2.2.3|2.2.3.3.1 Phạm Gia Kiên /2.2.3.2.3|
|Fix|2.2.2.3.2 Dev-2 /2.2.2.3.1|2.2.3.3.2 Dev-1 /2.2.3.3.1|
|PO|2.2.2.4.1 PO /2.2.2.3.2|2.2.3.4.1 PO /2.2.3.3.2 and2.2.3.3.3|

US023 E2E task2.2.3.3.3 (QA) retains **all** workbook predecessors:2.3.1.3.2,2.1.1.3.2,2.1.2.3.2,2.2.1.3.2,2.4.1.3.2,2.4.2.3.2,2.4.3.3.2,2.3.2.3.2,2.4.4.3.2,2.4.5.3.2,2.2.2.3.2,2.2.3.3.2. These are task gates, not authorization to declare each preceding US DONE.

After commitment + approved baseline merge + contract ACK, **conditional tasks**: Dev-1 vehicle projection/interval constraints and service validation/calculator contract tests; Dev-3 mock vehicle form/period-preview UI can begin independently against agreed port. Dev-1 handles existing US017 obligations first; do not assign concurrent work on same shared billing files without Lead coordination. Dev-2 reviews shared billing/audit integration and later owns assigned US022 fix; no new coding ownership implied. US023 Dev-1 DAO and Dev-3 UI may start only after their own approved baseline; Dev-2 service can develop against ACKed mocks but cannot integrate missing semantics or waive E2E. Today only requirements/test design/contract review can proceed.

## Required decisions / final readiness

Human: choose Could commitment/scope, approve or amend22-D02..09, provide actual approved pricing/mapping or explicitly synthetic-demo scope, authorize exact cutoff/full-month/no-prorate and legacy fixed-fee replacement policy. Questions presented in-session; no unanswered question is approval. Lead: confirm available capacity/sequence with current US017 work, per-vehicle model/BillingTx/quantity/snapshot extension and compatibility, atomic registry/audit and regression boundaries. Independent QA/PO required after implementation, not a docs PASS.

**Ready for Lead engineering feasibility review; business baseline remains PROPOSED / coding BLOCKED.** No actual tariff or Could commitment supplied. No production implementation/navigation, no changes to US016 acceptance, #98 gates or US017 baseline. No new US DONE claim.
## Current human PO decision — conditional two-Could proposal / US022 synthetic pricing

Source: explicit operator response to the two questions in this session, following preparation of this document. Operator requests **commit both US022 and US023 only after Lead confirms capacity**; this is a conditional scope proposal, not an actual Sprint commitment or coding authorization. Earlier recommendation to defer US023 implementation is superseded by parallel requirements preparation for both and capacity-dependent scheduling. US022 remains the more complete baseline; US023 unresolved policies below are not implicitly approved.

**CONFIRMED PO US022:** MOTO/CAR; canonical plate unique among effective registrations; full-month charge for vehicle membership effective at00:00 first day of billing period; no prorate; vehicle/rate changes never retrospectively modify issued invoices. Confirm existing SRS proposed cutoff timezone Asia/Bangkok as the documented baseline candidate; Lead must flag any deployment timezone conflict before ACK, not silently use machine-local time. Registration/end intervals use the existing candidate half-open convention; corrections/transfers/backdate permissions and migration details remain review items unless explicitly covered by approved rules.

**Approved synthetic TEST/DEMO prices:** MOTO100000 VNĐ/vehicle/month; CAR1000000 VNĐ/vehicle/month. These are not actual operational tariffs. Use configured fee category/rate records and existing effective-date/invoice infrastructure after Lead contract ACK, never hardcode rates in calculation/UI or infer a new real price. Test/demo data scope only; no production activation authorized. Sample effective-date reference must be fixture metadata declared in tests, not a guessed operational approval date. Future rate-change tests supply R_new as a clearly synthetic test parameter/configuration, expected amount/count computed from that exact fixture; R_new is not an approved production tariff.

Updated concrete expectations:2 MOTO+1 CAR=>1200000 VNĐ/month;3 MOTO=>300000; zero eligible vehicles=>verified0; one CAR=>1000000. CasesV03/04 explicitly cover registration/new membership and stop-effective exactly at cutoff versus one second after, and multiple vehicles in one household. V05 covers duplicate after canonicalization; V02 covers effective-rate change and date selection, while a saved earlier invoice remains byte-identical after rate/vehicle changes. Synthetic fixture migration/fee-code mapping must avoid double billing legacy fixed parking lines. No legal plate-validation claim or real price approval.

Decision status now:22-D01 requested for BOTH Could, pending Lead capacity confirmation;22-D02 type/active canonical uniqueness CONFIRMED PO, remaining format/interval validation candidate detail still for contract ACK;22-D04 full-month/cutoff/no-prorate/no invoice retroactivity CONFIRMED PO;22-D05 synthetic prices/data scope CONFIRMED PO but exact fee-code mapping/effective fixture date and per-vehicle model require contract ACK.22-D03/D06..09 detailed implementation/business proposals not explicitly covered by the operator response remain identified proposals. US023 provider/format/identity/collection/refund/batch semantics still open. Earlier generic “all choices pending” statements are superseded only for these named decisions.

**Gate unchanged: NOT READY FOR CODING.** Lead must confirm capacity for both, actual owner availability without interrupting US017, dependency feasibility and US022 shared fee/BillingTx/calculator/snapshot/legacy-switch contract; then approve/merge required business baseline before implementation. Human decisions for US023 remain necessary and are not replaced by capacity approval.