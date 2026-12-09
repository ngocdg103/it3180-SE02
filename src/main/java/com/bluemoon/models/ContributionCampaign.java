package com.bluemoon.models;

import java.time.LocalDate;

/** Immutable US-010 campaign; no update/cancel contract. */
public record ContributionCampaign(String code, String name, LocalDate startsOn, LocalDate endsOn) {
    public ContributionCampaign {
        if (code == null || !code.matches("[A-Za-z0-9_-]{1,20}")) throw new IllegalArgumentException("INVALID_CODE");
        if (name == null || name.isBlank() || name.codePointCount(0, name.length()) > 100) throw new IllegalArgumentException("INVALID_NAME");
        if (startsOn == null || endsOn == null || startsOn.isAfter(endsOn)) throw new IllegalArgumentException("INVALID_DATES");
    }
}
