package com.bluemoon.services;

import com.bluemoon.auth.ExportScopeBridge;
import com.bluemoon.auth.ExportScopeBridge.ExportAuthority;
import com.bluemoon.auth.ExportScopeBridge.MintedExportSession;
import com.bluemoon.auth.TrustedAuthHttpClient;
import com.bluemoon.auth.TrustedAuthHttpClient.ExportSessionWireResponse;
import com.bluemoon.auth.TrustedAuthHttpServer;
import com.bluemoon.auth.TrustedAuthRepository;
import com.bluemoon.auth.TrustedAuthWire;
import com.bluemoon.dao.AccountRepository.State;
import com.bluemoon.models.Account;
import com.bluemoon.models.AuditEntry;
import com.bluemoon.models.PersonalAccountProfile;
import com.bluemoon.models.PersonalAccountResult.Status;
import com.bluemoon.models.Role;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javax.net.ssl.SSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mindrot.jbcrypt.BCrypt;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit and loopback-HTTPS tests for core/export token binding (contract #90, #92 + #89/#93).
 */
class CoreExportAuthBindingTest {
    private static SSLContext testSsl;

    @BeforeAll
    static void initTls(@TempDir Path tempDir) throws Exception {
        testSsl = TrustedAuthBackendAndRemoteTest.createLoopbackSslContext(tempDir);
    }

    @AfterEach
    void clearSession() {
        SessionContext.clear();
    }

    @Test
    void mintExportSessionBindsAdminAndAccountantDeniesResidentAndPreservesResidentCoreSession() throws Exception {
        var repo = new FakeRepo();
        repo.addUser(1L, "admin01", "Admin One", Role.ADMIN, "Admin@123");
        repo.addUser(2L, "ketoan01", "Ke Toan", Role.ACCOUNTANT, "Acc@12345");
        repo.addUser(3L, "cudan01", "Cu Dan", Role.RESIDENT, "Res@12345");

        var mintedTokens = new ConcurrentHashMap<String, ExportAuthority>();
        var revokedExportTokens = new ArrayList<String>();
        ExportScopeBridge bridge = new ExportScopeBridge() {
            @Override
            public Optional<MintedExportSession> mintExportSession(ExportAuthority authority) {
                String exportBearer = TrustedAuthWire.generateBearerToken();
                mintedTokens.put(exportBearer, authority);
                return Optional.of(new MintedExportSession(exportBearer, authority));
            }

            @Override
            public void revokeExportToken(String exportBearerToken) {
                revokedExportTokens.add(exportBearerToken);
                mintedTokens.remove(exportBearerToken);
            }

            @Override
            public void onCoreLogout(String loginId) {
                mintedTokens.entrySet().removeIf(e -> e.getValue().loginId().equals(loginId));
            }

            @Override
            public void onPasswordCommitted(long actorUserId, String initiatingLoginId) {
                mintedTokens.entrySet().removeIf(e -> e.getValue().actorUserId() == actorUserId);
            }
        };

        var backend = new TrustedAuthBackendService(repo, bridge, UUID.randomUUID().toString());
        try (var server = new TrustedAuthHttpServer(new InetSocketAddress("127.0.0.1", 0), testSsl, backend)) {
            server.start();
            var client = new TrustedAuthHttpClient(URI.create("https://127.0.0.1:" + server.port()), testSsl);

            var adminLogin = client.login("admin01", "Admin@123");
            assertEquals(AuthStatus.SUCCESS, adminLogin.authResult().status());
            ExportSessionWireResponse adminMint = client.mintExportSession(adminLogin.bearerToken());
            assertTrue(adminMint.authorized());
            assertNotEquals(adminLogin.bearerToken(), adminMint.exportBearerToken());
            assertEquals(Role.ADMIN, adminMint.account().role());
            assertTrue(mintedTokens.containsKey(adminMint.exportBearerToken()));
            assertEquals(1L, mintedTokens.get(adminMint.exportBearerToken()).actorUserId());

            var accLogin = client.login("ketoan01", "Acc@12345");
            assertEquals(AuthStatus.SUCCESS, accLogin.authResult().status());
            ExportSessionWireResponse accMint = client.mintExportSession(accLogin.bearerToken());
            assertTrue(accMint.authorized());
            assertEquals(Role.ACCOUNTANT, accMint.account().role());

            // RESIDENT can use core Auth & Own-Account, but cannot mint export token.
            var resLogin = client.login("cudan01", "Res@12345");
            assertEquals(AuthStatus.SUCCESS, resLogin.authResult().status());
            ExportSessionWireResponse resMint = client.mintExportSession(resLogin.bearerToken());
            assertFalse(resMint.authorized());
            assertNull(resMint.exportBearerToken());
            // RESIDENT core session survives intact.
            assertTrue(client.currentAccount(resLogin.bearerToken()).isPresent());
            assertEquals(Status.SUCCESS, client.viewOwnAccount(resLogin.bearerToken()).status());
            assertTrue(revokedExportTokens.isEmpty());
        }
    }

    @Test
    void exportSessionEndpointRejectsForgedBodyFieldsAndInvalidTokens() throws Exception {
        var repo = new FakeRepo();
        repo.addUser(1L, "admin01", "Admin One", Role.ADMIN, "Admin@123");
        var mintCalls = new AtomicBoolean(false);
        ExportScopeBridge bridge = new ExportScopeBridge() {
            @Override
            public Optional<MintedExportSession> mintExportSession(ExportAuthority authority) {
                mintCalls.set(true);
                return Optional.of(new MintedExportSession(TrustedAuthWire.generateBearerToken(), authority));
            }
            @Override public void onCoreLogout(String loginId) { }
            @Override public void onPasswordCommitted(long actorUserId, String initiatingLoginId) { }
        };

        var backend = new TrustedAuthBackendService(repo, bridge, UUID.randomUUID().toString());
        try (var server = new TrustedAuthHttpServer(new InetSocketAddress("127.0.0.1", 0), testSsl, backend)) {
            server.start();
            var baseUri = URI.create("https://127.0.0.1:" + server.port());
            var client = new TrustedAuthHttpClient(baseUri, testSsl);
            String coreToken = client.login("admin01", "Admin@123").bearerToken();

            // Client-supplied actor/role/loginId/owner/sessionId in POST /auth/export-session body must be rejected (400).
            var rawHttp = HttpClient.newBuilder().sslContext(testSsl).build();
            for (String forgedField : List.of("actor", "actorId", "role", "loginId", "sessionId", "owner", "username")) {
                byte[] body = TrustedAuthWire.encode(Map.of(forgedField, "1"));
                var req = HttpRequest.newBuilder(baseUri.resolve("/auth/export-session"))
                        .header("Authorization", "Bearer " + coreToken)
                        .header("Content-Type", TrustedAuthWire.MIME)
                        .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                        .build();
                var resp = rawHttp.send(req, HttpResponse.BodyHandlers.ofByteArray());
                assertEquals(400, resp.statusCode(), "Expected 400 for forged field: " + forgedField);
                assertFalse(mintCalls.get(), "Bridge must not be called for forged field: " + forgedField);
            }

            // Missing, forged, or malformed bearer must be denied (403).
            assertFalse(client.mintExportSession(TrustedAuthWire.generateBearerToken()).authorized());
            assertFalse(client.mintExportSession("not-a-valid-bearer").authorized());
            var noBearerResp = rawHttp.send(
                    HttpRequest.newBuilder(baseUri.resolve("/auth/export-session"))
                            .POST(HttpRequest.BodyPublishers.noBody())
                            .build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(403, noBearerResp.statusCode());

            // NO_OP bridge refuses minting.
            var noOpBackend = new TrustedAuthBackendService(repo, ExportScopeBridge.NO_OP, backend.epoch());
            assertFalse(noOpBackend.mintExportSession(coreToken).authorized());
        }
    }

    @Test
    void postMintDurableFenceRaceRevokesNewlyMintedTokenAndFencesStaleDesktopGeneration() throws Exception {
        var repo = new FakeRepo();
        repo.addUser(1L, "admin01", "Admin One", Role.ADMIN, "Admin@123");
        var revokedAfterMint = new ArrayList<String>();
        var mintedDuringRace = new AtomicReference<String>();
        var coreTokenHolder = new AtomicReference<String>();
        var epoch = UUID.randomUUID().toString();

        ExportScopeBridge racingBridge = new ExportScopeBridge() {
            @Override
            public Optional<MintedExportSession> mintExportSession(ExportAuthority authority) {
                String exportBearer = TrustedAuthWire.generateBearerToken();
                mintedDuringRace.set(exportBearer);
                // Simulate concurrent core logout occurring right as export session is minted.
                repo.revokeCoreSession(TrustedAuthWire.sha256Hex(coreTokenHolder.get()), epoch);
                return Optional.of(new MintedExportSession(exportBearer, authority));
            }

            @Override
            public void revokeExportToken(String exportBearerToken) {
                revokedAfterMint.add(exportBearerToken);
            }

            @Override public void onCoreLogout(String loginId) { }
            @Override public void onPasswordCommitted(long actorUserId, String initiatingLoginId) { }
        };

        var backend = new TrustedAuthBackendService(repo, racingBridge, epoch);
        String coreToken = backend.login("admin01", "Admin@123").bearerToken();
        coreTokenHolder.set(coreToken);

        var mintResult = backend.mintExportSession(coreToken);
        assertFalse(mintResult.authorized(), "Stale core session after concurrent logout must fail post-mint check");
        assertNull(mintResult.exportBearerToken());
        assertEquals(List.of(mintedDuringRace.get()), revokedAfterMint);

        // Now test RemoteAuthenticationService stale-callback fencing when local logout happens mid-flight.
        var mintEntered = new CountDownLatch(1);
        var releaseMint = new CountDownLatch(1);
        ExportScopeBridge slowBridge = new ExportScopeBridge() {
            @Override
            public Optional<MintedExportSession> mintExportSession(ExportAuthority authority) {
                mintEntered.countDown();
                try {
                    assertTrue(releaseMint.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return Optional.of(new MintedExportSession(TrustedAuthWire.generateBearerToken(), authority));
            }
            @Override public void onCoreLogout(String loginId) { }
            @Override public void onPasswordCommitted(long actorUserId, String initiatingLoginId) { }
        };
        var liveBackend = new TrustedAuthBackendService(repo, slowBridge, epoch);
        try (var server = new TrustedAuthHttpServer(new InetSocketAddress("127.0.0.1", 0), testSsl, liveBackend)) {
            server.start();
            var client = new TrustedAuthHttpClient(URI.create("https://127.0.0.1:" + server.port()), testSsl);
            var remoteAuth = new RemoteAuthenticationService(client);
            assertTrue(remoteAuth.login("admin01", "Admin@123").isSuccess());

            var pool = Executors.newSingleThreadExecutor();
            try {
                Future<Optional<String>> pendingMint = pool.submit(remoteAuth::mintExportTokenForCurrentSession);
                assertTrue(mintEntered.await(5, TimeUnit.SECONDS));
                // Local logout before mint finishes advances/clears SessionContext generation.
                remoteAuth.logout();
                releaseMint.countDown();
                assertTrue(pendingMint.get(5, TimeUnit.SECONDS).isEmpty(),
                        "Stale mint callback must not leak export token after local logout");
            } finally {
                releaseMint.countDown();
                pool.shutdownNow();
            }
        }
    }

    private static final class FakeRepo implements TrustedAuthRepository {
        final Map<String, AuthoritativeAccount> users = new ConcurrentHashMap<>();
        final Map<Long, String> idToUsername = new ConcurrentHashMap<>();
        final Map<String, CoreSession> sessions = new ConcurrentHashMap<>();

        void addUser(long id, String username, String name, Role role, String rawPassword) {
            var account = new Account(id, username, name, role);
            users.put(username, new AuthoritativeAccount(
                    account, BCrypt.hashpw(rawPassword, BCrypt.gensalt(4)), State.ACTIVE, 0, null, 0L));
            idToUsername.put(id, username);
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
            AuthoritativeAccount user = username == null ? null : users.get(username);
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
        public synchronized <T> T inAccountTransaction(
                String tokenHash, String expectedEpoch, long expectedVersion, AccountWork<T> work) throws SQLException {
            CoreSession session = sessions.get(tokenHash);
            if (session == null || !session.active() || !expectedEpoch.equals(session.epoch())) {
                throw new RepositoryRefusalException(RefusalReason.SESSION_INVALID);
            }
            AuthoritativeAccount user = users.get(idToUsername.get(session.actorUserId()));
            var profile = new PersonalAccountProfile(user.account(), user.state().name(), user.version());
            var locked = new LockedSessionAccount(session, profile, user.passwordHash());
            AccountMutationWriter writer = new AccountMutationWriter() {
                @Override
                public PersonalAccountProfile updateName(String newName, AuditEntry auditEntry) {
                    var updated = new Account(user.account().userId(), user.account().username(), newName, user.account().role());
                    users.put(updated.username(), new AuthoritativeAccount(
                            updated, user.passwordHash(), user.state(), user.failedAttempts(), user.lockedUntil(), user.version() + 1));
                    return new PersonalAccountProfile(updated, user.state().name(), user.version() + 1);
                }

                @Override
                public PersonalAccountProfile updatePasswordAndRevokeSession(String bcryptCost12Hash, AuditEntry auditEntry) {
                    users.put(user.account().username(), new AuthoritativeAccount(
                            user.account(), bcryptCost12Hash, user.state(), user.failedAttempts(), user.lockedUntil(), user.version() + 1));
                    sessions.put(tokenHash, new CoreSession(
                            session.tokenHash(), session.loginId(), session.actorUserId(),
                            session.username(), session.role(), session.epoch(), false));
                    return new PersonalAccountProfile(user.account(), user.state().name(), user.version() + 1);
                }
            };
            return work.apply(locked, writer);
        }
    }
}
