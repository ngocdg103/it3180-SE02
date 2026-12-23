package com.bluemoon.services;

import com.bluemoon.models.Account;
import com.bluemoon.models.Role;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/** BR-20: application-wide desktop session, with no password data. */
public final class SessionContext {
    private static Account currentUser;
    private static long currentSessionId;
    private static long nextSessionId;
    private static long lifecycleEpoch;
    private static final CopyOnWriteArrayList<Consumer<Optional<Account>>> listeners = new CopyOnWriteArrayList<>();

    private SessionContext() { }

    public static synchronized Optional<Account> getCurrentUser() {
        return Optional.ofNullable(currentUser);
    }

    public static synchronized Role getCurrentRole() {
        if (currentUser == null) { throw new IllegalStateException("No authenticated session"); }
        return currentUser.role();
    }

    /**
     * Atomically captures the active local-process session id when the live session equals {@code expected};
     * returns {@code -1} otherwise. New logins/logouts advance the id; in-place profile refreshes preserve it.
     */
    public static synchronized long sessionIdFor(Account expected) {
        if (expected == null || currentUser == null || !currentUser.equals(expected)) {
            return -1L;
        }
        return currentSessionId;
    }

    /** Returns the active account only if {@code expectedSessionId} is still the live login session. */
    public static synchronized Optional<Account> currentAccountForSession(long expectedSessionId) {
        if (expectedSessionId <= 0L || currentUser == null || currentSessionId != expectedSessionId) {
            return Optional.empty();
        }
        return Optional.of(currentUser);
    }

    /**
     * US-022 F2: O(1) nonblocking commit-admission linearization point.
     * Verifies original login generation, principal identity, and required role in memory ONLY,
     * then immediately releases {@code SessionContext.class} before any JDBC commit/rollback or listener I/O.
     */
    public static synchronized boolean admitCommit(long expectedSessionId, Account expectedActor, Role requiredRole) {
        if (expectedSessionId <= 0L || expectedActor == null || requiredRole == null
                || currentUser == null || currentSessionId != expectedSessionId) {
            return false;
        }
        return currentUser.userId() == expectedActor.userId()
                && currentUser.username().equals(expectedActor.username())
                && currentUser.role() == expectedActor.role()
                && currentUser.role() == requiredRole;
    }

    /** Subscribes to session lifecycle/profile updates. Close the returned handle to unsubscribe. */
    public static AutoCloseable addListener(Consumer<Optional<Account>> listener) {
        Objects.requireNonNull(listener);
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    static void setCurrentUser(Account account) {
        Optional<Account> snapshot;
        synchronized (SessionContext.class) {
            currentUser = account;
            currentSessionId = account == null ? 0L : ++nextSessionId;
            lifecycleEpoch++;
            snapshot = Optional.ofNullable(currentUser);
        }
        notifyListeners(snapshot);
    }

    /** US-022 F1: clears session and returns the monotonic lifecycle epoch outside listener dispatch. */
    static long clearAndGetEpoch() {
        long epoch;
        synchronized (SessionContext.class) {
            currentUser = null;
            currentSessionId = 0L;
            epoch = ++lifecycleEpoch;
        }
        notifyListeners(Optional.empty());
        return epoch;
    }

    /**
     * US-022 F1: publishes login ONLY if no concurrent logout/login advanced {@code lifecycleEpoch}.
     * Listener dispatch runs outside {@code SessionContext.class} and {@code AuthService.AUTH_LOCK}.
     */
    static boolean publishLoginIfUnchanged(long expectedEpoch, Account account) {
        if (account == null) { return false; }
        synchronized (SessionContext.class) {
            if (lifecycleEpoch != expectedEpoch) {
                return false;
            }
            currentUser = account;
            currentSessionId = ++nextSessionId;
            lifecycleEpoch++;
        }
        notifyListeners(Optional.of(account));
        return true;
    }

    /**
     * Publishes an updated Account snapshot for the same active session after a committed own-profile update.
     * Preserves the session id and refuses stale/cleared sessions or identity/role changes.
     */
    static boolean refreshCurrentUser(Account expectedCurrent, Account updated) {
        Optional<Account> snapshot;
        synchronized (SessionContext.class) {
            if (expectedCurrent == null || updated == null || currentUser != expectedCurrent) {
                return false;
            }
            if (currentUser.userId() != updated.userId()
                    || !currentUser.username().equals(updated.username())
                    || currentUser.role() != updated.role()) {
                throw new IllegalStateException("Profile refresh cannot change account identity or role");
            }
            currentUser = updated;
            snapshot = Optional.of(updated);
        }
        notifyListeners(snapshot);
        return true;
    }

    static void clear() {
        synchronized (SessionContext.class) {
            currentUser = null;
            currentSessionId = 0L;
            lifecycleEpoch++;
        }
        notifyListeners(Optional.empty());
    }

    private static void notifyListeners(Optional<Account> snapshot) {
        for (var listener : listeners) {
            try {
                listener.accept(snapshot);
            } catch (RuntimeException ignored) {
                // Observer errors must not break post-commit session publication.
            }
        }
    }
}
