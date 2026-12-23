package com.bluemoon.models;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** US-022 versioned correction request (closed reason enum, no free text). */
public record VehicleCorrectRequest(
        UUID requestId,
        long vehicleId,
        long expectedVersion,
        long expectedIdentityRevisionId,
        long expectedTypeRevisionId,
        long expectedMembershipRevisionId,
        String rawPlate,
        VehicleType type,
        String maHo,
        Instant validFrom,
        Instant validTo,
        VehicleCorrectionReason reason) {
    public VehicleCorrectRequest {
        Objects.requireNonNull(requestId, "requestId");
        if (vehicleId <= 0 || expectedVersion < 0 || expectedIdentityRevisionId <= 0
                || expectedTypeRevisionId <= 0 || expectedMembershipRevisionId <= 0) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
        VehiclePlate.of(rawPlate);
        Objects.requireNonNull(type, "type");
        if (maHo == null || maHo.isBlank() || maHo.length() > 20) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
        Objects.requireNonNull(validFrom, "validFrom");
        if (validTo != null && !validFrom.isBefore(validTo)) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
        Objects.requireNonNull(reason, "reason");
    }
}
