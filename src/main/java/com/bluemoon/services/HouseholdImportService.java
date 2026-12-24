package com.bluemoon.services;

import com.bluemoon.models.HouseholdImportResult;
import java.nio.file.Path;

/**
 * Bulk household import contract from Excel (.xlsx).
 * ADMIN only ({@link com.bluemoon.models.Permission#HOUSEHOLD_CREATE}); all-or-nothing transactional semantics.
 */
public interface HouseholdImportService {
    HouseholdImportResult importFromExcel(Path xlsxFile);
}
