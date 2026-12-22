package com.bluemoon.models;

import java.time.Instant;
import java.util.Objects;

/** US-022 immutable vehicle type revision with half-open [validFrom, validTo). */
public record VehicleTypeRevision(
        long typeRevisionId,
        long vehicleId,
        VehicleType type,
        Instant validFrom,
        Instant validTo,
        Long supersedesRevisionId,
        VehicleCorrectionReason reason,
        Instant createdAt) {
    public VehicleTypeRevision {
        if (typeRevisionId < 0 || vehicleId < 0) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(validFrom, "validFrom");
        if (validTo != null && !validFrom.isBefore(validTo)) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
        Objects.requireNonNull(createdAt, "createdAt");
    }
}
