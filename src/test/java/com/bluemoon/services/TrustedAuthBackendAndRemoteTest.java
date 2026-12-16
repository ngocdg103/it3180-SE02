package com.bluemoon.services;

import com.bluemoon.auth.ExportScopeBridge;
import com.bluemoon.auth.TrustedAuthHttpClient;
import com.bluemoon.auth.TrustedAuthHttpServer;
import com.bluemoon.auth.TrustedAuthRepository;
import com.bluemoon.auth.TrustedAuthWire;
import com.bluemoon.dao.AccountRepository.State;
import com.bluemoon.models.Account;
import com.bluemoon.models.AuditAction;
import com.bluemoon.models.AuditEntry;
import com.bluemoon.models.PasswordChangeForm;
import com.bluemoon.models.Permission;
import com.bluemoon.models.PersonalAccountProfile;
import com.bluemoon.models.PersonalAccountResult;
import com.bluemoon.models.PersonalAccountResult.Status;
import com.bluemoon.models.Role;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mindrot.jbcrypt.BCrypt;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Independent Dev-3 unit + verified-HTTPS integration tests for contract #90:
 * trusted backend Auth/Own-Account services, HTTPS codec/handlers, remote desktop adapters,
 * session/logout/relogin, RBAC, core-vs-export separation, concurrency, and stale-callback fencing.
 */
class TrustedAuthBackendAndRemoteTest {
    private static SSLContext testSsl;

    @BeforeAll
    static void generateLoopbackTls(@TempDir Path tempDir) throws Exception {
        testSsl = createLoopbackSslContext(tempDir);
    }

    @AfterEach
    void clearSession() {
        SessionContext.clear();
    }

