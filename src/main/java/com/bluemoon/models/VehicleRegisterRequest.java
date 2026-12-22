package com.bluemoon.models;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** US-022 register vehicle request. */
public record VehicleRegisterRequest(
        UUID requestId,
        String rawPlate,
        VehicleType type,
        String maHo,
        Instant validFrom,
        Instant validTo) {
    public VehicleRegisterRequest {
        Objects.requireNonNull(requestId, "requestId");
        VehiclePlate.of(rawPlate);
        Objects.requireNonNull(type, "type");
        if (maHo == null || maHo.isBlank() || maHo.length() > 20) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
        Objects.requireNonNull(validFrom, "validFrom");
        if (validTo != null && !validFrom.isBefore(validTo)) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
    }
}
