package com.bluemoon.dao;

import java.util.Objects;

/**
 * Typed read-only US-020 DAO failure reasons (WBS 2.4.4.2.1).
 * Carries only the fixed reason code — never raw SQL, PII, or secrets.
 */
public final class ContributionReportException extends Exception {
    public enum Reason { NOT_FOUND, INVALID_FILTER, INCOMPLETE_DATA }

    private final Reason reason;

    public ContributionReportException(Reason reason) {
        super(Objects.requireNonNull(reason, "reason").name());
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
