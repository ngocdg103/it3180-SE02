package com.bluemoon.models;

/** Service input, never log or include in error messages. Passwords are deliberately not trimmed. */
public record PasswordChangeForm(long expectedVersion, String currentPassword, String newPassword, String confirmation) {
    @Override public String toString() { return "PasswordChangeForm[redacted]"; }
}
