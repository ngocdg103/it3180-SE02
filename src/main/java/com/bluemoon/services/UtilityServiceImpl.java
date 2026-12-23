package com.bluemoon.services;

import com.bluemoon.dao.*;
import com.bluemoon.models.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.SQLException;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

/** US-023 orchestration over the frozen DAO transaction port; no application wiring. */
public final class UtilityServiceImpl implements UtilityService {
    @FunctionalInterface
    public interface AuditWriter { void write(UtilityTx tx, AuditEntry entry) throws SQLException; }
    @FunctionalInterface
    private interface Mutation { UtilityResult<UtilityObligationView> run(UtilityTx tx) throws SQLException; }
    private record Session(Account actor, long generation) {}

    private static final int PAYLOAD_VERSION = 1;
    private final UtilityRepository repository;
    private final AuthorizationService authorization;
    private final Clock clock;
    private final AuditWriter audit;

    public UtilityServiceImpl(UtilityRepository repository, AuthorizationService authorization, Clock clock) {
        this(repository, authorization, clock, (tx, entry) -> AuditLogDAO.insert(tx.connection(), entry));
    }

    public UtilityServiceImpl(UtilityRepository repository, AuthorizationService authorization, Clock clock, AuditWriter audit) {
        this.repository = Objects.requireNonNull(repository);
        this.authorization = Objects.requireNonNull(authorization);
        this.clock = Objects.requireNonNull(clock);
        this.audit = Objects.requireNonNull(audit);
    }

    private Session capture(Permission permission) {
        authorization.requirePermission(permission);
        // Account and generation are read together; no I/O or listener is invoked here.
        synchronized (SessionContext.class) {
            Account actor = SessionContext.getCurrentUser().orElseThrow(UtilityServiceImpl::denied);
            boolean allowed = permission == Permission.UTILITY_VIEW
                    ? actor.role() == Role.ADMIN || actor.role() == Role.ACCOUNTANT
                    : actor.role() == Role.ACCOUNTANT;
            if (!allowed) throw denied();
            return new Session(actor, SessionContext.sessionIdFor(actor));
        }
    }

    private static void requireLive(Session session) {
        if (!SessionContext.admitCommit(session.generation(), session.actor(), session.actor().role())) throw denied();
    }

    private static AccessDeniedException denied() { return new AccessDeniedException("Utility access denied"); }

    @Override public UtilityResult<UtilityPage<UtilityObligationView>> listByProviderPeriodHousehold(UtilityFilter filter) {
        Session session = capture(Permission.UTILITY_VIEW);
        if (filter == null) return failure(UtilityResult.Status.VALIDATION_ERROR, UtilityField.NONE);
        return read(session, () -> repository.search(filter));
    }

    @Override public UtilityResult<UtilityObligationView> getObligation(long obligationId) {
        Session session = capture(Permission.UTILITY_VIEW);
        if (obligationId <= 0) return failure(UtilityResult.Status.VALIDATION_ERROR, UtilityField.OBLIGATION);
        try {
            var found = repository.findById(obligationId);
            requireLive(session);
            return found.map(UtilityResult::success).orElseGet(() -> failure(UtilityResult.Status.NOT_FOUND, UtilityField.OBLIGATION));
        } catch (SQLException e) {
            requireLive(session);
            return failure(readStatus(e), UtilityField.NONE);
        } catch (IllegalArgumentException e) {
            requireLive(session);
            return failure(UtilityResult.Status.INCOMPLETE_DATA, UtilityField.NONE);
        }
    }

    @FunctionalInterface private interface Read<T> { T get() throws SQLException; }
    private <T> UtilityResult<T> read(Session session, Read<T> operation) {
        try {
            T value = operation.get();
            requireLive(session);
            return value == null ? failure(UtilityResult.Status.INCOMPLETE_DATA, UtilityField.NONE) : UtilityResult.success(value);
        } catch (SQLException e) {
            requireLive(session);
            return failure(readStatus(e), UtilityField.NONE);
        } catch (IllegalArgumentException e) {
            requireLive(session);
            return failure(UtilityResult.Status.INCOMPLETE_DATA, UtilityField.NONE);
        }
    }

