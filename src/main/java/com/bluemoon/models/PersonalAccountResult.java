package com.bluemoon.models;

import java.util.Map;
import java.util.Objects;

/** Fixed statuses keep UI error text safe even if a backend exception has sensitive details. */
public record PersonalAccountResult(Status status, PersonalAccountProfile profile, Map<String,String> fieldErrors) {
    public enum Status { SUCCESS, SIGNED_OUT, VALIDATION_ERROR, DENIED, CONFLICT, NOT_FOUND, SYSTEM_ERROR }
    public PersonalAccountResult {
        Objects.requireNonNull(status); fieldErrors=Map.copyOf(fieldErrors);
        if(status==Status.SUCCESS) Objects.requireNonNull(profile);
        else if(profile!=null) throw new IllegalArgumentException("Only success carries a profile");
    }
    public static PersonalAccountResult success(PersonalAccountProfile profile) { return new PersonalAccountResult(Status.SUCCESS,profile,Map.of()); }
    public static PersonalAccountResult failure(Status status) { return new PersonalAccountResult(status,null,Map.of()); }
}
