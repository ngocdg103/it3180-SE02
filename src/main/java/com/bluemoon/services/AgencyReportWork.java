package com.bluemoon.services;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;
import com.bluemoon.models.AgencyReportLimits;

/** Shared cancellation/deadline port; no JDBC, FX or session dependency. */
public final class AgencyReportWork {
    private final AtomicBoolean cancelled = new AtomicBoolean();
    private final LongSupplier nanoTime;
    private final long started;
    public AgencyReportWork() { this(System::nanoTime); }
    public AgencyReportWork(LongSupplier nanoTime) { this.nanoTime = java.util.Objects.requireNonNull(nanoTime); started = nanoTime.getAsLong(); }
    public void cancel() { cancelled.set(true); }
    public boolean cancelled() { return cancelled.get(); }
    public long remainingNanos() {
        return Math.max(0, TimeUnit.SECONDS.toNanos(AgencyReportLimits.DEADLINE_SECONDS) - (nanoTime.getAsLong() - started));
    }
    public boolean expired() { return cancelled() || remainingNanos() == 0 || Thread.currentThread().isInterrupted(); }
}
