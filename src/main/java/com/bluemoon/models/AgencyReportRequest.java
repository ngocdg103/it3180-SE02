package com.bluemoon.models;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

/** No actor/role, receiver, purpose, path or free-text request metadata is caller supplied. */
public record AgencyReportRequest(UUID previewToken, List<Long> selectedResidentCodes, UUID requestId) {
    public AgencyReportRequest {
        if (previewToken == null || requestId == null || selectedResidentCodes == null || selectedResidentCodes.isEmpty()) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
        var copy = new ArrayList<Long>();
        var seen = new HashSet<Long>();
        for (Long code : selectedResidentCodes) {
            if (code == null || code <= 0 || !seen.add(code)) { throw new IllegalArgumentException("VALIDATION_ERROR"); }
            if (copy.size() == AgencyReportLimits.MAX_ROWS) { throw new IllegalArgumentException("RESOURCE_LIMIT"); }
            copy.add(code);
        }
        selectedResidentCodes = List.copyOf(copy);
    }
    @Override public String toString() { return "AgencyReportRequest[redacted]"; }
}
