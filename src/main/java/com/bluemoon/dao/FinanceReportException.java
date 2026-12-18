package com.bluemoon.dao;

import java.util.Objects;

/**
 * Typed read-only US-016 DAO failure reasons (WBS 2.4.2.2.1).
 * Carries only the fixed reason code — never raw SQL, PII, or secrets.
 */
public final class FinanceReportException extends Exception {
    public enum Reason { INVALID_PERIOD, NOT_FOUND, INCOMPLETE_DATA }

    private final Reason reason;

    public FinanceReportException(Reason reason) {
        super(Objects.requireNonNull(reason, "reason").name());
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
