# US-023 — Synthetic utility collection baseline for Lead review

**Selected business scope CONFIRMED PO under the explicit human response in this session; NOT COMMITTED / NOT READY FOR CODING.** Could commitment still requires Lead capacity confirmation and baseline review/merge. This requirements-only PR starts from maind65a06f35fb73185460ff839b37d99e52b8d611f, not stacked onto unmerged #108. It does not implement a new payment platform.

## Source reconciliation and decisions

Sources: [SRS](../srs/SPRINT2_RequirementsBaseline.md) US023, [RTM](sprint2-requirements-traceability.md), [Decision Log](sprint2-decision-log.md), [WBS](sprint2-wbs-ownership.md)2.2.3. Original plan is Could: provider/period/household utility collection. The source flow says “nhập hóa đơn nhà cung cấp” and proposed API says `importBill`; neither establishes an approved mandatory file/batch format. Operator now explicitly chooses manual single-invoice entry, not file import. Lead must ACK a clearly named manual-entry port; no hidden batch implementation or claim of bank/provider API integration.

|Decision|Confirmed human policy|Open engineering/detail decisions|
|---|---|---|
|U23-01 scope|Synthetic demo; manual one invoice; no import/batch|Synthetic provider fixtures/manifest and field bounds to ACK; no real provider/account data|
|U23-02 roles|ACCOUNTANT records obligations and confirms receipt; ADMIN read-only; RESIDENT/no session denied|Dedicated action names/guard/catalog ACK; account visibility never grants write|
|U23-03 identity|Unique provider + external invoice number; same key/same payload returns original; changed payload rejects|Exact provider-code/invoice-number normalization/collation/max length proposal below requires ACK/owner confirmation if business meaning changes|
|U23-04 states|Invoice entry creates obligation only, never marks paid. Receipt confirmation is a separate action|UNPAID→PAID state names proposed; server-confirmed action time is not a bank/provider settlement timestamp|
|U23-05 receipt|Full invoice amount, one confirmation only; no partial/overpayment|Idempotent request protocol/row locks and ledger representation ACK required|
|U23-06 exclusions|No refund,cancel,bank integration,settlement; no additional payment system|Correction of accepted invoices is not added; source-error handling must not silently mutate accepted records|
|U23-07 isolation|Utility collection is separate from condominium fee revenue and US016|Additive provider obligation/confirmation representation, no writes into internal invoices/phieu_thu/billing_periods; existing reporting totals unaffected|
|U23-08 governance|Prepare baseline for Lead; no coding gate or Sprint commit opened|Capacity/ownership/contract/migration/regression approval required|

The current human answer explicitly approves these choices. It does not approve real tariffs/provider liability, availability/deadline, an actual provider dataset or a legal mandate. No such approval is invented.

## Business contract and draft data

Minimal manual invoice payload: providerCode,externalInvoiceNumber,existingHouseholdCode,period YYYY-MM,positive whole-VNĐ amount. Provider must exist in a synthetic demo allowlist; household must exist in isolated TEST fixtures. No payer name/bank/contact/real provider account/free-text needed. System supplies immutable obligationId,version,createdAt/createdBy,status; separate immutable confirmation has obligationId,fullAmount,confirmedAt/confirmedBy,requestUUID. These timestamps record application actions, not proof of bank settlement. No due-date/late-fee/interest/tax calculation is introduced.

**Detailed input proposals requiring engineering ACK:** providerCode1..20 ASCII letters/digits/_/-,invoice number1..50 nonblank with no leading/trailing whitespace, household existing<=20, strict four-digit YYYY-MM/MySQL supported year range, amount1..9999999999999999999 whole VNĐ (no float/coercion/truncation). Preserve submitted case; unique key uses exact provider+invoice number binary comparison. Human has not separately approved case-equivalent alias handling; Lead must flag this business consequence for owner confirmation before final coding baseline rather than silently choose DB default collation. Display safe errors, no raw SQL/secret. Source code/date/amount must not be auto-corrected. No future-period ban inferred; utility bill period is a label, not an internal issued billing period prerequisite.

UNPAID obligation entry with same business key and equal normalized approved payload (household,period,amount plus exact provider/bill identity) resolves existing record and status, even if already PAID; never resets it to UNPAID. Different household/period/amount for the same key rejects CONFLICT/PAYLOAD_MISMATCH. Comparison excludes server IDs/timestamps and present actor. Authorization happens before returning any existing result. No ability to edit/delete/cancel accepted obligations is exposed in this scope.

