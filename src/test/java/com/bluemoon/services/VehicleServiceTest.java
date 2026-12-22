package com.bluemoon.services;

import com.bluemoon.dao.*;
import com.bluemoon.models.*;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VehicleServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-22T10:00:00Z");
    private static final Instant T0 = Instant.parse("2026-12-31T17:00:00Z"); // 2027-01-01T00:00:00+07:00
    private static final Account ADMIN = new Account(1L, "admin", "Admin", Role.ADMIN);
    private static final Account ACCOUNTANT = new Account(2L, "acc", "Accountant", Role.ACCOUNTANT);

    @AfterEach
    void clear() {
        SessionContext.clear();
    }

    @Test
    void rbacAllowsAccountantReadAndDeniesAccountantWrite() {
        SessionContext.setCurrentUser(ACCOUNTANT);
        var service = new VehicleServiceImpl(new FakeRepo(true), new RoleBasedAuthorizationService(null),
                Clock.fixed(NOW, ZoneOffset.UTC), VehicleTxHooks.NOOP, (tx, e) -> { });
        assertEquals(VehicleResult.Status.SUCCESS, service.listByHousehold("H01").status());
        assertThrows(AccessDeniedException.class, () -> service.register(
                new VehicleRegisterRequest(UUID.randomUUID(), "AB-12.34", VehicleType.MOTO, "H01", T0, null)));
    }

    @Test
    void registerWritesOnlySevenApprovedAuditKeysAndRollsBackOnAuditFailure() {
        SessionContext.setCurrentUser(ADMIN);
        var captured = new ArrayList<AuditEntry>();
        var repo = new FakeRepo(true);
        var service = new VehicleServiceImpl(repo, new RoleBasedAuthorizationService(null),
                Clock.fixed(NOW, ZoneOffset.UTC), VehicleTxHooks.NOOP, (tx, e) -> captured.add(e));
        UUID reqId = UUID.randomUUID();
        var res = service.register(new VehicleRegisterRequest(reqId, "AB-12.34", VehicleType.MOTO, "H01", T0, null));
        assertEquals(VehicleResult.Status.SUCCESS, res.status());
        assertEquals(1, captured.size());
        String json = captured.get(0).afterData();
        assertTrue(json.contains("\"request_id\""));
        assertTrue(json.contains(reqId.toString()));
        assertTrue(json.contains("\"action_kind\":\"REGISTER\""));
        assertTrue(json.contains("\"vehicle_id\""));
        assertTrue(json.contains("\"identity_revision_id\""));
        assertTrue(json.contains("\"type_revision_id\""));
        assertTrue(json.contains("\"membership_revision_id\""));
        assertFalse(json.contains("AB-12.34"));
        assertFalse(json.contains("AB1234"));
        assertFalse(repo.rolledBack.get());

        // Audit failure rolls back atomically
        var failRepo = new FakeRepo(true);
        var failService = new VehicleServiceImpl(failRepo, new RoleBasedAuthorizationService(null),
                Clock.fixed(NOW, ZoneOffset.UTC), VehicleTxHooks.NOOP, (tx, e) -> { throw new SQLException("audit down"); });
        var failRes = failService.register(new VehicleRegisterRequest(UUID.randomUUID(), "CD-56.78", VehicleType.CAR, "H01", T0, null));
        assertEquals(VehicleResult.Status.AUDIT_ERROR, failRes.status());
        assertTrue(failRepo.rolledBack.get());
    }

    @Test
    void mutationDisabledFailsClosedAndRollsBack() {
        SessionContext.setCurrentUser(ADMIN);
        var repo = new FakeRepo(false);
        var service = new VehicleServiceImpl(repo, new RoleBasedAuthorizationService(null),
                Clock.fixed(NOW, ZoneOffset.UTC), VehicleTxHooks.NOOP, (tx, e) -> { });
        var res = service.register(new VehicleRegisterRequest(UUID.randomUUID(), "AB-12.34", VehicleType.MOTO, "H01", T0, null));
        assertEquals(VehicleResult.Status.CONFLICT, res.status());
        assertEquals(VehicleResult.ConflictReason.MUTATION_CAPABILITY_DISABLED, res.conflictReason());
        assertTrue(repo.rolledBack.get());
    }

    @Test
    void sameCanonicalDisplayCorrectionSucceedsAndWritesReasonCode() {
        SessionContext.setCurrentUser(ADMIN);
        var captured = new ArrayList<AuditEntry>();
        var existingIdent = new VehicleIdentityRevision(10, 7, "AB1234", "AB-12.34", 0, null, null, NOW);
        var repo = new FakeRepo(true, existingIdent, List.of());
        var service = new VehicleServiceImpl(repo, new RoleBasedAuthorizationService(null),
                Clock.fixed(NOW, ZoneOffset.UTC), VehicleTxHooks.NOOP, (tx, e) -> captured.add(e));
        var res = service.correct(new VehicleCorrectRequest(
                UUID.randomUUID(), 7, 0, 10, 20, 30,
                "AB12.34", VehicleType.MOTO, "H01", T0, null, VehicleCorrectionReason.PLATE_TYPO));
        assertEquals(VehicleResult.Status.SUCCESS, res.status());
        assertEquals(1L, res.payload().identity().vehicleVersion());
        assertTrue(captured.get(0).afterData().contains("\"reason_code\":\"PLATE_TYPO\""));
    }

    @Test
    void nonOverlappingPlateReuseReusesExistingVehicleIdAndAdvancesVersion() {
        SessionContext.setCurrentUser(ADMIN);
        var existingIdent = new VehicleIdentityRevision(10, 7, "AB1234", "AB-12.34", 1, 9L, null, NOW);
        Instant t1 = T0.plusSeconds(86400);
        var endedMem = new VehicleMembershipRevision(30, 7, "H01", T0, t1, null, null, NOW);
        var repo = new FakeRepo(true, existingIdent, List.of(endedMem));
        var service = new VehicleServiceImpl(repo, new RoleBasedAuthorizationService(null),
                Clock.fixed(NOW, ZoneOffset.UTC), VehicleTxHooks.NOOP, (tx, e) -> { });
        var res = service.register(new VehicleRegisterRequest(
                UUID.randomUUID(), "AB-12.34", VehicleType.MOTO, "H02", t1, null));
        assertEquals(VehicleResult.Status.SUCCESS, res.status());
        assertEquals(7L, res.payload().identity().vehicleId());
        assertEquals(2L, res.payload().identity().vehicleVersion());
    }

    private static final class FakeRepo implements VehicleRepository {
        final boolean enabled;
        final VehicleIdentityRevision existingIdent;
        final List<VehicleMembershipRevision> existingMems;
        final AtomicBoolean rolledBack = new AtomicBoolean(false);
        FakeRepo(boolean enabled) { this(enabled, null, List.of()); }
        FakeRepo(boolean enabled, VehicleIdentityRevision existingIdent, List<VehicleMembershipRevision> existingMems) {
            this.enabled = enabled;
            this.existingIdent = existingIdent;
            this.existingMems = existingMems;
        }

        @Override
        public <T> T inTransaction(TxWork<T> work, BooleanSupplier admitCommit) throws SQLException {
            var tx = new FakeTx(enabled, existingIdent, existingMems, rolledBack);
            T res = work.execute(tx);
            if (!rolledBack.get() && !admitCommit.getAsBoolean()) {
                rolledBack.set(true);
                throw new AccessDeniedException("Session invalidated before commit");
            }
            return res;
        }

        @Override public List<VehicleViewRow> listByHousehold(String maHo) { return List.of(); }
        @Override public Map<String, VehicleBillingSource> loadVerifiedSources(Connection c, Instant cutoff, String v) { return Map.of(); }
    }

    private static final class FakeTx implements VehicleTx {
        final boolean enabled;
        final VehicleIdentityRevision existingIdent;
        final List<VehicleMembershipRevision> existingMems;
        final AtomicBoolean rolledBack;
        FakeTx(boolean enabled, VehicleIdentityRevision existingIdent, List<VehicleMembershipRevision> existingMems,
               AtomicBoolean rolledBack) {
            this.enabled = enabled;
            this.existingIdent = existingIdent;
            this.existingMems = existingMems;
            this.rolledBack = rolledBack;
        }
        @Override public void acquirePublicationFence() { }
        @Override public boolean isMutationCapabilityEnabled() { return enabled; }
        @Override public Optional<MutationReceipt> claimOrLoadRequest(UUID id, String a, long u, int v, String h) { return Optional.empty(); }
        @Override public void completeRequest(UUID id, long vId, long iId, long tId, long mId) { }
        @Override public List<YearMonth> listIssuedPeriodsLocking() { return List.of(); }
        @Override public void lockPlateKeysOrdered(List<String> keys) { }
        @Override public void lockHouseholdsOrdered(List<String> hh) { }
        @Override public Optional<VehicleIdentityRevision> findCurrentIdentityForUpdate(long vId) {
            return Optional.ofNullable(existingIdent);
        }
        @Override public List<VehicleTypeRevision> findActiveTypeRevisionsForUpdate(long vId) { return List.of(); }
        @Override public List<VehicleMembershipRevision> findActiveMembershipsByPlateForUpdate(String p) { return existingMems; }
        @Override public VehicleViewRow loadImmutableResult(MutationReceipt r) { return null; }
        @Override public VehicleIdentityRevision appendIdentityRevision(VehicleIdentityRevision r, Long s) {
            long vId = r.vehicleId() == 0 ? 1L : r.vehicleId();
            return new VehicleIdentityRevision(10, vId, r.canonicalPlate(), r.rawPlate(), r.vehicleVersion(), s, r.reason(), r.createdAt());
        }
        @Override public VehicleTypeRevision appendTypeRevision(VehicleTypeRevision r, Long s) {
            return new VehicleTypeRevision(20, r.vehicleId(), r.type(), r.validFrom(), r.validTo(), s, r.reason(), r.createdAt());
        }
        @Override public VehicleMembershipRevision appendMembershipRevision(VehicleMembershipRevision r, Long s) {
            return new VehicleMembershipRevision(30, r.vehicleId(), r.maHo(), r.validFrom(), r.validTo(), s, r.reason(), r.createdAt());
        }
        @Override public Connection connection() { return null; }
        @Override public void rollbackOnly() { rolledBack.set(true); }
    }
}
