package com.bluemoon.services;

import com.bluemoon.dao.IncompleteResidenceDataException;
import com.bluemoon.dao.ResidentStatisticsRepository;
import com.bluemoon.models.Account;
import com.bluemoon.models.Gender;
import com.bluemoon.models.Permission;
import com.bluemoon.models.Role;
import com.bluemoon.views.ResidentStatisticsGateway.Filter;
import com.bluemoon.views.ResidentStatisticsGateway.Outcome;
import com.bluemoon.views.ResidentStatisticsGateway.Result;
import com.bluemoon.views.ResidentStatisticsGateway.Status;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** Unit tests for US-015 Service RBAC, filter mapping, snapshot consistency, error mapping, and session concurrency. */
class ResidentStatisticsServiceTest {
    private static final Account ADMIN = new Account(10, "admin1", "Admin One", Role.ADMIN);
    private static final Account ADMIN_TWO = new Account(11, "admin2", "Admin Two", Role.ADMIN);
    private static final Account ACCOUNTANT = new Account(20, "acc1", "Accountant One", Role.ACCOUNTANT);
    private static final Account RESIDENT = new Account(30, "res1", "Resident One", Role.RESIDENT);
    private static final Filter DEFAULT = new Filter(null, null, null, null);

    @AfterEach
    void clearSession() {
        SessionContext.clear();
    }

    @Test
    void rbacAllowsAdminAndAccountantAndDeniesResidentAndNoSessionBeforeDao() {
        var calls = new AtomicInteger();
        var daoSnapshot = new ResidentStatisticsRepository.Snapshot(List.of(
                new ResidentStatisticsRepository.Row(1L, "Nguyễn Văn A", Gender.NAM, "HK-01", "P0101", 1,
                        ResidentStatisticsRepository.Status.THUONG_TRU)));
        var service = new ResidentStatisticsServiceImpl(filter -> {
            calls.incrementAndGet();
            return daoSnapshot;
        }, new RoleBasedAuthorizationService(null));

        // No session: denied before DAO even for null filter.
        SessionContext.clear();
        assertDeniedWithoutDaoCall(service, DEFAULT, calls);
        assertDeniedWithoutDaoCall(service, null, calls);

        // RESIDENT: denied before DAO even for null filter.
        SessionContext.setCurrentUser(RESIDENT);
        assertDeniedWithoutDaoCall(service, DEFAULT, calls);
        assertDeniedWithoutDaoCall(service, null, calls);

        // ADMIN: allowed, exactly one DAO call.
        SessionContext.setCurrentUser(ADMIN);
        Result adminResult = service.summarize(DEFAULT);
        assertEquals(Outcome.SUCCESS, adminResult.outcome());
        assertEquals(1, adminResult.snapshot().count());
        assertEquals(1, calls.get());

        // ACCOUNTANT: allowed, exactly one DAO call.
        SessionContext.setCurrentUser(ACCOUNTANT);
        Result accResult = service.summarize(DEFAULT);
        assertEquals(Outcome.SUCCESS, accResult.outcome());
        assertEquals(1, accResult.snapshot().count());
        assertEquals(2, calls.get());
    }

    @Test
    void defenseInDepthDeniesResidentEvenWithPermissiveAuthorizationStub() {
        var calls = new AtomicInteger();
        SessionContext.setCurrentUser(RESIDENT);
        var service = new ResidentStatisticsServiceImpl(
                filter -> { calls.incrementAndGet(); return new ResidentStatisticsRepository.Snapshot(List.of()); },
                new AuthorizationService() {
                    @Override public boolean canAccess(Permission permission) { return true; }
                    @Override public void requirePermission(Permission permission) { }
                    @Override public boolean canAccessApartment(String apartmentCode, Permission permission) { return false; }
                    @Override public void requireApartmentPermission(String apartmentCode, Permission permission) { throw new AccessDeniedException("denied"); }
                });
        assertDeniedWithoutDaoCall(service, DEFAULT, calls);
    }

    @Test
    void authorizationExceptionMapsToDeniedWithoutCallingDao() {
        var calls = new AtomicInteger();
        var service = new ResidentStatisticsServiceImpl(
                filter -> { calls.incrementAndGet(); return new ResidentStatisticsRepository.Snapshot(List.of()); },
                new AuthorizationService() {
                    @Override public boolean canAccess(Permission permission) { throw new AccessDeniedException("denied"); }
                    @Override public void requirePermission(Permission permission) { throw new AccessDeniedException("denied"); }
                    @Override public boolean canAccessApartment(String apartmentCode, Permission permission) { return false; }
                    @Override public void requireApartmentPermission(String apartmentCode, Permission permission) { throw new AccessDeniedException("denied"); }
                });
        assertDeniedWithoutDaoCall(service, DEFAULT, calls);
    }