Confirmation explicitly selects an obligation and shows exact full outstanding amount; no automatic receipt when invoice is entered. The immutable invoice amount is authoritative; client partial/excess/different amount rejected. In one transaction lock obligation, recheck role/session/version, ensure UNPAID, create exactly one full confirmation, change PAID, append safe audit/request result. Concurrent confirmations result in one commit; another request cannot create a second collection. Repeated same request UUID+same payload resolves original successful confirmation before stale-version checking; changed payload conflicts. A distinct request for already-PAID obligation is rejected with ALREADY_CONFIRMED plus permitted existing reference, not silently another payment. Crash/unknown outcome resolves same request UUID, never automatic new UUID or assumed success. ADMIN can view status but cannot attest receipt.

This is a record of the accountant's demo receipt attestation, not an action to move money or verify external payment. UI must distinguish “obligation recorded / unpaid” from “full receipt confirmed”. No provider payout/remittance balance, partial payments, overpayment credit, refund or cancellation button. No export/report subsystem or navigation activation is added.

## Reuse / engineering boundaries

Household references/typed validation, trusted SessionContext/RBAC/action guard, JDBC transaction patterns, immutable amounts, request UUID reconciliation and US019 redacted atomic audit can be reused. Do not blindly call US008 `ReceiptRepository.record`: that method operates internal invoices and feeds `phieu_thu`/debt/US016. Utility provider obligations and receipt confirmations require a separate bounded additive representation until an explicitly approved adapter can prove no source/report pollution. No forked financial calculation: amount comes from entered provider invoice, receipt must equal it; no rate/fee/tax engine is needed. US022 quantities/tariffs are not utility pricing.

Proposed DAO port: recordObligation(command),findByProviderInvoice(key),listByProviderPeriodHousehold(filter),confirmFullReceipt(command),getObligation(id). Exact signatures/DTO/outcomes in first ACKed contract, not implementation in this PR. Service owns permission, synthetic-source admission, validation/identity/request comparisons and transaction boundary. DAO enforces unique provider/invoice key, one-confirmation-per-obligation, FK/transaction locks and immutable read projections. UI Dev-3 consumes mock service port, shows separate unpaid/confirmed states/confirmation action, off-FX/loading/error/empty, session-generation fencing.

Audit: intent/outcome/action/object surrogate IDs/count/amount where approved existing schema permits, actor from trusted session; exclude provider account data, external invoice text, payer identity,raw payload/PII/free text/credentials. For business mutations, obligation/confirmation/status/request-result/success audit commit on same connection, errors rollback. No new audit retention period/purge; use existing approved policy. Unauthorized attempts do not leak invoice/source data. Read-only query never changes finance/business records.

Additive migrations only; no modification or reclassification of old US007 invoices, US008 receipts, credit, contributions or historical report tables. New synthetic seeds do not create real payments. Lead must ACK SQL numeric types/constraints/collation/ordering and migration rollback compatibility before coding. Safe failures VALIDATION_ERROR,NOT_FOUND,CONFLICT,INCOMPLETE_DATA,SYSTEM_ERROR carry null business result and generic safe message. Zero rows is valid only for a valid provider/filter with verified source; missing provider/schema/source is not empty0.

## AC01–AC04 — selected business subset CONFIRMED PO, detailed contract ACK pending

|AC|Measurable acceptance|
|---|---|
|US023-AC01|ACCOUNTANT enters one valid synthetic provider invoice: exactly one UNPAID obligation with correct provider/bill/household/period/amount, no receipt. Explicit full confirmation creates one receipt attestation and PAID state for exactly invoice amount. ADMIN views only; no contribution/internal fee revenue changes.|
|US023-AC02|Invalid/missing provider/household/period/amount or same business key changed payload rejects atomically; same key/same payload resolves original including current paid status. Partial/excess/duplicate distinct receipt and unsupported operations reject safely; no truncation/partial batch behavior.|
|US023-AC03|Direct Service/UI checks enforce ACCOUNTANT writes, ADMIN/ACCOUNTANT read, RESIDENT/no-session deny; session/principal/role change fences completion. UUID/version/row locks allow one full confirmation, same-request retry resolves old result, audit failure rollback all related writes. No SQL/credential/PII payload leakage.|
|US023-AC04|Valid verified empty query is empty/list0; source missing/inconsistent is error, not0. UI distinguishes obligation from receipt, no stale result/off-FX violations. Independent QA/PO exact-SHA MySQL8 synthetic tests prove US016/internal invoice/receipt/report invariance and original E2E predecessors before final acceptance.|

## Twelve synthetic acceptance scenarios (NOT RUN)

Fixture proposal: provider PWR_DEMO and household H-DEMO, bill INV-DEMO-001 for2027-01 amount250000VNĐ. Numeric amount is an entered synthetic provider-invoice fixture for tests, not an operational tariff or approval of another Could commitment.

