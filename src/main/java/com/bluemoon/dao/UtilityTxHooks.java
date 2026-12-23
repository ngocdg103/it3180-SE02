package com.bluemoon.dao;

/** US-023 deterministic concurrency test seams (NOOP in production). */
public interface UtilityTxHooks {
    UtilityTxHooks NOOP = new UtilityTxHooks() { };
    default void afterPendingClaim() { }
    default void beforeAdmitCommit() { }
    default void afterAdmitCommitBeforeCommit() { }
}
