package com.bluemoon.services;

import java.util.Map;
import java.util.Objects;

/**
 * US-010 Service result. SUCCESS carries committed data only. definitiveNoWrite is true only when the Service
 * proves nothing was committed (refused before commit, or rolled back); false when a commit outcome is unknown,
 * so the UI must keep the same request UUID/payload and retry or reconcile.
 */
public record ContributionResult<T>(Status status, T data, boolean definitiveNoWrite, Map<String, String> fieldErrors) {
    public enum Status { SUCCESS, VALIDATION_ERROR, DUPLICATE, NOT_FOUND, REQUEST_CONFLICT, DENIED, SYSTEM_ERROR }

    public ContributionResult {
        Objects.requireNonNull(status);
        fieldErrors = Map.copyOf(fieldErrors);
        if ((status == Status.SUCCESS) != (data != null)) throw new IllegalArgumentException("Only success carries data");
        if (status == Status.SUCCESS && definitiveNoWrite) throw new IllegalArgumentException("Success is not a no-write");
    }
    public static <T> ContributionResult<T> success(T data) { return new ContributionResult<>(Status.SUCCESS, data, false, Map.of()); }
    /** Nothing was committed. */
    static <T> ContributionResult<T> refused(Status status, Map<String, String> fieldErrors) { return new ContributionResult<>(status, null, true, fieldErrors); }
    static <T> ContributionResult<T> refused(Status status) { return refused(status, Map.of()); }
    /** Commit outcome unknown: keep the request UUID and payload. */
    static <T> ContributionResult<T> uncertain() { return new ContributionResult<>(Status.SYSTEM_ERROR, null, false, Map.of()); }
    public boolean isSuccess() { return status == Status.SUCCESS; }
}
