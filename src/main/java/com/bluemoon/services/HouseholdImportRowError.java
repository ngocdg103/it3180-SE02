package com.bluemoon.services;

/**
 * Immutable row-level validation error returned by the household bulk import backend.
 * UI displays these values verbatim without re-running backend validation rules.
 */
public record HouseholdImportRowError(
        int rowNumber,
        String column,
        String value,
        String errorMessage
) {
    public HouseholdImportRowError {
        column = column == null ? "" : column;
        value = value == null ? "" : value;
        errorMessage = errorMessage == null ? "" : errorMessage;
    }
}
