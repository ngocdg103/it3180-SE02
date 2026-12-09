package com.bluemoon.services;

import com.bluemoon.config.DatabaseConfig;
import com.bluemoon.config.DatabaseConnection;

/**
 * US-019-S2-AC11 helper, run by hand (not a test): prints the per-table lines of a dataset CANDIDATE for a database
 * built by database/test-env/build_sample_candidate.sh, using exactly the checksum BackupRestoreService records.
 * Output is a candidate for PO/Lead review, never an approved entry: confirmed_by/approval_ref are not printed.
 * Connection from BLUEMOON_DB_URL/USERNAME/PASSWORD; *_test databases only. Arg: manifest id.
 */
final class DatasetCandidateTool {
    private DatasetCandidateTool() { }

    public static void main(String[] args) throws Exception {
        String id = args[0];
        try (var c = new DatabaseConnection(DatabaseConfig.load()).getConnection()) {
            if (!c.getCatalog().endsWith("_test")) { throw new IllegalStateException("*_test databases only"); }
            for (var table : BackupRestoreService.DATASET_TABLES) {
                long rows;
                try (var s = c.createStatement(); var r = s.executeQuery("SELECT COUNT(*) FROM `" + table + "`")) {
                    r.next();
                    rows = r.getLong(1);
                }
                System.out.println("# " + table + " rows=" + rows
                        + " columns=" + BackupRestoreService.columns(c, table).size());
                System.out.println(id + "." + table + ".sha256=" + BackupRestoreService.checksum(c, table));
            }
        }
    }
}
