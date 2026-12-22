package com.bluemoon.dao;

/**
 * US-022 QA-SEAM-01: Deterministic test seams for Service/Billing/DAO concurrency verification.
 * Production uses {@link #NOOP}; never introduces production sleeps or holds session/auth locks across JDBC I/O.
 */
public interface VehicleTxHooks {
    VehicleTxHooks NOOP = new VehicleTxHooks() { };

    default void afterFence() { }
    default void afterPendingClaim() { }
    default void beforeAdmitCommit() { }
    default void afterAdmitCommitBeforeCommit() { }
}
