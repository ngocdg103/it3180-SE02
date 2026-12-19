# US-016 Service / integration contract

Required baseline: PR #99 merged at `4ed896fd6e8ed79076ffcb177cf2ad098d08e209`, verified ancestor of origin/main before implementation. SRS US-016 AC01..04 and F16-T01..12 apply unchanged. Workbook sheet `01 TASK THUC THI`, rows143..149, was read directly; row146 assigns Dev-1 WBS `2.4.2.2.3`, dependent on DAO `.2.1` and UI `.2.2`. Workbook blob remains `8eb8664d5cc2a2b822c14649071f72352ed467a6`.

## Owner ACK and exact dependencies

- [Initial Dev-1 proposal/ACK](https://github.com/ngocdg103/it3180-SE02/pull/101#issuecomment-7830995591) preceded implementation of integrations. Its alternative raw-evidence Service port is superseded by the published DAO projection; no raw receipts/lines are synthesized to bridge DTOs.
- Dev-2 owns [PR #102](https://github.com/ngocdg103/it3180-SE02/pull/102), exact dependency `63d86fff6eb73822131a3a67325986ed047c651a`. [Dev-1 ACK](https://github.com/ngocdg103/it3180-SE02/pull/102#issuecomment-7831130973) accepts `FinanceReportRepository`, `PeriodSnapshot`, `DetailRow`, and `FinanceReportException` without changing them.
- Dev-3 owns [PR #103](https://github.com/ngocdg103/it3180-SE02/pull/103), exact dependency `a0e661892faee161c722e788eaaeba155486f646`. [Dev-3 ACK](https://github.com/ngocdg103/it3180-SE02/pull/101#issuecomment-7831199844) confirms the summarize-period/UI field/outcome contract. [Dev-1 reciprocal ACK and adapter mapping](https://github.com/ngocdg103/it3180-SE02/pull/103#issuecomment-7831251653) accepts unchanged `FinancialReportGateway` and controller lifecycle.
- Lead merged #102 as `d12ada2a84ee2e25b23bc1db628687df16598b81` and #103 as `22492aa0faf49e60cb2baac0858d9414b11b4db4`. The existing Service branch is synchronized with that required new origin/main by a normal merge, preserving all author commits without force-push. DAO/UI files are no longer part of the PR #101 diff against main. No Dev-2/Dev-3 implementation is edited and no production navigation is registered.

## Service-owned API

`FinanceReportService.summarizePeriod(String kyThu)` returns `Result(Outcome, FinanceReportRepository.PeriodSnapshot report)`.

`FinanceReportService.listIssuedPeriods()` returns `PeriodsResult(Outcome, List<String> periods)`.

Outcomes: SUCCESS, VALIDATION_ERROR, DENIED, NOT_FOUND, INCOMPLETE_DATA, BUSY, SYSTEM_ERROR. Only SUCCESS has a payload; errors have null payload and no raw SQL, exception message, PII or credentials. SQL1205/1213 map BUSY without retry; other infrastructure/exact-arithmetic failures map SYSTEM_ERROR. Malformed projection/typed source errors map INCOMPLETE_DATA; missing period maps NOT_FOUND.

Both endpoints guard `DEBT_REPORT_VIEW` with the existing ADMIN/ACCOUNTANT policy and capture SessionContext generation before I/O. Success and failure responses recheck generation/principal/role/permission before returning; same-user logout/relogin invalidates old responses. No actor is accepted from callers.

Period is mandatory strict `[1-9][0-9]{3}-(0[1-9]|1[0-2])`, with no trim, default latest, normalization, other filters or multiple periods. A valid report invokes `readPeriodSnapshot` exactly once; it does not list periods or query separate totals. Period listing preserves DAO descending order and rejects null/malformed/duplicate/out-of-order choices rather than fabricating empty success.

## Financial/source boundary

Dev-2 owns one read-only RR snapshot, issued header/reference/version checks, invoice/line/receipt reconciliation and canonical unique request IDs. The Service trusts that explicit boundary, never replaces it with legacy DebtRepository or multiple source calls. Typed source failures return no partial report. No new legacy audit requirement or backfill.

Per Lead's final architecture decision, shared immutable `PeriodSnapshot` / `DetailRow` are the single canonical financial invariant boundary. The Service returns the exact validated snapshot instance after checking non-null and requested period; it does not rebuild DTOs, iterate rows, recompute counts/totals/rate, or maintain competing formulas. The redundant `aggregate(...)` method and its money/status imports have been removed. The existing shared constructors retain all US008/009 formulas, full paid/surplus semantics, exact whole-VND arithmetic, HALF_UP scale2, >100% allowance, zero convention and stored-status rules. Raw-source errors remain the DAO's responsibility; malformed projection failures still map fail-closed to INCOMPLETE_DATA. All permission, strict-input, session-generation and safe-error behavior remains in the Service.

The unchanged shared DAO projection contains the exact twelve approved non-PII detail fields, deterministic apartmentCode/invoiceId order, immutable rows, and no owner/payer/note/CCCD/phone.

## Integration

`FinanceReportGatewayAdapter` maps the Service projection field-for-field to Dev-3's unchanged gateway. It maps `listIssuedPeriods` to `listAvailablePeriods`. Service null failure-period payload becomes the UI gateway's required empty list **with the original failure outcome**, never SUCCESS. UI `noBilling()` is preserved via B=P=0. No source queries or arithmetic occur in the adapter.

`FinancialReportModule.open(DatabaseConnection)` composes real DAO -> guarded Service -> gateway adapter -> real UI controller. Host must create/close the module on FX thread. Existing Dev-3 controller performs work off-FX, binds local session and discards stale/disposed callbacks. The factory is not added to ProductionModules; QA/PO and explicit release/navigation approval remain pending. No export, vehicles or US-023.
