package com.bluemoon.models;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/** US-023 immutable obligation view projection with entry-time apartment snapshot. */
public record UtilityObligationView(
        long obligationId,
        UtilityProvider provider,
        String externalInvoiceNumber,
        String maHo,
        String entryApartmentCode,
        String period,
        BigDecimal amount,
        UtilityStatus status,
        long version,
        long createdBy,
        Instant createdAt,
        Optional<UtilityFullConfirmation> fullConfirmation) {
    public UtilityObligationView {
        if (obligationId <= 0 || version < 0 || createdBy <= 0) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
        Objects.requireNonNull(provider, "provider");
        externalInvoiceNumber = UtilityRecordRequest.normalizeInvoiceKey(externalInvoiceNumber);
        if (maHo == null || maHo.isBlank() || maHo.length() > 20
                || entryApartmentCode == null || entryApartmentCode.isBlank() || entryApartmentCode.length() > 10
                || period == null || !period.matches("^[0-9]{4}-(0[1-9]|1[0-2])$")) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
        amount = BillingMoney.requireWholeVnd(amount, "amount");
        if (amount.signum() <= 0) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(fullConfirmation, "fullConfirmation");
        if (status == UtilityStatus.PAID && fullConfirmation.isEmpty()) {
            throw new IllegalArgumentException("INCOMPLETE_DATA");
        }
        if (status == UtilityStatus.UNPAID && fullConfirmation.isPresent()) {
            throw new IllegalArgumentException("INCOMPLETE_DATA");
        }
    }
}