    @Override public UtilityResult<UtilityObligationView> recordObligation(UtilityRecordRequest request) {
        Session session = capture(Permission.UTILITY_OBLIGATION_CREATE);
        if (request == null) return failure(UtilityResult.Status.VALIDATION_ERROR, UtilityField.REQUEST_ID);
        String hash = hash("RECORD_OBLIGATION", request.provider().name(), request.externalInvoiceNumber(),
                request.maHo(), request.period(), request.amount().toPlainString());
        return execute(session, request.requestId(), "RECORD_OBLIGATION", hash, tx -> {
            var existing = tx.findByBusinessKeyForUpdate(request.provider(), request.externalInvoiceNumber());
            if (existing.isPresent()) return reconcile(tx, request, existing.get());
            var apartment = tx.lockHouseholdApartmentSnapshot(request.maHo());
            if (apartment.isEmpty()) return reject(tx, UtilityResult.Status.NOT_FOUND, UtilityField.HOUSEHOLD);
            if (apartment.get().isBlank()) return reject(tx, UtilityResult.Status.INCOMPLETE_DATA, UtilityField.APARTMENT);
            UtilityObligationView created;
            try {
                created = tx.insertObligation(request.provider(), request.externalInvoiceNumber(), request.maHo(),
                        apartment.get(), request.period(), request.amount(), session.actor().userId(), clock.instant());
            } catch (SQLException duplicate) {
                if (duplicate.getErrorCode() != 1062) throw duplicate;
                // This is a current locking read, including when a preceding consistent read missed the winner.
                var winner = tx.findByBusinessKeyForUpdate(request.provider(), request.externalInvoiceNumber());
                if (winner.isEmpty()) throw duplicate;
                return reconcile(tx, request, winner.get());
            }
            complete(tx, request.requestId(), created);
            return audited(tx, session, request.requestId(), AuditAction.UTILITY_OBLIGATION_CREATE, created);
        });
    }

    private UtilityResult<UtilityObligationView> reconcile(UtilityTx tx, UtilityRecordRequest request,
                                                         UtilityObligationView current) throws SQLException {
        if (current.provider() != request.provider() || !current.externalInvoiceNumber().equals(request.externalInvoiceNumber())
                || !current.maHo().equals(request.maHo()) || !current.period().equals(request.period())
                || current.amount().compareTo(request.amount()) != 0) {
            tx.rollbackOnly();
            return UtilityResult.conflict(UtilityResult.ConflictReason.PAYLOAD_MISMATCH, UtilityField.OBLIGATION);
        }
        // Never compare today's apartment with the immutable entry snapshot; no duplicate audit event.
        complete(tx, request.requestId(), current);
        return UtilityResult.success(current);
    }

    @Override public UtilityResult<UtilityObligationView> confirmFullReceipt(UtilityConfirmFullRequest request) {
        Session session = capture(Permission.UTILITY_FULL_CONFIRM);
        if (request == null) return failure(UtilityResult.Status.VALIDATION_ERROR, UtilityField.REQUEST_ID);
        return execute(session, request.requestId(), "CONFIRM_FULL",
                hash("CONFIRM_FULL", Long.toString(request.obligationId()), Long.toString(request.expectedVersion())), tx -> {
                    var found = tx.findByIdForUpdate(request.obligationId());
                    if (found.isEmpty()) return reject(tx, UtilityResult.Status.NOT_FOUND, UtilityField.OBLIGATION);
                    var current = found.get();
                    if (current.status() == UtilityStatus.PAID) {
                        tx.rollbackOnly();
                        return UtilityResult.conflict(UtilityResult.ConflictReason.ALREADY_CONFIRMED, UtilityField.OBLIGATION);
                    }
                    if (current.version() != request.expectedVersion()) {
                        tx.rollbackOnly();
                        return UtilityResult.conflict(UtilityResult.ConflictReason.STALE_VERSION, UtilityField.VERSION);
                    }
                    var paid = tx.insertFullConfirmation(current.obligationId(), request.expectedVersion(), current.amount(),
                            session.actor().userId(), clock.instant());
                    complete(tx, request.requestId(), paid);
                    return audited(tx, session, request.requestId(), AuditAction.UTILITY_FULL_CONFIRM, paid);
                });
    }

