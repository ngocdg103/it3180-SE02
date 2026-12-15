package com.bluemoon.dao;

/** Distinct from an empty, verified population. Contains no resident PII. */
public final class IncompleteResidenceDataException extends Exception {
    public IncompleteResidenceDataException() {
        super("Verified current residence status and membership are unavailable");
    }
}