    @Test
    void filterMappingCoversDefaultCombinedAndAllFiveExplicitStatusesInOneDaoCall() {
        SessionContext.setCurrentUser(ADMIN);
        var seen = new AtomicReference<ResidentStatisticsRepository.Filter>();
        var calls = new AtomicInteger();
        var service = new ResidentStatisticsServiceImpl(filter -> {
            calls.incrementAndGet();
            seen.set(filter);
            var status = filter.status() == null ? ResidentStatisticsRepository.Status.THUONG_TRU : filter.status();
            return new ResidentStatisticsRepository.Snapshot(List.of(
                    new ResidentStatisticsRepository.Row(101L, "Trần A", Gender.NAM, "HK-10", "P0101", 1, status),
                    new ResidentStatisticsRepository.Row(102L, "Trần B", Gender.NU, "HK-10", "P0101", 1, status)));
        }, new RoleBasedAuthorizationService(null));

        // Null filter fails validation without touching DAO.
        Result nullFilter = service.summarize(null);
        assertEquals(Outcome.VALIDATION_ERROR, nullFilter.outcome());
        assertNull(nullFilter.snapshot());
        assertEquals(0, calls.get());

        // Default filter.
        Result def = service.summarize(DEFAULT);
        assertEquals(Outcome.SUCCESS, def.outcome());
        assertEquals(new ResidentStatisticsRepository.Filter(null, null, null, null), seen.get());
        assertEquals(2, def.snapshot().count());
        assertEquals(2, def.snapshot().residents().size());
        assertThrows(UnsupportedOperationException.class, () -> def.snapshot().residents().clear());
        assertEquals(1, calls.get());

        // Every explicit status + boundary floors + gender.
        int expectedCalls = 1;
        for (Status status : Status.values()) {
            int floor = status == Status.THUONG_TRU ? 1 : 30;
            Gender gender = status == Status.DA_MAT ? Gender.NU : Gender.NAM;
            Result res = service.summarize(new Filter("HK-10", floor, status, gender));
            expectedCalls++;
            assertEquals(Outcome.SUCCESS, res.outcome());
            assertEquals(expectedCalls, calls.get());
            assertEquals(new ResidentStatisticsRepository.Filter(
                    "HK-10", floor, ResidentStatisticsRepository.Status.valueOf(status.name()), gender), seen.get());
            assertEquals(status, res.snapshot().residents().get(0).status());
        }
    }

    @Test
    void emptyVerifiedSnapshotReturnsZeroWhileIncompleteValidationAndSqlErrorsNeverReturnZero() {
        SessionContext.setCurrentUser(ACCOUNTANT);

        // Empty verified match -> SUCCESS with count 0.
        var emptySvc = new ResidentStatisticsServiceImpl(
                filter -> new ResidentStatisticsRepository.Snapshot(List.of()),
                new RoleBasedAuthorizationService(null));
        Result empty = emptySvc.summarize(DEFAULT);
        assertEquals(Outcome.SUCCESS, empty.outcome());
        assertNotNull(empty.snapshot());
        assertEquals(0, empty.snapshot().count());
        assertTrue(empty.snapshot().residents().isEmpty());

        // IncompleteResidenceDataException -> INCOMPLETE_DATA, null snapshot.
        var incompleteSvc = new ResidentStatisticsServiceImpl(
                filter -> { throw new IncompleteResidenceDataException(); },
                new RoleBasedAuthorizationService(null));
        Result incomplete = incompleteSvc.summarize(DEFAULT);
        assertEquals(Outcome.INCOMPLETE_DATA, incomplete.outcome());
        assertNull(incomplete.snapshot());

        // Unknown household/floor (IllegalArgumentException) -> VALIDATION_ERROR, null snapshot.
        var invalidRefSvc = new ResidentStatisticsServiceImpl(
                filter -> { throw new IllegalArgumentException("Unknown household filter"); },
                new RoleBasedAuthorizationService(null));
        Result invalidRef = invalidRefSvc.summarize(new Filter("HK-UNKNOWN", null, null, null));
        assertEquals(Outcome.VALIDATION_ERROR, invalidRef.outcome());
        assertNull(invalidRef.snapshot());

        // SQLException -> SYSTEM_ERROR, null snapshot (no SQL detail exposed).
        var sqlErrSvc = new ResidentStatisticsServiceImpl(
                filter -> { throw new SQLException("SELECT * FROM users password_hash leaked"); },
                new RoleBasedAuthorizationService(null));
        Result sqlErr = sqlErrSvc.summarize(DEFAULT);
        assertEquals(Outcome.SYSTEM_ERROR, sqlErr.outcome());
        assertNull(sqlErr.snapshot());

        // Unexpected RuntimeException -> SYSTEM_ERROR, null snapshot.
        var runtimeErrSvc = new ResidentStatisticsServiceImpl(
                filter -> { throw new IllegalStateException("internal jdbc secret"); },
                new RoleBasedAuthorizationService(null));
        Result runtimeErr = runtimeErrSvc.summarize(DEFAULT);
        assertEquals(Outcome.SYSTEM_ERROR, runtimeErr.outcome());
        assertNull(runtimeErr.snapshot());
    }

