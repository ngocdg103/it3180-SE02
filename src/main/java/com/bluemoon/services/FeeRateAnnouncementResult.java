package com.bluemoon.services;

import java.util.Objects;
import java.util.Optional;

/** Canonical immutable result wrapper for CR-024 / US-024 fee-rate announcement operations. */
public record FeeRateAnnouncementResult<T>(Status status, String message, Optional<T> data) {
    public enum Status {
        SUCCESS,
        NOT_FOUND,
        VALIDATION_ERROR,
        DENIED,
        BUSY,
        SYSTEM_ERROR
    }

    public FeeRateAnnouncementResult {
        Objects.requireNonNull(status, "status");
        message = message == null ? "" : message;
        data = data == null ? Optional.empty() : data;
    }

    public boolean isSuccess() {
        return status == Status.SUCCESS;
    }

    public static <T> FeeRateAnnouncementResult<T> success(T data) {
        return new FeeRateAnnouncementResult<>(Status.SUCCESS, "OK", Optional.ofNullable(data));
    }

    public static <T> FeeRateAnnouncementResult<T> success(String message, T data) {
        return new FeeRateAnnouncementResult<>(Status.SUCCESS, message, Optional.ofNullable(data));
    }

    public static <T> FeeRateAnnouncementResult<T> failure(Status status, String message) {
        if (status == Status.SUCCESS) {
            throw new IllegalArgumentException("Failure status cannot be SUCCESS");
        }
        return new FeeRateAnnouncementResult<>(status, message, Optional.empty());
    }
}
