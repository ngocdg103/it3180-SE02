package com.bluemoon.services;

import com.bluemoon.dao.AuditLogDAO;
import com.bluemoon.dao.MutationReceipt;
import com.bluemoon.dao.VehicleRepository;
import com.bluemoon.dao.VehicleTx;
import com.bluemoon.dao.VehicleTxHooks;
import com.bluemoon.models.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.*;

/**
 * US-022 VehicleService implementation:
 * - C22-03 fence-first lock ordering & coexistence gate
 * - F2 nonblocking SessionContext.admitCommit linearization
 * - F4 staged PENDING->COMPLETED idempotency & immutable replay before stale checks
 * - QA-AUD-01 7-key safe audit metadata on transaction connection (atomic rollback on audit failure)
 * - QA-SEAM-01 deterministic hooks (NOOP in production)
 */
public final class VehicleServiceImpl implements VehicleService {
    public static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Bangkok");
    static final int PAYLOAD_VERSION = 1;

    @FunctionalInterface
    public interface AuditWriter {
        void write(VehicleTx tx, AuditEntry entry) throws SQLException;
    }

    private final VehicleRepository repository;
    private final AuthorizationService authorization;
    private final Clock clock;
    private final VehicleTxHooks hooks;
    private final AuditWriter auditWriter;

    public VehicleServiceImpl(VehicleRepository repository, AuthorizationService authorization, Clock clock) {
        this(repository, authorization, clock, VehicleTxHooks.NOOP,
                (tx, entry) -> AuditLogDAO.insert(tx.connection(), entry));
    }

