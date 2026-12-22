package com.bluemoon.models;

import java.util.Objects;

/** US-022 typed service result with fixed safe status, conflict subreason and field key. */
public record VehicleResult<T>(
        Status status,
        T payload,
        ConflictReason conflictReason,
        VehicleField field) {
    public enum Status {
        SUCCESS,
        VALIDATION_ERROR,
        NOT_FOUND,
        CONFLICT,
        INCOMPLETE_DATA,
        AUDIT_ERROR,
        UNKNOWN,
        SYSTEM_ERROR
    }

    public enum ConflictReason {
        NONE,
        DUPLICATE_PLATE_INTERVAL,
        OVERLAPPING_INTERVAL,
        STALE_VERSION,
        STALE_REVISION,
        FROZEN_ISSUED_CUTOFF,
        IDEMPOTENCY_PAYLOAD_MISMATCH,
        MUTATION_CAPABILITY_DISABLED
    }

    public VehicleResult {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(conflictReason, "conflictReason");
        Objects.requireNonNull(field, "field");
        if (status == Status.SUCCESS) {
            if (payload == null || conflictReason != ConflictReason.NONE || field != VehicleField.NONE) {
                throw new IllegalArgumentException("VALIDATION_ERROR");
            }
        } else if (payload != null) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
    }

    public static <T> VehicleResult<T> success(T payload) {
        return new VehicleResult<>(Status.SUCCESS, payload, ConflictReason.NONE, VehicleField.NONE);
    }

    public static <T> VehicleResult<T> failure(Status status, VehicleField field) {
        return new VehicleResult<>(status, null, ConflictReason.NONE, field);
    }

    public static <T> VehicleResult<T> conflict(ConflictReason reason, VehicleField field) {
        return new VehicleResult<>(Status.CONFLICT, null, reason, field);
    }
}
