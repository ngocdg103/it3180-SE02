package com.bluemoon.services;

import com.bluemoon.dao.PersonalAccountRepository;
import com.bluemoon.models.*;
import com.bluemoon.models.PersonalAccountResult.Status;
import org.junit.jupiter.api.*;
import org.mindrot.jbcrypt.BCrypt;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

/** US-013 Service rules against an in-memory repository that mimics the DAO contract (commit only on success). */
class PersonalAccountServiceTest {
    static final String OLD = "old-secret";
    static final String OLD_HASH = BCrypt.hashpw(OLD, BCrypt.gensalt(4));

    /** One row; work runs on a copy that is committed only if the callback returns normally. */
    static final class Repo implements PersonalAccountRepository {
        PersonalAccountProfile row; String hash = OLD_HASH;
        int finds, transactions, commits; SQLException failWrite; RuntimeException failFind;
        CountDownLatch entered, release;
        Repo(Account a) { row = new PersonalAccountProfile(a, "ACTIVE", 5); }
        @Override public Optional<PersonalAccountProfile> find(long id) throws SQLException {
            finds++; if (failFind != null) throw failFind;
            return row.account().userId() == id ? Optional.of(row) : Optional.empty();
        }
        @Override public <T> T inTransaction(long id, long version, Work<T> work) throws SQLException {
            transactions++;
            if (entered != null) { entered.countDown(); try { release.await(5, TimeUnit.SECONDS); } catch (InterruptedException e) { throw new IllegalStateException(e); } }
            if (row.account().userId() != id) throw new Refused(Refused.Reason.MISSING);
            if (!"ACTIVE".equals(row.state())) throw new Refused(Refused.Reason.LOCKED);
            if (row.version() != version) throw new Refused(Refused.Reason.STALE);
            var pending = new PersonalAccountProfile[1]; var pendingHash = new String[]{hash};
            T result = work.apply(new LockedAccount(row, hash), new Writer() {
                public PersonalAccountProfile name(String n) throws SQLException {
                    if (failWrite != null) throw failWrite;
                    var a = row.account();
                    return pending[0] = new PersonalAccountProfile(new Account(a.userId(), a.username(), n, a.role()), row.state(), row.version() + 1);
                }
                public PersonalAccountProfile passwordHash(String h) throws SQLException {
                    if (failWrite != null) throw failWrite;
                    pendingHash[0] = h; return pending[0] = new PersonalAccountProfile(row.account(), row.state(), row.version() + 1);
                }
            });
            if (pending[0] != null) { row = pending[0]; hash = pendingHash[0]; commits++; }
            return result;
        }
    }

    Account me; Repo repo; PersonalAccountServiceImpl service;

    @BeforeEach void setUp() { login(Role.RESIDENT); }
    @AfterEach void tearDown() { SessionContext.clear(); }

    void login(Role role) {
        me = new Account(42, "resident42", "Nguyễn Văn A", role);
        SessionContext.setCurrentUser(me);
        repo = new Repo(me); service = new PersonalAccountServiceImpl(repo);
    }
    PasswordChangeForm form(String current, String next, String confirm) { return new PasswordChangeForm(5, current, next, confirm); }

    @Test void everyRoleViewsAndRenamesOnlyItsOwnAccountAndSessionGetsTheExactReturnedAccount() {
        for (var role : Role.values()) {
            login(role);
            var view = service.view();
            assertEquals(Status.SUCCESS, view.status());
            assertSame(me, view.profile().account());
            var saved = service.updateName(5, "Tên mới " + role);
            assertEquals(Status.SUCCESS, saved.status());
            assertSame(saved.profile().account(), SessionContext.getCurrentUser().orElseThrow());
            var a = saved.profile().account();
            assertEquals(List.of(42L, "resident42", role, "Tên mới " + role, 6L), List.of(a.userId(), a.username(), a.role(), a.hoTen(), saved.profile().version()));
        }
    }

    @Test void ownProfileDoesNotUseAdminAccountViewPermission() {
        var rbac = new RoleBasedAuthorizationService(null);
        assertFalse(rbac.canAccess(Permission.ACCOUNT_VIEW));
        assertEquals(Status.SUCCESS, service.view().status());
    }

    @Test void noSessionIsDeniedBeforeAnyRepositoryCall() {
        SessionContext.clear();
        assertEquals(Status.DENIED, service.view().status());
        assertEquals(Status.DENIED, service.updateName(5, "X").status());
        assertEquals(Status.DENIED, service.changePassword(form(OLD, "new-secret", "new-secret")).status());
        assertEquals(0, repo.finds + repo.transactions);
    }

