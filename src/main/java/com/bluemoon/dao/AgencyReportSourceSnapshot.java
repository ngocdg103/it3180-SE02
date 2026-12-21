package com.bluemoon.dao;

import com.bluemoon.models.AgencyReportPreview;
import com.bluemoon.models.AgencyReportRow;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Internal immutable DAO result; never send fingerprint to UI/audit/errors. Dev-2 owns implementation. */
public record AgencyReportSourceSnapshot(List<AgencyReportRow> rows, Instant asOf, String fingerprint) {
    public AgencyReportSourceSnapshot {
        if (fingerprint == null || fingerprint.isBlank()) { throw new IllegalArgumentException("INCOMPLETE_DATA"); }
        rows = new AgencyReportPreview(rows, rows == null ? -1 : rows.size(), asOf, new UUID(0, 0)).rows();
    }
    public int count() { return rows.size(); }
    @Override public String toString() { return "AgencyReportSourceSnapshot[redacted]"; }
}