    @Test
    void malformedOrDuplicateDaoSnapshotFailsClosedAsIncompleteData() {
        SessionContext.setCurrentUser(ADMIN);
        var dupRow = new ResidentStatisticsRepository.Row(
                5L, "Dup", Gender.NAM, "HK-1", "P0101", 1, ResidentStatisticsRepository.Status.THUONG_TRU);
        var nullStatusRow = new ResidentStatisticsRepository.Row(
                6L, "NoStatus", Gender.NAM, "HK-1", "P0101", 1, null);

        var dupSvc = new ResidentStatisticsServiceImpl(
                f -> new ResidentStatisticsRepository.Snapshot(List.of(dupRow, dupRow)),
                new RoleBasedAuthorizationService(null));
        assertEquals(Outcome.INCOMPLETE_DATA, dupSvc.summarize(DEFAULT).outcome());

        var nullStatusSvc = new ResidentStatisticsServiceImpl(
                f -> new ResidentStatisticsRepository.Snapshot(List.of(nullStatusRow)),
                new RoleBasedAuthorizationService(null));
        assertEquals(Outcome.INCOMPLETE_DATA, nullStatusSvc.summarize(DEFAULT).outcome());

        var nullSnapSvc = new ResidentStatisticsServiceImpl(
                f -> null, new RoleBasedAuthorizationService(null));
        assertEquals(Outcome.INCOMPLETE_DATA, nullSnapSvc.summarize(DEFAULT).outcome());
    }

    @Test
    void logoutOrSessionReplacementMidQueryDeniesResultWhileSameSessionRenameStillSucceeds() {
        var row = new ResidentStatisticsRepository.Row(
                7L, "Sensitive Name", Gender.NU, "HK-7", "P0701", 7, ResidentStatisticsRepository.Status.TAM_TRU);

        // Logout mid-query -> DENIED.
        SessionContext.setCurrentUser(ADMIN);
        var logoutMidQuery = new ResidentStatisticsServiceImpl(filter -> {
            SessionContext.clear();
            return new ResidentStatisticsRepository.Snapshot(List.of(row));
        }, new RoleBasedAuthorizationService(null));
        Result afterLogout = logoutMidQuery.summarize(DEFAULT);
        assertEquals(Outcome.DENIED, afterLogout.outcome());
        assertNull(afterLogout.snapshot());

        // Session replaced by RESIDENT mid-query -> DENIED.
        SessionContext.setCurrentUser(ADMIN);
        var swapToResident = new ResidentStatisticsServiceImpl(filter -> {
            SessionContext.setCurrentUser(RESIDENT);
            return new ResidentStatisticsRepository.Snapshot(List.of(row));
        }, new RoleBasedAuthorizationService(null));
        Result afterResidentSwap = swapToResident.summarize(DEFAULT);
        assertEquals(Outcome.DENIED, afterResidentSwap.outcome());
        assertNull(afterResidentSwap.snapshot());

        // Session replaced by another ADMIN mid-query (different sessionId) -> DENIED.
        SessionContext.setCurrentUser(ADMIN);
        var swapToOtherAdmin = new ResidentStatisticsServiceImpl(filter -> {
            SessionContext.setCurrentUser(ADMIN_TWO);
            return new ResidentStatisticsRepository.Snapshot(List.of(row));
        }, new RoleBasedAuthorizationService(null));
        Result afterAdminSwap = swapToOtherAdmin.summarize(DEFAULT);
        assertEquals(Outcome.DENIED, afterAdminSwap.outcome());
        assertNull(afterAdminSwap.snapshot());

        // Same-session profile rename (US-013 refreshCurrentUser preserves sessionId) -> SUCCESS.
        SessionContext.setCurrentUser(ADMIN);
        var sameSessionRename = new ResidentStatisticsServiceImpl(filter -> {
            assertTrue(SessionContext.refreshCurrentUser(
                    ADMIN, new Account(ADMIN.userId(), ADMIN.username(), "Admin Renamed", ADMIN.role())));
            return new ResidentStatisticsRepository.Snapshot(List.of(row));
        }, new RoleBasedAuthorizationService(null));
        Result afterRename = sameSessionRename.summarize(DEFAULT);
        assertEquals(Outcome.SUCCESS, afterRename.outcome());
        assertEquals(1, afterRename.snapshot().count());
    }

