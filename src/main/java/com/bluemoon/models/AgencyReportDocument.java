package com.bluemoon.models;

import java.time.Instant;
import java.util.function.Consumer;

/** Revocable memory-only handle. Immutable DTOs stop at this explicitly closeable resource. */
public interface AgencyReportDocument extends AutoCloseable {
    int count();
    Instant asOf();
    int utf8Bytes();
    boolean isClosed();
    /**
     * Synchronous internal viewer handoff after live session/view check. Consumer must not retain,
     * save, log, transmit or launch the HTML. UI must serialize publication and clearing on FX,
     * disable JS/popups and reject navigation before fetch. No file/URL retrieval API.
     */
    void present(Consumer<String> internalViewer);
    /** Idempotently revoke content; UI also clears/disposes its own viewer and listeners. */
    @Override void close();
}
