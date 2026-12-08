package com.bluemoon.services;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Same shape as DebtResult. Permission failures are AccessDeniedException, not a status. */
public final class AuditLogResult<T> {
    public enum Status { SUCCESS, VALIDATION_ERROR, SYSTEM_ERROR }
    private final Status status;
    private final String message;
    private final T data;
    private final Map<String, String> errors;

    private AuditLogResult(Status status, String message, T data, Map<String, String> errors) {
        this.status = Objects.requireNonNull(status);
        this.message = Objects.requireNonNull(message);
        this.data = data;
        this.errors = Map.copyOf(errors);
    }

    public static <T> AuditLogResult<T> success(T data, String message) {
        return new AuditLogResult<>(Status.SUCCESS, message, Objects.requireNonNull(data), Map.of());
    }

    public static <T> AuditLogResult<T> failure(Status status, String message, Map<String, String> errors) {
        if (status == Status.SUCCESS) { throw new IllegalArgumentException("failure needs a non-success status"); }
        return new AuditLogResult<>(status, message, null, errors);
    }

    public Status status() { return status; }
    public boolean isSuccess() { return status == Status.SUCCESS; }
    public String message() { return message; }
    public Optional<T> data() { return Optional.ofNullable(data); }
    public Map<String, String> fieldErrors() { return errors; }
}
