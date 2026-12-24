# Bulk Household Excel Import Contract (Task 22238)

- **Branch**: `feature/excel-import-backend`
- **Owner**: Dev-1 (Backend & Contract); Dev-3 (UI)
- **Scope**: Post-submission extension — bulk household import from `.xlsx` (Apache POI 5.5.1). Zero schema changes.

## 1. Excel `.xlsx` Format & Column Headers

Row 1 (0-indexed row 0) MUST contain the exact 6 headers (case-insensitive, trimmed):

| Col | Header | Required | Type / Format | Business Constraint (US-001) |
|---|---|---|---|---|
| A (0) | `so_can_ho` | Yes | String | Matches `^P\d{4}$` (e.g. `P1201`), unique in file & DB |
| B (1) | `tang` | Yes | Integer | `1` to `30` |
| C (2) | `dien_tich` | Yes | Decimal | Positive `> 0`, up to 6 integer digits and 2 decimals (e.g. `85.5`) |
| D (3) | `ma_ho` | Yes | String | Non-empty, max 20 chars (e.g. `HK1201`), unique in file & DB |
| E (4) | `ngay_nhan_nha` | Yes | Date / String | `YYYY-MM-DD` (or native Excel date cell), `<= today` |
| F (5) | `trang_thai` | Yes | Enum String | `DANG_O`, `CHO_THUE`, or `CAN_HO_TRONG` |

- Completely blank trailing rows are skipped.
- Maximum rows per file: **500** (fail-closed if exceeded).
- Sample template: `docs/templates/household-import-template.xlsx`.

## 2. Service Interface & DTOs

### `com.bluemoon.services.HouseholdImportService`
```java
public interface HouseholdImportService {
    /**
     * Parses, validates, and imports all households from an .xlsx file in a single all-or-nothing transaction.
     * ADMIN only (Permission.HOUSEHOLD_CREATE); throws AccessDeniedException for non-ADMIN or unauthenticated callers.
     */
    HouseholdImportResult importFromExcel(Path xlsxFile);
}
```

### `com.bluemoon.models.HouseholdImportRowError`
```java
public record HouseholdImportRowError(int rowNumber, String field, String message) { }
```
- `rowNumber` is 1-based Excel row number (header = 1, first data row = 2; `0` for file-level errors).

### `com.bluemoon.models.HouseholdImportResult`
```java
public record HouseholdImportResult(
        Status status,
        int totalRows,
        int importedCount,
        String message,
        List<HouseholdImportRowError> errors
) {
    public enum Status {
        SUCCESS,
        VALIDATION_ERROR,
        DUPLICATE_ERROR,
        FILE_ERROR,
        SYSTEM_ERROR
    }
    public boolean isSuccess() { return status == Status.SUCCESS; }
}
```

## 3. Transaction & Duplicate-Handling Policy

1. **Authorization first**: `authorization.requirePermission(Permission.HOUSEHOLD_CREATE)` runs before touching the filesystem or DB.
2. **Full pre-validation**: Every data row is parsed and validated against US-001 rules before opening a DB write transaction.
3. **In-file duplicates**: Duplicate `so_can_ho` or `ma_ho` within the Excel file are collected as row-level errors and reject the entire batch (`DUPLICATE_ERROR`, `importedCount = 0`).
4. **All-or-nothing DB transaction**: All validated rows are inserted into `apartments`, `households`, and `audit_logs` (`HOUSEHOLD_CREATE`) inside **one single JDBC transaction** (`autoCommit = false`). Any DB duplicate (MySQL 1062), constraint error, or audit failure triggers a full `rollback()`, leaving **0** partially imported rows.
