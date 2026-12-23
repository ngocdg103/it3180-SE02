package com.bluemoon.models;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** US-022 end vehicle membership request. */
public record VehicleEndRequest(
        UUID requestId,
        long vehicleId,
        long expectedVersion,
        long expectedIdentityRevisionId,
        long expectedMembershipRevisionId,
        Instant endAt) {
    public VehicleEndRequest {
        Objects.requireNonNull(requestId, "requestId");
        if (vehicleId <= 0 || expectedVersion < 0 || expectedIdentityRevisionId <= 0 || expectedMembershipRevisionId <= 0) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
        Objects.requireNonNull(endAt, "endAt");
    }
}
