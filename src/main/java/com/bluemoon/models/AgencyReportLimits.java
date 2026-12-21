package com.bluemoon.models;

/** Lead ACK PR106: shared limits, not configurable business defaults. */
public final class AgencyReportLimits {
    private AgencyReportLimits() { }
    public static final int MAX_ROWS = 1000;
    public static final int MAX_DOCUMENT_BYTES = 4_194_304;
    public static final int MAX_SOURCE_SCRATCH_BYTES = 16_777_216;
    public static final int MAX_SQL_BINDS = 1000;
    public static final int MAX_FETCH_ROWS = 256;
    public static final int MAX_REQUEST_IDS = 1000;
    public static final int DEADLINE_SECONDS = 30;
    public static final int MAX_STATEMENT_SECONDS = 5;
    public static final String REFERENCE = "BM-US017-DEMO-001";
    public static final String RECEIVER = "Simulated local ward police authority";
    public static final String UNIT = "Simulated residence management department";
    public static final String PURPOSE = "Residence information verification and reporting";
    public static final String AUDIT_SCOPE = "SYNTHETIC_EXPLICIT_SELECTION";

    public static boolean validCode(String value, int length) {
        return value != null && !value.isBlank() && value.length() <= length
                && value.equals(value.strip()) && value.codePoints().noneMatch(Character::isISOControl);
    }
}