    @Test void sessionWhoseIdentityOrRoleDiffersFromStoredRowIsDeniedWithoutWrite() {
        for (var forged : List.of(new Account(42, "resident42", "X", Role.ADMIN), new Account(42, "someone", "X", Role.RESIDENT))) {
            SessionContext.setCurrentUser(forged);
            assertEquals(Status.DENIED, service.view().status());
            assertEquals(Status.DENIED, service.updateName(5, "Hacked").status());
            assertEquals(Status.DENIED, service.changePassword(form(OLD, "new-secret", "new-secret")).status());
            assertSame(forged, SessionContext.getCurrentUser().orElseThrow());
        }
        assertEquals(0, repo.commits); assertEquals("Nguyễn Văn A", repo.row.account().hoTen());
        SessionContext.setCurrentUser(new Account(7, "other", "Other", Role.RESIDENT));
        assertEquals(Status.NOT_FOUND, service.view().status());
        assertEquals(Status.NOT_FOUND, service.updateName(5, "X").status());
    }

    @Test void lockedOrStaleRefusalsMapToSafeStatusesAndKeepSession() {
        assertEquals(Status.CONFLICT, service.updateName(4, "X").status());
        assertEquals(Status.CONFLICT, service.changePassword(new PasswordChangeForm(4, OLD, "new-secret", "new-secret")).status());
        repo.row = new PersonalAccountProfile(me, "LOCKED", 5);
        assertEquals(Status.DENIED, service.view().status());
        assertEquals(Status.DENIED, service.updateName(5, "X").status());
        assertEquals(Status.DENIED, service.changePassword(form(OLD, "new-secret", "new-secret")).status());
        assertSame(me, SessionContext.getCurrentUser().orElseThrow()); assertEquals(0, repo.commits);
    }

    @Test void nameBoundaries() {
        for (String bad : Arrays.asList(null, "", "   ", "x".repeat(51), "𝔸".repeat(51))) {
            var r = service.updateName(5, bad);
            assertEquals(Status.VALIDATION_ERROR, r.status()); assertTrue(r.fieldErrors().containsKey("name"));
        }
        assertEquals(0, repo.transactions);
        assertEquals(Status.SUCCESS, service.updateName(5, "x").status());
        assertEquals(Status.SUCCESS, service.updateName(6, "𝔸".repeat(50)).status());
    }

    @Test void passwordValidationIsByteAwareUntrimmedAndTouchesNothing() {
        String exact72 = " " + "密".repeat(23) + "ab"; String over73 = exact72 + "c";
        assertEquals(72, exact72.getBytes(StandardCharsets.UTF_8).length);
        Map<PasswordChangeForm, String> bad = new LinkedHashMap<>();
        bad.put(null, "form");
        bad.put(form("", "new-secret", "new-secret"), "currentPassword");
        bad.put(form(OLD, "", ""), "newPassword");
        bad.put(form(OLD, "new-secret", ""), "confirmation");
        bad.put(form(OLD, "12345", "12345"), "newPassword");
        bad.put(form(OLD, "      ", "      "), "newPassword");
        bad.put(form(OLD, over73, over73), "newPassword");
        bad.put(form(OLD, "密".repeat(25), "密".repeat(25)), "newPassword");
        bad.put(form(OLD, OLD, OLD), "newPassword");
        bad.put(form(OLD, "new-secret", "new-secret "), "confirmation");
        bad.forEach((f, field) -> {
            var r = service.changePassword(f);
            assertEquals(Status.VALIDATION_ERROR, r.status(), field);
            assertTrue(r.fieldErrors().containsKey(field), field + " " + r.fieldErrors());
        });
        // Only 5 code points but 10 UTF-16 units: still too short.
        assertEquals(Status.VALIDATION_ERROR, service.changePassword(form(OLD, "𝔸".repeat(5), "𝔸".repeat(5))).status());
        assertEquals(0, repo.transactions); assertEquals(OLD_HASH, repo.hash); assertSame(me, SessionContext.getCurrentUser().orElseThrow());
        // Whitespace is significant: " old-secret " is not the current password.
        var trimmed = service.changePassword(form(" " + OLD + " ", "new-secret", "new-secret"));
        assertTrue(trimmed.fieldErrors().containsKey("currentPassword"));
        assertEquals(Status.SIGNED_OUT, service.changePassword(form(OLD, exact72, exact72)).status());
        assertTrue(BCrypt.checkpw(exact72, repo.hash));
    }

    @Test void wrongCurrentPasswordChangesNothingAndKeepsSession() {
        var r = service.changePassword(form("wrong-secret", "new-secret", "new-secret"));
        assertEquals(Status.VALIDATION_ERROR, r.status());
        assertEquals(Set.of("currentPassword"), r.fieldErrors().keySet());
        assertEquals(OLD_HASH, repo.hash); assertEquals(5, repo.row.version()); assertEquals(0, repo.commits);
        assertSame(me, SessionContext.getCurrentUser().orElseThrow());
    }