|Case / AC|Input/action|Expected|
|---|---|---|
|U01 /01|ACCOUNTANT records proposed fixture invoice|One obligation250000 UNPAID, zero confirmation, no US007/008/US016 mutation|
|U02 /01|Explicitly confirm full250000|One immutable confirmation, PAID, amount exactly250000, clear distinct UI messages|
|U03 /02|Same provider/bill/equal payload repeated before and after confirmation|Original obligation ID/current state resolved; no duplicate or reset|
|U04 /02|Same provider/bill but household/period/amount differs|CONFLICT/PAYLOAD_MISMATCH, no overwrite or new obligation|
|U05 /02|Unknown provider/household, blank/out-of-bound invoice ID, malformed period|Safe validation/not-found, no write. Case/whitespace boundaries follow explicitly ACKed policy, not default collation|
|U06 /02|Zero/negative/fractional/overflow amount; partial200000/excess300000 confirmation|Validation failure/no mutation. No rounding/truncation, credit or partial remainder|
|U07 /03|Two connections confirm same obligation, distinct UUIDs|One full commit, one ALREADY_CONFIRMED/conflict, no double collection|
|U08 /03|Same confirmation UUID/payload retry, then changed payload, unknown commit resolve|Original success/reference once; changed payload conflicts; unknown resolves same UUID only|
|U09 /03|ACCOUNTANT vs ADMIN write/RESIDENT/no-session; logout/relogin/role change in flight|Only ACCOUNTANT writes; staff-read as approved; no unauthorized source I/O/leak/stale success|
|U10 /03|Force audit/SQL/version failure on invoice entry/receipt confirmation|Whole related write/status/request result rollback; no false success; safe error/log metadata only|
|U11 /04|Valid provider/filter with0rows vs source unavailable; slow source/filter/dispose|Empty only valid case; error otherwise; responsive FX, cleared stale rows and obligation vs payment distinction|
|U12 /04|Before/after all internal invoice/receipt/credit/contribution/US016 outputs on successful/failed utility ops|All internal fee financial data/report totals unchanged; utility records only; no extra cancel/refund/import/export/bank/settlement functionality|

## WBS / coding vs integration/E2E dependencies

Effective owners remain **Dev-1 DAO2.2.3.2.1**, **Dev-3 UI2.2.3.2.2**, **Dev-2 Service2.2.3.2.3**, QA Phạm Gia Kiên2.2.3.3.1, fixes Dev-1 2.2.3.3.2, PO2.2.3.4.1. Requirements2.2.3.1.1 PO. DAO/UI depend on own requirements task; Service depends DAO+UI; QA on Service; fix on QA; PO on fix+E2E2.2.3.3.3. No reassignment from this PR.

Domain coding does not require US017/US022 fully DONE: after own approved baseline/commitment/API ACK, DAO storage/idempotence tests and mock UI can start independently. Dev-2 Service can prepare against acknowledged mock ports after its assigned prior implementation slot ends, not concurrently with US022 DAO if that conditional reassignment is activated. Dev-1 must serialize shared billing/security changes; no new provider code should touch internal billing formula files absent explicit contract need.

**Final E2E retains all**2.2.3.3.3 predecessors:2.3.1.3.2,2.1.1.3.2,2.1.2.3.2,2.2.1.3.2,2.4.1.3.2,2.4.2.3.2,2.4.3.3.2,2.3.2.3.2,2.4.4.3.2,2.4.5.3.2,2.2.2.3.2,2.2.3.3.2. This explicitly includes US017/US022 and US013/US021 fix tasks as workbook integration conditions; it does not convert every production gate on #98 into a utility-domain implementation blocker or waive any existing acceptance condition.

Project owner approved US017 UI→Dev-3, recorded in #108 ownership amendment; current main may still show old owner until that PR merges. Preferred US022 DAO→Dev-2 is conditional on capacity, not effective. Dev-2 also serves Lead; reserve review/integration capacity and at most one active implementation task. No confirmed deadline/hours or actual Could commitment; both-Could desire remains conditional.

## Genuine unresolved decisions / engineering review request

- Lead/owner must ACK field bounds and unique-key comparison/case semantics explicitly; if project owner wants case-insensitive provider invoice identity, amend the proposal before coding, not silently rely on MySQL collation. Human scope/role/payment semantics above are resolved; this precise input policy is still a review item.
- Lead ACK manual-entry naming vs proposed importBill port, separate obligation/confirmation schema and exact payment isolation from US016, request/transaction/audit protocol and compatibility regression.
- Synthetic provider dataset/fixture identity and configured lengths/numeric limits remain proposals for acceptance dataset review, not a real provider certificate.
- Capacity/actual Sprint commitment, API/schema owner ACK and baseline merge remain required. No coding allowed based on this document.

**READY FOR LEAD REQUIREMENTS/ENGINEERING REVIEW; BLOCKED FOR CODING / no actual Sprint commit / no US023 DONE.** No production code, actual financial data, navigation or US016/#98/US017 implementation changes. SRS generic PROPOSED AC are refined only for explicitly approved human scope; detailed proposal conditions remain visibly open.