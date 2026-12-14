package com.bluemoon.models;

/** UUID request key is retained on retry; a changed payload requires a new key. */
public record ResidenceNewResidentForm(String requestId, ResidentForm resident, ResidenceEventType eventType,
    String effectiveDate, String reason) { }
