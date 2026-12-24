package com.bluemoon.models;

import java.util.Objects;

/** Row-level validation or duplicate error for bulk household Excel import. */
public record HouseholdImportRowError(int rowNumber, String field, String message) {
    public HouseholdImportRowError {
        if (rowNumber < 0) {
            throw new IllegalArgumentException("rowNumber must be >= 0");
        }
        Objects.requireNonNull(field, "field");
        Objects.requireNonNull(message, "message");
    }
}
