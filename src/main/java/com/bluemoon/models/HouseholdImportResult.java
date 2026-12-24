package com.bluemoon.models;

import java.util.List;
import java.util.Objects;

/** Immutable result DTO for bulk household Excel import. */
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

    public HouseholdImportResult {
        Objects.requireNonNull(status, "status");
        message = message == null ? "" : message;
        errors = errors == null ? List.of() : List.copyOf(errors);
    }

    public boolean isSuccess() {
        return status == Status.SUCCESS;
    }

    public static HouseholdImportResult success(int importedCount) {
        return new HouseholdImportResult(
                Status.SUCCESS, importedCount, importedCount,
                "Đã nhập thành công " + importedCount + " hộ gia đình.", List.of());
    }

    public static HouseholdImportResult failure(Status status, int totalRows, String message,
                                                List<HouseholdImportRowError> errors) {
        if (status == Status.SUCCESS) {
            throw new IllegalArgumentException("Failure status cannot be SUCCESS");
        }
        return new HouseholdImportResult(status, totalRows, 0, message, errors);
    }
}
