package com.bluemoon.services;

import com.bluemoon.dao.FeeRateAnnouncementRepository;
import com.bluemoon.models.Account;
import com.bluemoon.models.ChargeMethod;
import com.bluemoon.models.FeeRateAnnouncementView;
import com.bluemoon.models.Permission;
import com.bluemoon.models.Role;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class FeeRateAnnouncementServiceTest {

    private static final FeeRateAnnouncementView SAMPLE_INITIAL = new FeeRateAnnouncementView(
            1L, 10L, "PHI_DV", "Phi dich vu chung cu", ChargeMethod.THEO_DIEN_TICH,
            null, new BigDecimal("7000.00"), LocalDate.of(2026, 1, 1),
            "Ap dung ban dau", Instant.parse("2025-12-20T08:00:00Z")
    );

    private static final FeeRateAnnouncementView SAMPLE_UPDATE = new FeeRateAnnouncementView(
            2L, 11L, "PHI_DV", "Phi dich vu chung cu", ChargeMethod.THEO_DIEN_TICH,
            new BigDecimal("7000.00"), new BigDecimal("8500.00"), LocalDate.of(2026, 5, 1),
            "Dieu chinh gia 2026", Instant.parse("2026-04-01T09:30:00Z")
    );

    @AfterEach
    void clearSession() {
        SessionContext.clear();
    }

    @Test
    void residentAccountantAdminCanListAndGetAnnouncements() {
        var repo = new StubRepo(List.of(SAMPLE_UPDATE, SAMPLE_INITIAL));
        var auth = new RoleBasedAuthorizationService(null);
        var service = new FeeRateAnnouncementServiceImpl(repo, auth);

        for (Role role : List.of(Role.RESIDENT, Role.ACCOUNTANT, Role.ADMIN)) {
            SessionContext.setCurrentUser(new Account(100L, role.name().toLowerCase(), "User " + role, role));

            var listRes = service.listAnnouncements();
            assertEquals(FeeRateAnnouncementResult.Status.SUCCESS, listRes.status(), "list failed for " + role);
            assertEquals(2, listRes.data().orElseThrow().size());
            assertEquals(2L, listRes.data().orElseThrow().get(0).announcementId());
            assertNull(listRes.data().orElseThrow().get(1).oldRate());

            var detailRes = service.getAnnouncement(2L);
            assertEquals(FeeRateAnnouncementResult.Status.SUCCESS, detailRes.status(), "detail failed for " + role);
            assertEquals(new BigDecimal("7000.00"), detailRes.data().orElseThrow().oldRate());
            assertEquals(new BigDecimal("8500.00"), detailRes.data().orElseThrow().newRate());
        }
    }

    @Test
    void unauthenticatedCallerDeniedWithZeroRepositoryAccess() {
        var repo = new StubRepo(List.of(SAMPLE_INITIAL));
        var service = new FeeRateAnnouncementServiceImpl(repo, new RoleBasedAuthorizationService(null));

        SessionContext.clear();
        assertEquals(FeeRateAnnouncementResult.Status.DENIED, service.listAnnouncements().status());
        assertEquals(FeeRateAnnouncementResult.Status.DENIED, service.getAnnouncement(1L).status());
        assertEquals(0, repo.calls.get());
    }

    @Test
    void sessionInvalidationDuringReadFailsClosed() {
        SessionContext.setCurrentUser(new Account(10L, "res1", "Resident", Role.RESIDENT));
        FeeRateAnnouncementRepository logoutDuringRead = new FeeRateAnnouncementRepository() {
            @Override public List<FeeRateAnnouncementView> listAll() { SessionContext.clear(); return List.of(SAMPLE_INITIAL); }
            @Override public Optional<FeeRateAnnouncementView> findById(long id) { SessionContext.clear(); return Optional.of(SAMPLE_INITIAL); }
        };
        var service = new FeeRateAnnouncementServiceImpl(logoutDuringRead, new RoleBasedAuthorizationService(null));

        assertEquals(FeeRateAnnouncementResult.Status.DENIED, service.listAnnouncements().status());
        SessionContext.setCurrentUser(new Account(10L, "res1", "Resident", Role.RESIDENT));
        assertEquals(FeeRateAnnouncementResult.Status.DENIED, service.getAnnouncement(1L).status());
    }

    @Test
    void getAnnouncementValidatesIdAndHandlesNotFound() {
        SessionContext.setCurrentUser(new Account(10L, "res1", "Resident", Role.RESIDENT));
        var repo = new StubRepo(List.of(SAMPLE_INITIAL));
        var service = new FeeRateAnnouncementServiceImpl(repo, new RoleBasedAuthorizationService(null));

        assertEquals(FeeRateAnnouncementResult.Status.VALIDATION_ERROR, service.getAnnouncement(0L).status());
        assertEquals(FeeRateAnnouncementResult.Status.VALIDATION_ERROR, service.getAnnouncement(-5L).status());
        assertEquals(0, repo.calls.get());

        assertEquals(FeeRateAnnouncementResult.Status.NOT_FOUND, service.getAnnouncement(999L).status());
        assertEquals(1, repo.calls.get());
    }

    @Test
    void exportPermissionRestrictedToAdminAndAccountant() {
        var auth = new RoleBasedAuthorizationService(null);

        SessionContext.setCurrentUser(new Account(1L, "res", "Res", Role.RESIDENT));
        assertTrue(auth.canAccess(Permission.RATE_ANNOUNCEMENT_VIEW));
        assertFalse(auth.canAccess(Permission.RATE_ANNOUNCEMENT_EXPORT));

        SessionContext.setCurrentUser(new Account(2L, "acc", "Acc", Role.ACCOUNTANT));
        assertTrue(auth.canAccess(Permission.RATE_ANNOUNCEMENT_VIEW));
        assertTrue(auth.canAccess(Permission.RATE_ANNOUNCEMENT_EXPORT));

        SessionContext.setCurrentUser(new Account(3L, "adm", "Adm", Role.ADMIN));
        assertTrue(auth.canAccess(Permission.RATE_ANNOUNCEMENT_VIEW));
        assertTrue(auth.canAccess(Permission.RATE_ANNOUNCEMENT_EXPORT));
    }

    @Test
    void repositoryFailureReturnsSystemError() {
        SessionContext.setCurrentUser(new Account(1L, "res", "Res", Role.RESIDENT));
        FeeRateAnnouncementRepository failing = new FeeRateAnnouncementRepository() {
            @Override public List<FeeRateAnnouncementView> listAll() { throw new IllegalStateException("db down"); }
            @Override public Optional<FeeRateAnnouncementView> findById(long id) { throw new IllegalStateException("db down"); }
        };
        var service = new FeeRateAnnouncementServiceImpl(failing, new RoleBasedAuthorizationService(null));

        assertEquals(FeeRateAnnouncementResult.Status.SYSTEM_ERROR, service.listAnnouncements().status());
        assertEquals(FeeRateAnnouncementResult.Status.SYSTEM_ERROR, service.getAnnouncement(1L).status());
    }

    @Test
    void busyErrorMappingPreservesMysql1205And1213DirectAndWrapped() {
        SessionContext.setCurrentUser(new Account(1L, "res", "Res", Role.RESIDENT));
        var auth = new RoleBasedAuthorizationService(null);

        for (SQLException ex : List.of(
                new SQLException("Lock wait timeout", "41000", 1205),
                new SQLException("Deadlock found", "40001", 1213),
                new SQLException("Wrapped timeout", "HY000", 0, new SQLException("inner", "41000", 1205))
        )) {
            FeeRateAnnouncementRepository busyRepo = new FeeRateAnnouncementRepository() {
                @Override public List<FeeRateAnnouncementView> listAll() throws SQLException { throw ex; }
                @Override public Optional<FeeRateAnnouncementView> findById(long id) throws SQLException { throw ex; }
            };
            var service = new FeeRateAnnouncementServiceImpl(busyRepo, auth);
            var listRes = service.listAnnouncements();
            var detailRes = service.getAnnouncement(1L);
            assertEquals(FeeRateAnnouncementResult.Status.BUSY, listRes.status());
            assertEquals(FeeRateAnnouncementResult.Status.BUSY, detailRes.status());
            assertTrue(listRes.message().contains("bận"));
        }

        // Deep nextException chain (depth 2+) and cycle protection must remain BUSY.
        for (int vendor : new int[]{1205, 1213}) {
            SQLException root = new SQLException("outer", "HY000", 0);
            SQLException middle = new SQLException("middle", "HY000", 0);
            SQLException leaf = new SQLException("lock conflict", "40001", vendor);
            middle.setNextException(leaf);
            root.setNextException(middle);
            FeeRateAnnouncementRepository deepBusyRepo = new FeeRateAnnouncementRepository() {
                @Override public List<FeeRateAnnouncementView> listAll() throws SQLException { throw root; }
                @Override public Optional<FeeRateAnnouncementView> findById(long id) throws SQLException { throw root; }
            };
            var service = new FeeRateAnnouncementServiceImpl(deepBusyRepo, auth);
            assertEquals(FeeRateAnnouncementResult.Status.BUSY, service.listAnnouncements().status());
            assertEquals(FeeRateAnnouncementResult.Status.BUSY, service.getAnnouncement(1L).status());
        }

        // Unrelated SQL errors must remain SYSTEM_ERROR even when deeply chained.
        SQLException nonBusyRoot = new SQLException("outer", "HY000", 0);
        SQLException nonBusyLeaf = new SQLException("duplicate", "23000", 1062);
        nonBusyRoot.setNextException(nonBusyLeaf);
        assertFalse(FeeRateAnnouncementServiceImpl.isBusy(nonBusyRoot));
        // Self-referential cause/suppressed must terminate cleanly.
        RuntimeException cyclicA = new RuntimeException("a");
        RuntimeException cyclicB = new RuntimeException("b", cyclicA);
        cyclicA.addSuppressed(cyclicB);
        assertFalse(FeeRateAnnouncementServiceImpl.isBusy(cyclicA));
    }

    @Test
    void sameAccountReplacementDuringReadFailsClosedWithoutHoldingSessionLock() throws Exception {
        Account original = new Account(10L, "res1", "Resident", Role.RESIDENT);
        SessionContext.setCurrentUser(original);
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch proceed = new CountDownLatch(1);

        FeeRateAnnouncementRepository blockingRepo = new FeeRateAnnouncementRepository() {
            @Override public List<FeeRateAnnouncementView> listAll() {
                entered.countDown();
                try {
                    assertTrue(proceed.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return List.of(SAMPLE_INITIAL);
            }
            @Override public Optional<FeeRateAnnouncementView> findById(long id) {
                return Optional.of(SAMPLE_INITIAL);
            }
        };
        var service = new FeeRateAnnouncementServiceImpl(blockingRepo, new RoleBasedAuthorizationService(null));

        ExecutorService exec = Executors.newSingleThreadExecutor();
        try {
            Future<FeeRateAnnouncementResult<List<FeeRateAnnouncementView>>> future =
                    exec.submit(service::listAnnouncements);
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            // Must succeed immediately (proves SessionContext lock is NOT held during repository I/O).
            SessionContext.setCurrentUser(new Account(10L, "res1", "Resident", Role.RESIDENT));
            proceed.countDown();

            var result = future.get(5, TimeUnit.SECONDS);
            assertEquals(FeeRateAnnouncementResult.Status.DENIED, result.status());
            assertTrue(result.message().contains("Phiên đăng nhập"));
        } finally {
            exec.shutdownNow();
        }
    }

    private static final class StubRepo implements FeeRateAnnouncementRepository {
        private final List<FeeRateAnnouncementView> items;
        final AtomicInteger calls = new AtomicInteger();

        StubRepo(List<FeeRateAnnouncementView> items) {
            this.items = items;
        }

        @Override
        public List<FeeRateAnnouncementView> listAll() {
            calls.incrementAndGet();
            return items;
        }

        @Override
        public Optional<FeeRateAnnouncementView> findById(long announcementId) {
            calls.incrementAndGet();
            return items.stream().filter(v -> v.announcementId() == announcementId).findFirst();
        }
    }
}
