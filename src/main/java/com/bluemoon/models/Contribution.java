package com.bluemoon.models;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.UUID;

/** Preserve requestId across retries. Actor comes from the Service session, never this DTO. */
public record Contribution(UUID requestId, String campaignCode, String householdCode, BigDecimal amount,
                           LocalDate paidOn, String payer, String note) {
    public Contribution {
        if (requestId == null || campaignCode == null || !campaignCode.matches("[A-Za-z0-9_-]{1,20}")
                || householdCode == null || householdCode.isBlank() || householdCode.length() > 20 || paidOn == null)
            throw new IllegalArgumentException("INVALID_REFERENCE");
        if (amount == null || amount.signum() <= 0) throw new IllegalArgumentException("INVALID_AMOUNT");
        try { amount = amount.setScale(0, RoundingMode.UNNECESSARY); }
        catch (ArithmeticException e) { throw new IllegalArgumentException("INVALID_AMOUNT"); }
        // DECIMAL(19,0) capacity, not a PO business maximum.
        if (amount.precision() > 19) throw new IllegalArgumentException("AMOUNT_OVERFLOW");
        if (payer == null || payer.isBlank() || payer.codePointCount(0, payer.length()) > 100) throw new IllegalArgumentException("INVALID_PAYER");
        if (note != null && note.codePointCount(0, note.length()) > 255) throw new IllegalArgumentException("INVALID_NOTE");
    }
}
