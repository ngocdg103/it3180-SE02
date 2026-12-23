package com.bluemoon.models;

import java.time.Instant;
import java.util.Objects;

/** US-022 immutable vehicle identity revision (F1/F4). */
public record VehicleIdentityRevision(
        long identityRevisionId,
        long vehicleId,
        String canonicalPlate,
        String rawPlate,
        long vehicleVersion,
        Long supersedesRevisionId,
        VehicleCorrectionReason reason,
        Instant createdAt) {
    public VehicleIdentityRevision {
        if (identityRevisionId < 0 || vehicleId < 0 || vehicleVersion < 0) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
        VehiclePlate.of(rawPlate);
        if (!VehiclePlate.canonicalize(rawPlate).equals(canonicalPlate)) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
        Objects.requireNonNull(createdAt, "createdAt");
    }
}
