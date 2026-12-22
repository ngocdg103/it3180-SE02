package com.bluemoon.models;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** US-022 transfer vehicle membership request. */
public record VehicleTransferRequest(
        UUID requestId,
        long vehicleId,
        long expectedVersion,
        long expectedIdentityRevisionId,
        long expectedMembershipRevisionId,
        String targetMaHo,
        Instant effectiveAt) {
    public VehicleTransferRequest {
        Objects.requireNonNull(requestId, "requestId");
        if (vehicleId <= 0 || expectedVersion < 0 || expectedIdentityRevisionId <= 0 || expectedMembershipRevisionId <= 0) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
        if (targetMaHo == null || targetMaHo.isBlank() || targetMaHo.length() > 20) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
        Objects.requireNonNull(effectiveAt, "effectiveAt");
    }
}
