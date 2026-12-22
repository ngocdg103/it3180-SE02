package com.bluemoon.models;

import java.util.Objects;
import java.util.UUID;

/** US-023 full receipt confirmation request (full obligation amount only; no partial payment). */
public record UtilityConfirmFullRequest(
        UUID requestId,
        long obligationId,
        long expectedVersion) {
    public UtilityConfirmFullRequest {
        Objects.requireNonNull(requestId, "requestId");
        if (obligationId <= 0 || expectedVersion < 0) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
    }
}
