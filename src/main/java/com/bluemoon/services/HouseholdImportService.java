package com.bluemoon.services;

import java.nio.file.Path;

/**
 * UI-facing contract for household Excel (.xlsx) bulk import (Task 22239).
 *
 * <p>Dev-1 owns Excel parsing, row/business validation, transaction boundaries, and DAO writes.
 * Implementations must enforce ADMIN-only authorization and may throw {@link AccessDeniedException}.
 * All methods may block on file/database I/O and MUST be called off the JavaFX application thread.
 */
public interface HouseholdImportService {
    /**
     * Imports households and apartments from the given {@code .xlsx} workbook.
     * Returns {@link HouseholdImportResult#validationError} for row-level failures and
     * {@link HouseholdImportResult#systemError} for non-validation failures.
     */
    HouseholdImportResult importHouseholds(Path xlsxFile);

    /**
     * Writes an official blank/example {@code .xlsx} import template to {@code destination}.
     */
    HouseholdImportResult writeTemplate(Path destination);
}
