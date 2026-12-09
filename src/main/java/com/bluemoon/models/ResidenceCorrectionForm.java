package com.bluemoon.models;

import java.util.Map;

/** Correction identity/actor remain server-owned. Legacy single-head input fails closed. */
public record ResidenceCorrectionForm(long correctsEventId, ResidenceEventType correctedEventType,
    String effectiveDate, String sourceHousehold, String targetHousehold, String reason, Long replacementHead,
    Map<String, ResidenceHeadConfirmation> householdConfirmations) {
    public ResidenceCorrectionForm {
        householdConfirmations = householdConfirmations == null ? Map.of() : Map.copyOf(householdConfirmations);
    }
    public ResidenceCorrectionForm(long id, ResidenceEventType type, String day, String source, String target,
            String reason, Long replacementHead) {
        this(id,type,day,source,target,reason,replacementHead,Map.of());
    }
}
