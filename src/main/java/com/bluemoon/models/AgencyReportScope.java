package com.bluemoon.models;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/** Lists preserve duplicate-input detection; no implicit all-building/default status. */
public record AgencyReportScope(List<String> householdCodes, List<ResidenceStatus> statuses) {
    public AgencyReportScope {
        if (householdCodes == null || householdCodes.isEmpty() || statuses == null || statuses.isEmpty()) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
        var codes = new ArrayList<String>();
        var seen = new HashSet<String>();
        // Stream input validation; household selections have no invented 1000-household cap.
        for (String code : householdCodes) {
            if (!AgencyReportLimits.validCode(code, 20) || !seen.add(code)) {
                throw new IllegalArgumentException("VALIDATION_ERROR");
            }
            codes.add(code);
        }
        var selected = new ArrayList<ResidenceStatus>();
        for (ResidenceStatus status : statuses) {
            if (status == null || selected.contains(status)) { throw new IllegalArgumentException("VALIDATION_ERROR"); }
            selected.add(status);
        }
        householdCodes = List.copyOf(codes);
        statuses = List.copyOf(selected);
    }
    @Override public String toString() { return "AgencyReportScope[redacted]"; }
}
