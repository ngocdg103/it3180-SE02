# US-016 Service contract proposal / Dev-1 ACK

Required baseline verified: PR #99 merged as `4ed896fd6e8ed79076ffcb177cf2ad098d08e209`, ancestor of origin/main. WBS 2.4.2.2.3; SRS AC01..04 and F16-T01..12 unchanged.

Dev-1 ACKs the following proposal. **Dev-2 DAO and Dev-3 UI ACK pending; this does not impose their APIs.** Service-owned implementation and fake-port tests may proceed independently; real adapters/wiring wait for owner ACK. No existing DAO/UI files, navigation, Auth/Export work or shared US-008/009 contracts will be edited here.

## Proposed Service-owned port (new `FinanceReportService`)

`Result summarizePeriod(String kyThu)`; strict `[1-9][0-9]{3}-(0[1-9]|1[0-2])`, no normalization/default. Outcomes: SUCCESS, VALIDATION_ERROR, DENIED, NOT_FOUND, INCOMPLETE_DATA, BUSY, SYSTEM_ERROR. Only SUCCESS carries Report; other outcomes carry null. No raw exceptions/messages/PII in public results. SQL codes1205/1213 map BUSY; no automatic retries.

Report: `kyThu, asOf, invoiceCount, settledInvoiceCount, billed, paid, debt, surplus, collectionRate, details`. Detail: `invoiceId, householdCode, apartmentCode, snapshotArea, snapshotResidentCount, billed, paid, signedRemaining, debt, surplus, storedStatus, lastPaidOn` (optional). BigDecimal exact whole VND; rate scale2 HALF_UP, may exceed100; B=P=0 =>0.00 and `noBilling()` flag for UI text “không phát sinh phải thu”. Details sorted apartmentCode/invoiceId, immutable. No owner/payer/note/CCCD/phone.

Nested functional `Repository.readSnapshot(String kyThu) throws SQLException, SourceException` called exactly once per valid authorized request. SourceException reason NOT_FOUND or INCOMPLETE_DATA. Missing issued period is NOT_FOUND; null snapshot is incomplete, never empty success.

Proposed nested source DTOs:

```java
Snapshot(String kyThu, Instant asOf, String sourceVersion, boolean referencesVerified,
         int expectedInvoiceCount, BigDecimal expectedBilled,
         List<Invoice> invoices, List<Payment> payments)
Invoice(String invoiceId, String kyThu, String householdCode, String apartmentCode,
        BigDecimal snapshotArea, int snapshotResidentCount, BigDecimal billed,
        BigDecimal paid, BigDecimal signedRemaining, ChargeStatus storedStatus,
        List<BigDecimal> lineAmounts)
Payment(String requestId, String invoiceId, BigDecimal amount, LocalDate paidOn)
```

`sourceVersion="US007_US008_V1"` means the currently supported immutable issued billing snapshots + committed US008 payments; unsupported cancellation/refund/amendment versions are incomplete. This is a projection discriminator, not a new database column or invented audit requirement. Dev-2 may propose an equivalent typed source enum/exception approach before integration.

Dev-2 owns one read-only consistent snapshot, issued period/header existence, complete unfiltered period projection, actual required reference integrity (including line/receipt foreign references), source-version checks, and timestamp captured at snapshot boundary. `referencesVerified` must never be true for missing/unverifiable source. Return every invoice once and every committed receipt once (no receipt joins multiplying invoice totals); omit other periods/contributions/credit; no backfill or new audit requirement. All monetary source rows must obey original whole-VND constraints. Lists are copied, not silently filtered. Service independently rechecks header count/total, unique invoices/apartments/UUIDs, invoice/line/payment reconciliation, stored status/remaining and exact aggregation before returning anything. Empty requires existing issued header count0,total0, no invoices/payments and verified references/version.

Dev-3 owns period listing/picker via their agreed DAO/UI path, off-FX calls, clearing old rows/KPIs, loading/error/empty/no-billing text, request-generation/dispose fence. Service rechecks the existing SessionContext principal/role/login generation before all responses. DTO carries no actor input. No production navigation activation in this PR.

## Requested ACK / alternatives

Dev-2: ACK the projection/one-snapshot completeness boundary, source version semantics, errors and proposed adapter types, or post exact alternate signatures. Dev-3: ACK Service/result/detail field names and outcomes/noBilling convention, or post exact alternate signatures. Dev-1 will adapt only Service-owned code after agreement; real DAO/UI integration remains pending until both owner ACKs and dependency SHAs exist. Lead review requested if an owner boundary is disputed.
