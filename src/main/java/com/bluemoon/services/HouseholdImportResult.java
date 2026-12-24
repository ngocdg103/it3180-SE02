package com.bluemoon.services;

import java.util.List;
import java.util.Objects;

/**
 * Immutable outcome of a household bulk Excel import operation.
 * Backends own parsing, validation, transactions and DAO writes; the UI only renders this summary.
 */
public final class HouseholdImportResult {
    public enum Status {
        /** Import completed and all rows were committed. */
        SUCCESS,
        /** One or more rows failed backend validation; see {@link #errors()}. */
        VALIDATION_ERROR,
        /** File/system/database error. Message must be safe to show to end users. */
        SYSTEM_ERROR
    }

    private final Status status;
    private final String message;
    private final int totalRows;
    private final int importedCount;
    private final int failedCount;
    private final List<HouseholdImportRowError> errors;

    private HouseholdImportResult(
            Status status,
            String message,
            int totalRows,
            int importedCount,
            int failedCount,
            List<HouseholdImportRowError> errors
    ) {
        this.status = Objects.requireNonNull(status, "status");
        this.message = Objects.requireNonNull(message, "message");
        this.totalRows = Math.max(0, totalRows);
        this.importedCount = Math.max(0, importedCount);
        this.failedCount = Math.max(0, failedCount);
        this.errors = List.copyOf(Objects.requireNonNull(errors, "errors"));
    }

    public static HouseholdImportResult success(String message, int totalRows, int importedCount) {
        return new HouseholdImportResult(Status.SUCCESS, message, totalRows, importedCount, 0, List.of());
    }

    public static HouseholdImportResult validationError(
            String message,
            int totalRows,
            int importedCount,
            int failedCount,
            List<HouseholdImportRowError> errors
    ) {
        return new HouseholdImportResult(
                Status.VALIDATION_ERROR,
                message,
                totalRows,
                importedCount,
                failedCount,
                errors
        );
    }

    public static HouseholdImportResult systemError(String message) {
        return new HouseholdImportResult(Status.SYSTEM_ERROR, message, 0, 0, 0, List.of());
    }

    public Status status() { return status; }
    public boolean isSuccess() { return status == Status.SUCCESS; }
    public String message() { return message; }
    public int totalRows() { return totalRows; }
    public int importedCount() { return importedCount; }
    public int failedCount() { return failedCount; }
    public List<HouseholdImportRowError> errors() { return errors; }

    @Override
    public String toString() {
        return "HouseholdImportResult[" + status + ", total=" + totalRows
                + ", imported=" + importedCount + ", failed=" + failedCount + "]";
    }
}