    @Test
    void concurrentRequestsReturnIndependentSnapshotsWithoutCrossContamination() throws Exception {
        SessionContext.setCurrentUser(ADMIN);
        var start = new CountDownLatch(1);
        var service = new ResidentStatisticsServiceImpl(filter -> {
            var floor = filter.floor() == null ? 1 : filter.floor();
            return new ResidentStatisticsRepository.Snapshot(List.of(
                    new ResidentStatisticsRepository.Row(floor, "Resident-" + floor, Gender.NAM,
                            "HK-" + floor, "P" + floor, floor, ResidentStatisticsRepository.Status.THUONG_TRU)));
        }, new RoleBasedAuthorizationService(null));

        var pool = Executors.newFixedThreadPool(4);
        try {
            var futures = new ArrayList<Future<Integer>>();
            for (int f = 1; f <= 12; f++) {
                int expectedFloor = f;
                futures.add(pool.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    Result r = service.summarize(new Filter(null, expectedFloor, null, null));
                    assertEquals(Outcome.SUCCESS, r.outcome());
                    assertEquals(1, r.snapshot().count());
                    return r.snapshot().residents().get(0).floor();
                }));
            }
            start.countDown();
            for (int i = 0; i < futures.size(); i++) {
                assertEquals(i + 1, futures.get(i).get(10, TimeUnit.SECONDS));
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void customSessionSupplierSupportsZeroContextAuthorizationTests() {
        var service = new ResidentStatisticsServiceImpl(
                filter -> new ResidentStatisticsRepository.Snapshot(List.of()),
                new AuthorizationService() {
                    @Override public boolean canAccess(Permission permission) { return permission == Permission.RESIDENT_PROFILE_VIEW; }
                    @Override public void requirePermission(Permission permission) {
                        if (!canAccess(permission)) { throw new AccessDeniedException("denied"); }
                    }
                    @Override public boolean canAccessApartment(String apartmentCode, Permission permission) { return false; }
                    @Override public void requireApartmentPermission(String apartmentCode, Permission permission) { throw new AccessDeniedException("denied"); }
                },
                () -> Optional.of(ADMIN),
                account -> 42L);
        Result result = service.summarize(DEFAULT);
        assertEquals(Outcome.SUCCESS, result.outcome());
        assertEquals(0, result.snapshot().count());
    }

    @Test
    void logoutBetweenAuthorizationAndPrincipalCaptureFollowedByReplacementLoginIsDenied() {
        SessionContext.setCurrentUser(ADMIN);
        var captureCount = new AtomicInteger();
        var repoCalls = new AtomicInteger();
        var service = new ResidentStatisticsServiceImpl(
                filter -> {
                    repoCalls.incrementAndGet();
                    assertTrue(SessionContext.getCurrentUser().isEmpty());
                    SessionContext.setCurrentUser(ADMIN);
                    return new ResidentStatisticsRepository.Snapshot(List.of(
                            new ResidentStatisticsRepository.Row(10L, "Synthetic", Gender.NAM, "H1", "P101", 1,
                                    ResidentStatisticsRepository.Status.THUONG_TRU)));
                },
                new RoleBasedAuthorizationService(null),
                () -> {
                    if (captureCount.incrementAndGet() == 1) {
                        SessionContext.clear();
                    }
                    return SessionContext.getCurrentUser();
                },
                SessionContext::sessionIdFor);

        Result result = service.summarize(DEFAULT);
        assertEquals(Outcome.DENIED, result.outcome());
        assertNull(result.snapshot());
    }

    @Test
    void sameAccountReplacementBetweenInitialPrincipalCaptureAndGenerationLookupIsDenied() {
        SessionContext.setCurrentUser(ADMIN);
        var repoCalls = new AtomicInteger();
        var replaced = new AtomicBoolean(false);
        var service = new ResidentStatisticsServiceImpl(
                filter -> {
                    repoCalls.incrementAndGet();
                    return new ResidentStatisticsRepository.Snapshot(List.of(
                            new ResidentStatisticsRepository.Row(12L, "Synthetic C", Gender.NAM, "H1", "P101", 1,
                                    ResidentStatisticsRepository.Status.THUONG_TRU)));
                },
                new RoleBasedAuthorizationService(null),
                SessionContext::getCurrentUser,
                actor -> {
                    if (replaced.compareAndSet(false, true)) {
                        Account distinctSameAdmin = new Account(
                                ADMIN.userId(), ADMIN.username(), "Admin One", ADMIN.role());
                        SessionContext.clear();
                        SessionContext.setCurrentUser(distinctSameAdmin);
                    }
                    return SessionContext.sessionIdFor(actor);
                });

        Result result = service.summarize(DEFAULT);
        assertEquals(Outcome.DENIED, result.outcome());
        assertNull(result.snapshot());
        assertEquals(0, repoCalls.get());
    }

    @Test
    void concurrentBarrierSessionTransitionsDuringOperationEnforceGenerationBinding() throws Exception {
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            // 1. Original session remains valid -> SUCCESS
            SessionContext.setCurrentUser(ADMIN);
            assertEquals(Outcome.SUCCESS, runWithBarrier(pool, () -> { }).outcome());

            // 2. Logout during operation -> DENIED
            SessionContext.setCurrentUser(ADMIN);
            Result logoutRes = runWithBarrier(pool, SessionContext::clear);
            assertEquals(Outcome.DENIED, logoutRes.outcome());
            assertNull(logoutRes.snapshot());

            // 3. Logout followed by replacement login with same ADMIN account -> DENIED
            SessionContext.setCurrentUser(ADMIN);
            Result sameAccountRelogin = runWithBarrier(pool, () -> {
                SessionContext.clear();
                SessionContext.setCurrentUser(ADMIN);
            });
            assertEquals(Outcome.DENIED, sameAccountRelogin.outcome());
            assertNull(sameAccountRelogin.snapshot());

            // 4. Replacement login with another account/role -> DENIED
            SessionContext.setCurrentUser(ADMIN);
            Result otherRoleRelogin = runWithBarrier(pool, () -> SessionContext.setCurrentUser(ACCOUNTANT));
            assertEquals(Outcome.DENIED, otherRoleRelogin.outcome());
            assertNull(otherRoleRelogin.snapshot());
        } finally {
            pool.shutdownNow();
        }
    }