    @Test void successfulPasswordChangeStoresCost12HashThenClearsThisProcessSession() {
        var r = service.changePassword(form(OLD, " new secret ", " new secret "));
        assertEquals(Status.SIGNED_OUT, r.status()); assertNull(r.profile());
        assertTrue(SessionContext.getCurrentUser().isEmpty());
        assertTrue(repo.hash.startsWith("$2a$12$"));
        assertTrue(BCrypt.checkpw(" new secret ", repo.hash)); assertFalse(BCrypt.checkpw("new secret", repo.hash));
        // Session gone: a late or replayed call cannot act or restore it.
        assertEquals(Status.DENIED, service.updateName(6, "Late").status());
        assertTrue(SessionContext.getCurrentUser().isEmpty());
    }

    @Test void writeOrAuditFailureIsSystemErrorWithoutLeakAndNeverPublishesOrSignsOut() {
        repo.failWrite = new SQLException("audit insert failed: password=private-secret");
        var name = service.updateName(5, "Not saved");
        var password = service.changePassword(form(OLD, "new-secret", "new-secret"));
        for (var r : List.of(name, password)) {
            assertEquals(Status.SYSTEM_ERROR, r.status());
            assertFalse(r.toString().contains("private-secret")); assertTrue(r.fieldErrors().isEmpty());
        }
        assertSame(me, SessionContext.getCurrentUser().orElseThrow());
        assertEquals(OLD_HASH, repo.hash); assertEquals("Nguyễn Văn A", repo.row.account().hoTen());
        repo.failWrite = null; repo.failFind = new IllegalStateException("jdbc:mysql://secret-host");
        assertEquals(Status.SYSTEM_ERROR, service.view().status());
    }

    @Test void logoutAndLoginWaitForAnInFlightOperationSoNoStaleSessionIsRepublished() throws Exception {
        repo.entered = new CountDownLatch(1); repo.release = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var rename = pool.submit(() -> service.updateName(5, "Renamed"));
            assertTrue(repo.entered.await(5, TimeUnit.SECONDS));
            var auth = new AuthService(new com.bluemoon.dao.AccountRepository() {
                @Override public <T> T inTransaction(String u, Work<T> w) { throw new AssertionError(); }
            });
            var logout = pool.submit(auth::logout);
            Thread.sleep(200);
            assertFalse(logout.isDone(), "logout must wait for the Auth lock");
            repo.release.countDown();
            assertEquals(Status.SUCCESS, rename.get(5, TimeUnit.SECONDS).status());
            logout.get(5, TimeUnit.SECONDS);
            assertTrue(SessionContext.getCurrentUser().isEmpty(), "logout after commit wins; rename never restores the session");
        } finally { pool.shutdownNow(); }
    }

    @Test void renamePreservesSessionIdNotifiesListenersAndRefusesIdentityOrRoleMutation() throws Exception {
        long initialSessionId = SessionContext.sessionIdFor(me);
        assertTrue(initialSessionId > 0);
        var events = new ArrayList<Optional<Account>>();
        var subscription = SessionContext.addListener(events::add);
        try {
            var saved = service.updateName(5, "Tên Đã Đổi");
            assertEquals(Status.SUCCESS, saved.status());
            var renamed = saved.profile().account();
            assertEquals(initialSessionId, SessionContext.sessionIdFor(renamed), "rename must keep the same login session id");
            assertSame(renamed, SessionContext.currentAccountForSession(initialSessionId).orElseThrow());
            assertEquals(1, events.size());
            assertSame(renamed, events.get(0).orElseThrow());

            // Identity/role mutation via refreshCurrentUser must be rejected without modifying the live session.
            assertThrows(IllegalStateException.class,
                    () -> SessionContext.refreshCurrentUser(renamed, new Account(42, "resident42", "X", Role.ADMIN)));
            assertThrows(IllegalStateException.class,
                    () -> SessionContext.refreshCurrentUser(renamed, new Account(42, "other", "X", Role.RESIDENT)));
            assertThrows(IllegalStateException.class,
                    () -> SessionContext.refreshCurrentUser(renamed, new Account(99, "resident42", "X", Role.RESIDENT)));
            assertSame(renamed, SessionContext.getCurrentUser().orElseThrow());

            // Stale expectedCurrent (e.g., after another login/logout) must not overwrite the session.
            assertFalse(SessionContext.refreshCurrentUser(me, new Account(42, "resident42", "Stale", Role.RESIDENT)));
            assertSame(renamed, SessionContext.getCurrentUser().orElseThrow());

            // Logout + re-login as the same user produces a new session id, invalidating the old session id.
            SessionContext.clear();
            assertTrue(SessionContext.currentAccountForSession(initialSessionId).isEmpty());
            SessionContext.setCurrentUser(renamed);
            long newSessionId = SessionContext.sessionIdFor(renamed);
            assertTrue(newSessionId > initialSessionId);
            assertTrue(SessionContext.currentAccountForSession(initialSessionId).isEmpty());
            assertSame(renamed, SessionContext.currentAccountForSession(newSessionId).orElseThrow());
        } finally {
            subscription.close();
        }
        int before = events.size();
        SessionContext.clear();
        assertEquals(before, events.size(), "closed subscription must stop receiving events");
    }
}
