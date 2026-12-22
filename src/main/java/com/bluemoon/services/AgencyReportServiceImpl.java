package com.bluemoon.services;

import com.bluemoon.dao.*;
import com.bluemoon.models.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import static com.bluemoon.services.AgencyReportResult.Status.*;
import static com.bluemoon.services.AgencyReportResult.Field.*;

/** Unwired Dev-1 foundation; real integration requires Dev-2 ACK and bounded source/audit adapters. */
public final class AgencyReportServiceImpl implements AgencyReportService {
    private static final Semaphore PROCESS_SLOT = new Semaphore(1);
    // Admission is zero-backlog: one permit covers running + handoff. The single handoff slot
    // avoids SynchronousQueue's false BUSY race while a completed worker returns to its loop.
    private static final ThreadPoolExecutor WORKER = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(1), task -> { var thread = new Thread(task, "us017-report"); thread.setDaemon(true); return thread; },
            new ThreadPoolExecutor.AbortPolicy());
    // Metadata only, per current process login; no rows/scope/token/fingerprint or report cache.
    private static final Map<UUID, AgencyReportResult.Status> REQUESTS = new HashMap<>();
    private static long ledgerSession = -1;
    private final AgencyReportRepository repository;
    private final AgencyReportSessionGuard guard;
    private final AgencyReportAudit audit;
    private final AgencyReportSessionGuard.Lease lease;
    private final AutoCloseable subscription;
    private final AgencyReportHtmlRenderer renderer = new AgencyReportHtmlRenderer();
    private final AtomicLong generation = new AtomicLong();
    private final Object stateLock = new Object();
    private volatile boolean closed;
    private volatile AgencyReportWork active;
    private volatile Thread activeThread;
    private boolean callerWaiting;
    private boolean workerRunning;
    private AgencyReportScope scope;
    private AgencyReportSourceSnapshot snapshot;
    private AgencyReportPreview preview;
    private AgencyReportHtmlRenderer.StagedDocument document;
    private boolean consumed;

    public AgencyReportServiceImpl(AgencyReportRepository repository, AgencyReportSessionGuard guard, AgencyReportAudit audit) {
        this.repository = Objects.requireNonNull(repository);
        this.guard = Objects.requireNonNull(guard);
        this.audit = Objects.requireNonNull(audit);
        lease = guard.capture();
        subscription = guard.onInvalidation(lease, this::revoke);
    }

    @Override public AgencyReportResult<AgencyReportPreview> preview(AgencyReportScope requestedScope) {
        guard.requireLive(lease);
        return run(() -> {
            long version = generation.incrementAndGet();
            clearContent();
            if (requestedScope == null) { return AgencyReportResult.failure(VALIDATION_ERROR, SCOPE); }
            var read = read(requestedScope, version);
            if (read.status() != SUCCESS) { return failure(read); }
            var source = read.payload();
            var result = new AgencyReportPreview(source.rows(), source.count(), source.asOf(), UUID.randomUUID());
            synchronized (stateLock) {
                check(version);
                scope = requestedScope; snapshot = source; preview = result; consumed = false;
            }
            return AgencyReportResult.success(result);
        });
    }

    @Override public AgencyReportResult<AgencyReportDocument> exportResidentsWithScope(AgencyReportRequest request) {
        guard.requireLive(lease);
        return run(() -> confirm(request));
    }

    private AgencyReportResult<AgencyReportDocument> confirm(AgencyReportRequest request) {
        long version = generation.get();
        AgencyReportScope selectedScope;
        AgencyReportSourceSnapshot original;
        AgencyReportPreview originalPreview;
        synchronized (stateLock) {
            if (request == null) { return AgencyReportResult.failure(VALIDATION_ERROR, SELECTION); }
            if (preview == null || !preview.previewToken().equals(request.previewToken())) {
                return AgencyReportResult.failure(STALE_PREVIEW, PREVIEW_TOKEN);
            }
            if (consumed) { return AgencyReportResult.failure(BUSY, REQUEST_ID); }
            selectedScope = scope; original = snapshot; originalPreview = preview;
        }
        var selected = new HashSet<>(request.selectedResidentCodes());
        var selectedRows = originalPreview.rows().stream().filter(row -> selected.contains(row.residentCode())).toList();
        if (selectedRows.size() != selected.size()) { return AgencyReportResult.failure(VALIDATION_ERROR, SELECTION); }
        var current = read(selectedScope, version);
        if (current.status() != SUCCESS) { return failure(current); }
        if (!same(original, current.payload())) { return AgencyReportResult.failure(STALE_PREVIEW, SOURCE); }
        check(version);
        var prior = audit.prior(lease, request.requestId(), active);
        if (prior.status() != SUCCESS) { return failure(prior); }
        if (prior.payload() != AgencyReportAudit.RequestState.ABSENT) {
            var status = prior.payload() == AgencyReportAudit.RequestState.STARTED || prior.payload() == AgencyReportAudit.RequestState.UNKNOWN ? UNKNOWN : BUSY;
            return AgencyReportResult.failure(status, REQUEST_ID);
        }
        synchronized (REQUESTS) {
            if (ledgerSession != lease.generation()) { REQUESTS.clear(); ledgerSession = lease.generation(); }
            if (REQUESTS.containsKey(request.requestId()) || REQUESTS.size() >= AgencyReportLimits.MAX_REQUEST_IDS) {
                return AgencyReportResult.failure(BUSY, REQUEST_ID);
            }
            REQUESTS.put(request.requestId(), UNKNOWN);
        }
        synchronized (stateLock) { check(version); consumed = true; }
        boolean started = false;
        boolean terminalCommitted = false;
        AgencyReportHtmlRenderer.StagedDocument staged = null;
        AgencyReportResult<AgencyReportDocument> result = AgencyReportResult.failure(SYSTEM_ERROR, DOCUMENT);
        try {
            var intent = audit.append(lease, request.requestId(), AuditOutcome.STARTED, selectedRows.size(), null, active);
            if (intent.status() != SUCCESS) { result = failure(intent); return result; }
            started = true;
            check(version);
            var rendered = renderer.stage(selectedRows, original.asOf(), active, () -> checkPublication(version));
            if (rendered.status() != SUCCESS) { result = failure(rendered); return result; }
            staged = rendered.payload();
            var fresh = read(selectedScope, version);
            if (fresh.status() != SUCCESS) { result = failure(fresh); return result; }
            if (!same(original, fresh.payload())) { result = AgencyReportResult.failure(STALE_PREVIEW, SOURCE); return result; }
            check(version);
            var terminal = audit.append(lease, request.requestId(), AuditOutcome.SUCCESS, selectedRows.size(), null, active);
            if (terminal.status() != SUCCESS) { result = failure(terminal); return result; }
            terminalCommitted = true;
            check(version);
            synchronized (stateLock) {
                check(version);
                staged.publish(); document = staged;
                // Document retains encoded bytes only; no second resident preview/snapshot retained after confirmation.
                preview = null; snapshot = null; scope = null;
            }
            result = AgencyReportResult.success(staged);
            return result;
        } finally {
            synchronized (REQUESTS) {
                if (ledgerSession == lease.generation()) { REQUESTS.put(request.requestId(), terminalCommitted ? SUCCESS : result.status()); }
            }
            if (result.status() != SUCCESS) {
                if (staged != null) { staged.close(); }
                // UNKNOWN may have committed SUCCESS; never append a conflicting terminal result.
                if (started && !terminalCommitted && result.status() != UNKNOWN && guard.isLive(lease) && active != null && !active.expired()) {
                    try { audit.append(lease, request.requestId(), AuditOutcome.FAILED, selectedRows.size(), result.status(), active); }
                    catch (RuntimeException ignored) { /* Best effort, original refusal wins; no raw logging. */ }
                }
            }
        }
    }

    private AgencyReportResult<AgencyReportSourceSnapshot> read(AgencyReportScope requestedScope, long version) {
        check(version);
        var read = repository.snapshot(requestedScope, active);
        check(version);
        if (read == null) { return AgencyReportResult.failure(SYSTEM_ERROR, SOURCE); }
        if (read.status() != SUCCESS) { return read; }
        for (var row : read.payload().rows()) {
            if (!requestedScope.householdCodes().contains(row.householdCode()) || !requestedScope.statuses().contains(row.status())) {
                return AgencyReportResult.failure(INCOMPLETE_DATA, SOURCE);
            }
        }
        return read;
    }

    private static boolean same(AgencyReportSourceSnapshot a, AgencyReportSourceSnapshot b) {
        return a.fingerprint().equals(b.fingerprint()) && a.rows().equals(b.rows());
    }
    private void checkPublication(long version) {
        guard.requireLive(lease);
        if (closed || generation.get() != version) { throw new AccessDeniedException("AGENCY_REPORT_VIEW_CLOSED"); }
    }
    private void check(long version) {
        checkPublication(version);
        if (active == null || active.expired()) { throw new Expired(); }
    }
    private static final class Expired extends RuntimeException {
        Expired() { super("TIMEOUT", null, false, false); }
    }
    private <T> AgencyReportResult<T> run(Supplier<AgencyReportResult<T>> operation) {
        if (closed) { return AgencyReportResult.failure(STALE_PREVIEW, SESSION); }
        var work = new AgencyReportWork();
        synchronized (stateLock) {
            if (active != null) { return AgencyReportResult.failure(BUSY, NONE); }
            if (!PROCESS_SLOT.tryAcquire()) { return AgencyReportResult.failure(BUSY, NONE); }
            active = work;
            callerWaiting = true; workerRunning = true;
        }
        Future<AgencyReportResult<T>> future;
        try {
            future = WORKER.submit(() -> {
                activeThread = Thread.currentThread();
                try { return operation.get(); }
                finally {
                    activeThread = null;
                    synchronized (stateLock) { workerRunning = false; if (!callerWaiting) { active = null; } }
                    PROCESS_SLOT.release();
                }
            });
        } catch (RejectedExecutionException busy) {
            synchronized (stateLock) { active = null; callerWaiting = false; workerRunning = false; }
            PROCESS_SLOT.release();
            return AgencyReportResult.failure(BUSY, NONE);
        }
        AgencyReportResult<T> result;
        try {
            try {
                result = future.get(work.remainingNanos(), TimeUnit.NANOSECONDS);
            } catch (TimeoutException | InterruptedException timeout) {
                work.cancel(); generation.incrementAndGet();
                var thread = activeThread; if (thread != null) { thread.interrupt(); }
                // Keep the admitted callable alive until it releases resources; cancelling a queued
                // FutureTask could skip its finally and leak the process permit. Late results are fenced.
                clearContent();
                if (timeout instanceof InterruptedException) { Thread.currentThread().interrupt(); }
                return AgencyReportResult.failure(TIMEOUT, NONE);
            } catch (ExecutionException failed) {
                clearContent();
                if (failed.getCause() instanceof AccessDeniedException denied) { throw denied; }
                if (failed.getCause() instanceof Expired) { return AgencyReportResult.failure(TIMEOUT, NONE); }
                return AgencyReportResult.failure(SYSTEM_ERROR, NONE);
            }
            if (result.status() != SUCCESS) { clearContent(); }
            return result;
        } finally {
            synchronized (stateLock) { callerWaiting = false; if (!workerRunning) { active = null; } }
        }
    }
    private static <T> AgencyReportResult<T> failure(AgencyReportResult<?> other) {
        return AgencyReportResult.failure(other.status(), other.field());
    }
    private void clearContent() {
        AgencyReportHtmlRenderer.StagedDocument old;
        synchronized (stateLock) {
            old = document; document = null; preview = null; snapshot = null; scope = null;
        }
        // Do not hold stateLock while waiting for a viewer present callback.
        if (old != null) { old.close(); }
    }
    private void revoke() {
        closed = true; generation.incrementAndGet();
        var work = active; if (work != null) { work.cancel(); }
        clearContent();
    }
    @Override public AgencyReportResult<Boolean> close() {
        revoke();
        try { subscription.close(); return AgencyReportResult.success(true); }
        catch (Exception cleanup) { return AgencyReportResult.failure(CLEANUP_ERROR, DOCUMENT); }
    }
}
