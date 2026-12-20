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
import com.bluemoon.export.ExportContract.Outcome;
import com.bluemoon.export.ExportContract.Rejected;
import com.bluemoon.export.ExportWire;
import com.bluemoon.export.client.ExportClient;
import com.bluemoon.models.Account;
import com.bluemoon.models.AuditEntry;
import com.bluemoon.models.PasswordChangeForm;
import com.bluemoon.models.PersonalAccountProfile;
import com.bluemoon.models.PersonalAccountResult;
import com.bluemoon.models.PersonalAccountResult.Status;
import com.bluemoon.models.Role;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsParameters;
import com.sun.net.httpserver.HttpsServer;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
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

    @Test
    void contractInvariantsAndSecretRedactionHoldAcrossAllBindingRecords() {
        String stamp = "a".repeat(64);
        String bearer = TrustedAuthWire.generateBearerToken();
        var admin = new Account(1L, "admin01", "Admin One", Role.ADMIN);

        assertThrows(IllegalArgumentException.class,
                () -> new ExportAuthority(0L, "admin01", Role.ADMIN, UUID.randomUUID().toString(), stamp));
        assertThrows(IllegalArgumentException.class,
                () -> new ExportAuthority(1L, "cudan01", Role.RESIDENT, UUID.randomUUID().toString(), stamp));
        assertThrows(NullPointerException.class,
                () -> new ExportAuthority(1L, null, Role.ADMIN, UUID.randomUUID().toString(), stamp));
        assertThrows(NullPointerException.class,
                () -> new ExportAuthority(1L, "admin01", Role.ADMIN, null, stamp));
        assertThrows(NullPointerException.class,
                () -> new ExportAuthority(1L, "admin01", Role.ADMIN, UUID.randomUUID().toString(), null));

        var authority = new ExportAuthority(1L, "admin01", Role.ADMIN, UUID.randomUUID().toString(), stamp);
        assertFalse(authority.toString().contains(stamp));

        assertThrows(NullPointerException.class, () -> new MintedExportSession(null, authority));
        assertThrows(IllegalArgumentException.class, () -> new MintedExportSession("short-token", authority));
        assertThrows(NullPointerException.class, () -> new MintedExportSession(bearer, null));
        var minted = new MintedExportSession(bearer, authority);
        assertFalse(minted.toString().contains(bearer));
        assertFalse(minted.toString().contains(stamp));

        assertThrows(IllegalArgumentException.class, () -> new TrustedAuthBackendService.ExportMintResult(true, null, admin));
        assertThrows(IllegalArgumentException.class, () -> new TrustedAuthBackendService.ExportMintResult(true, bearer, null));
        assertThrows(IllegalArgumentException.class, () -> new TrustedAuthBackendService.ExportMintResult(false, bearer, admin));
        assertThrows(IllegalArgumentException.class, () -> new TrustedAuthBackendService.ExportMintResult(false, bearer, null));
        assertThrows(IllegalArgumentException.class, () -> new TrustedAuthBackendService.ExportMintResult(false, null, admin));
        var mintRes = new TrustedAuthBackendService.ExportMintResult(true, bearer, admin);
        assertFalse(mintRes.toString().contains(bearer));

        assertThrows(IllegalArgumentException.class, () -> new ExportSessionWireResponse(true, null, admin));
        assertThrows(IllegalArgumentException.class, () -> new ExportSessionWireResponse(true, bearer, null));
        assertThrows(IllegalArgumentException.class, () -> new ExportSessionWireResponse(false, bearer, admin));
        assertThrows(IllegalArgumentException.class, () -> new ExportSessionWireResponse(false, bearer, null));
        assertThrows(IllegalArgumentException.class, () -> new ExportSessionWireResponse(false, null, admin));
        var wireRes = new ExportSessionWireResponse(true, bearer, admin);
        assertFalse(wireRes.toString().contains(bearer));
    }

    @Test
    void negativeMintPostMintRacesAndBridgeExceptionPathsFailClosed() throws Exception {
        var repo = new FakeRepo();
        repo.addUser(1L, "admin01", "Admin One", Role.ADMIN, "Admin@123");
        repo.addUser(2L, "ketoan01", "Ke Toan", Role.ACCOUNTANT, "Acc@12345");
        repo.addUser(3L, "cudan01", "Cu Dan", Role.RESIDENT, "Res@12345");
        String epoch = UUID.randomUUID().toString();

        // 1. Bridge returning empty or throwing exception must fail closed.
        var emptyBridgeBackend = new TrustedAuthBackendService(repo, ExportScopeBridge.NO_OP, epoch);
        String adminCore = emptyBridgeBackend.login("admin01", "Admin@123").bearerToken();
        assertFalse(emptyBridgeBackend.mintExportSession(null).authorized());
        assertFalse(emptyBridgeBackend.mintExportSession(" ").authorized());
        assertFalse(emptyBridgeBackend.mintExportSession("bad-token").authorized());
        assertFalse(emptyBridgeBackend.mintExportSession(TrustedAuthWire.generateBearerToken()).authorized());
        assertFalse(emptyBridgeBackend.mintExportSession(adminCore).authorized());

        ExportScopeBridge throwingBridge = new ExportScopeBridge() {
            @Override
            public Optional<MintedExportSession> mintExportSession(ExportAuthority authority) {
                throw new IllegalStateException("simulated bridge error");
            }
            @Override public void onCoreLogout(String loginId) { throw new IllegalStateException("cleanup error"); }
            @Override public void onPasswordCommitted(long actorUserId, String initiatingLoginId) { throw new IllegalStateException("cleanup error"); }
        };
        var throwingBackend = new TrustedAuthBackendService(repo, throwingBridge, epoch);
        String coreForThrow = throwingBackend.login("admin01", "Admin@123").bearerToken();
        assertFalse(throwingBackend.mintExportSession(coreForThrow).authorized());
        // Core logout and password change still succeed when cleanup bridge throws.
        assertEquals(Status.SIGNED_OUT, throwingBackend.changeOwnPassword(
                coreForThrow, 0L, "Admin@123", "Admin@New1", "Admin@New1").status());
        String coreAfterPw = throwingBackend.login("admin01", "Admin@New1").bearerToken();
        assertTrue(throwingBackend.logout(coreAfterPw).revoked());

        // 2. Post-mint password change, role demotion, and lock races must revoke newly minted token.
        var raceRevoked = new ArrayList<String>();
        var raceAction = new AtomicReference<Runnable>();
        var failRevoke = new AtomicBoolean(false);
        ExportScopeBridge raceBridge = new ExportScopeBridge() {
            @Override
            public Optional<MintedExportSession> mintExportSession(ExportAuthority authority) {
                String exportBearer = TrustedAuthWire.generateBearerToken();
                Runnable action = raceAction.get();
                if (action != null) {
                    action.run();
                }
                return Optional.of(new MintedExportSession(exportBearer, authority));
            }

            @Override
            public void revokeExportToken(String exportBearerToken) {
                raceRevoked.add(exportBearerToken);
                if (failRevoke.get()) {
                    throw new IllegalStateException("revoke failed");
                }
            }

            @Override public void onCoreLogout(String loginId) { }
            @Override public void onPasswordCommitted(long actorUserId, String initiatingLoginId) { }
        };
        var raceBackend = new TrustedAuthBackendService(repo, raceBridge, epoch);
        String raceAdminCore = raceBackend.login("admin01", "Admin@New1").bearerToken();

        // 2a. Password hash changed concurrently (simulating another process) -> credential_stamp mismatch!
        raceAction.set(() -> {
            var u = repo.users.get("admin01");
            repo.users.put("admin01", new TrustedAuthRepository.AuthoritativeAccount(
                    u.account(), BCrypt.hashpw("Admin@Race2", BCrypt.gensalt(4)),
                    u.state(), u.failedAttempts(), u.lockedUntil(), u.version() + 1));
        });
        assertFalse(raceBackend.mintExportSession(raceAdminCore).authorized());
        assertEquals(1, raceRevoked.size());

        // 2b. Role demoted ADMIN -> RESIDENT concurrently during mint (with revoke throwing!).
        failRevoke.set(true);
        String accCore = raceBackend.login("ketoan01", "Acc@12345").bearerToken();
        raceAction.set(() -> {
            var u = repo.users.get("ketoan01");
            var demoted = new Account(u.account().userId(), u.account().username(), u.account().hoTen(), Role.RESIDENT);
            repo.users.put("ketoan01", new TrustedAuthRepository.AuthoritativeAccount(
                    demoted, u.passwordHash(), u.state(), u.failedAttempts(), u.lockedUntil(), u.version() + 1));
        });
        assertFalse(raceBackend.mintExportSession(accCore).authorized());
        assertEquals(2, raceRevoked.size());
        // Subsequent pre-mint check also rejects demoted account & authorizeExportScope denies RESIDENT.
        assertFalse(raceBackend.mintExportSession(accCore).authorized());
        assertFalse(raceBackend.authorizeExportScope(accCore).authorized());

        // 2c. Account locked concurrently during mint.
        repo.addUser(4L, "admin02", "Admin Two", Role.ADMIN, "Admin@123");
        String admin2Core = raceBackend.login("admin02", "Admin@123").bearerToken();
        failRevoke.set(false);
        raceAction.set(() -> {
            var u = repo.users.get("admin02");
            repo.users.put("admin02", new TrustedAuthRepository.AuthoritativeAccount(
                    u.account(), u.passwordHash(), State.LOCKED, 0, null, u.version()));
        });
        assertFalse(raceBackend.mintExportSession(admin2Core).authorized());
        assertEquals(3, raceRevoked.size());
        assertFalse(raceBackend.mintExportSession(admin2Core).authorized());

        // 3. HTTP negative paths on /auth/export-session & malformed wire response handling.
        try (var server = new TrustedAuthHttpServer(new InetSocketAddress("127.0.0.1", 0), testSsl, emptyBridgeBackend)) {
            server.start();
            var baseUri = URI.create("https://127.0.0.1:" + server.port());
            var rawHttp = HttpClient.newBuilder().sslContext(testSsl).build();
            assertEquals(404, rawHttp.send(HttpRequest.newBuilder(baseUri.resolve("/auth/export-session")).GET().build(),
                    HttpResponse.BodyHandlers.ofByteArray()).statusCode());
            assertEquals(404, rawHttp.send(HttpRequest.newBuilder(baseUri.resolve("/auth/export-session")).DELETE().build(),
                    HttpResponse.BodyHandlers.ofByteArray()).statusCode());
            assertEquals(400, rawHttp.send(HttpRequest.newBuilder(baseUri.resolve("/auth/export-session"))
                    .POST(HttpRequest.BodyPublishers.ofString("non-empty")).build(),
                    HttpResponse.BodyHandlers.ofByteArray()).statusCode());
            assertEquals(403, rawHttp.send(HttpRequest.newBuilder(baseUri.resolve("/auth/export-session"))
                    .header("Authorization", "Basic dGVzdA==")
                    .POST(HttpRequest.BodyPublishers.noBody()).build(),
                    HttpResponse.BodyHandlers.ofByteArray()).statusCode());
        }

        // Malformed wire responses from server must fail closed via TransportException.
        var wireMode = new AtomicReference<>("BAD_STATUS");
        HttpsServer stub = HttpsServer.create(new InetSocketAddress("127.0.0.1", 0), 8);
        stub.setHttpsConfigurator(new HttpsConfigurator(testSsl) {
            @Override
            public void configure(HttpsParameters params) {
                var defaults = getSSLContext().getDefaultSSLParameters();
                defaults.setProtocols(new String[]{"TLSv1.3", "TLSv1.2"});
                params.setSSLParameters(defaults);
            }
        });
        stub.createContext("/auth/export-session", exchange -> {
            byte[] payload = switch (wireMode.get()) {
                case "BAD_TOKEN" -> TrustedAuthWire.encode(Map.of(
                        "status", "AUTHORIZED", "token", "bad", "id", "1",
                        "username", "admin01", "name", "Admin", "role", "ADMIN"));
                default -> TrustedAuthWire.encode(Map.of("status", "SYSTEM_ERROR"));
            };
            exchange.getResponseHeaders().set("Content-Type", TrustedAuthWire.MIME);
            exchange.sendResponseHeaders(200, payload.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(payload);
            }
        });
        stub.start();
        try {
            var client = new TrustedAuthHttpClient(URI.create("https://127.0.0.1:" + stub.getAddress().getPort()), testSsl);
            String validFormatBearer = TrustedAuthWire.generateBearerToken();
            assertThrows(TrustedAuthHttpClient.TransportException.class, () -> client.mintExportSession(validFormatBearer));
            wireMode.set("BAD_TOKEN");
            assertThrows(TrustedAuthHttpClient.TransportException.class, () -> client.mintExportSession(validFormatBearer));
        } finally {
            stub.stop(0);
        }
    }

    @Test
    void exportClientAuthorizeFromCoreSessionFencesUserSwitchReloginAndResident(@TempDir Path temp) throws Exception {
        var repo = new FakeRepo();
        repo.addUser(1L, "admin01", "Admin One", Role.ADMIN, "Admin@123");
        repo.addUser(2L, "ketoan01", "Ke Toan", Role.ACCOUNTANT, "Acc@12345");
        repo.addUser(3L, "cudan01", "Cu Dan", Role.RESIDENT, "Res@12345");

        var mintEntered = new AtomicReference<CountDownLatch>();
        var releaseMint = new AtomicReference<CountDownLatch>();
        var mintedTokens = new ConcurrentHashMap<String, ExportAuthority>();
        var revokeCalls = new AtomicInteger();

        ExportScopeBridge bridge = new ExportScopeBridge() {
            @Override
            public Optional<MintedExportSession> mintExportSession(ExportAuthority authority) {
                CountDownLatch entered = mintEntered.get();
                CountDownLatch release = releaseMint.get();
                if (entered != null && release != null) {
                    entered.countDown();
                    try {
                        assertTrue(release.await(5, TimeUnit.SECONDS));
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
                String tok = TrustedAuthWire.generateBearerToken();
                mintedTokens.put(tok, authority);
                return Optional.of(new MintedExportSession(tok, authority));
            }

            @Override
            public void revokeExportToken(String exportBearerToken) {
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
        HttpsServer combined = HttpsServer.create(new InetSocketAddress("127.0.0.1", 0), 16);
        combined.setHttpsConfigurator(new HttpsConfigurator(testSsl) {
            @Override
            public void configure(HttpsParameters params) {
                var defaults = getSSLContext().getDefaultSSLParameters();
                defaults.setProtocols(new String[]{"TLSv1.3", "TLSv1.2"});
                params.setSSLParameters(defaults);
            }
        });
        var pool = Executors.newCachedThreadPool();
        combined.setExecutor(pool);
        var loginPermits = new java.util.concurrent.Semaphore(4);
        combined.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            if (path.startsWith("/auth/") || path.startsWith("/account/")) {
                TrustedAuthHttpServer.handleCoreExchange(exchange, backend, loginPermits);
                return;
            }
            if ("/session".equals(path) && "DELETE".equals(exchange.getRequestMethod())) {
                String authHeader = exchange.getRequestHeaders().getFirst("Authorization");
                if (authHeader != null && authHeader.startsWith("Bearer ")) {
                    mintedTokens.remove(authHeader.substring(7));
                    revokeCalls.incrementAndGet();
                }
                byte[] b = ExportWire.encode(Map.of("outcome", Outcome.SUCCESS.name()));
                exchange.getResponseHeaders().set("Content-Type", ExportWire.MIME);
                exchange.sendResponseHeaders(200, b.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(b);
                }
                exchange.close();
                return;
            }
            if ("/exports".equals(path) && "GET".equals(exchange.getRequestMethod())) {
                String authHeader = exchange.getRequestHeaders().getFirst("Authorization");
                String tok = authHeader != null && authHeader.startsWith("Bearer ") ? authHeader.substring(7) : null;
                boolean ok = tok != null && mintedTokens.containsKey(tok);
                byte[] b = ExportWire.encode(ok
                        ? Map.of("outcome", Outcome.SUCCESS.name(), "requests", "")
                        : Map.of("outcome", Outcome.DENIED.name()));
                exchange.getResponseHeaders().set("Content-Type", ExportWire.MIME);
                exchange.sendResponseHeaders(ok ? 200 : 403, b.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(b);
                }
                exchange.close();
                return;
            }
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });
        combined.start();
        try {
            var baseUri = URI.create("https://127.0.0.1:" + combined.getAddress().getPort());
            var authClient = new TrustedAuthHttpClient(baseUri, testSsl);
            var remoteAuth = new RemoteAuthenticationService(authClient);

            try (var exportClient = new ExportClient(baseUri, testSsl, temp.resolve("journal-race"))) {
                // 1. No active core session -> DENIED.
                assertEquals(Outcome.DENIED, assertThrows(Rejected.class,
                        () -> exportClient.authorizeFromCoreSession(remoteAuth)).outcome);

                // 2. User switch race: admin01 starts authorizeFromCoreSession, ketoan01 logs in mid-flight!
                assertTrue(remoteAuth.login("admin01", "Admin@123").isSuccess());
                var e1 = new CountDownLatch(1);
                var r1 = new CountDownLatch(1);
                mintEntered.set(e1);
                releaseMint.set(r1);
                Future<Outcome> switchFuture = pool.submit(() -> {
                    try {
                        exportClient.authorizeFromCoreSession(remoteAuth);
                        return Outcome.SUCCESS;
                    } catch (Rejected rej) {
                        return rej.outcome;
                    }
                });
                assertTrue(e1.await(5, TimeUnit.SECONDS));
                assertTrue(remoteAuth.login("ketoan01", "Acc@12345").isSuccess());
                r1.countDown();
                assertEquals(Outcome.DENIED, switchFuture.get(5, TimeUnit.SECONDS));
                assertEquals(Outcome.DENIED, exportClient.ownRequests().outcome());

                // 3. Same-user relogin race: ketoan01 relogins while authorizeFromCoreSession is in-flight!
                var e2 = new CountDownLatch(1);
                var r2 = new CountDownLatch(1);
                mintEntered.set(e2);
                releaseMint.set(r2);
                Future<Outcome> reloginFuture = pool.submit(() -> {
                    try {
                        exportClient.authorizeFromCoreSession(remoteAuth);
                        return Outcome.SUCCESS;
                    } catch (Rejected rej) {
                        return rej.outcome;
                    }
                });
                assertTrue(e2.await(5, TimeUnit.SECONDS));
                assertTrue(remoteAuth.login("ketoan01", "Acc@12345").isSuccess());
                r2.countDown();
                assertEquals(Outcome.DENIED, reloginFuture.get(5, TimeUnit.SECONDS));
                assertEquals(Outcome.DENIED, exportClient.ownRequests().outcome());

                // 4. Clean authorize for ketoan01 succeeds, then switching to RESIDENT revokes & denies export.
                mintEntered.set(null);
                releaseMint.set(null);
                assertEquals(Role.ACCOUNTANT, exportClient.authorizeFromCoreSession(remoteAuth).role());
                assertEquals(Outcome.SUCCESS, exportClient.ownRequests().outcome());

                assertTrue(remoteAuth.login("cudan01", "Res@12345").isSuccess());
                assertEquals(Outcome.DENIED, assertThrows(Rejected.class,
                        () -> exportClient.authorizeFromCoreSession(remoteAuth)).outcome);
                assertEquals(Outcome.DENIED, exportClient.ownRequests().outcome());
                assertTrue(remoteAuth.refreshCurrentUserFromServer().isPresent());
                assertTrue(revokeCalls.get() >= 1);
            }
        } finally {
            if (releaseMint.get() != null) {
                releaseMint.get().countDown();
            }
            combined.stop(0);
            pool.shutdownNow();
        }
    }

    @Test
    void failureBetweenDbCommitAndHttpResponsePreservesServerHealthAndClearsLocalClient() throws Exception {
        var repo = new FakeRepo();
        repo.addUser(1L, "admin01", "Admin One", Role.ADMIN, "Admin@123");
        var postCommitHook = new AtomicReference<Runnable>();
        var txAttempts = new AtomicInteger();
        var commitCount = new AtomicInteger();

        TrustedAuthRepository hookedRepo = new TrustedAuthRepository() {
            @Override
            public <T> T inLoginTransaction(String username, LoginWork<T> work) throws SQLException {
                return repo.inLoginTransaction(username, work);
            }

            @Override
            public Optional<LockedSessionAccount> resolveActiveSession(String tokenHash, String expectedEpoch) throws SQLException {
                return repo.resolveActiveSession(tokenHash, expectedEpoch);
            }

            @Override
            public Optional<String> revokeCoreSession(String tokenHash, String expectedEpoch) throws SQLException {
                return repo.revokeCoreSession(tokenHash, expectedEpoch);
            }

            @Override
            public <T> T inAccountTransaction(String tokenHash, String expectedEpoch, long expectedVersion, AccountWork<T> work)
                    throws SQLException {
                txAttempts.incrementAndGet();
                T out = repo.inAccountTransaction(tokenHash, expectedEpoch, expectedVersion, work);
                commitCount.incrementAndGet();
                Runnable hook = postCommitHook.get();
                if (hook != null) {
                    hook.run();
                }
                return out;
            }
        };

        var passwordCleanupCalls = new AtomicInteger();
        var cleanupEntered = new CountDownLatch(1);
        var cleanupFinished = new CountDownLatch(1);
        var holdBeforeResponse = new CountDownLatch(1);
        var cleanupFailure = new AtomicReference<Throwable>();
        ExportScopeBridge bridge = new ExportScopeBridge() {
            @Override public void onCoreLogout(String loginId) { }

            @Override
            public void onPasswordCommitted(long actorUserId, String initiatingLoginId) {
                cleanupEntered.countDown();
                try {
                    passwordCleanupCalls.incrementAndGet();
                } catch (Throwable failure) {
                    cleanupFailure.compareAndSet(null, failure);
                } finally {
                    cleanupFinished.countDown();
                }
                try {
                    // Hold before TrustedAuthHttpServer writes the HTTP response until server.close() aborts the connection.
                    if (!holdBeforeResponse.await(20, TimeUnit.SECONDS)) {
                        cleanupFailure.compareAndSet(null,
                                new AssertionError("Timed out waiting to release post-commit response-drop hold"));
                    }
                } catch (InterruptedException expectedShutdown) {
                    Thread.currentThread().interrupt();
                }
            }
        };
        var backend = new TrustedAuthBackendService(hookedRepo, bridge, UUID.randomUUID().toString());
        var server = new TrustedAuthHttpServer(new InetSocketAddress("127.0.0.1", 0), testSsl, backend);
        var serverClosed = new AtomicBoolean(false);
        server.start();
        try {
            var baseUri = URI.create("https://127.0.0.1:" + server.port());
            // Bounded timeout with headroom for BCrypt(12) + TLS + deterministic post-commit synchronization.
            var authClient = new TrustedAuthHttpClient(baseUri, testSsl, Duration.ofSeconds(5), Duration.ofSeconds(30));
            String core1 = authClient.login("admin01", "Admin@123").bearerToken();

            // 1. Client drops socket via RST right after DB commit of name update and before HTTP response is written.
            var committed = new CountDownLatch(1);
            var dropped = new CountDownLatch(1);
            var nameHookFinished = new CountDownLatch(1);
            var nameHookFailure = new AtomicReference<Throwable>();
            postCommitHook.set(() -> {
                committed.countDown();
                try {
                    if (!dropped.await(20, TimeUnit.SECONDS)) {
                        nameHookFailure.compareAndSet(null,
                                new AssertionError("Timed out waiting for client RST after name commit"));
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    nameHookFailure.compareAndSet(null, e);
                } finally {
                    nameHookFinished.countDown();
                }
            });

            byte[] patchBytes = TrustedAuthWire.encode(Map.of("expectedVersion", "0", "name", "Committed Name"));
            String reqHead = "PATCH /account/me HTTP/1.1\r\n"
                    + "Host: 127.0.0.1\r\n"
                    + "Authorization: Bearer " + core1 + "\r\n"
                    + "Content-Type: " + TrustedAuthWire.MIME + "\r\n"
                    + "Content-Length: " + patchBytes.length + "\r\n"
                    + "Connection: close\r\n\r\n";

            try (Socket raw = testSsl.getSocketFactory().createSocket("127.0.0.1", server.port())) {
                ((SSLSocket) raw).startHandshake();
                OutputStream out = raw.getOutputStream();
                out.write(reqHead.getBytes(StandardCharsets.US_ASCII));
                out.write(patchBytes);
                out.flush();
                assertTrue(committed.await(20, TimeUnit.SECONDS), "Name update DB transaction did not commit in time");
                raw.setSoLinger(true, 0);
                raw.close();
                dropped.countDown();
                assertTrue(nameHookFinished.await(20, TimeUnit.SECONDS), "Name update post-commit hook did not finish in time");
                assertNull(nameHookFailure.get(), () -> "Unexpected name post-commit hook failure: " + nameHookFailure.get());
            } finally {
                postCommitHook.set(null);
                dropped.countDown();
            }

            // Server stays healthy and DB has the committed update.
            var after = authClient.viewOwnAccount(core1);
            assertEquals(Status.SUCCESS, after.status());
            assertEquals("Committed Name", after.profile().account().hoTen());
            assertEquals(1L, after.profile().version());

            // 2. Client side RemotePersonalAccountService loses response AFTER password commit -> clears local session, NO retry!
            var remoteAuth = new RemoteAuthenticationService(authClient);
            var remoteAccount = new RemotePersonalAccountService(authClient, remoteAuth);
            assertTrue(remoteAuth.login("admin01", "Admin@123").isSuccess());
            int attemptsBefore = txAttempts.get();
            int commitsBefore = commitCount.get();
            var pwCommitted = new CountDownLatch(1);
            postCommitHook.set(pwCommitted::countDown);

            var pwExec = Executors.newSingleThreadExecutor();
            try {
                Future<PersonalAccountResult> pwFuture = pwExec.submit(() -> remoteAccount.changePassword(
                        new PasswordChangeForm(1L, "Admin@123", "Admin@AfterDrop1", "Admin@AfterDrop1")));
                assertTrue(pwCommitted.await(20, TimeUnit.SECONDS), "Password change DB transaction did not commit in time");
                assertTrue(cleanupEntered.await(20, TimeUnit.SECONDS), "Post-commit export cleanup hook was not reached in time");
                assertTrue(cleanupFinished.await(20, TimeUnit.SECONDS), "Best-effort export cleanup did not finish in time");
                assertNull(cleanupFailure.get(), () -> "Unexpected post-commit cleanup failure: " + cleanupFailure.get());

                assertEquals(attemptsBefore + 1, txAttempts.get(), "Must never retry password mutation attempt after commit");
                assertEquals(commitsBefore + 1, commitCount.get(), "Must never retry password mutation after commit");
                assertEquals(1, passwordCleanupCalls.get());
                assertFalse(pwFuture.isDone(), "Client must still await HTTP response until simulated post-commit response drop");

                // Controlled connection termination before any HTTP response is written.
                if (serverClosed.compareAndSet(false, true)) {
                    server.close();
                }
                holdBeforeResponse.countDown();

                PersonalAccountResult pwLost = pwFuture.get(20, TimeUnit.SECONDS);
                assertEquals(Status.SYSTEM_ERROR, pwLost.status());
                assertEquals(attemptsBefore + 1, txAttempts.get(), "Must never retry password mutation attempt after commit");
                assertEquals(commitsBefore + 1, commitCount.get(), "Must never retry password mutation after commit");
                assertEquals(1, passwordCleanupCalls.get());
                assertNull(cleanupFailure.get(), () -> "Unexpected post-commit cleanup failure: " + cleanupFailure.get());
                assertTrue(SessionContext.getCurrentUser().isEmpty());
                assertNull(remoteAuth.captureActiveSession());
                assertEquals(2L, repo.users.get("admin01").version());
                assertTrue(BCrypt.checkpw("Admin@AfterDrop1", repo.users.get("admin01").passwordHash()));
            } finally {
                postCommitHook.set(null);
                holdBeforeResponse.countDown();
                if (serverClosed.compareAndSet(false, true)) {
                    server.close();
                }
                pwExec.shutdownNow();
                pwExec.awaitTermination(5, TimeUnit.SECONDS);
            }
        } finally {
            postCommitHook.set(null);
            holdBeforeResponse.countDown();
            if (serverClosed.compareAndSet(false, true)) {
                server.close();
            }
        }
    }

    @Test
    void remoteAuthFencesAlreadyAuthorizedMintResponseWhenLocalSessionChangesMidFlight() throws Exception {
        var mintInFlight = new AtomicReference<CountDownLatch>();
        var localChanged = new AtomicReference<CountDownLatch>();
        HttpsServer stub = HttpsServer.create(new InetSocketAddress("127.0.0.1", 0), 16);
        stub.setHttpsConfigurator(new HttpsConfigurator(testSsl) {
            @Override
            public void configure(HttpsParameters params) {
                var defaults = getSSLContext().getDefaultSSLParameters();
                defaults.setProtocols(new String[]{"TLSv1.3", "TLSv1.2"});
                params.setSSLParameters(defaults);
            }
        });
        var pool = Executors.newCachedThreadPool();
        stub.setExecutor(pool);
        stub.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            String method = exchange.getRequestMethod();
            byte[] respBytes;
            if ("/auth/session".equals(path) && "POST".equals(method)) {
                var body = TrustedAuthWire.decode(exchange.getRequestBody(), TrustedAuthWire.MAX_AUTH_REQUEST_BYTES);
                String u = body.get("username");
                boolean isAcc = "ketoan01".equals(u);
                respBytes = TrustedAuthWire.encode(Map.of(
                        "status", AuthStatus.SUCCESS.name(),
                        "token", TrustedAuthWire.generateBearerToken(),
                        "id", isAcc ? "2" : "1",
                        "username", u,
                        "name", isAcc ? "Ke Toan" : "Admin One",
                        "role", (isAcc ? Role.ACCOUNTANT : Role.ADMIN).name()));
            } else if ("/auth/session".equals(path) && "DELETE".equals(method)) {
                exchange.getRequestBody().readAllBytes();
                respBytes = TrustedAuthWire.encode(Map.of("status", "REVOKED"));
            } else if ("/auth/export-session".equals(path) && "POST".equals(method)) {
                exchange.getRequestBody().readAllBytes();
                CountDownLatch inFlight = mintInFlight.get();
                CountDownLatch changed = localChanged.get();
                if (inFlight != null && changed != null) {
                    inFlight.countDown();
                    try {
                        assertTrue(changed.await(5, TimeUnit.SECONDS));
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                    }
                }
                respBytes = TrustedAuthWire.encode(Map.of(
                        "status", "AUTHORIZED",
                        "token", TrustedAuthWire.generateBearerToken(),
                        "id", "1",
                        "username", "admin01",
                        "name", "Admin One",
                        "role", Role.ADMIN.name()));
            } else {
                exchange.sendResponseHeaders(404, -1);
                exchange.close();
                return;
            }
            exchange.getResponseHeaders().set("Content-Type", TrustedAuthWire.MIME);
            exchange.sendResponseHeaders(200, respBytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(respBytes);
            }
            exchange.close();
        });
        stub.start();
        try {
            var client = new TrustedAuthHttpClient(URI.create("https://127.0.0.1:" + stub.getAddress().getPort()), testSsl);
            var remoteAuth = new RemoteAuthenticationService(client);

            // (a) Server still emits 200 AUTHORIZED while local logout occurs mid-flight.
            assertTrue(remoteAuth.login("admin01", "Admin@123").isSuccess());
            var inFlight1 = new CountDownLatch(1);
            var changed1 = new CountDownLatch(1);
            mintInFlight.set(inFlight1);
            localChanged.set(changed1);
            Future<Optional<String>> mintFuture1 = pool.submit(remoteAuth::mintExportTokenForCurrentSession);
            assertTrue(inFlight1.await(5, TimeUnit.SECONDS));
            remoteAuth.logout();
            changed1.countDown();
            assertTrue(mintFuture1.get(5, TimeUnit.SECONDS).isEmpty(),
                    "Authorized response arriving after local logout must be fenced by RemoteAuthenticationService");

            // (b) Server still emits 200 AUTHORIZED for admin01 while local session switches to ketoan01 mid-flight.
            assertTrue(remoteAuth.login("admin01", "Admin@123").isSuccess());
            var inFlight2 = new CountDownLatch(1);
            var changed2 = new CountDownLatch(1);
            mintInFlight.set(inFlight2);
            localChanged.set(changed2);
            Future<Optional<String>> mintFuture2 = pool.submit(remoteAuth::mintExportTokenForCurrentSession);
            assertTrue(inFlight2.await(5, TimeUnit.SECONDS));
            assertTrue(remoteAuth.login("ketoan01", "Acc@12345").isSuccess());
            changed2.countDown();
            assertTrue(mintFuture2.get(5, TimeUnit.SECONDS).isEmpty(),
                    "Authorized response for admin01 arriving after login switch to ketoan01 must be fenced");
        } finally {
            if (localChanged.get() != null) {
                localChanged.get().countDown();
            }
            stub.stop(0);
            pool.shutdownNow();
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
