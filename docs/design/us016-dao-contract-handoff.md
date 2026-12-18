# US-016 DAO Contract & Handoff (Dev-2 -> Dev-1 / Dev-3)

- **WBS Task:** `2.4.2.2.1` (Dev-2 — DAO / Query / Data Integrity)
- **Baseline:** `origin/main` = `4ed896fd6e8ed79076ffcb177cf2ad098d08e209` (PR #99 merged, `2e42f514a0f2d53c61394bc54e89530692d90b7a`)
- **Consumers:** Dev-1 (`2.4.2.2.3`, `FinanceReportService` / integration) and Dev-3 (`2.4.2.2.2`, JavaFX UI)
- **Scope:** Read-only single-period financial report DAO only. Does NOT implement Service/UI, does NOT touch AC/WBS/SRS, does NOT add export or US-022/023, and does NOT enable production navigation.

## 1. Repository Interface & Error Contract (`com.bluemoon.dao`)

### `FinanceReportRepository`
- `List<String> listIssuedPeriods() throws SQLException, FinanceReportException`
  - Reads issued periods (`billing_periods.trang_thai = 'DA_PHAT_HANH'`) in a single read-only `REPEATABLE READ` transaction, ordered `ky_thu DESC`.
  - Fails closed with `FinanceReportException(INCOMPLETE_DATA)` if `billing_periods` contains unsupported columns, non-issued/invalid statuses, or malformed period keys.
- `PeriodSnapshot readPeriodSnapshot(String kyThu) throws SQLException, FinanceReportException`
  - Strict `kyThu` syntax validation (`YYYY-MM`, year `1000..9999`, month `01..12`, no trim, no default latest): rejects invalid input with `FinanceReportException(INVALID_PERIOD)` before opening any DB connection.
  - Missing period in `billing_periods`: throws `FinanceReportException(NOT_FOUND)` (never returns synthetic zero/empty or falls back to latest period).
  - Any source-table schema/header/invoice/line/receipt/reference integrity violation within the selected period: throws `FinanceReportException(INCOMPLETE_DATA)` (fail-closed; errors in other periods do not block the selected period).
  - Valid issued empty period (`so_hoa_don = 0`, `tong_tien = 0`, 0 `invoices`): returns a `PeriodSnapshot` with `invoiceCount = 0`, `settledInvoiceCount = 0`, `totalBilled = 0`, `totalPaid = 0`, `totalDebt = 0`, `totalSurplus = 0`, `collectionRatePercent = 0.00`, `zeroReceivable = true`, and empty `details`.

### `FinanceReportException`
- Checked exception carrying **only** `Reason` (`INVALID_PERIOD`, `NOT_FOUND`, `INCOMPLETE_DATA`) — never raw SQL, PII, or credentials.
- Infrastructure/concurrency failures propagate as `SQLException` so Dev-1's Service maps MySQL lock/deadlock codes (`1205`, `1213`) to `BUSY` and all other `SQLException`s to safe `SYSTEM_ERROR` (consistent with `DebtServiceImpl` and `ContributionReportServiceImpl`).

## 2. DTO & Snapshot Contract (Zero PII)

### `FinanceReportRepository.DetailRow` (Exact 12 non-PII fields)
1. `invoiceId` (`String`)
2. `householdCode` (`String`)
3. `apartmentCode` (`String`)
4. `snapshotArea` (`BigDecimal`, scale 2, `> 0`)
5. `snapshotResidentCount` (`int`, `>= 0`)
6. `billed` (`BigDecimal`, whole-VNĐ `B_i >= 0`)
7. `paid` (`BigDecimal`, whole-VNĐ `P_i >= 0`, full receipt sum including surplus)
8. `signedRemaining` (`BigDecimal`, whole-VNĐ `R_i = B_i - P_i`)
9. `debt` (`BigDecimal`, whole-VNĐ `D_i = max(R_i, 0)`)
10. `surplus` (`BigDecimal`, whole-VNĐ `S_i = max(-R_i, 0)`)
11. `storedStatus` (`ChargeStatus`)
12. `lastPaidOn` (`LocalDate`, nullable when `paid == 0`)

Excluded by contract: owner name, payer name, note, CCCD, phone, credentials.
Ordering: deterministic `apartmentCode ASC, invoiceId ASC` (`String::compareTo`).

### `FinanceReportRepository.PeriodSnapshot`
- `kyThu` (`String`), `asOf` (`Instant`), `invoiceCount` (`int`), `settledInvoiceCount` (`int`)
- `totalBilled` (`B`), `totalPaid` (`P`), `totalDebt` (`D`), `totalSurplus` (`S`) — exact arbitrary-precision whole-VNĐ `BigDecimal`, `D - S == B - P`, no cross-invoice netting, no `contributions` or `apartment_credit` mixing
- `collectionRatePercent` (`BigDecimal`, scale 2, `HALF_UP`; `100 * P / B` when `B > 0`, may exceed `100.00`; `0.00` when `B == 0 && P == 0`)
- `zeroReceivable` (`boolean`, `true` iff `B == 0` so Service/UI displays `"không phát sinh phải thu"`)
- `details` (`List<DetailRow>`, immutable, sorted `apartmentCode ASC, invoiceId ASC`)

## 3. Query & Single-Snapshot Design (`FinanceReportDAO`)

- Opens **one** JDBC connection per call: `TRANSACTION_REPEATABLE_READ`, `setReadOnly(true)`, `setAutoCommit(false)`, always `rollback()` in `finally` (zero writes).
- Executes separate, non-multiplying queries inside that single InnoDB MVCC snapshot:
  1. `SELECT * FROM billing_periods WHERE ky_thu = ?` — verifies supported column set (`8` columns), `trang_thai = 'DA_PHAT_HANH'`, whole-VNĐ `tong_tien >= 0`, `so_hoa_don >= 0`.
  2. `SELECT * FROM invoices WHERE ky_thu = ? ORDER BY so_can_ho ASC, ma_hoa_don ASC` — verifies supported column set (`12` columns), unique `ma_hoa_don` & `so_can_ho`, `dien_tich > 0`, `so_nhan_khau >= 0`, whole-VNĐ `tong_tien`/`da_thanh_toan`, `con_thieu == tong_tien - da_thanh_toan`, status rules (`B > 0` strict 4-state; `B == 0 && P == 0` accepts stored `CHUA_DONG`/`DA_DONG_DU`; `B == 0 && P > 0` rejected), and period header `so_hoa_don`/`tong_tien` exact match.
  3. Separate PK reference checks against `households(ma_ho)` and `apartments(so_can_ho)` for all period invoices (no JOIN row multiplication).
  4. `SELECT * FROM invoice_lines WHERE ma_hoa_don IN (SELECT ma_hoa_don FROM invoices WHERE ky_thu = ?)` — verifies supported column set (`8` columns), valid `ma_loai_thu` (and presence in `fee_types`), `so_luong >= 0`, `don_gia > 0`, whole-VNĐ `thanh_tien >= 0`, and exact per-invoice `sum(thanh_tien) == invoices.tong_tien` (with >= 1 line whenever `B_i > 0`).
  5. `SELECT * FROM phieu_thu WHERE ma_hoa_don IN (SELECT ma_hoa_don FROM invoices WHERE ky_thu = ?)` — verifies supported column set (`10` columns — rejects any unsupported cancellation/refund/amendment/source-version column), canonical 36-char lowercase UUID `request_id` with uniqueness across the period, positive whole-VNĐ `so_tien_nop > 0`, valid `ngay_nop` and `hinh_thuc`, exact per-invoice `sum(so_tien_nop) == invoices.da_thanh_toan`, and `lastPaidOn = max(ngay_nop)`.
- Never queries `contributions`, `contribution_campaigns`, or `apartment_credit`. Never consumes credit or modifies any table.

## 4. Owner ACK Status

- **Dev-2 (`2.4.2.2.1`):** Published and verified against unit + isolated MySQL 8.0.46 / 8.4.0 integration tests (`FinanceReportDAOTest`, `FinanceReportMySqlIT`).
- **Pending Dev-1 (`2.4.2.2.3`) & Dev-3 (`2.4.2.2.2`) ACK:** Confirm `FinanceReportRepository` / `PeriodSnapshot` / `DetailRow` / `FinanceReportException` signatures when wiring `FinanceReportService` and JavaFX UI. No circular blocker prevents Dev-1 or Dev-3 from starting immediately.
