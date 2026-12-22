package com.bluemoon.models;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/** US-023 immutable full receipt confirmation record (exactly one per PAID obligation). */
public record UtilityFullConfirmation(
        long confirmationId,
        long obligationId,
        BigDecimal confirmedAmount,
        long confirmedBy,
        Instant confirmedAt) {
    public UtilityFullConfirmation {
        if (confirmationId <= 0 || obligationId <= 0 || confirmedBy <= 0) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
        confirmedAmount = BillingMoney.requireWholeVnd(confirmedAmount, "confirmedAmount");
        if (confirmedAmount.signum() <= 0) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
        Objects.requireNonNull(confirmedAt, "confirmedAt");
    }
}