    static SSLContext createLoopbackSslContext(Path tempDir) throws Exception {
        Path p12 = tempDir.resolve("loopback.p12");
        String keytool = Path.of(System.getProperty("java.home"), "bin", "keytool").toString();
        var proc = new ProcessBuilder(
                keytool, "-genkeypair", "-alias", "bluemoon-test",
                "-keyalg", "RSA", "-keysize", "2048", "-validity", "2",
                "-storetype", "PKCS12", "-keystore", p12.toString(),
                "-storepass", "testpass", "-keypass", "testpass",
                "-dname", "CN=127.0.0.1", "-ext", "SAN=IP:127.0.0.1,DNS:localhost")
                .redirectErrorStream(true)
                .start();
        String out = new String(proc.getInputStream().readAllBytes());
        assertEquals(0, proc.waitFor(), "keytool failed: " + out);

        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(p12)) {
            ks.load(in, "testpass".toCharArray());
        }
        var kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(ks, "testpass".toCharArray());
        var tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(ks);
        var ssl = SSLContext.getInstance("TLS");
        ssl.init(kmf.getKeyManagers(), tmf.getTrustManagers(), null);
        return ssl;
    }

    @Test
    void wireCodecAndHttpsRejectForgedSecurityFieldsAndInvalidEndpoints() throws Exception {
        // Wire unit checks
        byte[] encoded = TrustedAuthWire.encode(Map.of("username", "admin", "password", "secret"));
        assertEquals(Map.of("username", "admin", "password", "secret"),
                TrustedAuthWire.decode(new ByteArrayInputStream(encoded), 1024));
        assertThrows(IOException.class, () -> TrustedAuthWire.decode(new ByteArrayInputStream(encoded), 10));
        byte[] badVersion = encoded.clone();
        badVersion[3] = 2;
        assertThrows(IOException.class, () -> TrustedAuthWire.decode(new ByteArrayInputStream(badVersion), 1024));
        byte[] trailing = new byte[encoded.length + 1];
        System.arraycopy(encoded, 0, trailing, 0, encoded.length);
        assertThrows(IOException.class, () -> TrustedAuthWire.decode(new ByteArrayInputStream(trailing), 1024));

        // Non-HTTPS or URI with query/userInfo rejected by desktop client
        assertThrows(IllegalArgumentException.class,
                () -> new TrustedAuthHttpClient(URI.create("http://127.0.0.1:8443"), testSsl));
        assertThrows(IllegalArgumentException.class,
                () -> new TrustedAuthHttpClient(URI.create("https://user:pass@127.0.0.1:8443"), testSsl));
        assertThrows(IllegalArgumentException.class,
                () -> new TrustedAuthHttpClient(URI.create("https://127.0.0.1:8443?token=abc"), testSsl));

        var repo = new InMemoryTrustedAuthRepo();
        repo.addUser(1L, "admin01", "Nguyen Van Admin", Role.ADMIN, "Admin@123");
        var backend = new TrustedAuthBackendService(repo, ExportScopeBridge.NO_OP, UUID.randomUUID().toString());
        try (var server = new TrustedAuthHttpServer(new InetSocketAddress("127.0.0.1", 0), testSsl, backend)) {
            server.start();
            URI base = URI.create("https://127.0.0.1:" + server.port());
            var rawHttp = HttpClient.newBuilder().sslContext(testSsl).build();

            // Forged role/actorId/owner/sessionId fields MUST be rejected on login, PATCH, and password endpoints
            var forgedLogin = rawSend(rawHttp, base, "POST", "/auth/session", null,
                    Map.of("username", "admin01", "password", "Admin@123", "role", "ADMIN"));
            assertEquals(400, forgedLogin.statusCode());
            var forgedBody = decode(forgedLogin);
            assertEquals("VALIDATION_ERROR", forgedBody.get("status"));
            assertNull(forgedBody.get("token"));

            var login = backend.login("admin01", "Admin@123");
            assertTrue(login.authResult().isSuccess());

            for (String forbidden : List.of("actorId", "owner", "role", "status", "sessionId", "loginId")) {
                var forgedPatch = rawSend(rawHttp, base, "PATCH", "/account/me", login.bearerToken(),
                        Map.of("expectedVersion", "0", "name", "Valid Name", forbidden, "999"));
                assertEquals(400, forgedPatch.statusCode(), "Expected 400 for forged field: " + forbidden);
                assertEquals("VALIDATION_ERROR", decode(forgedPatch).get("status"));

                var forgedPw = rawSend(rawHttp, base, "POST", "/account/me/password", login.bearerToken(),
                        Map.of("expectedVersion", "0", "currentPassword", "Admin@123",
                                "newPassword", "NewPass@123", "confirmation", "NewPass@123", forbidden, "1"));
                assertEquals(400, forgedPw.statusCode(), "Expected 400 for forged field: " + forbidden);
                assertEquals("VALIDATION_ERROR", decode(forgedPw).get("status"));
            }

            // Unknown route returns 404
            var notFound = rawSend(rawHttp, base, "GET", "/auth/verify-password", login.bearerToken(), null);
            assertEquals(404, notFound.statusCode());
        }
    }

    @Test
    void threeRoleLoginLockoutParityAndNoJdbcFallbackOverHttps() throws Exception {
        var repo = new InMemoryTrustedAuthRepo();
        repo.addUser(1L, "admin01", "Admin One", Role.ADMIN, "Admin@123");
        repo.addUser(2L, "ketoan01", "Accountant One", Role.ACCOUNTANT, "Acc@12345");
        repo.addUser(3L, "cudan01", "Resident One", Role.RESIDENT, "Res@12345");
        repo.addAdminLockedUser(4L, "locked01", "Locked Admin", Role.RESIDENT, "Lock@1234");

        var clock = new MutableClock(Instant.parse("2026-12-16T10:00:00Z"));
        var backend = new TrustedAuthBackendService(repo, ExportScopeBridge.NO_OP, UUID.randomUUID().toString(), clock);

        try (var server = new TrustedAuthHttpServer(new InetSocketAddress("127.0.0.1", 0), testSsl, backend)) {
            server.start();
            var client = new TrustedAuthHttpClient(URI.create("https://127.0.0.1:" + server.port()), testSsl);
            var remoteAuth = new RemoteAuthenticationService(client);

            // All 3 roles log in cleanly; only SHA-256 token digest is persisted (never raw bearer)
            for (String[] creds : List.of(
                    new String[]{"admin01", "Admin@123", "ADMIN"},
                    new String[]{"ketoan01", "Acc@12345", "ACCOUNTANT"},
                    new String[]{"cudan01", "Res@12345", "RESIDENT"})) {
                AuthResult res = remoteAuth.login(creds[0], creds[1]);
                assertTrue(res.isSuccess(), "Expected login success for " + creds[0]);
                assertEquals(Role.valueOf(creds[2]), res.account().orElseThrow().role());
                assertEquals(res.account(), remoteAuth.currentUser());
            }
            // Verify raw bearer is never stored as key in repo
            String activeRawBearer = remoteAuth.captureActiveSession().bearerToken();
            assertFalse(repo.sessions.containsKey(activeRawBearer));
            assertTrue(repo.sessions.containsKey(TrustedAuthWire.sha256Hex(activeRawBearer)));

            // Fresh failed login attempt clears/revokes initiating process's prior core session
            AuthResult badAttempt = remoteAuth.login("cudan01", "WrongPass1");
            assertEquals(AuthStatus.INVALID_CREDENTIALS, badAttempt.status());
            assertTrue(remoteAuth.currentUser().isEmpty());
            assertFalse(repo.sessions.get(TrustedAuthWire.sha256Hex(activeRawBearer)).active());

            // 6th consecutive wrong password locks for 5 minutes; 7th does not extend deadline
            for (int i = 2; i <= 5; i++) {
                assertEquals(AuthStatus.INVALID_CREDENTIALS, remoteAuth.login("cudan01", "WrongPass" + i).status());
            }
            AuthResult locked = remoteAuth.login("cudan01", "WrongPass6");
            assertEquals(AuthStatus.ACCOUNT_LOCKED, locked.status());
            Instant lockDeadline = repo.users.get("cudan01").lockedUntil();
            assertEquals(clock.instant().plus(Duration.ofMinutes(5)), lockDeadline);

            clock.advance(Duration.ofMinutes(2));
            assertEquals(AuthStatus.ACCOUNT_LOCKED, remoteAuth.login("cudan01", "Res@12345").status());
            assertEquals(lockDeadline, repo.users.get("cudan01").lockedUntil(), "Locked attempt must not extend deadline");

            // After 5m expiry, valid login succeeds and resets failures to 0
            clock.advance(Duration.ofMinutes(3));
            assertTrue(remoteAuth.login("cudan01", "Res@12345").isSuccess());
            assertEquals(0, repo.users.get("cudan01").failedAttempts());

            // Administrative lock (lockedUntil == null) never auto-unlocks
            clock.advance(Duration.ofDays(30));
            assertEquals(AuthStatus.ACCOUNT_LOCKED, remoteAuth.login("locked01", "Lock@1234").status());

            // Unknown user returns INVALID_CREDENTIALS
            assertEquals(AuthStatus.INVALID_CREDENTIALS, remoteAuth.login("nobody99", "SomePass1").status());
        }

        // Backend stopped -> HTTPS fails -> SYSTEM_ERROR with ZERO JDBC fallback and empty SessionContext
        var offlineClient = new TrustedAuthHttpClient(URI.create("https://127.0.0.1:1"), testSsl,
                Duration.ofMillis(500), Duration.ofSeconds(2));
        var offlineAuth = new RemoteAuthenticationService(offlineClient);
        AuthResult offline = offlineAuth.login("admin01", "Admin@123");
        assertEquals(AuthStatus.SYSTEM_ERROR, offline.status());
        assertTrue(SessionContext.getCurrentUser().isEmpty());
    }

    @Test
    void us013ThreeRoleProfileAndPasswordWithPerProcessSignOutAndExportStampSeparation() throws Exception {
        var repo = new InMemoryTrustedAuthRepo();
        repo.addUser(10L, "admin10", "Nguyen Van A", Role.ADMIN, "OldPass@123");
        repo.addUser(11L, "cudan11", "Tran Thi B", Role.RESIDENT, "ResPass@123");

        var revokedExportLogins = new ArrayList<String>();
        var passwordCommittedActors = new ArrayList<Long>();
        ExportScopeBridge bridge = new ExportScopeBridge() {
            @Override public void onCoreLogout(String loginId) { revokedExportLogins.add(loginId); }
            @Override public void onPasswordCommitted(long actorUserId, String initiatingLoginId) {
                passwordCommittedActors.add(actorUserId);
            }
        };

        String epoch = UUID.randomUUID().toString();
        var backend = new TrustedAuthBackendService(repo, bridge, epoch);
        try (var server = new TrustedAuthHttpServer(new InetSocketAddress("127.0.0.1", 0), testSsl, backend)) {
            server.start();
            var client = new TrustedAuthHttpClient(URI.create("https://127.0.0.1:" + server.port()), testSsl);
            var auth = new RemoteAuthenticationService(client);
            var accountSvc = new RemotePersonalAccountService(client, auth);

            // 1) Two desktop processes log in as admin10 simultaneously (no global single-login overwrite)
            var process2Login = backend.login("admin10", "OldPass@123");
            assertTrue(process2Login.authResult().isSuccess());
            String oldExportStamp = backend.authorizeExportScope(process2Login.bearerToken()).authority().credentialStamp();

            assertTrue(auth.login("admin10", "OldPass@123").isSuccess());
            long process1SessionId = SessionContext.sessionIdFor(SessionContext.getCurrentUser().orElseThrow());

            // 2) View & update name preserves local sessionId and writes redacted server-actor audit
            PersonalAccountResult viewed = accountSvc.view();
            assertEquals(Status.SUCCESS, viewed.status());
            assertEquals(0L, viewed.profile().version());

            PersonalAccountResult renamed = accountSvc.updateName(0L, "Le Minh Cuong");
            assertEquals(Status.SUCCESS, renamed.status());
            assertEquals(1L, renamed.profile().version());
            assertEquals("Le Minh Cuong", SessionContext.getCurrentUser().orElseThrow().hoTen());
            assertEquals(process1SessionId, SessionContext.sessionIdFor(SessionContext.getCurrentUser().orElseThrow()));
            assertEquals(1, repo.audits.size());
            assertEquals(AuditAction.ACCOUNT_PROFILE_UPDATE, repo.audits.get(0).action());
            assertEquals("{\"ho_ten\":\"N.V.A.\"}", repo.audits.get(0).beforeData());
            assertEquals("{\"ho_ten\":\"L.M.C.\"}", repo.audits.get(0).afterData());

            // 3) Stale expectedVersion -> CONFLICT
            assertEquals(Status.CONFLICT, accountSvc.updateName(0L, "Stale Name").status());

            // 4) Wrong current password -> VALIDATION_ERROR without altering login counter/lock/version/session
            PersonalAccountResult wrongCur = accountSvc.changePassword(
                    new PasswordChangeForm(1L, "WrongOld@123", "NewPass@456", "NewPass@456"));
            assertEquals(Status.VALIDATION_ERROR, wrongCur.status());
            assertTrue(wrongCur.fieldErrors().containsKey("currentPassword"));
            assertEquals(0, repo.users.get("admin10").failedAttempts());
            assertEquals(State.ACTIVE, repo.users.get("admin10").state());
            assertEquals(1L, repo.users.get("admin10").version());
            assertTrue(SessionContext.getCurrentUser().isPresent());

            // 5) Valid password change -> SIGNED_OUT for process 1 only, cost-12 hash, redacted audit,
            //    process 2 core session survives, old export credential stamp loses authority!
            PersonalAccountResult changed = accountSvc.changePassword(
                    new PasswordChangeForm(1L, "OldPass@123", "NewPass@456", "NewPass@456"));
            assertEquals(Status.SIGNED_OUT, changed.status());
            assertTrue(SessionContext.getCurrentUser().isEmpty());
            assertTrue(repo.users.get("admin10").passwordHash().startsWith("$2a$12$"));
            assertEquals(2L, repo.users.get("admin10").version());
            assertEquals(List.of(10L), passwordCommittedActors);

            // Redacted password audit contains zero password/hash
            AuditEntry pwAudit = repo.audits.get(1);
            assertEquals(AuditAction.ACCOUNT_PASSWORD_CHANGE, pwAudit.action());
            assertEquals("{}", pwAudit.beforeData());
            assertEquals("{}", pwAudit.afterData());
            assertFalse(pwAudit.toString().contains("NewPass@456"));
            assertFalse(pwAudit.toString().contains("OldPass@123"));

            // Process 2 core session STILL survives (US-013 per-process semantics), while export stamp changed!
            assertTrue(backend.currentAccount(process2Login.bearerToken()).authorized());
            String newExportStamp = backend.authorizeExportScope(process2Login.bearerToken()).authority().credentialStamp();
            assertNotEquals(oldExportStamp, newExportStamp);

            // Process 2 explicit logout revokes only process 2 and notifies export bridge
            assertTrue(backend.logout(process2Login.bearerToken()).revoked());
            assertEquals(1, revokedExportLogins.size());
            assertFalse(backend.currentAccount(process2Login.bearerToken()).authorized());

            // 6) RESIDENT retains core login + own-account + RBAC isolation, but export scope is DENIED
            assertTrue(auth.login("cudan11", "ResPass@123").isSuccess());
            String residentBearer = auth.captureActiveSession().bearerToken();
            assertEquals(Status.SUCCESS, accountSvc.view().status());
            assertFalse(backend.authorizeExportScope(residentBearer).authorized(), "RESIDENT export scope must be denied");
            assertTrue(backend.currentAccount(residentBearer).authorized(), "Export denial must not break RESIDENT core session");
            assertFalse(backend.hasPermission(residentBearer, Permission.CONTRIBUTION_VIEW));
            assertFalse(backend.hasPermission(residentBearer, Permission.AUDIT_LOG_VIEW));

            // 7) Authoritative server RBAC reflects DB role/status even if local SessionContext is tampered
            var adminLogin = backend.login("admin10", "NewPass@456");
            assertTrue(adminLogin.authResult().isSuccess());
            assertTrue(backend.hasPermission(adminLogin.bearerToken(), Permission.AUDIT_LOG_VIEW));
            assertTrue(backend.hasPermission(adminLogin.bearerToken(), Permission.CONTRIBUTION_VIEW));
            repo.lockAccount("admin10");
            assertFalse(backend.hasPermission(adminLogin.bearerToken(), Permission.AUDIT_LOG_VIEW));
            assertFalse(backend.currentAccount(adminLogin.bearerToken()).authorized());
        }
    }

    @Test
    void backendRestartEpochInvalidatesOldTokensAndAuditFailureRollsBackAtomically() throws Exception {
        var repo = new InMemoryTrustedAuthRepo();
        repo.addUser(1L, "admin01", "Admin One", Role.ADMIN, "Admin@123");
        String epoch1 = UUID.randomUUID().toString();
        var backend1 = new TrustedAuthBackendService(repo, ExportScopeBridge.NO_OP, epoch1);

        var login = backend1.login("admin01", "Admin@123");
        assertTrue(login.authResult().isSuccess());

        // Simulated audit/DB failure inside password transaction rolls back hash, version, and core session
        repo.failNextMutation.set(true);
        assertEquals(Status.SYSTEM_ERROR, backend1.changeOwnPassword(
                login.bearerToken(), 0L, "Admin@123", "NewPass@999", "NewPass@999").status());
        assertEquals(0L, repo.users.get("admin01").version());
        assertTrue(BCrypt.checkpw("Admin@123", repo.users.get("admin01").passwordHash()));
        assertTrue(backend1.currentAccount(login.bearerToken()).authorized());

        // Backend restart with new epoch immediately invalidates old transport bearer tokens
        String epoch2 = UUID.randomUUID().toString();
        var backend2 = new TrustedAuthBackendService(repo, ExportScopeBridge.NO_OP, epoch2);
        assertFalse(backend2.currentAccount(login.bearerToken()).authorized());
        assertEquals(Status.DENIED, backend2.viewOwnAccount(login.bearerToken()).status());
    }

    @Test
    void staleUpdateNameCallbackIsFencedAndLostResponsePasswordClearsLocalAuthorityWithoutRetry() throws Exception {
        var repo = new InMemoryTrustedAuthRepo();
        repo.addUser(1L, "admin01", "Admin One", Role.ADMIN, "Admin@123");
        repo.addUser(2L, "ketoan02", "Accountant Two", Role.ACCOUNTANT, "Acc@12345");

        var enteredUpdate = new CountDownLatch(1);
        var releaseUpdate = new CountDownLatch(1);
        repo.beforeMutationHook.set(() -> {
            enteredUpdate.countDown();
            try {
                releaseUpdate.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        });

        var backend = new TrustedAuthBackendService(repo, ExportScopeBridge.NO_OP, UUID.randomUUID().toString());
        try (var server = new TrustedAuthHttpServer(new InetSocketAddress("127.0.0.1", 0), testSsl, backend)) {
            server.start();
            var client = new TrustedAuthHttpClient(URI.create("https://127.0.0.1:" + server.port()), testSsl);
            var auth = new RemoteAuthenticationService(client);
            var accountSvc = new RemotePersonalAccountService(client, auth);

            assertTrue(auth.login("admin01", "Admin@123").isSuccess());
            var exec = Executors.newSingleThreadExecutor();
            try {
                var inflight = exec.submit(() -> accountSvc.updateName(0L, "Stale Admin Name"));
                assertTrue(enteredUpdate.await(5, TimeUnit.SECONDS));

                // Switch local session to ketoan02 while admin01's updateName is still in flight
                assertTrue(auth.login("ketoan02", "Acc@12345").isSuccess());
                releaseUpdate.countDown();

                PersonalAccountResult staleResult = inflight.get(5, TimeUnit.SECONDS);
                assertEquals(Status.DENIED, staleResult.status());
                // Active local session MUST remain ketoan02, never overwritten by stale admin01 callback!
                assertEquals("ketoan02", SessionContext.getCurrentUser().orElseThrow().username());
            } finally {
                releaseUpdate.countDown();
                exec.shutdownNow();
            }
        }

        // Lost response after possible password commit: clears local session/bearer and NEVER auto-retries!
        repo.beforeMutationHook.set(null);
        var pwAttempts = new AtomicInteger();
        var serverRef = new AtomicReference<TrustedAuthHttpServer>();
        var backend2 = new TrustedAuthBackendService(repo, ExportScopeBridge.NO_OP, UUID.randomUUID().toString());
        var server2 = new TrustedAuthHttpServer(new InetSocketAddress("127.0.0.1", 0), testSsl, backend2);
        serverRef.set(server2);
        server2.start();
        try {
            var client = new TrustedAuthHttpClient(URI.create("https://127.0.0.1:" + server2.port()), testSsl,
                    Duration.ofSeconds(2), Duration.ofSeconds(2));
            var auth = new RemoteAuthenticationService(client);
            var accountSvc = new RemotePersonalAccountService(client, auth);
            assertTrue(auth.login("ketoan02", "Acc@12345").isSuccess());

            // Stop server mid-request so password request loses response
            repo.beforeMutationHook.set(() -> {
                pwAttempts.incrementAndGet();
                serverRef.get().close();
            });
            PersonalAccountResult lost = accountSvc.changePassword(
                    new PasswordChangeForm(0L, "Acc@12345", "NewAcc@999", "NewAcc@999"));
            assertEquals(Status.SYSTEM_ERROR, lost.status());
            assertEquals(1, pwAttempts.get(), "Password mutation must NEVER auto-retry on lost response");
            assertTrue(SessionContext.getCurrentUser().isEmpty(), "Local session must be cleared on uncertain commit");
            assertNull(auth.captureActiveSession());
        } finally {
            server2.close();
        }
    }

    private static HttpResponse<InputStream> rawSend(
            HttpClient http, URI base, String method, String path, String bearer, Map<String, String> fields)
            throws Exception {
        var req = HttpRequest.newBuilder(base.resolve(path))
                .header("Content-Type", TrustedAuthWire.MIME);
        if (bearer != null) {
            req.header("Authorization", "Bearer " + bearer);
        }
        req.method(method, fields == null
                ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofByteArray(TrustedAuthWire.encode(fields)));
        return http.send(req.build(), HttpResponse.BodyHandlers.ofInputStream());
    }

    private static Map<String, String> decode(HttpResponse<InputStream> response) throws IOException {
        try (InputStream in = response.body()) {
            return TrustedAuthWire.decode(in, 65536);
        }
    }

    private static final class MutableClock extends Clock {
        private Instant now;
        MutableClock(Instant initial) { this.now = initial; }
        void advance(Duration d) { now = now.plus(d); }
        @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    private static final class InMemoryTrustedAuthRepo implements TrustedAuthRepository {
        final Map<String, AuthoritativeAccount> users = new ConcurrentHashMap<>();
        final Map<Long, String> idToUsername = new ConcurrentHashMap<>();
        final Map<String, CoreSession> sessions = new ConcurrentHashMap<>();
        final List<AuditEntry> audits = new ArrayList<>();
        final AtomicBoolean failNextMutation = new AtomicBoolean(false);
        final AtomicReference<Runnable> beforeMutationHook = new AtomicReference<>();

        void addUser(long id, String username, String name, Role role, String rawPassword) {
            var account = new Account(id, username, name, role);
            users.put(username, new AuthoritativeAccount(
                    account, BCrypt.hashpw(rawPassword, BCrypt.gensalt(4)), State.ACTIVE, 0, null, 0L));
            idToUsername.put(id, username);
        }

        void addAdminLockedUser(long id, String username, String name, Role role, String rawPassword) {
            var account = new Account(id, username, name, role);
            users.put(username, new AuthoritativeAccount(
                    account, BCrypt.hashpw(rawPassword, BCrypt.gensalt(4)), State.LOCKED, 0, null, 0L));
            idToUsername.put(id, username);
        }

        void lockAccount(String username) {
            var cur = users.get(username);
            users.put(username, new AuthoritativeAccount(
                    cur.account(), cur.passwordHash(), State.LOCKED, cur.failedAttempts(), null, cur.version()));
        }

        @Override
        public synchronized <T> T inLoginTransaction(String username, LoginWork<T> work) throws SQLException {
            var snapshotUser = users.get(username);
            var stagedUser = new AtomicReference<>(snapshotUser);
            var stagedSession = new AtomicReference<CoreSession>();
            LoginWriter writer = new LoginWriter() {
                @Override
                public void updateLockState(long userId, State state, int failedAttempts, Instant lockedUntil) {
                    var cur = stagedUser.get();
                    stagedUser.set(new AuthoritativeAccount(
                            cur.account(), cur.passwordHash(), state, failedAttempts, lockedUntil, cur.version()));
                }

                @Override
                public void createCoreSession(CoreSession session) {
                    stagedSession.set(session);
                }
            };
            T result = work.apply(Optional.ofNullable(snapshotUser), writer);
            if (stagedUser.get() != null) {
                users.put(username, stagedUser.get());
            }
            if (stagedSession.get() != null) {
                sessions.put(stagedSession.get().tokenHash(), stagedSession.get());
            }
            return result;
        }

        @Override
        public synchronized Optional<LockedSessionAccount> resolveActiveSession(String tokenHash, String expectedEpoch) {
            CoreSession session = sessions.get(tokenHash);
            if (session == null || !session.active() || !expectedEpoch.equals(session.epoch())) {
                return Optional.empty();
            }
            String username = idToUsername.get(session.actorUserId());
            if (username == null) {
                return Optional.empty();
            }
            AuthoritativeAccount user = users.get(username);
            if (user == null) {
                return Optional.empty();
            }
            var profile = new PersonalAccountProfile(user.account(), user.state().name(), user.version());
            return Optional.of(new LockedSessionAccount(session, profile, user.passwordHash()));
        }

        @Override
        public synchronized Optional<String> revokeCoreSession(String tokenHash, String expectedEpoch) {
            CoreSession session = sessions.get(tokenHash);
            if (session == null || !expectedEpoch.equals(session.epoch()) || !session.active()) {
                return Optional.empty();
            }
            sessions.put(tokenHash, new CoreSession(
                    session.tokenHash(), session.loginId(), session.actorUserId(),
                    session.username(), session.role(), session.epoch(), false));
            return Optional.of(session.loginId());
        }

        @Override
        public <T> T inAccountTransaction(
                String tokenHash, String expectedEpoch, long expectedVersion, AccountWork<T> work) throws SQLException {
            Runnable hook = beforeMutationHook.get();
            if (hook != null) {
                hook.run();
            }
            synchronized (this) {
                CoreSession session = sessions.get(tokenHash);
                if (session == null || !session.active() || !expectedEpoch.equals(session.epoch())) {
                    throw new RepositoryRefusalException(RefusalReason.SESSION_INVALID);
                }
                String username = idToUsername.get(session.actorUserId());
                AuthoritativeAccount user = username == null ? null : users.get(username);
                if (user == null) {
                    throw new RepositoryRefusalException(RefusalReason.MISSING);
                }
                if (user.state() != State.ACTIVE) {
                    throw new RepositoryRefusalException(RefusalReason.LOCKED);
                }
                if (user.version() != expectedVersion) {
                    throw new RepositoryRefusalException(RefusalReason.STALE);
                }
                var profile = new PersonalAccountProfile(user.account(), user.state().name(), user.version());
                var locked = new LockedSessionAccount(session, profile, user.passwordHash());
                var stagedUser = new AtomicReference<AuthoritativeAccount>();
                var stagedAudit = new AtomicReference<AuditEntry>();
                var revokeInitiating = new AtomicBoolean(false);

                AccountMutationWriter writer = new AccountMutationWriter() {
                    @Override
                    public PersonalAccountProfile updateName(String newName, AuditEntry auditEntry) throws SQLException {
                        if (failNextMutation.getAndSet(false)) {
                            throw new SQLException("Simulated audit failure");
                        }
                        var updatedAccount = new Account(
                                user.account().userId(), user.account().username(), newName, user.account().role());
                        stagedUser.set(new AuthoritativeAccount(
                                updatedAccount, user.passwordHash(), user.state(),
                                user.failedAttempts(), user.lockedUntil(), user.version() + 1));
                        stagedAudit.set(auditEntry);
                        return new PersonalAccountProfile(updatedAccount, user.state().name(), user.version() + 1);
                    }

                    @Override
                    public PersonalAccountProfile updatePasswordAndRevokeSession(
                            String bcryptCost12Hash, AuditEntry auditEntry) throws SQLException {
                        if (failNextMutation.getAndSet(false)) {
                            throw new SQLException("Simulated audit failure");
                        }
                        stagedUser.set(new AuthoritativeAccount(
                                user.account(), bcryptCost12Hash, user.state(),
                                user.failedAttempts(), user.lockedUntil(), user.version() + 1));
                        stagedAudit.set(auditEntry);
                        revokeInitiating.set(true);
                        return new PersonalAccountProfile(user.account(), user.state().name(), user.version() + 1);
                    }
                };

                T result = work.apply(locked, writer);
                // Atomic commit of staged state
                if (stagedUser.get() != null) {
                    users.put(username, stagedUser.get());
                }
                if (stagedAudit.get() != null) {
                    audits.add(stagedAudit.get());
                }
                if (revokeInitiating.get()) {
                    sessions.put(tokenHash, new CoreSession(
                            session.tokenHash(), session.loginId(), session.actorUserId(),
                            session.username(), session.role(), session.epoch(), false));
                }
                return result;
            }
        }
    }
}
