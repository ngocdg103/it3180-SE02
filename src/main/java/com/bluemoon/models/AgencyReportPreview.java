package com.bluemoon.models;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

/** Immutable public preview; fingerprint and session authority are never UI fields. */
public record AgencyReportPreview(List<AgencyReportRow> rows, int count, Instant asOf, UUID previewToken) {
    public AgencyReportPreview {
        if (rows == null || asOf == null || previewToken == null) { throw new IllegalArgumentException("INCOMPLETE_DATA"); }
        var copy = new ArrayList<AgencyReportRow>();
        var seen = new HashSet<Long>();
        AgencyReportRow previous = null;
        for (AgencyReportRow row : rows) {
            if (row == null || !seen.add(row.residentCode())) { throw new IllegalArgumentException("INCOMPLETE_DATA"); }
            if (copy.size() == AgencyReportLimits.MAX_ROWS) { throw new IllegalArgumentException("RESOURCE_LIMIT"); }
            if (previous != null) {
                int order = previous.apartmentCode().compareTo(row.apartmentCode());
                if (order > 0 || (order == 0 && previous.residentCode() >= row.residentCode())) {
                    throw new IllegalArgumentException("INCOMPLETE_DATA");
                }
            }
            copy.add(row);
            previous = row;
        }
        if (count != copy.size()) { throw new IllegalArgumentException("INCOMPLETE_DATA"); }
        rows = List.copyOf(copy);
    }
    public boolean canConfirm() { return count > 0; }
    @Override public String toString() { return "AgencyReportPreview[redacted]"; }
}
