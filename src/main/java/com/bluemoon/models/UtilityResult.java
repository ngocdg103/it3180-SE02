package com.bluemoon.models;

import java.util.Objects;

/** US-023 typed service result with fixed safe status, conflict subreason and field key (U-Q3). */
public record UtilityResult<T>(
        Status status,
        T payload,
        ConflictReason conflictReason,
        UtilityField field) {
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
        PAYLOAD_MISMATCH,
        ALREADY_CONFIRMED,
        STALE_VERSION,
        IDEMPOTENCY_PAYLOAD_MISMATCH
    }

    public UtilityResult {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(conflictReason, "conflictReason");
        Objects.requireNonNull(field, "field");
        if (status == Status.SUCCESS) {
            if (payload == null || conflictReason != ConflictReason.NONE || field != UtilityField.NONE) {
                throw new IllegalArgumentException("VALIDATION_ERROR");
            }
        } else if (payload != null) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
    }

    public static <T> UtilityResult<T> success(T payload) {
        return new UtilityResult<>(Status.SUCCESS, payload, ConflictReason.NONE, UtilityField.NONE);
    }

    public static <T> UtilityResult<T> failure(Status status, UtilityField field) {
        return new UtilityResult<>(status, null, ConflictReason.NONE, field);
    }

    public static <T> UtilityResult<T> conflict(ConflictReason reason, UtilityField field) {
        return new UtilityResult<>(Status.CONFLICT, null, reason, field);
    }
}
