package com.bluemoon.models;

/** Exact ordered PII allowlist. Never replace with Resident or US015 Row. */
public record AgencyReportRow(long residentCode, String fullName, String householdCode,
                              String apartmentCode, ResidenceStatus status) {
    public AgencyReportRow {
        if (residentCode <= 0 || fullName == null || fullName.isBlank()
                || !AgencyReportLimits.validCode(householdCode, 20)
                || !AgencyReportLimits.validCode(apartmentCode, 10) || status == null) {
            throw new IllegalArgumentException("INCOMPLETE_DATA");
        }
    }
    @Override public String toString() { return "AgencyReportRow[redacted]"; }
}
