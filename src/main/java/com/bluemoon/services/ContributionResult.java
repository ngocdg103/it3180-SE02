package com.bluemoon.services;

import java.util.Objects;

/** Proposed Service contract. No SQL/exception/PII error text crosses into UI. */
public record ContributionResult<T>(Status status,T data,boolean definitiveNoWrite) {
    public enum Status { SUCCESS, VALIDATION_ERROR, DUPLICATE, NOT_FOUND, REQUEST_CONFLICT, DENIED, SYSTEM_ERROR }
    public ContributionResult {
        Objects.requireNonNull(status);
        if(status==Status.SUCCESS){Objects.requireNonNull(data);if(definitiveNoWrite)throw new IllegalArgumentException("Success is committed");}
        else if(data!=null)throw new IllegalArgumentException("Failure cannot carry data");
    }
    public static <T> ContributionResult<T> success(T data){return new ContributionResult<>(Status.SUCCESS,data,false);}
    public static <T> ContributionResult<T> failure(Status status,boolean definitiveNoWrite){return new ContributionResult<>(status,null,definitiveNoWrite);}
}
