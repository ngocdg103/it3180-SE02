package com.bluemoon.models;

/**
 * US-019 mandatory audit catalogue (SPRINT2_RequirementsBaseline, US-019 BR). Stored as text, so adding a
 * value needs no migration. RESIDENT_UPDATE / RESIDENCE_CHANGE are reserved for the US-003 / US-004 owners.
 */
public enum AuditAction {
    HOUSEHOLD_CREATE("HOUSEHOLD"), HOUSEHOLD_UPDATE("HOUSEHOLD"), HOUSEHOLD_HEAD_CHANGE("HOUSEHOLD"),
    RESIDENT_CREATE("RESIDENT"), RESIDENT_UPDATE("RESIDENT"), RESIDENCE_CHANGE("RESIDENT"),
    FEE_TYPE_CREATE("FEE_TYPE"), FEE_TYPE_UPDATE("FEE_TYPE"), FEE_TYPE_DEACTIVATE("FEE_TYPE"),
    FEE_RATE_CREATE("FEE_RATE"),
    BILLING_PERIOD_CREATE("BILLING_PERIOD"),
    PAYMENT_RECORD("RECEIPT"),
    CONTRIBUTION_CAMPAIGN_CREATE("CONTRIBUTION_CAMPAIGN"), CONTRIBUTION_RECORD("CONTRIBUTION"),
    DATA_BACKUP("BACKUP"), DATA_RESTORE("BACKUP"),
    /** US-011 HTML notice export (AC09): STARTED before the file, SUCCESS/FAILED after. */
    NOTICE_EXPORT("NOTICE"),
    /** US-017 metadata only; STARTED then terminal audit before internal visibility. */
    AGENCY_REPORT_GENERATE("AGENCY_REPORT"),
    ACCOUNT_PROFILE_UPDATE("ACCOUNT"), ACCOUNT_PASSWORD_CHANGE("ACCOUNT"),
    /** US-023 synthetic utility obligation & full receipt confirmation (C07 allowlist preserved). */
    UTILITY_OBLIGATION_CREATE("UTILITY_OBLIGATION"), UTILITY_FULL_CONFIRM("UTILITY_OBLIGATION"),
    /** US-022 vehicle registry mutations (QA-AUD-01: 7 fixed safe metadata keys only). */
    VEHICLE_REGISTER("VEHICLE"), VEHICLE_END("VEHICLE"), VEHICLE_TRANSFER("VEHICLE"), VEHICLE_CORRECT("VEHICLE");

    private final String objectType;

    AuditAction(String objectType) { this.objectType = objectType; }

    public String objectType() { return objectType; }
}