    public VehicleServiceImpl(VehicleRepository repository, AuthorizationService authorization, Clock clock,
                              VehicleTxHooks hooks, AuditWriter auditWriter) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.authorization = Objects.requireNonNull(authorization, "authorization");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.hooks = Objects.requireNonNull(hooks, "hooks");
        this.auditWriter = Objects.requireNonNull(auditWriter, "auditWriter");
    }

    @Override
    public VehicleResult<List<VehicleViewRow>> listByHousehold(String maHo) {
        authorization.requirePermission(Permission.VEHICLE_VIEW);
        if (maHo == null || maHo.isBlank() || maHo.length() > 20) {
            return VehicleResult.failure(VehicleResult.Status.VALIDATION_ERROR, VehicleField.HOUSEHOLD);
        }
        try {
            return VehicleResult.success(List.copyOf(repository.listByHousehold(maHo.trim())));
        } catch (SQLException e) {
            return VehicleResult.failure(VehicleResult.Status.SYSTEM_ERROR, VehicleField.NONE);
        }
    }

    @Override
    public VehicleResult<VehicleViewRow> register(VehicleRegisterRequest request) {
        authorization.requirePermission(Permission.VEHICLE_REGISTER);
        if (request == null) {
            return VehicleResult.failure(VehicleResult.Status.VALIDATION_ERROR, VehicleField.REQUEST_ID);
        }
        Account actor = requireLiveActor();
        long sessionId = SessionContext.sessionIdFor(actor);
        String canonical = VehiclePlate.canonicalize(request.rawPlate());
        String payloadHash = sha256(encode("REGISTER", actor.userId(),
                request.rawPlate().trim(), canonical, request.type().name(), request.maHo().trim(),
                ts(request.validFrom()), ts(request.validTo())));
        return executeMutation(actor, sessionId, request.requestId(), "REGISTER", payloadHash,
                AuditAction.VEHICLE_REGISTER, null, tx -> {
                    List<YearMonth> issued = tx.listIssuedPeriodsLocking();
                    if (affectsAnyIssuedCutoff(issued, request.validFrom(), request.validTo())) {
                        tx.rollbackOnly();
                        return VehicleResult.conflict(VehicleResult.ConflictReason.FROZEN_ISSUED_CUTOFF, VehicleField.PERIOD);
                    }
                    tx.lockPlateKeysOrdered(List.of(canonical));
                    tx.lockHouseholdsOrdered(List.of(request.maHo().trim()));
                    var existingMemberships = tx.findActiveMembershipsByPlateForUpdate(canonical);
                    for (var m : existingMemberships) {
                        if (overlaps(m.validFrom(), m.validTo(), request.validFrom(), request.validTo())) {
                            tx.rollbackOnly();
                            return VehicleResult.conflict(VehicleResult.ConflictReason.OVERLAPPING_INTERVAL, VehicleField.INTERVAL);
                        }
                    }
                    Instant now = clock.instant();
                    VehicleIdentityRevision ident;
                    if (existingMemberships.isEmpty()) {
                        ident = tx.appendIdentityRevision(
                                new VehicleIdentityRevision(0, 0, canonical, request.rawPlate().trim(), 0, null, null, now), null);
                    } else {
                        long existingVehicleId = existingMemberships.get(0).vehicleId();
                        var currentOpt = tx.findCurrentIdentityForUpdate(existingVehicleId);
                        if (currentOpt.isEmpty()) {
                            tx.rollbackOnly();
                            return VehicleResult.failure(VehicleResult.Status.INCOMPLETE_DATA, VehicleField.REVISION);
                        }
                        var current = currentOpt.get();
                        ident = tx.appendIdentityRevision(
                                new VehicleIdentityRevision(0, existingVehicleId, canonical, request.rawPlate().trim(),
                                        current.vehicleVersion() + 1, current.identityRevisionId(), null, now),
                                current.identityRevisionId());
                    }
                    var typeRev = tx.appendTypeRevision(
                            new VehicleTypeRevision(0, ident.vehicleId(), request.type(), request.validFrom(), request.validTo(), null, null, now), null);
                    var memRev = tx.appendMembershipRevision(
                            new VehicleMembershipRevision(0, ident.vehicleId(), request.maHo().trim(), request.validFrom(), request.validTo(), null, null, now), null);
                    return VehicleResult.success(new VehicleViewRow(ident, typeRev, memRev));
                });
    }

    @Override
    public VehicleResult<VehicleViewRow> endMembership(VehicleEndRequest request) {
        authorization.requirePermission(Permission.VEHICLE_END);
        if (request == null) {
            return VehicleResult.failure(VehicleResult.Status.VALIDATION_ERROR, VehicleField.REQUEST_ID);
        }
        Account actor = requireLiveActor();
        long sessionId = SessionContext.sessionIdFor(actor);
        String payloadHash = sha256(encode("END", actor.userId(),
                String.valueOf(request.vehicleId()), String.valueOf(request.expectedVersion()),
                String.valueOf(request.expectedIdentityRevisionId()), String.valueOf(request.expectedMembershipRevisionId()),
                ts(request.endAt())));
        return executeMutation(actor, sessionId, request.requestId(), "END", payloadHash,
                AuditAction.VEHICLE_END, null, tx -> {
                    List<YearMonth> issued = tx.listIssuedPeriodsLocking();
                    var currentOpt = tx.findCurrentIdentityForUpdate(request.vehicleId());
                    if (currentOpt.isEmpty()) {
                        tx.rollbackOnly();
                        return VehicleResult.failure(VehicleResult.Status.NOT_FOUND, VehicleField.REVISION);
                    }
                    var current = currentOpt.get();
                    if (current.vehicleVersion() != request.expectedVersion()) {
                        tx.rollbackOnly();
                        return VehicleResult.conflict(VehicleResult.ConflictReason.STALE_VERSION, VehicleField.VERSION);
                    }
                    if (current.identityRevisionId() != request.expectedIdentityRevisionId()) {
                        tx.rollbackOnly();
                        return VehicleResult.conflict(VehicleResult.ConflictReason.STALE_REVISION, VehicleField.REVISION);
                    }
                    var memberships = tx.findActiveMembershipsByPlateForUpdate(current.canonicalPlate());
                    var targetOpt = memberships.stream()
                            .filter(m -> m.membershipRevisionId() == request.expectedMembershipRevisionId()).findFirst();
                    if (targetOpt.isEmpty()) {
                        tx.rollbackOnly();
                        return VehicleResult.conflict(VehicleResult.ConflictReason.STALE_REVISION, VehicleField.REVISION);
                    }
                    var target = targetOpt.get();
                    if (!target.validFrom().isBefore(request.endAt())) {
                        tx.rollbackOnly();
                        return VehicleResult.failure(VehicleResult.Status.VALIDATION_ERROR, VehicleField.INTERVAL);
                    }
                    if (affectsAnyIssuedCutoff(issued, request.endAt(), target.validTo())) {
                        tx.rollbackOnly();
                        return VehicleResult.conflict(VehicleResult.ConflictReason.FROZEN_ISSUED_CUTOFF, VehicleField.PERIOD);
                    }
                    var types = tx.findActiveTypeRevisionsForUpdate(request.vehicleId());
                    if (types.isEmpty()) {
                        tx.rollbackOnly();
                        return VehicleResult.failure(VehicleResult.Status.INCOMPLETE_DATA, VehicleField.TYPE);
                    }
                    Instant now = clock.instant();
                    var nextIdent = tx.appendIdentityRevision(
                            new VehicleIdentityRevision(0, current.vehicleId(), current.canonicalPlate(),
                                    current.rawPlate(), current.vehicleVersion() + 1, current.identityRevisionId(), null, now),
                            current.identityRevisionId());
                    // V13: immutably close the covering open/later type interval at endAt so later non-overlapping reuse has no type overlap.
                    var activeType = types.stream()
                            .filter(t -> t.validFrom().isBefore(request.endAt())
                                    && (t.validTo() == null || t.validTo().isAfter(request.endAt())))
                            .findFirst()
                            .orElse(types.get(0));
                    var closedType = (activeType.validTo() == null || activeType.validTo().isAfter(request.endAt()))
                            ? tx.appendTypeRevision(
                                    new VehicleTypeRevision(0, current.vehicleId(), activeType.type(),
                                            activeType.validFrom(), request.endAt(), activeType.typeRevisionId(), null, now),
                                    activeType.typeRevisionId())
                            : activeType;
                    var nextMem = tx.appendMembershipRevision(
                            new VehicleMembershipRevision(0, current.vehicleId(), target.maHo(),
                                    target.validFrom(), request.endAt(), target.membershipRevisionId(), null, now),
                            target.membershipRevisionId());
                    return VehicleResult.success(new VehicleViewRow(nextIdent, closedType, nextMem));
                });
    }

    @Override
    public VehicleResult<VehicleViewRow> transfer(VehicleTransferRequest request) {
        authorization.requirePermission(Permission.VEHICLE_TRANSFER);
        if (request == null) {
            return VehicleResult.failure(VehicleResult.Status.VALIDATION_ERROR, VehicleField.REQUEST_ID);
        }
        Account actor = requireLiveActor();
        long sessionId = SessionContext.sessionIdFor(actor);
        String payloadHash = sha256(encode("TRANSFER", actor.userId(),
                String.valueOf(request.vehicleId()), String.valueOf(request.expectedVersion()),
                String.valueOf(request.expectedIdentityRevisionId()), String.valueOf(request.expectedMembershipRevisionId()),
                request.targetMaHo().trim(), ts(request.effectiveAt())));
        return executeMutation(actor, sessionId, request.requestId(), "TRANSFER", payloadHash,
                AuditAction.VEHICLE_TRANSFER, null, tx -> {
                    List<YearMonth> issued = tx.listIssuedPeriodsLocking();
                    var currentOpt = tx.findCurrentIdentityForUpdate(request.vehicleId());
                    if (currentOpt.isEmpty()) {
                        tx.rollbackOnly();
                        return VehicleResult.failure(VehicleResult.Status.NOT_FOUND, VehicleField.REVISION);
                    }
                    var current = currentOpt.get();
                    if (current.vehicleVersion() != request.expectedVersion()) {
                        tx.rollbackOnly();
                        return VehicleResult.conflict(VehicleResult.ConflictReason.STALE_VERSION, VehicleField.VERSION);
                    }
                    var memberships = tx.findActiveMembershipsByPlateForUpdate(current.canonicalPlate());
                    var sourceOpt = memberships.stream()
                            .filter(m -> m.membershipRevisionId() == request.expectedMembershipRevisionId()).findFirst();
                    if (sourceOpt.isEmpty()) {
                        tx.rollbackOnly();
                        return VehicleResult.conflict(VehicleResult.ConflictReason.STALE_REVISION, VehicleField.REVISION);
                    }
                    var source = sourceOpt.get();
                    if (!source.validFrom().isBefore(request.effectiveAt())) {
                        tx.rollbackOnly();
                        return VehicleResult.failure(VehicleResult.Status.VALIDATION_ERROR, VehicleField.INTERVAL);
                    }
                    if (affectsAnyIssuedCutoff(issued, request.effectiveAt(), source.validTo())) {
                        tx.rollbackOnly();
                        return VehicleResult.conflict(VehicleResult.ConflictReason.FROZEN_ISSUED_CUTOFF, VehicleField.PERIOD);
                    }
                    List<String> hh = new ArrayList<>(new TreeSet<>(List.of(source.maHo(), request.targetMaHo().trim())));
                    tx.lockHouseholdsOrdered(hh);
                    var types = tx.findActiveTypeRevisionsForUpdate(request.vehicleId());
                    if (types.isEmpty()) {
                        tx.rollbackOnly();
                        return VehicleResult.failure(VehicleResult.Status.INCOMPLETE_DATA, VehicleField.TYPE);
                    }
                    Instant now = clock.instant();
                    var nextIdent = tx.appendIdentityRevision(
                            new VehicleIdentityRevision(0, current.vehicleId(), current.canonicalPlate(),
                                    current.rawPlate(), current.vehicleVersion() + 1, current.identityRevisionId(), null, now),
                            current.identityRevisionId());
                    tx.appendMembershipRevision(
                            new VehicleMembershipRevision(0, current.vehicleId(), source.maHo(),
                                    source.validFrom(), request.effectiveAt(), source.membershipRevisionId(), null, now),
                            source.membershipRevisionId());
                    var destMem = tx.appendMembershipRevision(
                            new VehicleMembershipRevision(0, current.vehicleId(), request.targetMaHo().trim(),
                                    request.effectiveAt(), null, null, null, now),
                            null);
                    return VehicleResult.success(new VehicleViewRow(nextIdent, types.get(0), destMem));
                });
    }

    @Override
    public VehicleResult<VehicleViewRow> correct(VehicleCorrectRequest request) {
        authorization.requirePermission(Permission.VEHICLE_CORRECT);
        if (request == null) {
            return VehicleResult.failure(VehicleResult.Status.VALIDATION_ERROR, VehicleField.REQUEST_ID);
        }
        Account actor = requireLiveActor();
        long sessionId = SessionContext.sessionIdFor(actor);
        String newCanonical = VehiclePlate.canonicalize(request.rawPlate());
        String payloadHash = sha256(encode("CORRECT", actor.userId(),
                String.valueOf(request.vehicleId()), String.valueOf(request.expectedVersion()),
                String.valueOf(request.expectedIdentityRevisionId()), String.valueOf(request.expectedTypeRevisionId()),
                String.valueOf(request.expectedMembershipRevisionId()), request.rawPlate().trim(), newCanonical,
                request.type().name(), request.maHo().trim(), ts(request.validFrom()), ts(request.validTo()),
                request.reason().name()));
        return executeMutation(actor, sessionId, request.requestId(), "CORRECT", payloadHash,
                AuditAction.VEHICLE_CORRECT, request.reason(), tx -> {
                    List<YearMonth> issued = tx.listIssuedPeriodsLocking();
                    var currentOpt = tx.findCurrentIdentityForUpdate(request.vehicleId());
                    if (currentOpt.isEmpty()) {
                        tx.rollbackOnly();
                        return VehicleResult.failure(VehicleResult.Status.NOT_FOUND, VehicleField.REVISION);
                    }
                    var current = currentOpt.get();
                    if (current.vehicleVersion() != request.expectedVersion()) {
                        tx.rollbackOnly();
                        return VehicleResult.conflict(VehicleResult.ConflictReason.STALE_VERSION, VehicleField.VERSION);
                    }
                    if (current.identityRevisionId() != request.expectedIdentityRevisionId()) {
                        tx.rollbackOnly();
                        return VehicleResult.conflict(VehicleResult.ConflictReason.STALE_REVISION, VehicleField.REVISION);
                    }
                    List<String> keys = new ArrayList<>(new TreeSet<>(List.of(current.canonicalPlate(), newCanonical)));
                    tx.lockPlateKeysOrdered(keys);
                    tx.lockHouseholdsOrdered(List.of(request.maHo().trim()));
                    if (affectsAnyIssuedCutoff(issued, request.validFrom(), request.validTo())) {
                        tx.rollbackOnly();
                        return VehicleResult.conflict(VehicleResult.ConflictReason.FROZEN_ISSUED_CUTOFF, VehicleField.PERIOD);
                    }
                    Instant now = clock.instant();
                    var nextIdent = tx.appendIdentityRevision(
                            new VehicleIdentityRevision(0, current.vehicleId(), newCanonical, request.rawPlate().trim(),
                                    current.vehicleVersion() + 1, current.identityRevisionId(), request.reason(), now),
                            current.identityRevisionId());
                    var nextType = tx.appendTypeRevision(
                            new VehicleTypeRevision(0, current.vehicleId(), request.type(), request.validFrom(),
                                    request.validTo(), request.expectedTypeRevisionId(), request.reason(), now),
                            request.expectedTypeRevisionId());
                    var nextMem = tx.appendMembershipRevision(
                            new VehicleMembershipRevision(0, current.vehicleId(), request.maHo().trim(), request.validFrom(),
                                    request.validTo(), request.expectedMembershipRevisionId(), request.reason(), now),
                            request.expectedMembershipRevisionId());
                    return VehicleResult.success(new VehicleViewRow(nextIdent, nextType, nextMem));
                });
    }

    @FunctionalInterface
    private interface DomainAction {
        VehicleResult<VehicleViewRow> apply(VehicleTx tx) throws SQLException;
    }

    private VehicleResult<VehicleViewRow> executeMutation(
            Account actor, long sessionId, UUID requestId, String actionKind, String payloadHash,
            AuditAction auditAction, VehicleCorrectionReason reason, DomainAction action) {
        try {
            return repository.inTransaction(tx -> {
                tx.acquirePublicationFence();
                hooks.afterFence();
                if (!tx.isMutationCapabilityEnabled()) {
                    tx.rollbackOnly();
                    return VehicleResult.conflict(VehicleResult.ConflictReason.MUTATION_CAPABILITY_DISABLED, VehicleField.FENCE);
                }
                Optional<MutationReceipt> existing = tx.claimOrLoadRequest(
                        requestId, actionKind, actor.userId(), PAYLOAD_VERSION, payloadHash);
                hooks.afterPendingClaim();
                if (existing.isPresent()) {
                    MutationReceipt r = existing.get();
                    if (!r.actionKind().equals(actionKind) || r.actorUserId() != actor.userId()
                            || r.payloadVersion() != PAYLOAD_VERSION || !r.payloadSha256().equals(payloadHash)) {
                        tx.rollbackOnly();
                        return VehicleResult.conflict(VehicleResult.ConflictReason.IDEMPOTENCY_PAYLOAD_MISMATCH, VehicleField.REQUEST_ID);
                    }
                    if ("COMPLETED".equals(r.state())) {
                        return VehicleResult.success(tx.loadImmutableResult(r));
                    }
                    tx.rollbackOnly();
                    return VehicleResult.failure(VehicleResult.Status.UNKNOWN, VehicleField.REQUEST_ID);
                }
                VehicleResult<VehicleViewRow> res = action.apply(tx);
                if (res.status() != VehicleResult.Status.SUCCESS) {
                    tx.rollbackOnly();
                    return res;
                }
                VehicleViewRow row = res.payload();
                tx.completeRequest(requestId, row.identity().vehicleId(), row.identity().identityRevisionId(),
                        row.typeRevision().typeRevisionId(), row.membershipRevision().membershipRevisionId());
                // QA-AUD-01: Strictly the 7 approved safe metadata keys; no plates, PII, or free text.
                Map<String, Object> metadata = new LinkedHashMap<>();
                metadata.put("request_id", requestId.toString());
                metadata.put("action_kind", actionKind);
                metadata.put("vehicle_id", row.identity().vehicleId());
                metadata.put("identity_revision_id", row.identity().identityRevisionId());
                metadata.put("type_revision_id", row.typeRevision().typeRevisionId());
                metadata.put("membership_revision_id", row.membershipRevision().membershipRevisionId());
                metadata.put("reason_code", reason == null ? null : reason.name());
                var trail = new SessionAuditTrail(() -> Optional.of(actor), clock);
                AuditEntry entry = trail.entry(auditAction, String.valueOf(row.identity().vehicleId()),
                        AuditOutcome.SUCCESS, null, metadata);
                try {
                    auditWriter.write(tx, entry);
                } catch (SQLException auditFailure) {
                    tx.rollbackOnly();
                    return VehicleResult.failure(VehicleResult.Status.AUDIT_ERROR, VehicleField.AUDIT);
                }
                hooks.beforeAdmitCommit();
                return res;
            }, () -> {
                boolean admitted = SessionContext.admitCommit(sessionId, actor, Role.ADMIN);
                if (admitted) {
                    hooks.afterAdmitCommitBeforeCommit();
                }
                return admitted;
            });
        } catch (AccessDeniedException denied) {
            throw denied;
        } catch (SQLException e) {
            return VehicleResult.failure(VehicleResult.Status.UNKNOWN, VehicleField.NONE);
        }
    }

    private static Account requireLiveActor() {
        return SessionContext.getCurrentUser()
                .orElseThrow(() -> new AccessDeniedException("Bạn không có quyền thực hiện chức năng này."));
    }

    private static boolean affectsAnyIssuedCutoff(List<YearMonth> issued, Instant from, Instant to) {
        for (YearMonth ym : issued) {
            Instant cutoff = ym.atDay(1).atStartOfDay(BUSINESS_ZONE).toInstant();
            if (!cutoff.isBefore(from) && (to == null || cutoff.isBefore(to))) {
                return true;
            }
        }
        return false;
    }

    private static boolean overlaps(Instant aFrom, Instant aTo, Instant bFrom, Instant bTo) {
        boolean aBeforeB = aTo != null && !aTo.isAfter(bFrom);
        boolean bBeforeA = bTo != null && !bTo.isAfter(aFrom);
        return !aBeforeB && !bBeforeA;
    }

    private static String ts(Instant instant) {
        return instant == null ? "NULL" : instant.getEpochSecond() + "." + instant.getNano();
    }

    private static String encode(String action, long actorId, String... parts) {
        StringBuilder sb = new StringBuilder();
        appendPart(sb, "v" + PAYLOAD_VERSION);
        appendPart(sb, action);
        appendPart(sb, Long.toString(actorId));
        for (String p : parts) {
            appendPart(sb, p == null ? "NULL" : p);
        }
        return sb.toString();
    }

    private static void appendPart(StringBuilder sb, String s) {
        sb.append(s.length()).append(':').append(s).append('|');
    }

    private static String sha256(String input) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(64);
            for (byte b : digest) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
