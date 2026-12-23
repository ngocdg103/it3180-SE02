package com.bluemoon.models;

import java.util.Objects;

/** CR-024 / US-024 typed service result for building-wide fee rate announcements. */
public record FeeRateAnnouncementResult<T>(Status status, T payload) {
    public enum Status {
        SUCCESS,
        VALIDATION_ERROR,
        NOT_FOUND,
        INCOMPLETE_DATA,
        SYSTEM_ERROR
    }

    public FeeRateAnnouncementResult {
        Objects.requireNonNull(status, "status");
        if (status == Status.SUCCESS && payload == null) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
        if (status != Status.SUCCESS && payload != null) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
    }

    public static <T> FeeRateAnnouncementResult<T> success(T payload) {
        return new FeeRateAnnouncementResult<>(Status.SUCCESS, payload);
    }

    public static <T> FeeRateAnnouncementResult<T> failure(Status status) {
        return new FeeRateAnnouncementResult<>(status, null);
    }
}
