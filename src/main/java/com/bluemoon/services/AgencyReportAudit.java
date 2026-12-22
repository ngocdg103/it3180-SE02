package com.bluemoon.services;

import com.bluemoon.models.*;
import java.sql.SQLException;
import java.time.Clock;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Session-bound, independently committed append adapter; has no resident/input/free-text map API. */
public final class AgencyReportAudit {
    @FunctionalInterface
    public interface Appender {
        /** Must durably append independently, honoring work deadline and cancelling/closing resources. */
        void append(AuditEntry entry, AgencyReportWork work) throws SQLException;
    }
    public enum RequestState { ABSENT, STARTED, SUCCESS, FAILED, UNKNOWN }
    @FunctionalInterface
    public interface Lookup {
        /** Read only durable audit correlation; never return resident content or regenerate. */
        RequestState find(UUID requestId, AgencyReportWork work) throws SQLException;
    }
    /** Adapter may use this ONLY when it can prove no write was attempted/committed. */
    public static final class NotWrittenException extends SQLException {
        public NotWrittenException() { super("AUDIT_NOT_WRITTEN"); }
    }
    private final Appender appender;
    private final Lookup lookup;
    private final AgencyReportSessionGuard guard;
    private final Clock clock;

    /**
     * Supply a deadline-aware append implementation. AuditLogDAO.append is the existing durable pattern,
     * but its unbounded connection/statement method is not a deadline-aware production adapter.
     */
    public AgencyReportAudit(Appender appender, Lookup lookup, AgencyReportSessionGuard guard, Clock clock) {
        this.appender = Objects.requireNonNull(appender);
        this.lookup = Objects.requireNonNull(lookup);
        this.guard = Objects.requireNonNull(guard);
        this.clock = Objects.requireNonNull(clock);
    }
    public AgencyReportResult<RequestState> prior(AgencyReportSessionGuard.Lease lease, UUID requestId, AgencyReportWork work) {
        guard.requireLive(lease);
        if (requestId == null || work == null) { return AgencyReportResult.failure(AgencyReportResult.Status.VALIDATION_ERROR, AgencyReportResult.Field.REQUEST_ID); }
        if (work.expired()) { return AgencyReportResult.failure(AgencyReportResult.Status.TIMEOUT, AgencyReportResult.Field.AUDIT); }
        try {
            RequestState state = lookup.find(requestId, work);
            guard.requireLive(lease);
            if (work.expired()) { return AgencyReportResult.failure(AgencyReportResult.Status.TIMEOUT, AgencyReportResult.Field.AUDIT); }
            if (state == null) { return AgencyReportResult.failure(AgencyReportResult.Status.UNKNOWN, AgencyReportResult.Field.AUDIT); }
            return AgencyReportResult.success(state);
        } catch (SQLException uncertain) {
            return AgencyReportResult.failure(AgencyReportResult.Status.UNKNOWN, AgencyReportResult.Field.AUDIT);
        }
    }
    public AgencyReportResult<Boolean> append(AgencyReportSessionGuard.Lease lease, UUID requestId,
                                             AuditOutcome outcome, int count,
                                             AgencyReportResult.Status error, AgencyReportWork work) {
        guard.requireLive(lease);
        if (requestId == null || outcome == null || work == null || count < 0 || count > AgencyReportLimits.MAX_ROWS
                || (outcome == AuditOutcome.FAILED) != (error != null)
                || error == AgencyReportResult.Status.SUCCESS) {
            return AgencyReportResult.failure(AgencyReportResult.Status.VALIDATION_ERROR, AgencyReportResult.Field.AUDIT);
        }
        if (work.expired()) { return AgencyReportResult.failure(AgencyReportResult.Status.TIMEOUT, AgencyReportResult.Field.AUDIT); }
        Map<String, Object> metadata = new HashMap<>();
        metadata.put("request_id", requestId.toString());
        metadata.put("pham_vi", AgencyReportLimits.AUDIT_SCOPE);
        metadata.put("so_dong", count);
        if (error != null) { metadata.put("loi", error.name()); }
        // The supplier rechecks the ORIGINAL login generation, rather than sampling a new session.
        var trail = new SessionAuditTrail(() -> {
            guard.requireLive(lease);
            return Optional.of(lease.actor());
        }, clock);
        try {
            AuditEntry entry = trail.entry(AuditAction.AGENCY_REPORT_GENERATE, AgencyReportLimits.REFERENCE,
                    outcome, null, metadata);
            appender.append(entry, work);
            guard.requireLive(lease);
            if (work.expired()) { return AgencyReportResult.failure(AgencyReportResult.Status.TIMEOUT, AgencyReportResult.Field.AUDIT); }
            return AgencyReportResult.success(true);
        } catch (NotWrittenException definitelyNotWritten) {
            return AgencyReportResult.failure(AgencyReportResult.Status.AUDIT_ERROR, AgencyReportResult.Field.AUDIT);
        } catch (SQLException uncertainCommit) {
            // Appender cannot prove whether its write committed. Never retry/regenerate or invent FAILED certainty.
            return AgencyReportResult.failure(AgencyReportResult.Status.UNKNOWN, AgencyReportResult.Field.AUDIT);
        }
    }
}