    private static Result runWithBarrier(ExecutorService pool, Runnable sessionTransition) throws Exception {
        var enteredRepo = new CountDownLatch(1);
        var releaseRepo = new CountDownLatch(1);
        var svc = new ResidentStatisticsServiceImpl(filter -> {
            enteredRepo.countDown();
            try {
                assertTrue(releaseRepo.await(5, TimeUnit.SECONDS));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return new ResidentStatisticsRepository.Snapshot(List.of(
                    new ResidentStatisticsRepository.Row(11L, "Synthetic B", Gender.NU, "H1", "P101", 1,
                            ResidentStatisticsRepository.Status.THUONG_TRU)));
        }, new RoleBasedAuthorizationService(null));

        Future<Result> future = pool.submit(() -> svc.summarize(DEFAULT));
        assertTrue(enteredRepo.await(5, TimeUnit.SECONDS));
        sessionTransition.run();
        releaseRepo.countDown();
        return future.get(5, TimeUnit.SECONDS);
    }

    private static void assertDeniedWithoutDaoCall(ResidentStatisticsServiceImpl service, Filter filter, AtomicInteger calls) {
        int before = calls.get();
        Result result = service.summarize(filter);
        assertEquals(Outcome.DENIED, result.outcome());
        assertNull(result.snapshot());
        assertEquals(before, calls.get());
    }
}
