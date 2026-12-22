package com.bluemoon.services;

import com.bluemoon.models.Account;
import com.bluemoon.models.Role;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** US-022 F2 deterministic tests for nonblocking commit-admission protocol (Eng-S1). */
class SessionCommitAdmissionTest {
    private static final Account ADMIN = new Account(1L, "admin", "Admin", Role.ADMIN);
    private static final Account ACCOUNTANT = new Account(2L, "acc", "Accountant", Role.ACCOUNTANT);

    @AfterEach
    void clear() {
        SessionContext.clear();
    }

    @Test
    void admitCommitSucceedsForLiveGenerationAndFailsAfterLogoutOrReloginOrRoleChange() {
        SessionContext.setCurrentUser(ADMIN);
        long gen1 = SessionContext.sessionIdFor(ADMIN);
        assertTrue(gen1 > 0);
        assertTrue(SessionContext.admitCommit(gen1, ADMIN, Role.ADMIN));
        assertFalse(SessionContext.admitCommit(gen1, ADMIN, Role.ACCOUNTANT));

        // Logout before admission -> DENIED
        SessionContext.clear();
        assertFalse(SessionContext.admitCommit(gen1, ADMIN, Role.ADMIN));

        // Relogin same user (new generation g -> g+1) -> old generation DENIED
        SessionContext.setCurrentUser(ADMIN);
        long gen2 = SessionContext.sessionIdFor(ADMIN);
        assertNotEquals(gen1, gen2);
        assertFalse(SessionContext.admitCommit(gen1, ADMIN, Role.ADMIN));
        assertTrue(SessionContext.admitCommit(gen2, ADMIN, Role.ADMIN));

        // Role/principal change -> old generation DENIED
        SessionContext.setCurrentUser(ACCOUNTANT);
        assertFalse(SessionContext.admitCommit(gen2, ADMIN, Role.ADMIN));
    }

    @Test
    void clearAndGettersRemainNonblockingWhileJdbcCommitIsDelayedOutsideSessionLock() throws Exception {
        SessionContext.setCurrentUser(ADMIN);
        long gen = SessionContext.sessionIdFor(ADMIN);
        var commitEntered = new CountDownLatch(1);
        var releaseCommit = new CountDownLatch(1);
        var admitted = new AtomicBoolean(false);
        var pool = Executors.newSingleThreadExecutor();
        try {
            var worker = pool.submit(() -> {
                if (SessionContext.admitCommit(gen, ADMIN, Role.ADMIN)) {
                    admitted.set(true);
                    commitEntered.countDown();
                    // Simulated delayed JDBC connection.commit() OUTSIDE SessionContext.class
                    releaseCommit.await(5, TimeUnit.SECONDS);
                }
                return null;
            });
            assertTrue(commitEntered.await(2, TimeUnit.SECONDS));
            assertTrue(admitted.get());

            // Must complete immediately without waiting for releaseCommit!
            assertTrue(SessionContext.getCurrentUser().isPresent());
            SessionContext.clear();
            assertTrue(SessionContext.getCurrentUser().isEmpty());
            assertTrue(SessionContext.currentAccountForSession(gen).isEmpty());

            releaseCommit.countDown();
            worker.get(2, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void authServiceLogoutCompletesImmediatelyWhileAuthLockIsHeld() throws Exception {
        SessionContext.setCurrentUser(ADMIN);
        long gen = SessionContext.sessionIdFor(ADMIN);
        var lockHeld = new CountDownLatch(1);
        var releaseLock = new CountDownLatch(1);
        var pool = Executors.newSingleThreadExecutor();
        try {
            var holder = pool.submit(() -> {
                synchronized (AuthService.AUTH_LOCK) {
                    lockHeld.countDown();
                    releaseLock.await(5, TimeUnit.SECONDS);
                }
                return null;
            });
            assertTrue(lockHeld.await(2, TimeUnit.SECONDS));

            // AuthService.logout() must NOT block on AUTH_LOCK!
            var auth = new AuthService(new com.bluemoon.dao.AccountRepository() {
                @Override public <T> T inTransaction(String u, Work<T> w) { return null; }
            });
            auth.logout();
            assertTrue(SessionContext.getCurrentUser().isEmpty());
            assertFalse(SessionContext.admitCommit(gen, ADMIN, Role.ADMIN));

            releaseLock.countDown();
            holder.get(2, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void inFlightLoginCannotResurrectSessionAfterConcurrentLogout() throws Exception {
        var loginEntered = new CountDownLatch(1);
        var releaseLogin = new CountDownLatch(1);
        String hash = org.mindrot.jbcrypt.BCrypt.hashpw("secret123", org.mindrot.jbcrypt.BCrypt.gensalt(4));
        var stored = new com.bluemoon.dao.AccountRepository.StoredAccount(
                ADMIN, hash, com.bluemoon.dao.AccountRepository.State.ACTIVE, 0, null);
        var repo = new com.bluemoon.dao.AccountRepository() {
            @Override
            public <T> T inTransaction(String u, Work<T> w) throws java.sql.SQLException {
                loginEntered.countDown();
                try { releaseLogin.await(5, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                return w.apply(java.util.Optional.of(stored), (id, st, f, l) -> { });
            }
        };
        var auth = new AuthService(repo);
        var pool = Executors.newSingleThreadExecutor();
        try {
            var loginFuture = pool.submit(() -> auth.login("admin", "secret123"));
            assertTrue(loginEntered.await(2, TimeUnit.SECONDS));

            // Concurrent logout while login is in flight
            auth.logout();
            assertTrue(SessionContext.getCurrentUser().isEmpty());

            // Let in-flight login finish: it MUST NOT resurrect the session!
            releaseLogin.countDown();
            var res = loginFuture.get(2, TimeUnit.SECONDS);
            assertFalse(res.isSuccess());
            assertTrue(SessionContext.getCurrentUser().isEmpty());

            // Legitimate login initiated AFTER logout succeeds normally
            var quickAuth = new AuthService(new com.bluemoon.dao.AccountRepository() {
                @Override
                public <T> T inTransaction(String u, Work<T> w) throws java.sql.SQLException {
                    return w.apply(java.util.Optional.of(stored), (id, st, f, l) -> { });
                }
            });
            assertTrue(quickAuth.login("admin", "secret123").isSuccess());
            assertTrue(SessionContext.getCurrentUser().isPresent());
        } finally {
            pool.shutdownNow();
        }
    }
}
