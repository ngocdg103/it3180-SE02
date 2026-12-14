package com.bluemoon.dao;

import java.sql.SQLException;

public final class ContributionRuleException extends SQLException {
    public enum Reason { DUPLICATE_CAMPAIGN, NOT_FOUND, INVALID_DATE, REQUEST_CONFLICT }
    private final Reason reason;
    public ContributionRuleException(Reason reason) { super(reason.name()); this.reason = reason; }
    public Reason reason() { return reason; }
}
