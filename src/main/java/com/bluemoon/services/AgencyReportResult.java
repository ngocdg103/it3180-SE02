package com.bluemoon.services;

import java.util.Objects;

/** Safe closed error vocabulary; no arbitrary messages, fields, causes or resident payload on failure. */
public record AgencyReportResult<T>(Status status, T payload, Field field) {
    public enum Status {
        SUCCESS, VALIDATION_ERROR, NOT_FOUND, INCOMPLETE_DATA, STALE_PREVIEW, RESOURCE_LIMIT,
        TIMEOUT, BUSY, AUDIT_ERROR, IO_ERROR, CLEANUP_ERROR, UNKNOWN, SYSTEM_ERROR
    }
    public enum Field { NONE, SCOPE, PREVIEW_TOKEN, SELECTION, REQUEST_ID, SOURCE, DOCUMENT, AUDIT, SESSION }
    public AgencyReportResult {
        Objects.requireNonNull(status);
        Objects.requireNonNull(field);
        if ((status == Status.SUCCESS) != (payload != null) || (status == Status.SUCCESS && field != Field.NONE)) {
            throw new IllegalArgumentException("INVALID_RESULT");
        }
    }
    public static <T> AgencyReportResult<T> success(T value) {
        return new AgencyReportResult<>(Status.SUCCESS, Objects.requireNonNull(value), Field.NONE);
    }
    public static <T> AgencyReportResult<T> failure(Status status, Field field) {
        if (status == Status.SUCCESS) { throw new IllegalArgumentException("INVALID_RESULT"); }
        return new AgencyReportResult<>(status, null, field);
    }
    public String messageKey() { return "agencyReport." + status.name(); }
    @Override public String toString() { return "AgencyReportResult[" + status + "," + field + "]"; }
}