    private UtilityResult<UtilityObligationView> execute(Session session, UUID id, String action, String payloadHash, Mutation mutation) {
        var completedWork = new AtomicReference<UtilityResult<UtilityObligationView>>();
        try {
            requireLive(session);
            var result = repository.inTransaction(tx -> {
                var prior = tx.claimOrLoadRequest(id, action, session.actor().userId(), PAYLOAD_VERSION, payloadHash);
                if (prior.isPresent()) {
                    var receipt = prior.get();
                    if (!receipt.requestId().equals(id) || receipt.actorUserId() != session.actor().userId()
                            || !receipt.actionKind().equals(action) || receipt.payloadVersion() != PAYLOAD_VERSION
                            || !receipt.payloadSha256().equals(payloadHash)) {
                        tx.rollbackOnly();
                        return UtilityResult.<UtilityObligationView>conflict(
                                UtilityResult.ConflictReason.IDEMPOTENCY_PAYLOAD_MISMATCH, UtilityField.REQUEST_ID);
                    }
                    if (!"COMPLETED".equals(receipt.state())) return reject(tx, UtilityResult.Status.UNKNOWN, UtilityField.REQUEST_ID);
                    var original = tx.loadImmutableResult(receipt);
                    tx.rollbackOnly(); // Read-only replay still gets the post-I/O session publication guard.
                    return UtilityResult.success(original);
                }
                var outcome = mutation.run(tx);
                completedWork.set(outcome);
                return outcome;
            }, () -> SessionContext.admitCommit(session.generation(), session.actor(), Role.ACCOUNTANT));
            requireLive(session);
            return result;
        } catch (UtilityDAO.UncertainCommitException uncertain) {
            return failure(UtilityResult.Status.UNKNOWN, UtilityField.NONE);
        } catch (AccessDeniedException denied) {
            throw denied;
        } catch (SQLException definiteRollback) {
            requireLive(session);
            // The DAO's try-with-resources can throw on close AFTER a successful commit.
            // Such a plain SQLException must not be mistaken for a definitive rollback.
            var outcome = completedWork.get();
            if (outcome != null) return outcome.status() == UtilityResult.Status.SUCCESS
                    ? failure(UtilityResult.Status.UNKNOWN, UtilityField.NONE) : outcome;
            return failure(readStatus(definiteRollback), UtilityField.NONE);
        } catch (IllegalArgumentException invalidStoredData) {
            requireLive(session);
            return failure(UtilityResult.Status.INCOMPLETE_DATA, UtilityField.NONE);
        } catch (RuntimeException unexpected) {
            // A repository outside the declared exception contract cannot establish non-commit.
            return failure(UtilityResult.Status.UNKNOWN, UtilityField.NONE);
        }
    }

    private UtilityResult<UtilityObligationView> audited(UtilityTx tx, Session session, UUID requestId,
                                                       AuditAction action, UtilityObligationView result) {
        try {
            var trail = new SessionAuditTrail(() -> Optional.of(session.actor()), clock);
            var entry = trail.entry(action, Long.toString(result.obligationId()), AuditOutcome.SUCCESS,
                    null, Map.of("request_id", requestId.toString()));
            audit.write(tx, entry);
            return UtilityResult.success(result);
        } catch (SQLException auditFailure) {
            return reject(tx, UtilityResult.Status.AUDIT_ERROR, UtilityField.AUDIT);
        }
    }

    private static void complete(UtilityTx tx, UUID id, UtilityObligationView result) throws SQLException {
        tx.completeRequest(id, result.obligationId(), result.fullConfirmation().map(UtilityFullConfirmation::confirmationId).orElse(null),
                result.status(), result.version());
    }

    private static UtilityResult<UtilityObligationView> reject(UtilityTx tx, UtilityResult.Status status, UtilityField field) {
        tx.rollbackOnly();
        return failure(status, field);
    }

    private static <T> UtilityResult<T> failure(UtilityResult.Status status, UtilityField field) {
        return UtilityResult.failure(status, field);
    }

    private static UtilityResult.Status readStatus(SQLException failure) {
        return switch (failure.getErrorCode()) {
            case 1049, 1146, 1054 -> UtilityResult.Status.INCOMPLETE_DATA;
            default -> failure.getMessage() != null && failure.getMessage().startsWith("US023_INCOMPLETE")
                    ? UtilityResult.Status.INCOMPLETE_DATA : UtilityResult.Status.SYSTEM_ERROR;
        };
    }

    private static String hash(String... fields) {
        // Length prefixes preserve exact field boundaries, case, spaces and leading zeros.
        StringBuilder canonical = new StringBuilder("utility-v1;");
        for (String field : fields) canonical.append(field.length()).append(':').append(field);
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
