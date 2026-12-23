package com.bluemoon.models;

import java.time.Instant;
import java.util.Objects;

/** US-022 immutable household membership revision with half-open [validFrom, validTo). */
public record VehicleMembershipRevision(
        long membershipRevisionId,
        long vehicleId,
        String maHo,
        Instant validFrom,
        Instant validTo,
        Long supersedesRevisionId,
        VehicleCorrectionReason reason,
        Instant createdAt) {
    public VehicleMembershipRevision {
        if (membershipRevisionId < 0 || vehicleId < 0 || maHo == null || maHo.isBlank() || maHo.length() > 20) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
        Objects.requireNonNull(validFrom, "validFrom");
        if (validTo != null && !validFrom.isBefore(validTo)) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
        Objects.requireNonNull(createdAt, "createdAt");
    }
}
