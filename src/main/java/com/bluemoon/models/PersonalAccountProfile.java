package com.bluemoon.models;

import java.util.Objects;

/** Safe own-account view; no credential or login counter. */
public record PersonalAccountProfile(Account account, String state, long version) {
    public PersonalAccountProfile { Objects.requireNonNull(account); Objects.requireNonNull(state); }
}
