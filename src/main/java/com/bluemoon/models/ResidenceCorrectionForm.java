package com.bluemoon.models;

/** S2-004-01 allowlist only. Identity, original actor/time and personal fields cannot be supplied. */
public record ResidenceCorrectionForm(long correctsEventId, ResidenceEventType correctedEventType,
    String effectiveDate, String sourceHousehold, String targetHousehold, String reason, Long replacementHead) { }
